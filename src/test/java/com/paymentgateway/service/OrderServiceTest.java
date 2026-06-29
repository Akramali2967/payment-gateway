package com.paymentgateway.service;

import com.paymentgateway.dto.request.CreateOrderRequest;
import com.paymentgateway.entity.Merchant;
import com.paymentgateway.entity.Order;
import com.paymentgateway.enums.OrderStatus;
import com.paymentgateway.enums.Role;
import com.paymentgateway.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private OrderService orderService;
    private Merchant merchant;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(orderRepository, redisTemplate);
        merchant = Merchant.builder().id(UUID.randomUUID()).role(Role.MERCHANT).build();
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void createOrder_firstRequest_createsNewOrder() {
        CreateOrderRequest request = new CreateOrderRequest();
        request.setAmount(new BigDecimal("100.00"));
        request.setCurrency("USD");

        when(valueOperations.get(any())).thenReturn(null);
        when(orderRepository.findByMerchantIdAndIdempotencyKey(merchant.getId(), "key-1")).thenReturn(Optional.empty());
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            if (o.getId() == null) {
                o.setId(UUID.randomUUID());
            }
            return o;
        });

        var response = orderService.createOrder(merchant, "key-1", request);

        assertThat(response.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(response.getAmount()).isEqualTo(new BigDecimal("100.00"));
        verify(orderRepository, times(1)).save(any(Order.class));
    }

    @Test
    void createOrder_sameIdempotencyKeyTwice_returnsSameOrderWithoutCreatingDuplicate() {
        CreateOrderRequest request = new CreateOrderRequest();
        request.setAmount(new BigDecimal("50.00"));
        request.setCurrency("USD");

        Order existing = Order.builder()
                .id(UUID.randomUUID())
                .merchant(merchant)
                .amount(new BigDecimal("50.00"))
                .currency("USD")
                .idempotencyKey("dup-key")
                .status(OrderStatus.PENDING)
                .build();

        // First call: cache miss, DB has the order already (simulating a prior successful create).
        when(valueOperations.get(any())).thenReturn(null);
        when(orderRepository.findByMerchantIdAndIdempotencyKey(merchant.getId(), "dup-key"))
                .thenReturn(Optional.of(existing));

        var firstResponse = orderService.createOrder(merchant, "dup-key", request);
        var secondResponse = orderService.createOrder(merchant, "dup-key", request);

        assertThat(firstResponse.getId()).isEqualTo(existing.getId());
        assertThat(secondResponse.getId()).isEqualTo(existing.getId());
        // The order is never inserted twice — save() is never called on the duplicate path.
        verify(orderRepository, never()).save(any(Order.class));
    }
}
