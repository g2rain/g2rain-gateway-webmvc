package com.g2rain.gateway.client;


import com.g2rain.basis.api.AuthorityApi;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * @author alpha
 * @since 2026/5/5
 */
@HttpExchange("/authority")
public interface AuthorityClient extends AuthorityApi {
}
