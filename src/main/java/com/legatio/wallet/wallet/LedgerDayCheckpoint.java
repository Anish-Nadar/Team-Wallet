package com.legatio.wallet.wallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "ledger_day_checkpoints")
@IdClass(LedgerDayCheckpoint.CheckpointId.class)
public class LedgerDayCheckpoint {

    @Id
    @Column(name = "business_id", nullable = false, length = 64)
    private String businessId;

    @Id
    @Column(name = "day", nullable = false, length = 10)
    private String day;

    @Column(name = "entry_count", nullable = false)
    private int entryCount;

    @Column(name = "last_entry_id", nullable = false, length = 64)
    private String lastEntryId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "last_digest", nullable = false, length = 64)
    private String lastDigest;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected LedgerDayCheckpoint() {
        // Required by JPA
    }

    public LedgerDayCheckpoint(
            String businessId,
            String day,
            int entryCount,
            String lastEntryId,
            String lastDigest,
            Instant updatedAt
    ) {
        this.businessId = Objects.requireNonNull(businessId, "businessId must not be null");
        this.day = Objects.requireNonNull(day, "day must not be null");
        this.entryCount = entryCount;
        this.lastEntryId = Objects.requireNonNull(lastEntryId, "lastEntryId must not be null");
        this.lastDigest = Objects.requireNonNull(lastDigest, "lastDigest must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public void advanceTo(int entryCount, String lastEntryId, String lastDigest, Instant updatedAt) {
        this.entryCount = entryCount;
        this.lastEntryId = Objects.requireNonNull(lastEntryId, "lastEntryId must not be null");
        this.lastDigest = Objects.requireNonNull(lastDigest, "lastDigest must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public String getBusinessId() {
        return businessId;
    }

    public String getDay() {
        return day;
    }

    public int getEntryCount() {
        return entryCount;
    }

    public String getLastEntryId() {
        return lastEntryId;
    }

    public String getLastDigest() {
        return lastDigest;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public static class CheckpointId implements Serializable {
        private String businessId;
        private String day;

        public CheckpointId() {
        }

        public CheckpointId(String businessId, String day) {
            this.businessId = businessId;
            this.day = day;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof CheckpointId that)) return false;
            return Objects.equals(businessId, that.businessId) && Objects.equals(day, that.day);
        }

        @Override
        public int hashCode() {
            return Objects.hash(businessId, day);
        }
    }
}
