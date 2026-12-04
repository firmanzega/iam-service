package id.osprey.iamservice.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link RevokedAccessTokenJpaEntity}.
 *
 * All finder methods are tenant-scoped: {@code tenant_id} is part of the
 * WHERE clause on every query.
 */
@Repository
public interface SpringDataRevokedAccessTokenRepository
        extends JpaRepository<RevokedAccessTokenJpaEntity, String> {

    @Query("""
        SELECT e FROM RevokedAccessTokenJpaEntity e
        WHERE e.jti = :jti AND e.tenantId = :tenantId
    """)
    Optional<RevokedAccessTokenJpaEntity> findByJtiAndTenantId(
            @Param("jti") String jti,
            @Param("tenantId") Long tenantId);

    void deleteByTenantIdAndExpiresAtBefore(Long tenantId, Instant before);
}
