package com.g2rain.gateway.filters;

import com.g2rain.common.exception.BusinessException;
import com.g2rain.common.exception.ErrorKind;
import com.g2rain.common.exception.ExceptionProcessor;
import com.g2rain.common.model.Result;
import com.g2rain.gateway.config.ErrorProtocolProperties;
import com.g2rain.gateway.utils.Constants;
import com.g2rain.gateway.enums.GatewayErrorCode;
import com.g2rain.gateway.model.context.EdgePrincipalContext;
import com.g2rain.gateway.model.context.EdgePrincipalContextHolder;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@DisplayName("全局错误过滤器测试")
class GlobalErrorFilterTest {

    @Mock
    private ExceptionProcessor exceptionProcessor;

    private GlobalErrorFilter filter;

    private Result<Void> localized;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(exceptionProcessor.process(any(BusinessException.class), any())).thenAnswer(invocation -> {
            BusinessException ex = invocation.getArgument(0);
            localized = Result.error(ex.getErrorKind(), ex.getErrorCode(), ex.getErrorMessage());
            return localized;
        });
        filter = new GlobalErrorFilter(exceptionProcessor, new ErrorProtocolProperties());
    }

    @Test
    @DisplayName("命中路径的 API Key 无效按 OpenAI 格式返回 401")
    void rendersApiKeyInvalidAsOpenAi() {
        MockHttpServletResponse response = handle("/model/v1/chat/completions", new BusinessException(GatewayErrorCode.API_KEY_INVALID));

        assertEquals(401, response.getStatus());
        String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertNotNull(body);
        assertTrue(body.contains("\"type\":\"authentication_error\""));
        assertTrue(body.contains("\"code\":\"gateway.40005\""));
    }

    @Test
    @DisplayName("未命中路径返回 200 与带类别的 Result")
    void keepsResultOffOpenAiPath() {
        MockHttpServletResponse response = handle("/admin/models", new BusinessException(GatewayErrorCode.API_KEY_INVALID));

        assertEquals(200, response.getStatus());
        assertEquals(ErrorKind.UNAUTHENTICATED, localized.getErrorKind());
        String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertNotNull(body);
        assertTrue(body.contains("\"errorCode\":\"gateway.40005\""));
    }

    @Test
    @DisplayName("命中路径的非业务异常返回 500 与 server_error")
    void rendersUnexpectedAsServerError() {
        MockHttpServletResponse response = handle("/model/v1/embeddings", new IllegalStateException("boom"));

        assertEquals(500, response.getStatus());
        String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertNotNull(body);
        assertTrue(body.contains("\"type\":\"server_error\""));
    }

    @Test
    @DisplayName("MCP 端点的 API Key 无效按 JSON-RPC 返回 401")
    void rendersApiKeyInvalidAsJsonRpc() {
        MockHttpServletResponse response = handle("/tools/mcp", new BusinessException(GatewayErrorCode.API_KEY_INVALID), "{\"id\":9}");

        assertEquals(401, response.getStatus());
        String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertNotNull(body);
        assertTrue(body.contains("\"jsonrpc\":\"2.0\""));
        assertTrue(body.contains("\"code\":-32011"));
        assertTrue(body.contains("\"errorCode\":\"gateway.40005\""));
        assertTrue(body.contains("\"id\":9"));
    }

    @Test
    @DisplayName("MCP 端点没有请求体时 id 为 null")
    void jsonRpcIdNullWhenBodyMissing() {
        MockHttpServletResponse response = handle("/tools/mcp", new BusinessException(GatewayErrorCode.API_KEY_INVALID));

        String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertNotNull(body);
        assertTrue(body.contains("\"id\":null"));
    }

    @Test
    @DisplayName("MCP 管理接口仍返回 Result")
    void keepsResultOnMcpAdminPath() {
        MockHttpServletResponse response = handle("/tools/mcp_tool_profile", new BusinessException(GatewayErrorCode.API_KEY_INVALID));

        assertEquals(200, response.getStatus());
        assertEquals(ErrorKind.UNAUTHENTICATED, localized.getErrorKind());
        String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertNotNull(body);
        assertTrue(body.contains("\"errorCode\":\"gateway.40005\""));
    }

    private MockHttpServletResponse handle(String path, RuntimeException thrown) {
        return handle(path, thrown, null);
    }

    private MockHttpServletResponse handle(String path, RuntimeException thrown, String cachedBody) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(path);
        if (cachedBody != null) {
            request.setAttribute(Constants.REQ_BODY_ATTRIBUTE, cachedBody);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        EdgePrincipalContext context = new EdgePrincipalContext();
        context.setAcceptLanguage("zh-CN");
        EdgePrincipalContextHolder.runWith(context, () -> {
            try {
                filter.doFilter(request, response, (req, res) -> {
                    throw thrown;
                });
            } catch (ServletException | IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        return response;
    }
}
