package com.g2rain.gateway.filters;


import com.g2rain.common.exception.BaseError;
import com.g2rain.common.exception.BusinessException;
import com.g2rain.common.exception.ExceptionProcessor;
import com.g2rain.common.exception.SystemErrorCode;
import com.g2rain.common.exception.protocol.JsonRpcErrorBody;
import com.g2rain.common.exception.protocol.OpenAiErrorBody;
import com.g2rain.common.json.FailIgnoreFieldMixIn;
import com.g2rain.common.json.JsonCodec;
import com.g2rain.common.json.JsonCodecBuilder;
import com.g2rain.common.model.Result;
import com.g2rain.gateway.config.ErrorProtocolProperties;
import com.g2rain.gateway.model.context.EdgePrincipalContext;
import com.g2rain.gateway.utils.Constants;
import com.g2rain.gateway.model.context.EdgePrincipalContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.core.Ordered;
import org.springframework.http.MediaType;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * 全局异常处理过滤器（Servlet/MVC）。
 *
 * <p>
 * 该过滤器包装整条 Servlet 过滤器链，统一兜底处理未被业务捕获的异常，并将异常转换为
 * {@link Result} JSON 响应体返回给客户端。
 * </p>
 *
 * <ul>
 *     <li>支持直接透传 {@link BusinessException} 的错误语义</li>
 *     <li>非业务异常统一包装为 {@link SystemErrorCode#SYSTEM_INTERNAL_ERROR}</li>
 *     <li>响应体由 {@link ExceptionProcessor} 负责国际化与标准化转换</li>
 *     <li>命中 OpenAI 路径时按类别状态码返回 OpenAI 错误体；其余路径 HTTP 状态码为 {@code 200}，体为 {@link Result}</li>
 * </ul>
 *
 * @author alpha
 * @since 2025/9/26
 */
@Slf4j
public class GlobalErrorFilter extends OncePerRequestFilter implements Ordered {
    /**
     * JSON 编码器，定制了对象的序列化规则
     */
    private final JsonCodec jsonSerializer = JsonCodecBuilder.builder()
        .withDefaults()
        .withConfig(jsonMapper -> {
            jsonMapper.addMixIn(Result.class, FailIgnoreFieldMixIn.class);
            jsonMapper.addMixIn(BaseError.class, FailIgnoreFieldMixIn.class);
        })
        .build();

    /**
     * 异常处理器，用于将异常转换为统一的结果
     */
    private final ExceptionProcessor exceptionProcessor;

    /**
     * OpenAI 路径匹配器，构造时建好。
     */
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    /**
     * 使用 JSON-RPC 错误体的路径。
     */
    private final List<String> jsonRpcPaths;

    /**
     * 使用 OpenAI 兼容错误体的路径。
     */
    private final List<String> openAiPaths;

    public GlobalErrorFilter(ExceptionProcessor exceptionProcessor, ErrorProtocolProperties properties) {
        this.exceptionProcessor = exceptionProcessor;
        this.jsonRpcPaths = List.copyOf(properties.getJsonRpcPaths());
        this.openAiPaths = List.copyOf(properties.getOpenAiPaths());
    }

    /**
     * 全局异常处理方法。
     *
     * @param request     原始 {@link HttpServletRequest} 对象
     * @param response    原始 {@link HttpServletResponse} 对象
     * @param filterChain 过滤器链, 用于继续执行后续过滤器和处理器
     * @throws ServletException 当过滤器链执行异常
     * @throws IOException      当读取或写入请求/响应体异常
     */
    @Override
    public void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain filterChain) throws ServletException, IOException {
        try {
            filterChain.doFilter(request, response);
        } catch (Exception ex) {
            log.error("全局异常处理-{}: {}", ex.getClass().getSimpleName(), ex.getMessage(), ex);

            // 响应已提交，无法处理
            if (response.isCommitted()) {
                return;
            }

            // 获取上下文
            EdgePrincipalContext context = EdgePrincipalContextHolder.require();

            BusinessException be;
            if (ex instanceof BusinessException businessException) {
                be = businessException;
            } else {
                be = new BusinessException(SystemErrorCode.SYSTEM_INTERNAL_ERROR, ex.getMessage());
            }
            Result<Void> localized = exceptionProcessor.process(be, context.getAcceptLanguage());
            String path = applicationPath(request);
            byte[] jsonBytes;
            if (matches(jsonRpcPaths, path)) {
                response.setStatus(be.getErrorKind().httpStatus());
                jsonBytes = jsonSerializer.obj2byte(JsonRpcErrorBody.of(
                    JsonRpcErrorBody.requestIdOf(cachedBody(request)), localized));
            } else if (matches(openAiPaths, path)) {
                response.setStatus(be.getErrorKind().httpStatus());
                jsonBytes = jsonSerializer.obj2byte(OpenAiErrorBody.of(localized));
            } else {
                response.setStatus(HttpServletResponse.SC_OK);
                jsonBytes = jsonSerializer.obj2byte(localized);
            }
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentLength(jsonBytes.length);
            response.getOutputStream().write(jsonBytes);
            response.getOutputStream().flush();
        }
    }

    /**
     * 返回该异常处理器的优先级，值越大优先级越低。
     * 当前设置为 {@link Ordered#HIGHEST_PRECEDENCE} + 100
     *
     * @return 优先级值
     */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

    private String applicationPath(HttpServletRequest request) {
        String path = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (Objects.nonNull(contextPath) && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        if (path.isEmpty()) {
            return "/";
        }
        return path;
    }

    private static String cachedBody(HttpServletRequest request) {
        Object cached = request.getAttribute(Constants.REQ_BODY_ATTRIBUTE);
        if (cached instanceof String body) {
            return body;
        }
        return null;
    }

    private boolean matches(List<String> patterns, String path) {
        for (String pattern : patterns) {
            if (pathMatcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }
}
