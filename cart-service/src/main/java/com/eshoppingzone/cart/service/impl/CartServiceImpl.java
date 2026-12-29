package com.eshoppingzone.cart.service.impl;

import com.eshoppingzone.cart.client.ProductClient;
import com.eshoppingzone.cart.entity.Cart;
import com.eshoppingzone.cart.entity.CartItem;
import com.eshoppingzone.cart.repository.CartItemRepository;
import com.eshoppingzone.cart.repository.CartRepository;
import com.eshoppingzone.cart.service.CartService;
import com.eshoppingzone.cart.dto.AddToCartRequest;
import com.eshoppingzone.cart.dto.CartDto;
import com.eshoppingzone.cart.dto.CartItemDto;
import com.eshoppingzone.cart.dto.UpdateCartItemRequest;
import com.eshoppingzone.cart.dto.ProductDto;
import com.eshoppingzone.cart.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import feign.FeignException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@Transactional
public class CartServiceImpl implements CartService {

    private static final Logger log = LoggerFactory.getLogger(CartServiceImpl.class);

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductClient productClient;

    public CartServiceImpl(CartRepository cartRepository,
                           CartItemRepository cartItemRepository,
                           ProductClient productClient) {
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.productClient = productClient;
    }

    @Override
    public CartDto getCart(Long customerId) {
        Cart cart = getOrCreateCart(customerId);
        return mapToDto(cart);
    }

    @Override
    public CartDto addItemToCart(Long customerId, AddToCartRequest request) {
        if (request.getQuantity() == null || request.getQuantity() < 1) {
            throw new BadRequestException("Quantity must be at least 1");
        }
        Cart cart = getOrCreateCart(customerId);

        // Authoritative product validation from Product Service
        ProductDto product = requireActiveProduct(request.getProductId());

        Optional<CartItem> existingItemOpt = cart.getItems().stream()
                .filter(item -> item.getProductId().equals(request.getProductId()))
                .findFirst();

        if (existingItemOpt.isPresent()) {
            CartItem existing = existingItemOpt.get();
            try { existing.setQuantity(Math.addExact(existing.getQuantity(), request.getQuantity())); }
            catch (ArithmeticException ex) { throw new BadRequestException("The requested cart quantity is too large"); }
            existing.setUnitPrice(product.getPrice()); // Always update to latest authoritative price
            existing.setProductName(product.getName());
            existing.setProductImageUrl(product.getImageUrl());
        } else {
            CartItem newItem = CartItem.builder()
                    .cart(cart)
                    .productId(product.getId())
                    .productName(product.getName())
                    .productImageUrl(product.getImageUrl())
                    .unitPrice(product.getPrice())
                    .quantity(request.getQuantity())
                    .totalPrice(product.getPrice().multiply(BigDecimal.valueOf(request.getQuantity())))
                    .build();
            cart.getItems().add(newItem);
        }

        cart.recalculateTotals();
        Cart savedCart = cartRepository.save(cart);
        log.info("Added productId: {} to cart for customerId: {}, total: {}", request.getProductId(), customerId, savedCart.getTotalAmount());
        return mapToDto(savedCart);
    }

    @Override
    public CartDto updateItemQuantity(Long customerId, Long productId, UpdateCartItemRequest request) {
        if (request.getQuantity() == null || request.getQuantity() < 0) {
            throw new BadRequestException("Quantity must be 0 or more");
        }
        Cart cart = getOrCreateCart(customerId);

        if (request.getQuantity() <= 0) {
            return removeItemFromCart(customerId, productId);
        }

        Optional<CartItem> itemOpt = cart.getItems().stream()
                .filter(item -> item.getProductId().equals(productId))
                .findFirst();

        if (itemOpt.isPresent()) {
            CartItem item = itemOpt.get();
            // Fetch latest authoritative price
            ProductDto product = requireActiveProduct(productId);
            item.setUnitPrice(product.getPrice());
            if (product.getName() != null) item.setProductName(product.getName());
            item.setProductImageUrl(product.getImageUrl());
            item.setQuantity(request.getQuantity());
            cart.recalculateTotals();
            Cart saved = cartRepository.save(cart);
            return mapToDto(saved);
        } else {
            throw new BadRequestException("Item not found in cart with productId: " + productId);
        }
    }

    @Override
    public CartDto removeItemFromCart(Long customerId, Long productId) {
        Cart cart = getOrCreateCart(customerId);
        boolean removed = cart.getItems().removeIf(item -> item.getProductId().equals(productId));
        if (removed) {
            cart.recalculateTotals();
            Cart saved = cartRepository.save(cart);
            log.info("Removed productId: {} from cart for customerId: {}", productId, customerId);
            return mapToDto(saved);
        }
        return mapToDto(cart);
    }

    @Override
    public void clearCart(Long customerId) {
        Cart cart = getOrCreateCart(customerId);
        cart.getItems().clear();
        cart.recalculateTotals();
        cartRepository.save(cart);
        log.info("Cleared cart for customerId: {}", customerId);
    }

    @Override
    public BigDecimal getCartTotal(Long customerId) {
        Cart cart = getOrCreateCart(customerId);
        return cart.getTotalAmount();
    }

    private Cart getOrCreateCart(Long customerId) {
        // The upsert also serializes concurrent first requests before a row exists.
        cartRepository.ensureCartExists(customerId);
        return cartRepository.findByCustomerIdWithItems(customerId)
                .orElseThrow(() -> new BadRequestException("Could not load your cart. Please retry."));
    }

    private ProductDto requireActiveProduct(Long productId) {
        ProductDto product;
        try {
            product = productClient.getProductById(productId);
        } catch (FeignException.NotFound ex) {
            throw new BadRequestException("Product is inactive or does not exist");
        } catch (FeignException ex) {
            throw new BadRequestException("Could not verify product availability. Please retry.");
        }
        if (product == null || !productId.equals(product.getId()) || !Boolean.TRUE.equals(product.getActive())
                || product.getPrice() == null || product.getPrice().signum() <= 0) {
            throw new BadRequestException("Product is inactive or does not exist");
        }
        return product;
    }

    private CartDto mapToDto(Cart cart) {
        return CartDto.builder()
                .id(cart.getId())
                .customerId(cart.getCustomerId())
                .items(cart.getItems() != null ? cart.getItems().stream().map(this::mapToItemDto).collect(Collectors.toList()) : new ArrayList<>())
                .totalAmount(cart.getTotalAmount())
                .totalItems(cart.getTotalItems())
                .build();
    }

    private CartItemDto mapToItemDto(CartItem item) {
        return CartItemDto.builder()
                .id(item.getId())
                .productId(item.getProductId())
                .productName(item.getProductName())
                .productImageUrl(item.getProductImageUrl())
                .unitPrice(item.getUnitPrice())
                .quantity(item.getQuantity())
                .totalPrice(item.getTotalPrice())
                .build();
    }
}
