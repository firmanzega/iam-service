package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.audit.AuditChainEntry;
import id.osprey.iamservice.domain.audit.AuditLog;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Entitas JPA untuk tabel audit_logs.
 */
@Entity
@Table(name = "audit_logs")
public class AuditLogJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "action", nullable = false, length = 50)
    private String action;

    @Column(name = "target_user_id")
    private Long targetUserId;

    @Column(columnDefinition = "text")
    private String details;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // Kedua kolom ini diisi trigger database. insertable dan updatable
    // dimatikan supaya Hibernate tidak ikut menulis null dan menimpa hasil
    // perhitungan trigger.
    @Column(name = "prev_hash", insertable = false, updatable = false)
    private String prevHash;

    @Column(name = "entry_hash", nullable = false, insertable = false, updatable = false)
    private String entryHash;

    // Kolom ini diisi oleh aplikasi lewat MDC requestId, dan oleh trigger
    // database saat insert. insertable = true karena aplikasi menulis nilai
    // sendiri (tidak hanya trigger).
    @Column(name = "request_id")
    private String requestId;

    protected AuditLogJpaEntity() {
    }

    public AuditLogJpaEntity(Long actorUserId, Long tenantId, String action, Long targetUserId,
                             String details) {
        this(actorUserId, tenantId, action, targetUserId, details, null);
    }

    public AuditLogJpaEntity(Long actorUserId, Long tenantId, String action, Long targetUserId,
                             String details, String requestId) {
        this.actorUserId = actorUserId;
        this.tenantId = tenantId;
        this.action = action;
        this.targetUserId = targetUserId;
        this.details = details;
        this.requestId = requestId;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    /**
     * Mengubah entitas database menjadi objek domain.
     */
    public AuditLog toDomain() {
        return new AuditLog(id, tenantId, actorUserId, action, targetUserId, details, createdAt, requestId);
    }

    /**
     * Mengubah entitas menjadi mata rantai untuk pemeriksaan keutuhan.
     */
    public AuditChainEntry toChainEntry() {
        return new AuditChainEntry(
                id, actorUserId, action, targetUserId, details, createdAt,
                prevHash, entryHash, requestId);
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public Long getId() {
        return id;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    public Long getActorUserId() {
        return actorUserId;
    }

    public String getAction() {
        return action;
    }

    public Long getTargetUserId() {
        return targetUserId;
    }

    public String getDetails() {
        return details;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
