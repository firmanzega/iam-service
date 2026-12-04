package id.osprey.iamservice.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link RegistrationInviteJpaEntity}.
 *
 * All finder methods are tenant-scoped: {@code tenant_id} is part of the
 * WHERE clause on every query.
 */
@Repository
public interface SpringDataRegistrationInviteRepository
        extends JpaRepository<RegistrationInviteJpaEntity, Long> {

    @Query("""
        SELECT e FROM RegistrationInviteJpaEntity e
        WHERE e.token = :token AND e.tenantId = :tenantId
    """)
    Optional<RegistrationInviteJpaEntity> findByTokenAndTenantId(
            @Param("token") String token,
            @Param("tenantId") Long tenantId);

    boolean existsByTokenAndTenantId(String token, Long tenantId);

    void deleteByTenantIdAndExpiresAtBefore(Long tenantId, Instant before);
}
