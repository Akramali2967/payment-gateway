package com.paymentgateway.repository;

import com.paymentgateway.entity.Transaction;
import com.paymentgateway.enums.TransactionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

    @EntityGraph(attributePaths = {"order", "merchant"})
    List<Transaction> findByOrderId(UUID orderId);

    @EntityGraph(attributePaths = {"order", "merchant"})
    Page<Transaction> findByMerchantId(UUID merchantId, Pageable pageable);

    @EntityGraph(attributePaths = {"order", "merchant"})
    Page<Transaction> findAll(Pageable pageable);

    // Powers AdminService's analytics endpoint: total captured revenue across the platform.
    @Query("select coalesce(sum(t.amount), 0) from Transaction t where t.status = 'CAPTURED'")
    BigDecimal sumCapturedAmount();

    @Query("select t.status as status, count(t) as count from Transaction t group by t.status")
    List<StatusCount> countByStatusGrouped();

    interface StatusCount {
        TransactionStatus getStatus();
        long getCount();
    }
}
