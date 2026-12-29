package com.eshoppingzone.product.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import java.util.List;

@FeignClient(name = "auth-service")
public interface MerchantAccountClient {
    @GetMapping("/api/v1/auth/me")
    MerchantAccount getCurrentAccount();

    @GetMapping("/api/v1/auth/users")
    List<MerchantAccount> getAccountsByRole(@RequestParam("role") String role);

    record MerchantAccount(Long id, String role, Long assignedCategoryId) { }
}
