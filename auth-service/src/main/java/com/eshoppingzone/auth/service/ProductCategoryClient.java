package com.eshoppingzone.auth.service;

import com.eshoppingzone.auth.exception.BadRequestException;
import com.eshoppingzone.auth.exception.DependencyUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class ProductCategoryClient {
    private final RestClient client;
    private final String configuredBaseUrl;
    private final DiscoveryClient discoveryClient;

    public ProductCategoryClient(@Value("${app.product-service.url:http://localhost:8082}") String baseUrl,
                                 DiscoveryClient discoveryClient) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(3000);
        this.client = RestClient.builder().requestFactory(factory).build();
        this.configuredBaseUrl = baseUrl.replaceAll("/+$", "");
        this.discoveryClient = discoveryClient;
    }

    String resolveProductServiceUrl() {
        if (!"http://localhost:8082".equals(configuredBaseUrl)) return configuredBaseUrl;
        try {
            var instances = discoveryClient.getInstances("product-service");
            if (instances != null && !instances.isEmpty()) return instances.get(0).getUri().toString().replaceAll("/+$", "");
        } catch (RuntimeException ex) {
            // The configured local endpoint remains usable while discovery reconnects.
        }
        return configuredBaseUrl;
    }

    public String getCategoryName(Long categoryId) {
        if (categoryId == null || categoryId <= 0) throw new BadRequestException("Select a valid merchant category");
        Category[] categories;
        try {
            categories = client.get().uri(resolveProductServiceUrl() + "/api/v1/products/categories").retrieve().body(Category[].class);
        } catch (RestClientException ex) {
            throw new DependencyUnavailableException("Merchant categories are temporarily unavailable. Please retry.");
        }
        if (categories == null) throw new DependencyUnavailableException("Merchant categories are temporarily unavailable. Please retry.");
        for (Category category : categories) {
            if (categoryId.equals(category.id()) && category.name() != null && !category.name().isBlank()) return category.name();
        }
        throw new BadRequestException("The selected merchant category no longer exists");
    }

    private record Category(Long id, String name) {}
}
