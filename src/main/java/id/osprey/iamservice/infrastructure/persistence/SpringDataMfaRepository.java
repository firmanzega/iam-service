package id.osprey.iamservice.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Spring Data JPA repository for {@link MfaDeviceJpaEntity}.
 *
 * All finder methods are tenant-scoped: {@code tenant_id} is part of the
 * WHERE clause on every query.
 */
@Repository
public interface SpringDataMfaRepository
        extends JpaRepository<MfaDeviceJpaEntity, Long> {

    @Query("""
        SELECT e FROM MfaDeviceJpaEntity e
        WHERE e.userId = :userId AND e.tenantId = :tenantId
    """)
    Optional<MfaDeviceJpaEntity> findByUserIdAndTenantId(
            @Param("userId") Long userId,
            @Param("tenantId") Long tenantId);

    boolean existsByUserIdAndTenantId(Long userId, Long tenantId);

    void deleteByUserIdAndTenantId(Long userId, Long tenantId);
}
