package com.paymentgateway.service;

import com.paymentgateway.dto.response.TransactionResponse;
import com.paymentgateway.entity.Merchant;
import com.paymentgateway.entity.Order;
import com.paymentgateway.entity.Transaction;
import com.paymentgateway.enums.OrderStatus;
import com.paymentgateway.enums.TransactionStatus;
import com.paymentgateway.exception.InvalidStateTransitionException;
import com.paymentgateway.exception.ResourceNotFoundException;
import com.paymentgateway.repository.OrderRepository;
import com.paymentgateway.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Owns the payment state machine: initiate -> capture|fail, and capture -> refund.
 * Every public method here is a state transition; the entire point of this class is to be
 * the single gatekeeper that decides which transitions are legal, so that "can you refund a
 * failed payment" has exactly one answer defined in exactly one place.
 *
 * Optimistic locking (@Version on Order/Transaction) protects the read-modify-write race: we
 * read the current status, decide if the transition is legal, then save. If a concurrent
 * request mutated the same row between our read and write, JPA throws OptimisticLockException
 * and the request fails cleanly instead of silently overwriting the other transition.
 */
@Service
@RequiredArgsConstructor
public class TransactionService {

    private final TransactionRepository transactionRepository;
    private final OrderRepository orderRepository;
    private final WebhookService webhookService;

    /**
     * Initiates a payment attempt against a PENDING order, moving the order to INITIATED
     * and creating a Transaction in INITIATED state.
     *
     * @throws ResourceNotFoundException if the order doesn't exist or isn't owned by merchant
     * @throws InvalidStateTransitionException if the order is not currently PENDING
     */
    @Transactional
    public TransactionResponse initiatePayment(Merchant merchant, UUID orderId) {
        Order order = loadOwnedOrder(merchant, orderId);

        if (order.getStatus() != OrderStatus.PENDING) {
            throw new InvalidStateTransitionException(
                    "Cannot initiate payment: order is in " + order.getStatus() + " state, expected PENDING");
        }

        order.setStatus(OrderStatus.INITIATED);
        orderRepository.save(order);

        Transaction txn = Transaction.builder()
                .order(order)
                .merchant(merchant)
                .amount(order.getAmount())
                .status(TransactionStatus.INITIATED)
                .build();
        transactionRepository.save(txn);

        webhookService.dispatchEvent(txn, "payment.initiated");
        return TransactionResponse.from(txn);
    }

    /**
     * Captures a payment (the "success" path). Simulates a successful charge — no real
     * payment network is involved, this just records the outcome.
     *
     * @throws InvalidStateTransitionException if the transaction is not currently INITIATED
     */
    @Transactional
    public TransactionResponse capturePayment(Merchant merchant, UUID transactionId) {
        Transaction txn = loadOwnedTransaction(merchant, transactionId);

        if (txn.getStatus() != TransactionStatus.INITIATED) {
            throw new InvalidStateTransitionException(
                    "Cannot capture: transaction is in " + txn.getStatus() + " state, expected INITIATED");
        }

        txn.setStatus(TransactionStatus.CAPTURED);
        transactionRepository.save(txn);

        Order order = txn.getOrder();
        order.setStatus(OrderStatus.CAPTURED);
        orderRepository.save(order);

        webhookService.dispatchEvent(txn, "payment.captured");
        return TransactionResponse.from(txn);
    }

    /**
     * Fails a payment attempt, recording why. A failed transaction is terminal — it can
     * never be captured or refunded afterwards.
     *
     * @throws InvalidStateTransitionException if the transaction is not currently INITIATED
     */
    @Transactional
    public TransactionResponse failPayment(Merchant merchant, UUID transactionId, String reason) {
        Transaction txn = loadOwnedTransaction(merchant, transactionId);

        if (txn.getStatus() != TransactionStatus.INITIATED) {
            throw new InvalidStateTransitionException(
                    "Cannot fail: transaction is in " + txn.getStatus() + " state, expected INITIATED");
        }

        txn.setStatus(TransactionStatus.FAILED);
        txn.setFailureReason(reason);
        transactionRepository.save(txn);

        Order order = txn.getOrder();
        order.setStatus(OrderStatus.FAILED);
        orderRepository.save(order);

        webhookService.dispatchEvent(txn, "payment.failed");
        return TransactionResponse.from(txn);
    }

    /**
     * Refunds a previously captured payment. Only a CAPTURED transaction can be refunded —
     * attempting to refund a FAILED or already-REFUNDED transaction is rejected.
     *
     * @throws InvalidStateTransitionException if the transaction is not currently CAPTURED
     */
    @Transactional
    public TransactionResponse refundPayment(Merchant merchant, UUID transactionId) {
        Transaction txn = loadOwnedTransaction(merchant, transactionId);

        if (txn.getStatus() != TransactionStatus.CAPTURED) {
            throw new InvalidStateTransitionException(
                    "Cannot refund: transaction is in " + txn.getStatus() + " state, expected CAPTURED");
        }

        txn.setStatus(TransactionStatus.REFUNDED);
        transactionRepository.save(txn);

        Order order = txn.getOrder();
        order.setStatus(OrderStatus.REFUNDED);
        orderRepository.save(order);

        webhookService.dispatchEvent(txn, "payment.refunded");
        return TransactionResponse.from(txn);
    }

    private Order loadOwnedOrder(Merchant merchant, UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        if (!isAdmin(merchant) && !order.getMerchant().getId().equals(merchant.getId())) {
            throw new ResourceNotFoundException("Order not found");
        }
        return order;
    }

    private Transaction loadOwnedTransaction(Merchant merchant, UUID transactionId) {
        Transaction txn = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
        if (!isAdmin(merchant) && !txn.getMerchant().getId().equals(merchant.getId())) {
            throw new ResourceNotFoundException("Transaction not found");
        }
        return txn;
    }

    private boolean isAdmin(Merchant merchant) {
        return merchant.getRole() == com.paymentgateway.enums.Role.ADMIN;
    }
}
