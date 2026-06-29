package com.paymentgateway.service;

import com.paymentgateway.entity.Merchant;
import com.paymentgateway.entity.Order;
import com.paymentgateway.entity.Transaction;
import com.paymentgateway.enums.OrderStatus;
import com.paymentgateway.enums.Role;
import com.paymentgateway.enums.TransactionStatus;
import com.paymentgateway.exception.InvalidStateTransitionException;
import com.paymentgateway.repository.OrderRepository;
import com.paymentgateway.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    @Mock private TransactionRepository transactionRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private WebhookService webhookService;

    private TransactionService transactionService;
    private Merchant merchant;

    @BeforeEach
    void setUp() {
        transactionService = new TransactionService(transactionRepository, orderRepository, webhookService);
        merchant = Merchant.builder().id(UUID.randomUUID()).role(Role.MERCHANT).build();
    }

    @Test
    void capturePayment_whenTransactionInitiated_transitionsToCaptured() {
        Order order = Order.builder().id(UUID.randomUUID()).merchant(merchant).status(OrderStatus.INITIATED).build();
        Transaction txn = Transaction.builder()
                .id(UUID.randomUUID())
                .order(order)
                .merchant(merchant)
                .amount(new BigDecimal("10.00"))
                .status(TransactionStatus.INITIATED)
                .build();

        when(transactionRepository.findById(txn.getId())).thenReturn(Optional.of(txn));
        when(transactionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var response = transactionService.capturePayment(merchant, txn.getId());

        assertThat(response.getStatus()).isEqualTo(TransactionStatus.CAPTURED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CAPTURED);
    }

    @Test
    void refundPayment_whenTransactionFailed_throwsInvalidStateTransition() {
        Order order = Order.builder().id(UUID.randomUUID()).merchant(merchant).status(OrderStatus.FAILED).build();
        Transaction txn = Transaction.builder()
                .id(UUID.randomUUID())
                .order(order)
                .merchant(merchant)
                .amount(new BigDecimal("10.00"))
                .status(TransactionStatus.FAILED)
                .build();

        when(transactionRepository.findById(txn.getId())).thenReturn(Optional.of(txn));

        assertThatThrownBy(() -> transactionService.refundPayment(merchant, txn.getId()))
                .isInstanceOf(InvalidStateTransitionException.class)
                .hasMessageContaining("FAILED");
    }
}
