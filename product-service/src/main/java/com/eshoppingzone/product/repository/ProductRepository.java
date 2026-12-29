package com.eshoppingzone.product.repository;

import com.eshoppingzone.product.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {

    Page<Product> findByActiveTrue(Pageable pageable);

    @Query("SELECT p FROM Product p WHERE :query = '' OR LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%')) OR LOWER(p.description) LIKE LOWER(CONCAT('%', :query, '%'))")
    Page<Product> findAdminProducts(@Param("query") String query, Pageable pageable);

    @Query("SELECT p FROM Product p WHERE p.merchantId = :merchantId AND " +
           "(:query = '' OR LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "OR LOWER(p.description) LIKE LOWER(CONCAT('%', :query, '%')))")
    Page<Product> findMerchantProducts(@Param("merchantId") Long merchantId, @Param("query") String query, Pageable pageable);

    @Query("SELECT p FROM Product p WHERE p.id = :id AND (p.active = true OR p.merchantId = :merchantId)")
    Optional<Product> findByIdAndAccessible(@Param("id") Long id, @Param("merchantId") Long merchantId);

    @Query("SELECT p FROM Product p WHERE p.active = true AND (" +
           "LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "(LENGTH(:query) >= 3 AND LOWER(p.name) LIKE LOWER(CONCAT('%', SUBSTRING(:query, 1, 3), '%'))) OR " +
           "(:query LIKE '% %' AND (LOWER(p.name) LIKE LOWER(CONCAT('%', SUBSTRING_INDEX(:query, ' ', 1), '%')) OR " +
           "LOWER(p.name) LIKE LOWER(CONCAT('%', SUBSTRING_INDEX(:query, ' ', -1), '%')))) OR " +
           "((LOWER(:query) LIKE '%mobile%' OR LOWER(:query) LIKE '%phone%') AND " +
           "(LOWER(p.name) LIKE '%phone%' OR LOWER(p.name) LIKE '%mobile%' OR LOWER(p.name) LIKE '%smartphone%' OR LOWER(p.name) LIKE '%iphone%')))")
    Page<Product> searchProducts(@Param("query") String query, Pageable pageable);

    @Query("SELECT p FROM Product p WHERE p.active = true AND LOWER(p.category.name) = LOWER(:categoryName)")
    Page<Product> findByCategoryName(@Param("categoryName") String categoryName, Pageable pageable);

    List<Product> findByMerchantId(Long merchantId);

    long countByCategoryId(Long categoryId);
}
