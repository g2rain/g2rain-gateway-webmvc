package com.g2rain.gateway.client;


import com.g2rain.infra.api.I18nMessageApi;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * @author alpha
 * @since 2026/4/16
 */
@HttpExchange("/i18n_message")
public interface ErrorMessageClient extends I18nMessageApi {
}
