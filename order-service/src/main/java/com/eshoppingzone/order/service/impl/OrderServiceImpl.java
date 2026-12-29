package com.eshoppingzone.order.service.impl;

import com.eshoppingzone.order.dto.DeliveryCreateRequest;
import com.eshoppingzone.order.dto.DeliveryDto;
import com.eshoppingzone.order.dto.DeliveryStatusUpdateRequest;
import com.eshoppingzone.order.dto.StockConfirmRequest;
import com.eshoppingzone.order.dto.StockReleaseRequest;
import com.eshoppingzone.order.dto.StockReservationRequest;
import com.eshoppingzone.order.dto.StockReservationResponse;
import com.eshoppingzone.order.dto.OrderCancelRequest;
import com.eshoppingzone.order.dto.OrderCreateRequest;
import com.eshoppingzone.order.dto.OrderDto;
import com.eshoppingzone.order.dto.OrderItemDto;
import com.eshoppingzone.order.dto.PaymentDto;
import com.eshoppingzone.order.dto.PaymentInitiateRequest;
import com.eshoppingzone.order.dto.RefundRequest;
import com.eshoppingzone.order.dto.RefundDto;
import com.eshoppingzone.order.dto.ProductDto;
import com.eshoppingzone.order.dto.AddressDto;
import com.eshoppingzone.order.dto.OrderReturnCreateRequest;
import com.eshoppingzone.order.dto.OrderReturnReviewRequest;
import com.eshoppingzone.order.dto.OrderReturnCompleteRequest;
import com.eshoppingzone.order.dto.OrderReturnDto;
import com.eshoppingzone.order.dto.ReturnPickupDto;
import com.eshoppingzone.order.dto.ReturnPickupCreateRequest;
import com.eshoppingzone.order.entity.OrderReturnRequest;
import com.eshoppingzone.order.enums.ReturnStatus;
import com.eshoppingzone.order.event.ReturnPickupStatusChangedEvent;
import com.eshoppingzone.order.exception.ConflictException;
import com.eshoppingzone.order.security.ReturnRefundProof;
import com.eshoppingzone.order.enums.OrderStatus;
import com.eshoppingzone.order.enums.DeliveryStatus;
import com.eshoppingzone.order.enums.PaymentMethod;
import com.eshoppingzone.order.enums.PaymentStatus;
import com.eshoppingzone.order.enums.UserRole;
import com.eshoppingzone.order.enums.RefundStatus;
import com.eshoppingzone.order.event.OrderCancelledEvent;
import com.eshoppingzone.order.event.OrderConfirmedEvent;
import com.eshoppingzone.order.exception.BadRequestException;
import com.eshoppingzone.order.exception.ForbiddenException;
import com.eshoppingzone.order.exception.ResourceNotFoundException;
import com.eshoppingzone.order.client.*;
import com.eshoppingzone.order.entity.Order;
import com.eshoppingzone.order.entity.OrderItem;
import com.eshoppingzone.order.repository.OrderRepository;
import com.eshoppingzone.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderServiceImpl implements OrderService {

    private final OrderRepository orderRepository;
    private final ProductClient productClient;
    private final InventoryClient inventoryClient;
    private final PaymentClient paymentClient;
    private final DeliveryClient deliveryClient;
    private final ProfileClient profileClient;
    private final RabbitTemplate rabbitTemplate;

    @Value("${app.rabbitmq.exchange:eshoppingzone.exchange}")
    private String exchange;

    @Value("${app.jwt.secret}")
    private String refundSecret;

    @Value("${app.returns.window-days:7}")
    private long returnWindowDays = 7;

    @Override
    @Transactional
    public OrderDto requestReturn(Long orderId, OrderReturnCreateRequest request, Long customerId) {
        Order order = lockedOrder(orderId);
        if (!order.getCustomerId().equals(customerId)) {
            throw new ForbiddenException("You are not authorized to return this order");
        }
        if (order.getReturnRequest() != null) {
            throw new ConflictException("A return has already been requested for this order");
        }
        synchronizeDelivery(order);
        if (order.getStatus() != OrderStatus.DELIVERED) {
            throw new BadRequestException("Only delivered orders can be returned");
        }
        resolveDeliveredAt(order);
        if (!eligibleForReturn(order, Instant.now())) {
            throw new BadRequestException("This order is outside the " + returnWindowDays + " day return window or its delivery date could not be verified");
        }
        String reason = request == null ? null : clean(request.getReason());
        if (reason == null || reason.length() < 10 || reason.length() > 1000) {
            throw new BadRequestException("Return reason must contain 10 to 1000 characters");
        }
        String customerRemarks = clean(request.getRemarks());
        validateRemarks(customerRemarks);
        order.setReturnRequest(OrderReturnRequest.builder().order(order).status(ReturnStatus.REQUESTED)
                .reason(reason).customerRemarks(customerRemarks).requestedAt(Instant.now()).build());
        orderRepository.saveAndFlush(order);
        return mapToDto(order);
    }

    @Override
    @Transactional
    public OrderDto reviewReturn(Long orderId, OrderReturnReviewRequest request, Long adminId) {
        Order order = lockedOrder(orderId);
        OrderReturnRequest returned = requiredReturn(order);
        if (returned.getStatus() != ReturnStatus.REQUESTED) {
            throw new ConflictException("Only a requested return can be reviewed");
        }
        if (request == null || request.getApproved() == null) {
            throw new BadRequestException("An approve or reject decision is required");
        }
        String remarks = clean(request.getRemarks());
        validateRemarks(remarks);
        if (!request.getApproved() && (remarks == null || remarks.length() < 3)) {
            throw new BadRequestException("Explain why the return is rejected (at least 3 characters)");
        }
        if (request.getApproved()) {
            try {
                ReturnPickupDto pickup = deliveryClient.createReturnPickup(orderId, ReturnPickupCreateRequest.builder()
                        .returnRequestId(returned.getId()).reason(returned.getReason()).build());
                if (pickup == null || pickup.getId() == null || !returned.getId().equals(pickup.getReturnRequestId())
                        || !orderId.equals(pickup.getOrderId())) {
                    throw new IllegalStateException("Return pickup was not created");
                }
            } catch (Exception ex) {
                log.warn("Could not create return pickup for order {}: {}", orderId, ex.getMessage());
                throw new BadRequestException("Could not arrange the return pickup. The return remains pending review; please retry.");
            }
            returned.setStatus(ReturnStatus.APPROVED);
        } else {
            returned.setStatus(ReturnStatus.REJECTED);
        }
        returned.setRemarks(remarks);
        returned.setReviewedBy(adminId);
        returned.setReviewedAt(Instant.now());
        orderRepository.save(order);
        return mapToDto(order);
    }

    @Override
    @Transactional
    public OrderDto completeReturn(Long orderId, OrderReturnCompleteRequest request) {
        Order order = lockedOrder(orderId);
        OrderReturnRequest returned = requiredReturn(order);
        if (returned.getStatus() == ReturnStatus.COMPLETED) {
            return mapToDto(order);
        }
        String remarks = request == null ? null : clean(request.getRemarks());
        validateRemarks(remarks);
        // Completion always requires a current delivery-service receipt, even if an event was received.
        ReturnPickupDto pickup;
        try {
            pickup = deliveryClient.getReturnPickup(orderId);
        } catch (Exception ex) {
            throw new BadRequestException("Could not verify receipt of the return. Please retry when delivery tracking is available.");
        }
        if (pickup == null || !orderId.equals(pickup.getOrderId()) || !returned.getId().equals(pickup.getReturnRequestId())
                || !"RETURNED_TO_MERCHANT".equals(pickup.getStatus()) || pickup.getReturnedAt() == null
                || returned.getStatus() == ReturnStatus.REQUESTED || returned.getStatus() == ReturnStatus.REJECTED) {
            throw new BadRequestException("The return must be approved, collected and handed back to the merchant before completion");
        }
        applyPickup(order, pickup);
        try {
            PaymentDto payment = paymentClient.getPaymentByOrderId(orderId);
            if (payment == null || payment.getId() == null || !orderId.equals(payment.getOrderId())
                    || !order.getCustomerId().equals(payment.getCustomerId()) || payment.getAmount() == null
                    || payment.getAmount().compareTo(order.getTotalAmount()) != 0
                    || (payment.getStatus() != PaymentStatus.SUCCESS && payment.getStatus() != PaymentStatus.REFUND_PENDING
                        && payment.getStatus() != PaymentStatus.REFUNDED)) {
                throw new IllegalStateException("A confirmed payment matching the order is required");
            }
            String refundReason = "Order return: " + returned.getReason();
            RefundDto refund = paymentClient.refundReturnedOrder(payment.getId(), RefundRequest.builder()
                    .returnId(returned.getId()).amount(order.getTotalAmount()).reason(refundReason.substring(0, Math.min(500, refundReason.length()))).build(),
                    ReturnRefundProof.issue(refundSecret, payment.getId(), orderId, order.getCustomerId(),
                            returned.getId(), order.getTotalAmount(), Instant.now()));
            if (refund == null || refund.getStatus() != RefundStatus.SUCCESS || refund.getId() == null
                    || refund.getAmount() == null || refund.getAmount().compareTo(order.getTotalAmount()) != 0) {
                throw new IllegalStateException("The return refund was not confirmed");
            }
            returned.setRefundId(refund.getId());
            returned.setRefundAmount(refund.getAmount());
            returned.setRefundStatus(refund.getStatus());
        } catch (Exception ex) {
            log.warn("Could not refund returned order {}: {}", orderId, ex.getMessage());
            throw new BadRequestException("Could not complete the return refund. Completion is pending; please retry.");
        }
        try {
            inventoryClient.releaseStock(StockReleaseRequest.builder().orderId(orderId).items(order.getItems().stream()
                    .map(item -> StockReservationRequest.StockItemRequest.builder().productId(item.getProductId())
                            .quantity(item.getQuantity()).build()).toList()).build());
        } catch (Exception ex) {
            log.warn("Could not restock returned order {}: {}", orderId, ex.getMessage());
            throw new BadRequestException("The refund was processed, but returned stock could not be restored. Retry completion; the refund will not be duplicated.");
        }
        returned.setRestockedAt(Instant.now());
        returned.setCompletedAt(Instant.now());
        returned.setStatus(ReturnStatus.COMPLETED);
        if (remarks != null) returned.setRemarks(remarks);
        order.setStatus(OrderStatus.RETURNED);
        orderRepository.save(order);
        return mapToDto(order);
    }

    @Override
    @Transactional
    public void updateReturnPickup(ReturnPickupStatusChangedEvent event) {
        if (event == null || event.getOrderId() == null || event.getReturnRequestId() == null || event.getStatus() == null) return;
        orderRepository.findByIdForUpdate(event.getOrderId()).ifPresent(order -> {
            ReturnPickupDto pickup = ReturnPickupDto.builder().orderId(event.getOrderId()).returnRequestId(event.getReturnRequestId())
                    .status(event.getStatus()).pickedUpAt("PICKED_UP".equals(event.getStatus()) ? event.getTimestamp() : null)
                    .returnedAt("RETURNED_TO_MERCHANT".equals(event.getStatus()) ? event.getTimestamp() : null).build();
            applyPickup(order, pickup);
        });
    }

    private Order lockedOrder(Long orderId) {
        return orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));
    }

    private OrderReturnRequest requiredReturn(Order order) {
        if (order.getReturnRequest() == null) throw new BadRequestException("No return has been requested for this order");
        return order.getReturnRequest();
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void validateRemarks(String remarks) {
        if (remarks != null && remarks.length() > 1000) throw new BadRequestException("Remarks must not exceed 1000 characters");
    }

    private boolean eligibleForReturn(Order order, Instant now) {
        return returnWindowDays > 0 && order.getStatus() == OrderStatus.DELIVERED && order.getReturnRequest() == null
                && order.getDeliveredAt() != null && !now.isBefore(order.getDeliveredAt())
                && !now.isAfter(order.getDeliveredAt().plus(java.time.Duration.ofDays(returnWindowDays)));
    }

    private void resolveDeliveredAt(Order order) {
        if (order.getDeliveredAt() != null || order.getStatus() != OrderStatus.DELIVERED) return;
        try {
            DeliveryDto delivered = deliveryClient.getDeliveryByOrderId(order.getId());
            if (delivered != null && delivered.getStatus() == DeliveryStatus.DELIVERED && order.getId().equals(delivered.getOrderId())) {
                order.setDeliveredAt(delivered.getDeliveredAt());
            }
        } catch (Exception ex) {
            log.debug("Delivery timestamp unavailable for order {}", order.getId());
        }
    }

    private void synchronizeDelivery(Order order) {
        if (order.getId() == null || order.getStatus() == null
                || order.getStatus().ordinal() < OrderStatus.READY_FOR_PICKUP.ordinal()
                || order.getStatus().ordinal() >= OrderStatus.DELIVERED.ordinal()) return;
        try {
            DeliveryDto delivery = deliveryClient.getDeliveryByOrderId(order.getId());
            if (delivery == null || !order.getId().equals(delivery.getOrderId()) || delivery.getStatus() == null) return;
            OrderStatus next = switch (delivery.getStatus()) {
                case PICKED_UP -> OrderStatus.SHIPPED;
                case OUT_FOR_DELIVERY -> OrderStatus.OUT_FOR_DELIVERY;
                case DELIVERED -> OrderStatus.DELIVERED;
                case FAILED -> OrderStatus.FAILED;
                default -> null;
            };
            if (next != null && deliveryCanAdvance(order.getStatus(), next)) {
                order.setStatus(next);
                if (next == OrderStatus.DELIVERED) order.setDeliveredAt(delivery.getDeliveredAt());
            }
        } catch (Exception ex) { log.debug("Delivery status unavailable for order {}", order.getId()); }
    }

    private boolean deliveryCanAdvance(OrderStatus current, OrderStatus next) {
        if (current == null || next == null || current == OrderStatus.CANCELLED || current == OrderStatus.REFUNDED
                || current == OrderStatus.RETURNED || current == OrderStatus.DELIVERED || current == OrderStatus.FAILED) return false;
        return switch (next) {
            case SHIPPED, OUT_FOR_DELIVERY, DELIVERED -> next.ordinal() > current.ordinal();
            case FAILED -> current.ordinal() >= OrderStatus.CONFIRMED.ordinal() && current.ordinal() < OrderStatus.DELIVERED.ordinal();
            default -> false;
        };
    }

    private void synchronizeReturn(Order order) {
        OrderReturnRequest returned = order.getReturnRequest();
        if (returned == null || returned.getStatus() == ReturnStatus.REQUESTED || returned.getStatus() == ReturnStatus.REJECTED
                || returned.getStatus() == ReturnStatus.COMPLETED) return;
        try {
            applyPickup(order, deliveryClient.getReturnPickup(order.getId()));
        } catch (Exception ex) {
            log.debug("Return tracking unavailable for order {}", order.getId());
        }
    }

    private void applyPickup(Order order, ReturnPickupDto pickup) {
        OrderReturnRequest returned = order.getReturnRequest();
        if (returned == null || pickup == null || !order.getId().equals(pickup.getOrderId()) || !returned.getId().equals(pickup.getReturnRequestId())
                || returned.getStatus() == ReturnStatus.REQUESTED || returned.getStatus() == ReturnStatus.REJECTED
                || returned.getStatus() == ReturnStatus.COMPLETED) return;
        ReturnStatus next = switch (pickup.getStatus() == null ? "" : pickup.getStatus()) {
            case "AVAILABLE", "ASSIGNED" -> ReturnStatus.APPROVED;
            case "PICKED_UP" -> ReturnStatus.PICKED_UP;
            case "IN_TRANSIT" -> ReturnStatus.IN_TRANSIT;
            case "RETURNED_TO_MERCHANT" -> ReturnStatus.RETURNED_TO_MERCHANT;
            default -> null;
        };
        if (next != null && next.ordinal() >= returned.getStatus().ordinal()) {
            returned.setStatus(next);
        }
        if (returned.getPickedUpAt() == null && pickup.getPickedUpAt() != null) returned.setPickedUpAt(pickup.getPickedUpAt());
        if (returned.getReturnedAt() == null && pickup.getReturnedAt() != null) returned.setReturnedAt(pickup.getReturnedAt());
    }

    @Override
    @Transactional
    public OrderDto createOrder(OrderCreateRequest request, Long customerId, String username, String email) {
        log.info("Initiating checkout saga for customer ID: {}", customerId);

        if (request.getPaymentMethod() != PaymentMethod.WALLET
                && request.getPaymentMethod() != PaymentMethod.COD
                && request.getPaymentMethod() != PaymentMethod.CASH_ON_DELIVERY) {
            throw new BadRequestException("Online payment providers are not configured. Choose wallet or cash on delivery.");
        }

        // Resolve the saved address under the customer's authenticated identity.
        String addressSnapshot;
        try {
            AddressDto address = profileClient.getAddressById(request.getShippingAddressId());
            if (address == null || !org.springframework.util.StringUtils.hasText(address.getStreetAddress())) {
                throw new BadRequestException("Choose a saved delivery address before checkout.");
            }
            addressSnapshot = String.format("%s, %s, %s, %s - %s",address.getStreetAddress(),address.getCity(),address.getState(),address.getCountry(),address.getPostalCode());
        } catch (Exception ex) {
            throw new BadRequestException("Could not load your saved delivery address. Check the address and retry.");
        }

        // 2. Fetch authoritative product info & calculate totals
        BigDecimal itemsTotal = BigDecimal.ZERO;
        List<OrderItem> orderItems = new ArrayList<>();

        for (OrderCreateRequest.OrderItemRequest itemReq : request.getItems()) {
            ProductDto product = null;
            try {
                product = productClient.getProductById(itemReq.getProductId());
            } catch (Exception e) {
                log.error("Failed to fetch product with id {}: {}", itemReq.getProductId(), e.getMessage());
            }

            if (product == null) {
                throw new BadRequestException("Product not found or unavailable for ID: " + itemReq.getProductId());
            }

            if (!Boolean.TRUE.equals(product.getActive())) {
                throw new BadRequestException("Product '" + product.getName() + "' is currently inactive.");
            }

            BigDecimal itemTotal = product.getPrice().multiply(BigDecimal.valueOf(itemReq.getQuantity()));
            itemsTotal = itemsTotal.add(itemTotal);

            OrderItem orderItem = OrderItem.builder()
                    .productId(product.getId())
                    .productName(product.getName())
                    .productImageUrl(product.getImageUrl())
                    .merchantId(product.getMerchantId())
                    .unitPrice(product.getPrice())
                    .quantity(itemReq.getQuantity())
                    .totalPrice(itemTotal)
                    .build();

            orderItems.add(orderItem);
        }

        if (orderItems.stream().map(OrderItem::getMerchantId).distinct().count() > 1) {
            throw new BadRequestException("Please check out products from one merchant at a time.");
        }

        // Apply delivery charge of 60 if total cost of ordering products is less than 500
        BigDecimal deliveryFee = (itemsTotal.compareTo(BigDecimal.valueOf(500)) < 0)
                ? BigDecimal.valueOf(60)
                : BigDecimal.ZERO;
        BigDecimal totalAmount = itemsTotal.add(deliveryFee);

        // 3. Create and persist initial order
        String orderNumber = "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        Order order = Order.builder()
                .orderNumber(orderNumber)
                .customerId(customerId)
                .customerUsername(username)
                .customerEmail(email)
                .status(OrderStatus.CREATED)
                .paymentMethod(request.getPaymentMethod())
                .totalAmount(totalAmount)
                .shippingAddressId(request.getShippingAddressId())
                .shippingAddressSnapshot(addressSnapshot)
                .build();

        for (OrderItem item : orderItems) {
            item.setOrder(order);
        }
        order.setItems(orderItems);

        Order savedOrder = orderRepository.save(order);
        log.info("Order saved with ID: {} and number: {}", savedOrder.getId(), orderNumber);

        // 4. Saga Step: Reserve Stock
        List<StockReservationRequest.StockItemRequest> stockItems = request.getItems().stream()
                .map(i -> StockReservationRequest.StockItemRequest.builder()
                        .productId(i.getProductId())
                        .quantity(i.getQuantity())
                        .build())
                .collect(Collectors.toList());

        StockReservationRequest reserveReq = StockReservationRequest.builder()
                .orderId(savedOrder.getId())
                .items(stockItems)
                .build();

        StockReservationResponse reserveRes = null;
        try {
            reserveRes = inventoryClient.reserveStock(reserveReq);
        } catch (Exception e) {
            log.error("Stock reservation call failed for order {}: {}", savedOrder.getId(), e.getMessage());
        }

        if (reserveRes == null || !reserveRes.isSuccessful()) {
            savedOrder.setStatus(OrderStatus.CANCELLED);
            savedOrder.setCancellationReason(reserveRes != null && reserveRes.getMessage() != null ? reserveRes.getMessage() : "Inventory reservation failed");
            orderRepository.save(savedOrder);
            throw new BadRequestException("Order checkout failed: " + savedOrder.getCancellationReason());
        }

        // 5. Saga Step: Initiate Payment
        Long orderMerchantId = (savedOrder.getItems() != null && !savedOrder.getItems().isEmpty())
                ? savedOrder.getItems().get(0).getMerchantId()
                : null;

        PaymentInitiateRequest payReq = PaymentInitiateRequest.builder()
                .orderId(savedOrder.getId())
                .customerId(customerId)
                .amount(totalAmount)
                .paymentMethod(request.getPaymentMethod())
                .merchantId(orderMerchantId)
                .build();


        PaymentDto paymentDto = null;
        try {
            paymentDto = paymentClient.initiatePayment(payReq);
        } catch (Exception e) {
            log.error("Payment initiation call failed for order {}: {}", savedOrder.getId(), e.getMessage());
        }

        boolean paymentSuccessful = paymentDto != null &&
                (paymentDto.getStatus() == PaymentStatus.SUCCESS ||
                 ((request.getPaymentMethod() == PaymentMethod.COD || request.getPaymentMethod() == PaymentMethod.CASH_ON_DELIVERY) && paymentDto.getStatus() == PaymentStatus.PENDING));

        if (!paymentSuccessful) {
            log.warn("Payment failed for order {}. Compensating stock reservation...", savedOrder.getId());
            // Compensate: Release reserved stock
            try {
                inventoryClient.releaseStock(StockReleaseRequest.builder()
                        .orderId(savedOrder.getId())
                        .items(stockItems)
                        .build());
            } catch (Exception e) {
                log.error("Stock release compensation failed for order {}: {}", savedOrder.getId(), e.getMessage());
            }

            savedOrder.setStatus(OrderStatus.CANCELLED);
            savedOrder.setCancellationReason("Payment processing failed or insufficient balance");
            orderRepository.save(savedOrder);
            throw new BadRequestException("Payment failed: Insufficient balance or payment error.");
        }

        // 6. Saga Step: Confirm Stock
        try {
            inventoryClient.confirmStock(StockConfirmRequest.builder()
                    .orderId(savedOrder.getId())
                    .items(stockItems)
                    .build());
        } catch (Exception e) {
            log.error("Stock confirmation failed for order {}: {}", savedOrder.getId(), e.getMessage());
        }

        // 7. Update order to CONFIRMED
        savedOrder.setStatus(OrderStatus.CONFIRMED);
        savedOrder = orderRepository.save(savedOrder);

        // 8. Publish OrderConfirmedEvent
        try {
            List<OrderConfirmedEvent.OrderItemSummary> itemSummaries = savedOrder.getItems() != null
                    ? savedOrder.getItems().stream()
                    .map(i -> OrderConfirmedEvent.OrderItemSummary.builder()
                            .productId(i.getProductId())
                            .productName(i.getProductName())
                            .merchantId(i.getMerchantId())
                            .unitPrice(i.getUnitPrice())
                            .quantity(i.getQuantity())
                            .totalPrice(i.getTotalPrice())
                            .build())
                    .collect(Collectors.toList())
                    : new ArrayList<>();

            OrderConfirmedEvent event = OrderConfirmedEvent.builder()
                    .eventId(UUID.randomUUID().toString())
                    .timestamp(Instant.now())
                    .orderId(savedOrder.getId())
                    .orderNumber(savedOrder.getOrderNumber())
                    .customerId(savedOrder.getCustomerId())
                    .customerEmail(savedOrder.getCustomerEmail())
                    .paymentMethod(savedOrder.getPaymentMethod())
                    .totalAmount(savedOrder.getTotalAmount())
                    .items(itemSummaries)
                    .build();

            rabbitTemplate.convertAndSend(exchange, "order.confirmed", event);
            log.info("Published OrderConfirmedEvent for order {} with {} item breakdown(s)", savedOrder.getOrderNumber(), itemSummaries.size());
        } catch (Exception e) {
            log.error("Failed to publish OrderConfirmedEvent: {}", e.getMessage());
        }

        // 9. Create Delivery record (status CREATED, waiting for merchant pickup preparation)
        try {
            Long primaryMerchantId = (savedOrder.getItems() != null && !savedOrder.getItems().isEmpty())
                    ? savedOrder.getItems().get(0).getMerchantId()
                    : null;

            String recipientName = savedOrder.getCustomerUsername() != null ? savedOrder.getCustomerUsername() : ("Customer #" + savedOrder.getCustomerId());
            String recipientPhone = null;

            String productSummary = (savedOrder.getItems() != null && !savedOrder.getItems().isEmpty())
                    ? savedOrder.getItems().stream().map(OrderItem::getProductName).filter(java.util.Objects::nonNull).collect(Collectors.joining(", "))
                    : "";
            String deliveryNotes = "Order #" + savedOrder.getOrderNumber() + (productSummary.isEmpty() ? "" : " - " + productSummary);

            DeliveryCreateRequest deliveryReq = DeliveryCreateRequest.builder()
                    .orderId(savedOrder.getId())
                    .customerId(savedOrder.getCustomerId())
                    .merchantId(primaryMerchantId)
                    .paymentMethod(savedOrder.getPaymentMethod())
                    .grossAmount(savedOrder.getTotalAmount())
                    .customerEmail(savedOrder.getCustomerEmail())
                    .recipientName(recipientName)
                    .recipientPhone(recipientPhone)
                    .shippingAddressSnapshot(savedOrder.getShippingAddressSnapshot())
                    .customerNotes(deliveryNotes.substring(0, Math.min(500, deliveryNotes.length())))
                    .build();

            deliveryClient.createDelivery(deliveryReq);
            log.info("Triggered delivery creation for order ID: {} with merchant ID: {}", savedOrder.getId(), primaryMerchantId);
        } catch (Exception e) {
            log.error("Failed to trigger delivery creation for order {}: {}", savedOrder.getId(), e.getMessage());
        }

        return mapToDto(savedOrder);
    }

    @Override
    @Transactional
    public OrderDto cancelOrder(Long orderId, OrderCancelRequest request, Long userId, UserRole userRole) {
        if (request != null && request.getReason() != null && request.getReason().length() > 500) {
            throw new BadRequestException("Cancellation reason must not exceed 500 characters");
        }
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

        boolean isAdmin = UserRole.ADMIN == userRole;
        if (!isAdmin && !order.getCustomerId().equals(userId)) {
            throw new ForbiddenException("You are not authorized to cancel this order");
        }

        synchronizeDelivery(order);

        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new BadRequestException("Order is already cancelled");
        }
        if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.RETURNED || order.getStatus() == OrderStatus.REFUNDED) {
            throw new BadRequestException("Cannot cancel an already delivered order");
        }
        if (order.getStatus() == OrderStatus.SHIPPED || order.getStatus() == OrderStatus.OUT_FOR_DELIVERY) {
            throw new BadRequestException("This order is already with the courier and cannot be cancelled. Use the return workflow after delivery.");
        }

        // Complete the wallet refund before committing a cancellation that the customer can observe.
        if (order.getPaymentMethod() == PaymentMethod.WALLET
                && order.getStatus() != OrderStatus.CREATED && order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            try {
                PaymentDto payment = paymentClient.getPaymentByOrderId(order.getId());
                if (payment == null || payment.getId() == null) {
                    throw new IllegalStateException("Payment details are unavailable");
                }
                if (payment.getStatus() != PaymentStatus.REFUNDED) {
                    if (payment.getStatus() != PaymentStatus.SUCCESS && payment.getStatus() != PaymentStatus.REFUND_PENDING) {
                        throw new IllegalStateException("Wallet payment is not confirmed");
                    }
                    RefundDto refund = paymentClient.refundPayment(payment.getId(), RefundRequest.builder()
                            .amount(order.getTotalAmount())
                            .reason(request != null && request.getReason() != null ? request.getReason() : "Customer order cancellation")
                            .build(), com.eshoppingzone.order.security.CancellationRefundProof.issue(refundSecret, payment.getId(), order.getId(), order.getCustomerId(), order.getTotalAmount(), Instant.now()));
                    if (refund == null || refund.getStatus() != RefundStatus.SUCCESS) {
                        throw new IllegalStateException("Wallet refund was not completed");
                    }
                    log.info("Triggered refund for cancelled order ID: {}", order.getId());
                }
            } catch (Exception e) {
                log.error("Refund processing failed for order ID {}: {}", order.getId(), e.getMessage());
                throw new BadRequestException("Could not complete the wallet refund. Your order has not been cancelled. Please retry.");
            }
        }

        // Release inventory
        try {
            List<StockReservationRequest.StockItemRequest> items = order.getItems().stream()
                    .map(i -> StockReservationRequest.StockItemRequest.builder()
                            .productId(i.getProductId())
                            .quantity(i.getQuantity())
                            .build())
                    .collect(Collectors.toList());

            inventoryClient.releaseStock(StockReleaseRequest.builder()
                    .orderId(order.getId())
                    .items(items)
                    .build());
        } catch (Exception e) {
            log.warn("Failed to release stock during order cancellation: {}", e.getMessage());
            throw new BadRequestException("Could not release order stock. Your order has not been cancelled. Please retry.");
        }

        order.setStatus(OrderStatus.CANCELLED);
        order.setCancellationReason(request != null && request.getReason() != null ? request.getReason() : "Cancelled by user");
        Order saved = orderRepository.save(order);

        // Publish OrderCancelledEvent
        try {
            OrderCancelledEvent event = OrderCancelledEvent.builder()
                    .eventId(UUID.randomUUID().toString())
                    .timestamp(Instant.now())
                    .orderId(saved.getId())
                    .orderNumber(saved.getOrderNumber())
                    .customerId(saved.getCustomerId())
                    .customerEmail(saved.getCustomerEmail())
                    .merchantIds(saved.getItems().stream().map(OrderItem::getMerchantId).filter(java.util.Objects::nonNull).distinct().toList())
                    .refundAmount(saved.getTotalAmount())
                    .cancellationReason(saved.getCancellationReason())
                    .build();

            rabbitTemplate.convertAndSend(exchange, "order.cancelled", event);
        } catch (Exception e) {
            log.error("Failed to publish OrderCancelledEvent: {}", e.getMessage());
            throw new BadRequestException("Could not notify delivery of the cancellation. Please retry.");
        }

        return mapToDto(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderDto getOrderById(Long orderId, Long userId, UserRole userRole) {
        Order order = orderRepository.findByIdWithItems(orderId)
                .orElseGet(() -> orderRepository.findById(orderId)
                        .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId)));

        boolean isAuthorized = UserRole.ADMIN == userRole
                || (UserRole.DELIVERY_AGENT == userRole && isAssignedDelivery(order, userId))
                || (UserRole.MERCHANT == userRole && ownsOrder(order, userId))
                || order.getCustomerId().equals(userId);

        if (!isAuthorized) {
            throw new ForbiddenException("You are not authorized to view this order");
        }

        return userRole == UserRole.MERCHANT ? mapToMerchantDto(order, userId) : mapToDto(order);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderDto getOrderByOrderNumber(String orderNumber, Long userId, UserRole userRole) {
        Order order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with order number: " + orderNumber));

        boolean isAuthorized = UserRole.ADMIN == userRole
                || (UserRole.DELIVERY_AGENT == userRole && isAssignedDelivery(order, userId))
                || (UserRole.MERCHANT == userRole && ownsOrder(order, userId))
                || order.getCustomerId().equals(userId);

        if (!isAuthorized) {
            throw new ForbiddenException("You are not authorized to view this order");
        }

        return userRole == UserRole.MERCHANT ? mapToMerchantDto(order, userId) : mapToDto(order);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderDto> getCustomerOrders(Long customerId, Pageable pageable) {
        return orderRepository.findByCustomerId(customerId, pageable).map(this::mapToDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderDto> getAllOrders(OrderStatus status, Pageable pageable) {
        if (status != null) {
            return orderRepository.findByStatus(status, pageable).map(this::mapToDto);
        }
        return orderRepository.findAll(pageable).map(this::mapToDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderDto> getMerchantOrders(Long merchantId, Pageable pageable) {
        if (merchantId == null) {
            throw new ForbiddenException("A merchant account is required to access orders");
        }
        return orderRepository.findByMerchantId(merchantId, pageable).map(order -> mapToMerchantDto(order, merchantId));
    }

    @Override
    @Transactional
    public OrderDto updateMerchantOrderStatus(Long orderId, OrderStatus newStatus, String remarks, Long userId, UserRole userRole) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

        boolean isAdmin = userRole == UserRole.ADMIN;
        boolean isMerchantOfOrder = order.getItems() != null && order.getItems().stream()
                .anyMatch(i -> i.getMerchantId() != null && i.getMerchantId().equals(userId));

        if (!isAdmin && !isMerchantOfOrder) {
            throw new ForbiddenException("You are not authorized to update status for this order");
        }

        if (!isAdmin && order.getItems().stream().anyMatch(item -> !userId.equals(item.getMerchantId()))) {
            throw new BadRequestException("Historical orders containing multiple merchants require administrator fulfilment.");
        }

        OrderStatus currentStatus = order.getStatus();

        // Administrator actions must follow the same fulfilment path; terminal states come from their owning workflow.
        {
            if (currentStatus == OrderStatus.CONFIRMED && (newStatus == OrderStatus.PROCESSING || newStatus == OrderStatus.READY_FOR_PICKUP)) {
                // Allowed
            } else if (currentStatus == OrderStatus.PROCESSING && newStatus == OrderStatus.READY_FOR_PICKUP) {
                // Allowed
            } else {
                throw new BadRequestException(String.format("Invalid fulfilment status transition from %s to %s", currentStatus, newStatus));
            }
        }

        // Dispatch the delivery before committing the order transition, so a failed dispatch can be retried.
        if (newStatus == OrderStatus.READY_FOR_PICKUP) {
            try {
                Long primaryMerchantId = (order.getItems() != null && !order.getItems().isEmpty())
                        ? order.getItems().get(0).getMerchantId() : null;
                if (primaryMerchantId == null) throw new BadRequestException("The order does not identify a merchant pickup account.");
                if (order.getItems().stream().anyMatch(item -> !primaryMerchantId.equals(item.getMerchantId()))) {
                    throw new BadRequestException("This historical order contains multiple merchants and requires separate fulfilment.");
                }
                List<AddressDto> pickupAddresses = isAdmin ? profileClient.getAdminUserAddresses(primaryMerchantId) : profileClient.getAddresses();
                if (pickupAddresses == null || pickupAddresses.isEmpty()) {
                    throw new BadRequestException("Add a store pickup address in your profile before dispatching orders.");
                }
                AddressDto pickup = pickupAddresses.stream().filter(address -> Boolean.TRUE.equals(address.getIsDefault()))
                        .findFirst().orElse(pickupAddresses.get(0));
                String pickupSnapshot = String.join(", ", pickup.getStreetAddress(), pickup.getCity(),
                        pickup.getState(), pickup.getCountry(), pickup.getPostalCode());
                String productSummary = (order.getItems() != null && !order.getItems().isEmpty())
                        ? order.getItems().stream().map(OrderItem::getProductName).filter(java.util.Objects::nonNull).collect(Collectors.joining(", "))
                        : "";
                String deliveryRemarks = remarks != null ? remarks : ("Order packed and ready for pickup" + (productSummary.isEmpty() ? "" : " - " + productSummary));
                deliveryRemarks = deliveryRemarks.substring(0, Math.min(500, deliveryRemarks.length()));

                DeliveryDto delivery = deliveryClient.createDelivery(DeliveryCreateRequest.builder()
                        .orderId(order.getId())
                        .customerId(order.getCustomerId())
                        .merchantId(primaryMerchantId)
                        .paymentMethod(order.getPaymentMethod())
                        .grossAmount(order.getTotalAmount())
                        .customerEmail(order.getCustomerEmail())
                        .shippingAddressSnapshot(order.getShippingAddressSnapshot())
                        .pickupAddressSnapshot(pickupSnapshot)
                        .customerNotes(deliveryRemarks)
                        .build());
                if (delivery == null || delivery.getId() == null) {
                    throw new IllegalStateException("Delivery creation did not return a delivery ID");
                }
                DeliveryDto dispatched = deliveryClient.markReadyForPickup(delivery.getId(), DeliveryStatusUpdateRequest.builder()
                        .status(DeliveryStatus.AVAILABLE)
                        .remarks(deliveryRemarks)
                        .build());
                if (dispatched == null || dispatched.getStatus() != DeliveryStatus.AVAILABLE) {
                    throw new IllegalStateException("Delivery was not made available for pickup");
                }
                log.info("Delivery {} is available for pickup for order {}", delivery.getId(), order.getOrderNumber());
            } catch (BadRequestException e) {
                throw e;
            } catch (Exception e) {
                log.error("Failed to dispatch delivery for order {}: {}", order.getId(), e.getMessage());
                throw new BadRequestException("Could not make delivery available for pickup. Please retry.");
            }
        }

        order.setStatus(newStatus);
        Order savedOrder = orderRepository.save(order);
        log.info("Merchant/Admin updated order {} status to {}", savedOrder.getOrderNumber(), newStatus);
        return mapToDto(savedOrder);
    }

    @Override
    @Transactional(readOnly = true)
    public DeliveryDto getOrderDelivery(Long orderId, Long userId, UserRole userRole) {
        Order order = orderRepository.findByIdWithItems(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

        boolean isAdmin = userRole == UserRole.ADMIN;
        boolean isAgent = userRole == UserRole.DELIVERY_AGENT;
        boolean isCustomer = order.getCustomerId().equals(userId);
        boolean isMerchant = order.getItems() != null && order.getItems().stream()
                .anyMatch(i -> i.getMerchantId() != null && i.getMerchantId().equals(userId));

        if (!isAdmin && !isAgent && !isCustomer && !isMerchant) {
            throw new ForbiddenException("You are not authorized to view delivery tracking for this order");
        }

        return deliveryClient.getDeliveryByOrderId(orderId);
    }

    @Override
    @Transactional
    public void updateOrderStatusFromDelivery(Long orderId, OrderStatus newStatus) {
        updateOrderStatusFromDelivery(orderId, newStatus, Instant.now());
    }

    @Override
    @Transactional
    public void updateOrderStatusFromDelivery(Long orderId, OrderStatus newStatus, Instant occurredAt) {
        orderRepository.findByIdForUpdate(orderId).ifPresent(order -> {
            if (!deliveryCanAdvance(order.getStatus(), newStatus)) return;
            log.info("Updating order {} status from {} to {}", order.getOrderNumber(), order.getStatus(), newStatus);
            order.setStatus(newStatus);
            if (newStatus == OrderStatus.DELIVERED && order.getDeliveredAt() == null) {
                order.setDeliveredAt(occurredAt == null ? Instant.now() : occurredAt);
            }
            orderRepository.save(order);
        });
    }

    private OrderDto mapToDto(Order order) {
        synchronizeDelivery(order);
        resolveDeliveredAt(order);
        synchronizeReturn(order);
        List<OrderItemDto> itemDtos = order.getItems() != null ? order.getItems().stream()
                .map(item -> OrderItemDto.builder()
                        .id(item.getId())
                        .productId(item.getProductId())
                        .productName(item.getProductName())
                        .productImageUrl(item.getProductImageUrl())
                        .merchantId(item.getMerchantId())
                        .unitPrice(item.getUnitPrice())
                        .quantity(item.getQuantity())
                        .totalPrice(item.getTotalPrice())
                        .build())
                .collect(Collectors.toList()) : new ArrayList<>();

        return OrderDto.builder()
                .id(order.getId())
                .orderNumber(order.getOrderNumber())
                .customerId(order.getCustomerId())
                .customerUsername(order.getCustomerUsername())
                .customerEmail(order.getCustomerEmail())
                .status(order.getStatus())
                .paymentMethod(order.getPaymentMethod())
                .totalAmount(order.getTotalAmount())
                .shippingAddressId(order.getShippingAddressId())
                .shippingAddressSnapshot(order.getShippingAddressSnapshot())
                .cancellationReason(order.getCancellationReason())
                .deliveredAt(order.getDeliveredAt())
                .returnEligible(eligibleForReturn(order, Instant.now()))
                .returnWindowEndsAt(order.getDeliveredAt() == null || returnWindowDays <= 0 ? null
                        : order.getDeliveredAt().plus(java.time.Duration.ofDays(returnWindowDays)))
                .returnRequest(mapReturn(order.getReturnRequest()))
                .items(itemDtos)
                .version(order.getVersion())
                .createdAt(order.getCreatedAt())
                .updatedAt(order.getUpdatedAt())
                .build();
    }

    private OrderReturnDto mapReturn(OrderReturnRequest returned) {
        if (returned == null) return null;
        return OrderReturnDto.builder().id(returned.getId()).status(returned.getStatus()).reason(returned.getReason())
                .customerRemarks(returned.getCustomerRemarks()).remarks(returned.getRemarks()).requestedAt(returned.getRequestedAt())
                .reviewedAt(returned.getReviewedAt()).pickedUpAt(returned.getPickedUpAt()).returnedAt(returned.getReturnedAt())
                .completedAt(returned.getCompletedAt()).refundId(returned.getRefundId()).refundAmount(returned.getRefundAmount())
                .refundStatus(returned.getRefundStatus()).restockedAt(returned.getRestockedAt()).build();
    }

    private boolean ownsOrder(Order order, Long merchantId) {
        return merchantId != null && order.getItems() != null && order.getItems().stream()
                .anyMatch(item -> merchantId.equals(item.getMerchantId()));
    }

    private boolean isAssignedDelivery(Order order, Long agentId) {
        if (agentId == null) return false;
        try {
            DeliveryDto delivery = deliveryClient.getDeliveryByOrderId(order.getId());
            return delivery != null && order.getId().equals(delivery.getOrderId()) && agentId.equals(delivery.getDeliveryAgentId());
        } catch (Exception ex) {
            return false;
        }
    }

    private OrderDto mapToMerchantDto(Order order, Long merchantId) {
        OrderDto dto = mapToDto(order);
        dto.setItems(dto.getItems().stream().filter(item -> merchantId.equals(item.getMerchantId())).toList());
        dto.setTotalAmount(dto.getItems().stream().map(OrderItemDto::getTotalPrice)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add));
        return dto;
    }
}
