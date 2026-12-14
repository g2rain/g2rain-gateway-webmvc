package com.g2rain.gateway.client;


import com.g2rain.basis.api.ServiceRegistryApi;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * @author alpha
 * @since 2026/4/28
 */
@HttpExchange("/service_registry")
public interface ServiceRegistryClient extends ServiceRegistryApi {
}
