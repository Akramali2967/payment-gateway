package com.paymentgateway.repository;

import com.paymentgateway.entity.Order;
import com.paymentgateway.enums.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    /**
     * Backbone of idempotent order creation: OrderService checks this before insert.
     * The unique index on (merchant_id, idempotency_key) also guarantees correctness
     * under a race — a duplicate insert throws a DataIntegrityViolationException that
     * OrderService translates into "return the existing order" instead of a 500.
     */
    Optional<Order> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);

    // @EntityGraph eagerly fetches the merchant association in the same query, avoiding
    // an N+1 SELECT per row when serializing a page of orders to JSON (which reads order.merchant).
    @EntityGraph(attributePaths = "merchant")
    Page<Order> findByMerchantId(UUID merchantId, Pageable pageable);

    @EntityGraph(attributePaths = "merchant")
    Page<Order> findByMerchantIdAndStatus(UUID merchantId, OrderStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "merchant")
    Page<Order> findByStatus(OrderStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "merchant")
    Page<Order> findAll(Pageable pageable);
}
