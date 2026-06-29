package com.paymentgateway.service;

import com.paymentgateway.dto.request.CreateOrderRequest;
import com.paymentgateway.dto.response.OrderResponse;
import com.paymentgateway.entity.Merchant;
import com.paymentgateway.entity.Order;
import com.paymentgateway.enums.OrderStatus;
import com.paymentgateway.exception.DuplicateIdempotencyKeyException;
import com.paymentgateway.exception.ResourceNotFoundException;
import com.paymentgateway.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.UUID;

/**
 * Manages Order creation and retrieval. The headline responsibility is making creation
 * idempotent: replaying the same (merchant, Idempotency-Key) pair must always return the
 * original Order, never create a second one, even under concurrent retries.
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final StringRedisTemplate redisTemplate;

    private static final Duration IDEMPOTENCY_CACHE_TTL = Duration.ofHours(24);

    /**
     * Creates an order, or returns the existing one if this idempotency key was already used.
     *
     * Two layers protect against duplicates:
     *  1. Redis fast-path: we cache idempotencyKey -> orderId for 24h. A repeat request within
     *     that window is served straight from Redis without touching the database at all —
     *     this is what makes idempotent retries cheap, not just "correct but slow".
     *  2. Database fallback / source of truth: the unique index on (merchant_id, idempotency_key)
     *     makes duplicate creation impossible even if two requests race past the Redis check
     *     simultaneously (e.g. Redis was cold, or this is the very first replay). The second
     *     insert throws a constraint violation, which we catch and translate into "fetch and
     *     return the row that won the race" — so the caller never sees the race at all.
     *
     * @param merchant the authenticated merchant creating the order
     * @param idempotencyKey value of the required `Idempotency-Key` header
     * @param request order amount/currency/receipt
     * @return the order that exists for this key, new or pre-existing
     * @throws DuplicateIdempotencyKeyException if the key was reused with a different amount/currency
     *         (signals a client bug — not a safe retry of the same logical request)
     */
    @Transactional
    public OrderResponse createOrder(Merchant merchant, String idempotencyKey, CreateOrderRequest request) {
        String cacheKey = "idempotency:order:" + merchant.getId() + ":" + idempotencyKey;
        String cachedOrderId = redisTemplate.opsForValue().get(cacheKey);
        if (cachedOrderId != null) {
            Order existing = orderRepository.findById(UUID.fromString(cachedOrderId))
                    .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
            validateSameRequest(existing, request);
            return OrderResponse.from(existing);
        }

        return orderRepository.findByMerchantIdAndIdempotencyKey(merchant.getId(), idempotencyKey)
                .map(existing -> {
                    validateSameRequest(existing, request);
                    cacheIdempotencyKey(cacheKey, existing.getId());
                    return OrderResponse.from(existing);
                })
                .orElseGet(() -> {
                    try {
                        Order order = Order.builder()
                                .merchant(merchant)
                                .amount(request.getAmount())
                                .currency(request.getCurrency())
                                .receiptId(request.getReceiptId())
                                .idempotencyKey(idempotencyKey)
                                .status(OrderStatus.PENDING)
                                .build();
                        orderRepository.save(order);
                        cacheIdempotencyKey(cacheKey, order.getId());
                        return OrderResponse.from(order);
                    } catch (org.springframework.dao.DataIntegrityViolationException e) {
                        // Lost a race to a concurrent request with the same key: the other
                        // request's insert committed first. Fetch its result instead of failing.
                        Order winner = orderRepository.findByMerchantIdAndIdempotencyKey(merchant.getId(), idempotencyKey)
                                .orElseThrow(() -> e);
                        cacheIdempotencyKey(cacheKey, winner.getId());
                        return OrderResponse.from(winner);
                    }
                });
    }

    private void validateSameRequest(Order existing, CreateOrderRequest request) {
        if (existing.getAmount().compareTo(request.getAmount()) != 0
                || !existing.getCurrency().equals(request.getCurrency())) {
            throw new DuplicateIdempotencyKeyException(
                    "Idempotency-Key already used with a different request payload");
        }
    }

    private void cacheIdempotencyKey(String cacheKey, UUID orderId) {
        redisTemplate.opsForValue().set(cacheKey, orderId.toString(), IDEMPOTENCY_CACHE_TTL);
    }

    /**
     * Fetches a single order, enforcing tenant isolation for non-admins.
     *
     * @throws ResourceNotFoundException if missing, or if it belongs to a different merchant
     */
    @Transactional(readOnly = true)
    public OrderResponse getOrder(Merchant requester, UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        if (!isAdmin(requester) && !order.getMerchant().getId().equals(requester.getId())) {
            throw new ResourceNotFoundException("Order not found");
        }
        return OrderResponse.from(order);
    }

    /** Lists orders, scoped to the merchant's own orders unless the requester is ADMIN. */
    @Transactional(readOnly = true)
    public Page<OrderResponse> listOrders(Merchant requester, OrderStatus statusFilter, Pageable pageable) {
        Page<Order> page;
        if (isAdmin(requester)) {
            page = statusFilter != null
                    ? orderRepository.findByStatus(statusFilter, pageable)
                    : orderRepository.findAll(pageable);
        } else {
            page = statusFilter != null
                    ? orderRepository.findByMerchantIdAndStatus(requester.getId(), statusFilter, pageable)
                    : orderRepository.findByMerchantId(requester.getId(), pageable);
        }
        return page.map(OrderResponse::from);
    }

    Order getOrderEntityOrThrow(UUID orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
    }

    private boolean isAdmin(Merchant merchant) {
        return merchant.getRole() == com.paymentgateway.enums.Role.ADMIN;
    }
}
