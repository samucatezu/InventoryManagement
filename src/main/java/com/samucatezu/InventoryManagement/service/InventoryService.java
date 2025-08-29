package com.samucatezu.InventoryManagement.service;

import com.samucatezu.InventoryManagement.exception.InsufficientStockException;
import com.samucatezu.InventoryManagement.model.Product;
import com.samucatezu.InventoryManagement.repository.ProductRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.retry.annotation.Retryable;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Recover;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class InventoryService {

    private final ProductRepository productRepository;

    public InventoryService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    public List<Product> getAllProducts() {
        return productRepository.findAll();
    }

    public Optional<Product> getProductById(Long id) {
        return productRepository.findById(id);
    }

    /**
     * Decrements stock for a product, prioritizing consistency.
     * Uses Optimistic Locking for fault tolerance against concurrent updates.
     * Retries failed attempts.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @Retryable(
            value = {OptimisticLockingFailureException.class},
            exclude = {InsufficientStockException.class, IllegalArgumentException.class},
            maxAttempts = 5,
            backoff = @Backoff(delay = 100, multiplier = 2)
    )
    public Product decrementStockOptimistic(Long productId, int quantity) {
        log.debug("Attempting to decrement stock for product {}. Quantity: {}", productId, quantity);
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        if (product.getStock() < quantity) {
            log.warn("Insufficient stock for product {}. Available: {}, Requested: {}", productId, product.getStock(), quantity);
            throw new InsufficientStockException("Insufficient stock for product " + productId + ". Available: " + product.getStock());
        }

        product.setStock(product.getStock() - quantity);
        Product updatedProduct = productRepository.save(product);
        log.info("Successfully decremented stock for product {}. New stock: {}", productId, updatedProduct.getStock());
        return updatedProduct;
    }


    @Recover
    public Product recover(InsufficientStockException e, Long productId, int quantity) {
        log.error("Recovering InsufficientStockException for product {} quantity {}: {}", productId, quantity, e.getMessage());
        throw e;
    }

    @Recover
    public Product recover(IllegalArgumentException e, Long productId, int quantity) {
        log.error("Recovering IllegalArgumentException for product {} quantity {}: {}", productId, quantity, e.getMessage());
        throw e;
    }


    @Recover
    public Product recover(OptimisticLockingFailureException e, Long productId, int quantity) {
        log.error("Recovering OptimisticLockingFailureException for product {} quantity {}. All retries exhausted: {}", productId, quantity, e.getMessage());
        throw new RuntimeException("Failed to decrement stock due to persistent optimistic locking issues after retries.", e);
    }

    /**
     * Decrements stock for a product using Pessimistic Locking.
     * This will block other transactions from reading/writing the row until committed.
     */
    @Retryable(
            value = {PessimisticLockingFailureException.class},
            maxAttempts = 5,
            backoff = @Backoff(delay = 100, multiplier = 2)
    )
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public Product decrementStockPessimistic(Long productId, int quantity) {
        log.debug("Attempting to decrement stock for product {} with pessimistic lock. Quantity: {}", productId, quantity);
        Product product = productRepository.findByIdWithPessimisticLock(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        if (product.getStock() < quantity) {
            log.warn("Pessimistic: Insufficient stock for product {}. Available: {}, Requested: {}", productId, product.getStock(), quantity);
            throw new InsufficientStockException("Insufficient stock for product " + productId + ". Available: " + product.getStock());
        }

        product.setStock(product.getStock() - quantity);
        Product updatedProduct = productRepository.save(product);
        log.info("Pessimistic: Successfully decremented stock for product {}. New stock: {}", productId, updatedProduct.getStock());
        return updatedProduct;
    }

    public Optional<Product> getProductByIdWithDelay(Long id) {
        try {
            TimeUnit.MILLISECONDS.sleep(50);
            return productRepository.findById(id);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Thread interrupted during product retrieval for ID: {}", id, e);
            throw new RuntimeException("Failed to retrieve product due to interruption.", e);
        } catch (Exception e) {
            log.error("Error retrieving product for ID: {}", id, e);
            return Optional.empty();
        }
    }
}