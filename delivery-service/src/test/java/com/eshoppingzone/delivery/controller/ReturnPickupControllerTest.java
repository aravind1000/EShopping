package com.eshoppingzone.delivery.controller;

import com.eshoppingzone.delivery.config.SecurityConfig;
import com.eshoppingzone.delivery.enums.UserRole;
import com.eshoppingzone.delivery.exception.GlobalExceptionHandler;
import com.eshoppingzone.delivery.security.*;
import com.eshoppingzone.delivery.service.ReturnPickupService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = ReturnPickupController.class, properties = {"spring.cloud.config.enabled=false", "spring.config.import="})
@Import(SecurityConfig.class)
@ContextConfiguration(classes = {ReturnPickupController.class, GlobalExceptionHandler.class})
class ReturnPickupControllerTest {
    @Autowired MockMvc mvc;
    @MockBean JwtUtils jwtUtils;
    @MockBean ReturnPickupService service;
    private UserPrincipal principal(UserRole role) {
        return UserPrincipal.builder().userId(4L).username("courier").role(role).enabled(true).build();
    }
    @Test void customerCannotCreateClaimOrListCourierReturns() throws Exception {
        mvc.perform(post("/api/v1/delivery/order/10/return").with(user(principal(UserRole.CUSTOMER)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"returnRequestId\":2,\"reason\":\"Damaged product\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/delivery/returns/1/claim").with(user(principal(UserRole.CUSTOMER))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/delivery/returns").with(user(principal(UserRole.CUSTOMER))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void anonymousCannotReadOrChangeReturnsAndClaimUsesJwtIdentity() throws Exception {
        mvc.perform(get("/api/v1/delivery/returns")).andExpect(status().is4xxClientError());
        mvc.perform(patch("/api/v1/delivery/returns/1/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"PICKED_UP\"}")).andExpect(status().is4xxClientError());
        mvc.perform(post("/api/v1/delivery/returns/1/claim").with(user(principal(UserRole.DELIVERY_AGENT))))
                .andExpect(status().isOk());
        verify(service).claim(1L, 4L, "courier");
    }
    @Test void anAdministratorMustApproveAReturnThroughTheOrderWorkflow() throws Exception {
        mvc.perform(post("/api/v1/delivery/order/10/return").with(user(principal(UserRole.ADMIN)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"returnRequestId\":2,\"reason\":\"Forged approved return\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
}
