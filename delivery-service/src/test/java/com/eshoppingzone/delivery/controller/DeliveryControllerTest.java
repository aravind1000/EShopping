package com.eshoppingzone.delivery.controller;

import com.eshoppingzone.delivery.config.SecurityConfig;
import com.eshoppingzone.delivery.dto.DeliveryDto;
import com.eshoppingzone.delivery.enums.DeliveryStatus;
import com.eshoppingzone.delivery.enums.UserRole;
import com.eshoppingzone.delivery.exception.GlobalExceptionHandler;
import com.eshoppingzone.delivery.security.JwtUtils;
import com.eshoppingzone.delivery.security.UserPrincipal;
import com.eshoppingzone.delivery.service.DeliveryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = DeliveryController.class, properties = {
        "spring.cloud.config.enabled=false", "spring.config.import="
})
@Import(SecurityConfig.class)
@ContextConfiguration(classes = {DeliveryController.class, GlobalExceptionHandler.class})
class DeliveryControllerTest {
    @Autowired MockMvc mvc;
    @MockBean JwtUtils jwtUtils;
    @MockBean DeliveryService deliveryService;

    private UserPrincipal principal(long id, UserRole role) {
        return UserPrincipal.builder().userId(id).username("user_" + id).role(role).enabled(true).build();
    }

    @Test
    void anonymousAndCustomersCannotClaimOrListCourierTasks() throws Exception {
        mvc.perform(post("/api/v1/delivery/1/accept")).andExpect(status().is4xxClientError());
        mvc.perform(post("/api/v1/delivery/1/accept").with(user(principal(50,UserRole.CUSTOMER))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/delivery/agent/my-deliveries").with(user(principal(50,UserRole.CUSTOMER))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(deliveryService);
    }

    @Test
    void courierCannotReadAnotherAgentsDeliveryByIdOrOrder() throws Exception {
        DeliveryDto other=DeliveryDto.builder().id(1L).orderId(100L).deliveryAgentId(9L).status(DeliveryStatus.ASSIGNED).build();
        when(deliveryService.getDeliveryById(1L)).thenReturn(other);
        when(deliveryService.getDeliveryByOrderId(100L)).thenReturn(other);
        mvc.perform(get("/api/v1/delivery/1").with(user(principal(4,UserRole.DELIVERY_AGENT)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/delivery/order/100").with(user(principal(4,UserRole.DELIVERY_AGENT)))).andExpect(status().isForbidden());
    }

    @Test
    void missingCustomerOwnerDoesNotGrantAccess() throws Exception {
        DeliveryDto unknown=DeliveryDto.builder().id(1L).orderId(100L).status(DeliveryStatus.CREATED).build();
        when(deliveryService.getDeliveryById(1L)).thenReturn(unknown);
        when(deliveryService.getDeliveryByOrderId(100L)).thenReturn(unknown);
        mvc.perform(get("/api/v1/delivery/1").with(user(principal(50,UserRole.CUSTOMER)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/delivery/order/100").with(user(principal(50,UserRole.CUSTOMER)))).andExpect(status().isForbidden());
    }

    @Test
    void courierMayReadOwnShipmentOrAvailablePoolButNotUnpreparedShipments() throws Exception {
        DeliveryDto shipment=DeliveryDto.builder().id(1L).orderId(100L).status(DeliveryStatus.CREATED).build();
        when(deliveryService.getDeliveryById(1L)).thenReturn(shipment);
        mvc.perform(get("/api/v1/delivery/1").with(user(principal(4,UserRole.DELIVERY_AGENT)))).andExpect(status().isForbidden());
        shipment.setStatus(DeliveryStatus.AVAILABLE);
        mvc.perform(get("/api/v1/delivery/1").with(user(principal(4,UserRole.DELIVERY_AGENT)))).andExpect(status().isOk());
        shipment.setStatus(DeliveryStatus.OUT_FOR_DELIVERY);
        shipment.setDeliveryAgentId(4L);
        mvc.perform(get("/api/v1/delivery/1").with(user(principal(4,UserRole.DELIVERY_AGENT)))).andExpect(status().isOk());
    }

    @Test
    void onlyAdminCanAssignAndCourierClaimUsesAuthenticatedIdentity() throws Exception {
        mvc.perform(post("/api/v1/delivery/1/assign").with(user(principal(4,UserRole.DELIVERY_AGENT)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deliveryAgentId\":4}"))
                .andExpect(status().isForbidden());
        when(deliveryService.acceptDelivery(1L,4L,"user_4")).thenReturn(DeliveryDto.builder().id(1L).deliveryAgentId(4L).status(DeliveryStatus.ASSIGNED).build());
        mvc.perform(post("/api/v1/delivery/1/accept").with(user(principal(4,UserRole.DELIVERY_AGENT))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deliveryAgentId").value(4));
        verify(deliveryService).acceptDelivery(1L,4L,"user_4");
    }

    @Test
    void courierListFilterUsesAuthenticatedUserAndDatabasePagination() throws Exception {
        when(deliveryService.getAgentDeliveries(eq(4L),eq(DeliveryStatus.DELIVERED),any(Pageable.class))).thenReturn(Page.empty());
        mvc.perform(get("/api/v1/delivery/agent/my-deliveries?status=DELIVERED&page=2&size=10")
                        .with(user(principal(4,UserRole.DELIVERY_AGENT))))
                .andExpect(status().isOk());
        verify(deliveryService).getAgentDeliveries(eq(4L),eq(DeliveryStatus.DELIVERED),argThat(page->page.getPageNumber()==2&&page.getPageSize()==10));
    }

    @Test
    void publicTrackingOmitsPrivateDeliveryFields() throws Exception {
        when(deliveryService.getDeliveryByTrackingNumber("TRK-123")).thenReturn(DeliveryDto.builder()
                .id(1L).orderId(100L).customerId(50L).trackingNumber("TRK-123").status(DeliveryStatus.DELIVERED)
                .recipientName("Private name").recipientPhone("5551234").shippingAddressSnapshot("Private address").build());
        mvc.perform(get("/api/v1/delivery/tracking/TRK-123"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.customerId").isEmpty()).andExpect(jsonPath("$.orderId").isEmpty())
                .andExpect(jsonPath("$.recipientName").isEmpty()).andExpect(jsonPath("$.recipientPhone").isEmpty())
                .andExpect(jsonPath("$.shippingAddressSnapshot").isEmpty());
    }

    @Test void evenAnAdministratorCannotForgeShipmentOwnershipWithoutAnOrderProof() throws Exception {
        mvc.perform(post("/api/v1/delivery").with(user(principal(1,UserRole.ADMIN)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":100,\"customerId\":50,\"merchantId\":99,\"shippingAddressSnapshot\":\"Forged address\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(deliveryService);
    }
}
