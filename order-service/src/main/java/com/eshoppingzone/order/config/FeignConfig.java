package com.eshoppingzone.order.config;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Configuration
public class FeignConfig {

    @org.springframework.beans.factory.annotation.Value("${app.jwt.secret}")
    private String deliveryProofSecret;

    @Bean
    public RequestInterceptor deliveryProofRequestInterceptor() {
        return template -> {
            String path = template.path();
            if ("POST".equals(template.method()) && ("/api/v1/delivery".equals(path)
                    || path.matches("/api/v1/delivery/order/[0-9]+/return"))) {
                template.header(com.eshoppingzone.order.security.OrderDeliveryProof.HEADER,
                        com.eshoppingzone.order.security.OrderDeliveryProof.issue(deliveryProofSecret, path, template.body(), java.time.Instant.now()));
            }
        };
    }

    @Bean
    public RequestInterceptor authorizationRequestInterceptor() {
        return template -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                String authorization = attributes.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
                if (StringUtils.hasText(authorization)) {
                    template.header(HttpHeaders.AUTHORIZATION, authorization);
                }
            }
        };
    }
}
