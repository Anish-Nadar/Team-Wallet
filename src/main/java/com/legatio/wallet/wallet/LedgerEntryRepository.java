package com.legatio.wallet.wallet;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, String> {

    @Query("""
            select coalesce(sum(
                case
                    when e.type = com.legatio.wallet.wallet.LedgerEntryType.TOPUP then e.amount
                    when e.type = com.legatio.wallet.wallet.LedgerEntryType.REFUND then e.amount
                    when e.type = com.legatio.wallet.wallet.LedgerEntryType.SPEND then -e.amount
                    else 0L
                end
            ), 0L)
            from LedgerEntry e
            where e.business.id = :businessId
            """)
    long calculateBalance(@Param("businessId") String businessId);

    @Query("select e from LedgerEntry e where e.id = :id and e.business.id = :businessId")
    Optional<LedgerEntry> findByIdAndBusinessId(
            @Param("id") String id,
            @Param("businessId") String businessId
    );

    @Query("""
            select coalesce(sum(e.amount), 0L)
            from LedgerEntry e
            where e.business.id = :businessId
              and e.type = com.legatio.wallet.wallet.LedgerEntryType.REFUND
              and e.refundOf.id = :spendId
            """)
    long sumRefundedAmountForSpend(
            @Param("businessId") String businessId,
            @Param("spendId") String spendId
    );

    @Query("""
            select e from LedgerEntry e
            where e.business.id = :businessId and e.day = :day
            order by e.seq desc
            """)
    List<LedgerEntry> findLatestForBusinessAndDay(
            @Param("businessId") String businessId,
            @Param("day") String day,
            Pageable pageable
    );

    @Query("""
            select e from LedgerEntry e
            where e.business.id = :businessId and e.day = :day
            order by e.seq asc
            """)
    List<LedgerEntry> findAllByBusinessIdAndDayOrderBySeqAsc(
            @Param("businessId") String businessId,
            @Param("day") String day
    );
}
