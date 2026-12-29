package com.eshoppingzone.order.client;

import com.eshoppingzone.order.dto.DeliveryCreateRequest;
import com.eshoppingzone.order.dto.DeliveryDto;
import com.eshoppingzone.order.dto.DeliveryStatusUpdateRequest;
import org.springframework.stereotype.Component;

@Component
public class DeliveryClientFallback implements DeliveryClient {
    @Override
    public com.eshoppingzone.order.dto.ReturnPickupDto createReturnPickup(Long orderId,
            com.eshoppingzone.order.dto.ReturnPickupCreateRequest request) {
        throw new IllegalStateException("Return pickup service is currently unavailable");
    }

    @Override
    public com.eshoppingzone.order.dto.ReturnPickupDto getReturnPickup(Long orderId) {
        throw new IllegalStateException("Return pickup service is currently unavailable");
    }
    @Override
    public DeliveryDto createDelivery(DeliveryCreateRequest request) {
        return null;
    }

    @Override
    public DeliveryDto markReadyForPickup(Long id, DeliveryStatusUpdateRequest request) {
        throw new IllegalStateException("Delivery service is currently unavailable");
    }

    @Override
    public DeliveryDto getDeliveryByOrderId(Long orderId) {
        return null;
    }
}
