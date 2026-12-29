package com.eshoppingzone.product.service.impl;

import com.eshoppingzone.product.dto.CategoryDto;
import com.eshoppingzone.product.dto.ProductCreateRequest;
import com.eshoppingzone.product.dto.ProductDto;
import com.eshoppingzone.product.dto.ProductUpdateRequest;
import com.eshoppingzone.product.exception.ConflictException;
import com.eshoppingzone.product.exception.BadRequestException;
import com.eshoppingzone.product.client.InventoryClient;
import com.eshoppingzone.product.client.MerchantAccountClient;
import com.eshoppingzone.product.exception.ForbiddenException;
import com.eshoppingzone.product.exception.ResourceNotFoundException;
import com.eshoppingzone.product.entity.Category;
import com.eshoppingzone.product.entity.Product;
import com.eshoppingzone.product.repository.CategoryRepository;
import com.eshoppingzone.product.repository.ProductRepository;
import com.eshoppingzone.product.service.ProductService;
import com.eshoppingzone.product.security.SecurityUtils;
import com.eshoppingzone.product.enums.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

import com.eshoppingzone.product.event.ProductSearchedEvent;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;

import java.time.Instant;
import java.util.UUID;

@Service
@Transactional
public class ProductServiceImpl implements ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductServiceImpl.class);

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final RabbitTemplate rabbitTemplate;
    private final MerchantAccountClient merchantAccountClient;
    private final InventoryClient inventoryClient;

    @Value("${app.rabbitmq.exchange:eshoppingzone.exchange}")
    private String exchange;

    @org.springframework.beans.factory.annotation.Autowired
    public ProductServiceImpl(ProductRepository productRepository, 
                              CategoryRepository categoryRepository,
                              @org.springframework.beans.factory.annotation.Autowired(required = false) RabbitTemplate rabbitTemplate,
                              MerchantAccountClient merchantAccountClient,
                              InventoryClient inventoryClient) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.merchantAccountClient = merchantAccountClient;
        this.inventoryClient = inventoryClient;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ProductDto> getAllActiveProducts(Pageable pageable) {
        return productRepository.findByActiveTrue(pageable).map(this::mapToProductDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ProductDto> getAdminProducts(String query, Pageable pageable) {
        return productRepository.findAdminProducts(query == null ? "" : query.trim(), pageable).map(this::mapToProductDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ProductDto> getMerchantProducts(Long merchantId, String query, Pageable pageable) {
        if (merchantId == null) {
            throw new ForbiddenException("A merchant account is required to access this catalogue");
        }
        return productRepository.findMerchantProducts(merchantId, query == null ? "" : query.trim(), pageable)
                .map(this::mapToProductDto);
    }

    @Override
    @Transactional(readOnly = true)
    public ProductDto getProductById(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + productId));
        if (!product.isActive() && SecurityUtils.getCurrentUserPrincipal().filter(user ->
                user.getRole() == UserRole.ADMIN || (user.getRole() == UserRole.MERCHANT
                        && product.getMerchantId().equals(user.getUserId()))).isEmpty()) {
            throw new ResourceNotFoundException("Product not found with id: " + productId);
        }
        return mapToProductDto(product);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ProductDto> searchProducts(String query, Pageable pageable) {
        Page<ProductDto> result = productRepository.searchProducts(query, pageable).map(this::mapToProductDto);
        if (rabbitTemplate != null) {
            try {
                List<Long> matchedIds = result.getContent().stream().map(ProductDto::getId).collect(Collectors.toList());
                ProductSearchedEvent event = ProductSearchedEvent.builder()
                        .eventId(UUID.randomUUID().toString())
                        .eventType("PRODUCT_SEARCHED")
                        .timestamp(Instant.now())
                        .query(query)
                        .matchedProductIds(matchedIds)
                        .resultCount(result.getNumberOfElements())
                        .build();
                rabbitTemplate.convertAndSend(exchange, "product.searched", event);
                log.debug("Published ProductSearchedEvent for query: '{}' with {} matches", query, matchedIds.size());
            } catch (Exception e) {
                log.warn("Could not publish ProductSearchedEvent: {}", e.getMessage());
            }
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ProductDto> getProductsByCategory(String categoryName, Pageable pageable) {
        return productRepository.findByCategoryName(categoryName, pageable).map(this::mapToProductDto);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ProductDto createProduct(Long merchantId, ProductCreateRequest request) {
        validateAssignedCategory(merchantId, request.getCategoryId());
        Category category = categoryRepository.findById(request.getCategoryId())
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + request.getCategoryId()));

        Product product = Product.builder()
                .merchantId(merchantId)
                .category(category)
                .name(request.getName())
                .description(request.getDescription())
                .price(request.getPrice())
                .imageUrl(request.getImageUrl())
                .active(Boolean.TRUE.equals(request.getActive()))
                .specifications(request.getSpecifications() != null ? new HashMap<>(request.getSpecifications()) : new HashMap<>())
                .build();

        // Repository transactions commit the new row before inventory verifies its owner
        // through product-service. An outer transaction would hide the row from that call.
        Product saved = productRepository.saveAndFlush(product);
        try {
            InventoryClient.StockResult stock = inventoryClient.initializeStock(
                    new InventoryClient.InitialStock(saved.getId(), request.getInitialStock()));
            if (stock == null || !saved.getId().equals(stock.productId())
                    || !request.getInitialStock().equals(stock.availableStock())) {
                throw new IllegalStateException("Inventory did not confirm the requested initial stock");
            }
        } catch (Exception ex) {
            productRepository.deleteById(saved.getId());
            log.warn("Removed new product {} because initial stock could not be saved", saved.getId(), ex);
            throw new BadRequestException("Could not initialize product stock. The product was not created. Please retry.");
        }
        log.info("Created product id: {} by merchantId: {}", saved.getId(), merchantId);
        return mapToProductDto(saved);
    }

    @Override
    public ProductDto updateProduct(Long merchantId, Long productId, ProductUpdateRequest request, boolean isAdmin) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + productId));

        validateOwnership(product, merchantId, isAdmin);

        if (request.getName() != null) {
            product.setName(request.getName());
        }
        if (request.getDescription() != null) {
            product.setDescription(request.getDescription());
        }
        if (request.getPrice() != null) {
            product.setPrice(request.getPrice());
        }
        if (request.getImageUrl() != null) {
            product.setImageUrl(request.getImageUrl());
        }
        if (request.getActive() != null) {
            product.setActive(request.getActive());
        }
        if (request.getCategoryId() != null) {
            if (!isAdmin) {
                validateAssignedCategory(merchantId, request.getCategoryId());
            }
            Category category = categoryRepository.findById(request.getCategoryId())
                    .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + request.getCategoryId()));
            product.setCategory(category);
        }
        if (request.getSpecifications() != null) {
            product.setSpecifications(new HashMap<>(request.getSpecifications()));
        }

        Product saved = productRepository.save(product);
        log.info("Updated product id: {} by merchantId: {} (isAdmin: {})", productId, merchantId, isAdmin);
        return mapToProductDto(saved);
    }

    @Override
    public ProductDto updateProductStatus(Long merchantId, Long productId, boolean active, boolean isAdmin) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + productId));

        validateOwnership(product, merchantId, isAdmin);

        product.setActive(active);
        Product saved = productRepository.save(product);
        log.info("Updated product status for id: {} to active: {} by merchantId: {}", productId, active, merchantId);
        return mapToProductDto(saved);
    }

    @Override
    public void deleteProduct(Long merchantId, Long productId, boolean isAdmin) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + productId));

        validateOwnership(product, merchantId, isAdmin);

        productRepository.delete(product);
        log.info("Deleted product id: {} by merchantId: {} (isAdmin: {})", productId, merchantId, isAdmin);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CategoryDto> getAllCategories() {
        return categoryRepository.findAll().stream()
                .map(this::mapToCategoryDto)
                .collect(Collectors.toList());
    }

    @Override
    public CategoryDto createCategory(CategoryDto categoryDto) {
        String name = normalizeCategoryName(categoryDto.getName());
        if (categoryRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("Category already exists with name: " + name);
        }

        Category category = Category.builder()
                .name(name)
                .description(categoryDto.getDescription())
                .build();

        Category saved = categoryRepository.save(category);
        log.info("Created category id: {}, name: {}", saved.getId(), saved.getName());
        return mapToCategoryDto(saved);
    }

    @Override
    public CategoryDto updateCategory(Long categoryId, CategoryDto categoryDto) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + categoryId));

        String name = normalizeCategoryName(categoryDto.getName());
        if (!category.getName().equalsIgnoreCase(name) &&
                categoryRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("Category already exists with name: " + name);
        }

        category.setName(name);
        if (categoryDto.getDescription() != null) {
            category.setDescription(categoryDto.getDescription());
        }

        Category updated = categoryRepository.save(category);
        log.info("Updated category id: {}, name: {}", updated.getId(), updated.getName());
        return mapToCategoryDto(updated);
    }

    @Override
    public void deleteCategory(Long categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + categoryId));

        long productCount = productRepository.countByCategoryId(categoryId);
        if (productCount > 0) {
            throw new ConflictException("Cannot delete category '" + category.getName() + "' because it has " + productCount + " products assigned to it. Please reassign or delete the products first.");
        }

        List<MerchantAccountClient.MerchantAccount> merchants;
        try {
            merchants = merchantAccountClient.getAccountsByRole("MERCHANT");
        } catch (Exception ex) {
            throw new BadRequestException("Could not verify merchant category assignments. Please retry before deleting this category.");
        }
        if (merchants == null) {
            throw new BadRequestException("Could not verify merchant category assignments. Please retry before deleting this category.");
        }
        if (merchants.stream().anyMatch(account -> categoryId.equals(account.assignedCategoryId()))) {
            throw new ConflictException("Cannot delete category '" + category.getName()
                    + "' while it is assigned to a merchant. Reassign the merchant category first.");
        }

        categoryRepository.delete(category);
        log.info("Deleted category id: {}, name: {}", categoryId, category.getName());
    }

    private void validateOwnership(Product product, Long merchantId, boolean isAdmin) {
        if (!isAdmin && !product.getMerchantId().equals(merchantId)) {
            throw new ForbiddenException("You do not have permission to modify this product");
        }
    }

    private String normalizeCategoryName(String value) {
        String name = value == null ? "" : value.trim();
        if (name.length() < 2 || name.length() > 50) {
            throw new BadRequestException("Category name must be between 2 and 50 characters");
        }
        return name;
    }

    private void validateAssignedCategory(Long merchantId, Long categoryId) {
        MerchantAccountClient.MerchantAccount account = merchantAccountClient.getCurrentAccount();
        if (account == null || !merchantId.equals(account.id())) {
            throw new ForbiddenException("Unable to verify the merchant account");
        }
        if ("ADMIN".equals(account.role())) {
            return;
        }
        if (!"MERCHANT".equals(account.role()) || account.assignedCategoryId() == null) {
            throw new ForbiddenException("An administrator must assign your merchant category before you can publish products");
        }
        if (!account.assignedCategoryId().equals(categoryId)) {
            throw new ForbiddenException("You can only publish products in your assigned category");
        }
    }

    private ProductDto mapToProductDto(Product product) {
        return ProductDto.builder()
                .id(product.getId())
                .merchantId(product.getMerchantId())
                .name(product.getName())
                .description(product.getDescription())
                .price(product.getPrice())
                .categoryId(product.getCategory() != null ? product.getCategory().getId() : null)
                .categoryName(product.getCategory() != null ? product.getCategory().getName() : null)
                .imageUrl(product.getImageUrl())
                .active(product.isActive())
                .specifications(product.getSpecifications())
                .createdAt(product.getCreatedAt())
                .updatedAt(product.getUpdatedAt())
                .build();
    }

    private CategoryDto mapToCategoryDto(Category category) {
        long count = productRepository.countByCategoryId(category.getId());
        return CategoryDto.builder()
                .id(category.getId())
                .name(category.getName())
                .description(category.getDescription())
                .productCount(count)
                .build();
    }
}
