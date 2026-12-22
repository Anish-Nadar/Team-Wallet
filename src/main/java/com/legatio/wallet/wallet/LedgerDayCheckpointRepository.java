package com.legatio.wallet.wallet;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface LedgerDayCheckpointRepository
        extends JpaRepository<LedgerDayCheckpoint, LedgerDayCheckpoint.CheckpointId> {

    Optional<LedgerDayCheckpoint> findByBusinessIdAndDay(String businessId, String day);
}
