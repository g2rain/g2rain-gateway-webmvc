package com.g2rain.gateway.client;


import com.g2rain.basis.api.ApplicationApi;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * @author alpha
 * @since 2026/4/13
 */
@HttpExchange("/application")
public interface ApplicationClient extends ApplicationApi {
}
