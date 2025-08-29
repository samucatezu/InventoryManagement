package com.samucatezu.InventoryManagement;

import com.samucatezu.InventoryManagement.exception.InsufficientStockException;
import com.samucatezu.InventoryManagement.model.Product;
import com.samucatezu.InventoryManagement.repository.ProductRepository;
import com.samucatezu.InventoryManagement.service.InventoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class InventoryManagementApplicationTests {

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private ProductRepository productRepository;

    private Long productId;

    @BeforeEach
    void setUp() {
        productRepository.deleteAll();
        Product product = new Product(null, "TestProduct", 100, 0L);
        Product savedProduct = productRepository.save(product);
        productId = savedProduct.getId();
    }

    @Test
    void testOptimisticLockingSuccessWithSingleThread() {
        Product updatedProduct = inventoryService.decrementStockOptimistic(productId, 10);
        assertNotNull(updatedProduct);
        assertEquals(90, updatedProduct.getStock());
        assertEquals(1, updatedProduct.getVersion());
    }

    @Test
    void testOptimisticLockingFailureAndRetrySuccessWithConcurrentUpdates() throws InterruptedException {
        int initialStock = 100;
        int decrementAmount = 1;
        int numThreads = 10;
        int totalDecrements = numThreads * 5;

        Product initialProduct = productRepository.findById(productId).get();
        initialProduct.setStock(initialStock);
        productRepository.save(initialProduct);

        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        AtomicInteger successfulDecrements = new AtomicInteger(0);
        AtomicInteger optimisticLockFailures = new AtomicInteger(0);
        AtomicInteger otherFailures = new AtomicInteger(0);

        CountDownLatch latch = new CountDownLatch(totalDecrements);

        Runnable task = () -> {
            try {
                inventoryService.decrementStockOptimistic(productId, decrementAmount);
                successfulDecrements.incrementAndGet();
            } catch (OptimisticLockingFailureException e) {
                optimisticLockFailures.incrementAndGet();
                System.out.println("OptimisticLockingFailureException caught directly (should be handled by retry or recovered): " + e.getMessage());
            } catch (InsufficientStockException e) {
                System.out.println("Insufficient stock: " + e.getMessage());
                otherFailures.incrementAndGet();
            } catch (RuntimeException e) {

                if (e.getCause() instanceof OptimisticLockingFailureException) {
                    optimisticLockFailures.incrementAndGet();
                    System.out.println("OptimisticLockingFailureException after retries (caught by @Recover if not found): " + e.getMessage());
                } else {
                    System.out.println("Other runtime exception: " + e.getMessage());
                    otherFailures.incrementAndGet();
                }
            } finally {
                latch.countDown();
            }
        };

        for (int i = 0; i < totalDecrements; i++) {
            executor.submit(task);
        }

        latch.await(30, TimeUnit.SECONDS);
        executor.shutdown();
        executor.awaitTermination(1, TimeUnit.MINUTES);

        Product finalProduct = productRepository.findById(productId).get();

        System.out.println("Initial Stock: " + initialStock);
        System.out.println("Final Stock: " + finalProduct.getStock());
        System.out.println("Successful Decrements (including retries): " + successfulDecrements.get());
        System.out.println("Optimistic Lock Failures (after retries): " + optimisticLockFailures.get());
        System.out.println("Other Failures: " + otherFailures.get());
        System.out.println("Product Version: " + finalProduct.getVersion());

        assertTrue(optimisticLockFailures.get() > 0, "Expected some optimistic locking failures to occur, even after retries.");
        assertEquals(0, otherFailures.get(), "No other failures (like InsufficientStockException) are expected.");
    }


    @Test
    void testInsufficientStockException() {
        assertThrows(InsufficientStockException.class, () -> {
            inventoryService.decrementStockOptimistic(productId, 101);
        });
    }

    @Test
    void testProductNotFoundException() {
        assertThrows(IllegalArgumentException.class, () -> {
            inventoryService.decrementStockOptimistic(999L, 10);
        });
    }

    @Test
    void testPessimisticLockingWithConcurrentUpdates() throws InterruptedException {
        int initialStock = 5;
        int decrementAmount = 1;
        int numAttempts = 10;

        Product initialProduct = productRepository.findById(productId).get();
        initialProduct.setStock(initialStock);
        productRepository.save(initialProduct);

        ExecutorService executor = Executors.newFixedThreadPool(numAttempts);
        AtomicInteger successfulDecrements = new AtomicInteger(0);
        AtomicInteger failedDecrements = new AtomicInteger(0);

        CountDownLatch latch = new CountDownLatch(numAttempts);

        Runnable task = () -> {
            try {
                inventoryService.decrementStockPessimistic(productId, decrementAmount);
                successfulDecrements.incrementAndGet();
            } catch (InsufficientStockException e) {
                System.out.println("Pessimistic: Insufficient stock: " + e.getMessage());
                failedDecrements.incrementAndGet();
            } catch (RuntimeException e) {
                System.out.println("Pessimistic: Runtime exception (e.g., deadlock, timeout): " + e.getMessage());
                failedDecrements.incrementAndGet();
            } finally {
                latch.countDown();
            }
        };

        for (int i = 0; i < numAttempts; i++) {
            executor.submit(task);
        }

        latch.await(30, TimeUnit.SECONDS);
        executor.shutdown();
        executor.awaitTermination(1, TimeUnit.MINUTES);

        Product finalProduct = productRepository.findById(productId).get();

        System.out.println("Pessimistic: Initial Stock: " + initialStock);
        System.out.println("Pessimistic: Final Stock: " + finalProduct.getStock());
        System.out.println("Pessimistic: Successful Decrements: " + successfulDecrements.get());
        System.out.println("Pessimistic: Failed Decrements: " + failedDecrements.get());


        assertEquals(initialStock, successfulDecrements.get());
        assertEquals(numAttempts - initialStock, failedDecrements.get());
        assertEquals(0, finalProduct.getStock());
    }
}
