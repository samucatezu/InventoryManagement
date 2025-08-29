

# Distributed Inventory Management System

## Problem
![img.png](img.png)![[Pasted image 20250829123159.png]]

## Table of Contents
1. [Introduction](#introduction)
2. [Problem Statement](#problem-statement)
3. [Proposed Architecture](#proposed-architecture)
4. [Technical Design and Justification](#technical-design-and-justification)
    - [API Design](#api-design)
    - [Concurrency Control (Optimistic vs. Pessimistic Locking)](#concurrency-control-optimistic-vs-pessimistic-locking)
    - [Fault Tolerance and Retries](#fault-tolerance-and-retries)
5. [Backend Implementation](#backend-implementation)
    - [Technologies Used](#technologies-used)
    - [Project Structure](#project-structure)
    - [Data Model](#data-model)
6. [Non-Functional Requirements](#non-functional-requirements)
    - [Error Handling](#error-handling)
    - [Observability (Logging & Monitoring)](#observability-logging--monitoring)
7. [Getting Started](#getting-started)
    - [Prerequisites](#prerequisites)
    - [Building and Running](#building-and-running)
    - [API Endpoints](#api-endpoints)
8. [Testing](#testing)
9. [Future Enhancements](#future-enhancements)

## 1. Introduction

This project addresses the challenges of optimizing an existing inventory management system operating in a distributed environment. The primary goal is to enhance inventory consistency, reduce stock update latency, and lower operational costs, all while ensuring robust security and observability.

## 2. Problem Statement

A retail chain currently uses an inventory management system where each store has a local database that periodically synchronizes with a central database. This setup leads to:
- **Inventory Inconsistencies:** Delays in synchronization cause discrepancies between local and central stock levels.
- **High Latency:** Stock updates are not real-time, impacting customer experience and potentially leading to lost sales due to inaccurate stock information.
- **Monolithic Backend:** The current system relies on a monolithic backend, which can be difficult to scale and maintain.

## 3. Proposed Architecture

![API Design - Gerenciamento de inventário.drawio.png](API%20Design%20-%20Gerenciamento%20de%20invent%C3%A1rio.drawio.png)

**Key Components:**

- **AWS API Gateway:** Acts as the single entry point for all API requests, routing them to the appropriate microservices.
- **Microservices for Inventory Operations:**
    - **Product Service:** Manages product information.
    - **Inventory Service:** Handles stock levels and updates.
    - **Order Service:** Processes customer orders.
- **AWS EventBridge (Event Bus):** Enables asynchronous communication between microservices, decoupling them and improving responsiveness.
- **AWS DynamoDB (NoSQL):** Serves as the inventory database, offering high performance, scalability, and availability for `Product`, `Inventory`, and `Order` tables.
- **AWS SQS / SNS (Queues/Topics):** Facilitates asynchronous updates and notifications for various system events, such as stock changes or order placements.
- **CloudWatch:** Provides comprehensive monitoring and logging capabilities for all AWS resources, crucial for observability.
- **Cache (e.g., Redis/ElastiCache):** Placed at the store level (Lojas A, B) to reduce latency for common read operations and minimize direct database hits.

## 4. Technical Design and Justification

### API Design

The API is designed as a RESTful interface, exposed via AWS API Gateway, for key inventory operations.

**Endpoints:**

- `GET /api/inventory`: Retrieve all products.
- `GET /api/inventory/{id}`: Retrieve a product by ID.
- `POST /api/inventory/decrement/optimistic/{productId}`: Decrement stock using optimistic locking.
- `POST /api/inventory/decrement/pessimistic/{productId}`: Decrement stock using pessimistic locking.
- `GET /api/inventory/faulty-read/{id}`: Retrieve a product with simulated delay/fault tolerance.

**Justification:**

- **RESTful Principles:** Adherence to REST principles ensures a stateless, scalable, and easily understandable API.
- **Clear Separation of Concerns:** Each endpoint serves a specific purpose, aligning with the microservice architecture.
- **Explicit Concurrency Control Endpoints:** Dedicated endpoints for optimistic and pessimistic locking allow for clear demonstration and testing of different concurrency strategies.

### Concurrency Control (Optimistic vs. Pessimistic Locking)

The system implements both optimistic and pessimistic locking mechanisms to handle concurrent stock updates, prioritizing consistency.

- **Optimistic Locking:**
    - **Mechanism:** Uses a version number (`@Version` in `Product` entity) to detect concurrent modifications. If a product's version changes between reading and writing, an `OptimisticLockingFailureException` is thrown.
    - **Justification:** Favored for high-volume, low-conflict scenarios. It reduces database lock contention, improving throughput. Retries are implemented to handle transient optimistic locking failures gracefully.
    - **Use Case:** Suitable for most general stock decrements where conflicts are less frequent but need to be resolved without blocking.

- **Pessimistic Locking:**
    - **Mechanism:** Acquires an exclusive lock on the database row (e.g., `SELECT ... FOR UPDATE`) during the transaction. This prevents other transactions from reading or modifying the locked row until the current transaction commits or rolls back.
    - **Justification:** Ensures strong consistency by preventing all concurrent access to the locked resource. While it can reduce concurrency, it's suitable for critical operations where data integrity is paramount and conflicts are expected.
    - **Use Case:** Ideal for scenarios requiring absolute data consistency, such as critical order processing or stock adjustments where any concurrent modification would lead to severe issues.

### Fault Tolerance and Retries

The system incorporates fault tolerance mechanisms to enhance resilience:

- **Spring Retry:** The `@Retryable` annotation is used on the `decrementStockOptimistic` and `decrementStockPessimistic` methods.
    - It automatically retries operations that fail due to `OptimisticLockingFailureException` or `PessimisticLockingFailureException`.
    - Configurable `maxAttempts` and `backoff` strategies ensure that transient errors are handled without manual intervention.
- **@Recover Methods:** Provide fallback logic when all retry attempts are exhausted, allowing for specific error handling or logging.
- **Simulated Delay:** The `getProductByIdWithDelay` method simulates network latency or service unavailability, demonstrating how the system might react to slow dependencies (though a full circuit breaker or timeout mechanism would be needed for a production-grade solution).

**Justification:**
- **Improved Reliability:** Automatic retries make the system more robust against transient issues like network glitches or temporary database contention.
- **Enhanced User Experience:** Reduces the likelihood of operations failing due to temporary problems.
- **Consistency under Load:** By retrying optimistic lock failures, the system can eventually achieve consistency even under high concurrent update loads.

## 5. Backend Implementation

### Technologies Used

- **Spring Boot:** Framework for building the microservices.
- **Spring Data JPA:** For database interaction and ORM.
- **H2 Database:** In-memory database used for local development and testing.
- **Lombok:** Reduces boilerplate code (getters, setters, constructors).
- **Spring Retry:** For implementing retry mechanisms.
- **Maven:** Build automation tool.

### Project Structure

```
src/main/java/com/samucatezu/InventoryManagement
├── InventoryManagementApplication.java
├── controller
│   └── InventoryController.java
├── exception
│   └── InsufficientStockException.java
├── model
│   └── Product.java
├── repository
│   └── ProductRepository.java
└── service
    └── InventoryService.java
src/main/resources
├── application.properties
└── data.sql
src/test/java/com/samucatezu/InventoryManagement
└── InventoryManagementApplicationTests.java
```

### Data Model

**`Product` Entity:**

```java
@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private int stock;
    @Version
    private Long version;
}
```
- **`id`**: Unique identifier for the product.
- **`name`**: Name of the product.
- **`stock`**: Current quantity of the product in inventory.
- **`version`**: Used by Spring Data JPA for optimistic locking. This field is automatically managed by JPA.

## 6. Non-Functional Requirements

### Error Handling

- **Custom Exceptions:** `InsufficientStockException` is used to clearly indicate when a stock decrement request cannot be fulfilled due to insufficient quantity.
- **HTTP Status Codes:** Appropriate HTTP status codes are returned (e.g., `400 Bad Request` for insufficient stock, `404 Not Found` for non-existent products, `500 Internal Server Error` for unexpected issues).
- **Graceful Recovery:** `@Recover` methods ensure that even after retries, the system can log critical errors and potentially throw more specific exceptions.

### Observability (Logging & Monitoring)

- **Slf4j Logging:** Detailed logs are generated at various levels (DEBUG, INFO, WARN, ERROR) to provide visibility into application behavior, stock changes, and concurrency issues.
- **CloudWatch (Conceptual):** The architectural diagram includes CloudWatch for monitoring and logging, which in a real AWS deployment would collect logs from our microservices and provide metrics.

## 7. Getting Started

### Prerequisites

- Java 17
- Maven 3.6.x

### Building and Running

1. **Clone the repository:**
   ```bash
   git clone <repository-url>
   cd InventoryManagement
   ```

2. **Build the project:**
   ```bash
   mvn clean install
   ```

3. **Run the application:**
   ```bash
   mvn spring-boot:run
   ```
   The application will start on `http://localhost:8080`.

4. **H2 Console:**
   Access the H2 database console at `http://localhost:8080/h2-console`.
    - JDBC URL: `jdbc:h2:mem:inventorydb`
    - Username: `sa`
    - Password: `password`

### API Endpoints

**Get all products:**
```bash
GET http://localhost:8080/api/inventory
```

**Get product by ID:**
```bash
GET http://localhost:8080/api/inventory/{id}
```
Example: `GET http://localhost:8080/api/inventory/1`

**Decrement stock (Optimistic Locking):**
```bash
POST http://localhost:8080/api/inventory/decrement/optimistic/{productId}
Content-Type: application/json

{
    "quantity": 5
}
```
Example: `POST http://localhost:8080/api/inventory/decrement/optimistic/1`

**Decrement stock (Pessimistic Locking):**
```bash
POST http://localhost:8080/api/inventory/decrement/pessimistic/{productId}
Content-Type: application/json

{
    "quantity": 5
}
```
Example: `POST http://localhost:8080/api/inventory/decrement/pessimistic/1`

**Get product with simulated delay (Faulty Read):**
```bash
GET http://localhost:8080/api/inventory/faulty-read/{id}
```
Example: `GET http://localhost:8080/api/inventory/faulty-read/1`

## 8. Testing

The project includes JUnit tests to verify the functionality, especially for concurrency control mechanisms.

To run the tests:
```bash
mvn test
```

**`InventoryManagementApplicationTests.java`** covers:
- Single-threaded optimistic locking.
- Concurrent optimistic locking with retries and failure scenarios.
- Insufficient stock handling.
- Product not found handling.
- Concurrent pessimistic locking behavior.

