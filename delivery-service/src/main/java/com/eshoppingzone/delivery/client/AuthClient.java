package com.eshoppingzone.delivery.client;

import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "auth-service")
public interface AuthClient {
    @GetMapping("/api/v1/auth/agents")
    List<AgentAccount> getDeliveryAgents();

    @GetMapping("/api/v1/auth/active-delivery-agent-ids")
    List<Long> getActiveDeliveryAgentIds();

    record AgentAccount(Long id, String username, String role, Boolean enabled, String accountStatus) { }
}
