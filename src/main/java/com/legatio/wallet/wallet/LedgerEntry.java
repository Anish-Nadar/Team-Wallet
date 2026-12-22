package com.legatio.wallet.wallet;

import com.legatio.wallet.business.Business;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @Column(name = "id", nullable = false, length = 64)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 16)
    private LedgerEntryType type;

    @Column(name = "amount", nullable = false)
    private long amount;

    @Column(name = "memo", length = 140)
    private String memo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "refund_of")
    private LedgerEntry refundOf;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "day", nullable = false, length = 10)
    private String day;

    @Column(name = "seq", nullable = false)
    private int seq;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "previous_digest", nullable = false, length = 64)
    private String previousDigest;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "digest", nullable = false, length = 64)
    private String digest;

    protected LedgerEntry() {
        // Required by JPA
    }

    public LedgerEntry(
            String id,
            Business business,
            LedgerEntryType type,
            long amount,
            String memo,
            LedgerEntry refundOf,
            Instant createdAt,
            String day,
            int seq,
            String previousDigest,
            String digest
    ) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.business = Objects.requireNonNull(business, "business must not be null");
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.amount = amount;
        this.memo = memo;
        this.refundOf = refundOf;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.day = Objects.requireNonNull(day, "day must not be null");
        this.seq = seq;
        this.previousDigest = Objects.requireNonNull(previousDigest, "previousDigest must not be null");
        this.digest = Objects.requireNonNull(digest, "digest must not be null");
    }

    public static String newId() {
        return "ent_" + UUID.randomUUID();
    }

    public String getId() {
        return id;
    }

    public Business getBusiness() {
        return business;
    }

    public String getBusinessId() {
        return business.getId();
    }

    public LedgerEntryType getType() {
        return type;
    }

    public long getAmount() {
        return amount;
    }

    public String getMemo() {
        return memo;
    }

    public LedgerEntry getRefundOf() {
        return refundOf;
    }

    public String getRefundOfId() {
        return refundOf == null ? null : refundOf.getId();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getDay() {
        return day;
    }

    public int getSeq() {
        return seq;
    }

    public String getPreviousDigest() {
        return previousDigest;
    }

    public String getDigest() {
        return digest;
    }
}
