package com.g2rain.gateway.client;


import com.g2rain.basis.api.OrganApi;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * @author alpha
 * @since 2026/4/13
 */
@HttpExchange("/organ")
public interface OrganClient extends OrganApi {
}
