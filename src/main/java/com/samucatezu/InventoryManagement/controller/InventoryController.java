package com.samucatezu.InventoryManagement.controller;

import com.samucatezu.InventoryManagement.exception.InsufficientStockException;
import com.samucatezu.InventoryManagement.model.Product;
import com.samucatezu.InventoryManagement.service.InventoryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/inventory")
@Slf4j
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping
    public List<Product> getAllProducts() {
        return inventoryService.getAllProducts();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Product> getProductById(@PathVariable Long id) {
        return inventoryService.getProductById(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/decrement/optimistic/{productId}")
    public ResponseEntity<Product> decrementStockOptimistic(@PathVariable Long productId, @RequestBody Map<String, Integer> request) {
        int quantity = request.getOrDefault("quantity", 0);
        if (quantity <= 0) {
            return ResponseEntity.badRequest().build();
        }
        try {
            Product updatedProduct = inventoryService.decrementStockOptimistic(productId, quantity);
            return ResponseEntity.ok(updatedProduct);
        } catch (InsufficientStockException e) {
            log.warn("Optimistic update failed: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Optimistic update general error: {}", e.getMessage(), e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to update stock after multiple retries or unexpected error.");
        }
    }

    @PostMapping("/decrement/pessimistic/{productId}")
    public ResponseEntity<Product> decrementStockPessimistic(@PathVariable Long productId, @RequestBody Map<String, Integer> request) {
        int quantity = request.getOrDefault("quantity", 0);
        if (quantity <= 0) {
            return ResponseEntity.badRequest().build();
        }
        try {
            Product updatedProduct = inventoryService.decrementStockPessimistic(productId, quantity);
            return ResponseEntity.ok(updatedProduct);
        } catch (InsufficientStockException e) {
            log.warn("Pessimistic update failed: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Pessimistic update general error: {}", e.getMessage(), e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to update stock due to an error.");
        }
    }

    @GetMapping("/faulty-read/{id}")
    public ResponseEntity<Product> getProductWithFaultTolerance(@PathVariable Long id) {
        return inventoryService.getProductByIdWithDelay(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build());
    }
}
