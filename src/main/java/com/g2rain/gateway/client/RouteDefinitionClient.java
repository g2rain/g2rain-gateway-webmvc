package com.g2rain.gateway.client;


import com.g2rain.basis.api.ResourceApiApi;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * @author alpha
 * @since 2026/3/15
 */
@HttpExchange("/resource_api")
public interface RouteDefinitionClient extends ResourceApiApi {
}
