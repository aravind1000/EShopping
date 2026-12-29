package com.eshoppingzone.delivery.controller;

import com.eshoppingzone.delivery.dto.*;
import com.eshoppingzone.delivery.security.SecurityUtils;
import com.eshoppingzone.delivery.service.ReturnPickupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/delivery") @RequiredArgsConstructor
public class ReturnPickupController {
    private final ReturnPickupService service;
    @org.springframework.beans.factory.annotation.Value("${app.jwt.secret}") private String deliveryProofSecret;
    @PostMapping("/order/{orderId}/return") @PreAuthorize("hasRole('ADMIN')")
    public ReturnPickupDto create(@PathVariable Long orderId, @Valid @RequestBody ReturnPickupCreateRequest request,
            @RequestHeader(value = com.eshoppingzone.delivery.security.OrderDeliveryProof.HEADER, required = false) String proof) {
        if (!com.eshoppingzone.delivery.security.OrderDeliveryProof.valid(deliveryProofSecret, proof, "/api/v1/delivery/order/" + orderId + "/return", request, java.time.Instant.now())) {
            throw new com.eshoppingzone.delivery.exception.ForbiddenException("Approve returns from the order review workflow");
        }
        return service.create(orderId, request);
    }
    @GetMapping("/order/{orderId}/return") @PreAuthorize("isAuthenticated()")
    public ReturnPickupDto get(@PathVariable Long orderId) {
        return service.getByOrder(orderId, SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentUserRole());
    }
    @GetMapping("/returns") @PreAuthorize("hasAnyRole('DELIVERY_AGENT','ADMIN')")
    public Page<ReturnPickupDto> list(@RequestParam(defaultValue = "ALL") String filter,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return service.list(filter, SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentUserRole(), pageable);
    }
    @PostMapping("/returns/{id}/claim") @PreAuthorize("hasRole('DELIVERY_AGENT')")
    public ReturnPickupDto claim(@PathVariable Long id) {
        return service.claim(id, SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentUsername());
    }
    @PatchMapping("/returns/{id}/status") @PreAuthorize("hasAnyRole('DELIVERY_AGENT','ADMIN')")
    public ReturnPickupDto update(@PathVariable Long id, @Valid @RequestBody ReturnPickupUpdateRequest request) {
        return service.update(id, request, SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentUserRole());
    }
}
