package com.legatio.wallet.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    @Query("select r from IdempotencyRecord r where r.business.id = :businessId and r.idempotencyKey = :idempotencyKey")
    Optional<IdempotencyRecord> findByBusinessIdAndIdempotencyKey(
            @Param("businessId") String businessId,
            @Param("idempotencyKey") String idempotencyKey
    );
}
