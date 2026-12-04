package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.auth.RevokedAccessToken;
import id.osprey.iamservice.domain.auth.RevokedAccessTokenRepository;
import id.osprey.iamservice.domain.tenant.TenantContext;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

/**
 * Adapter that implements {@link RevokedAccessTokenRepository} using Spring
 * Data JPA.
 *
 * This is the only place that knows RevokedAccessToken is mapped to table
 * revoked_access_tokens. Use cases never see JPA entities.
 */
@Repository
public class RevokedAccessTokenPersistenceAdapter
        implements RevokedAccessTokenRepository {

    private final SpringDataRevokedAccessTokenRepository repository;

    public RevokedAccessTokenPersistenceAdapter(
            SpringDataRevokedAccessTokenRepository repository) {
        this.repository = repository;
    }

    @Override
    public RevokedAccessToken save(RevokedAccessToken entry) {
        RevokedAccessTokenJpaEntity entity;
        if (entry.getJti() == null) {
            throw new IllegalArgumentException("jti must not be null");
        }
        entity = repository.findByJtiAndTenantId(
                entry.getJti(), TenantContext.getTenantId())
                .map(existing -> {
                    existing.applyFrom(entry);
                    return existing;
                })
                .orElseGet(() -> new RevokedAccessTokenJpaEntity(
                        entry.getJti(),
                        entry.getUserId(),
                        entry.getTenantId(),
                        entry.getExpiresAt(),
                        entry.getCreatedAt()));
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<RevokedAccessToken> findByJti(String jti) {
        return repository.findByJtiAndTenantId(
                jti, TenantContext.getTenantId())
                .map(RevokedAccessTokenJpaEntity::toDomain);
    }

    @Override
    public void revokeAllForUser(Long userId) {
        // Mark all tokens of the user as revoked with a special jti.
        // The RevokedAccessTokenFilter checks for both specific jti and
        // the "all:user:{userId}" entry.
        String allJti = "all:user:" + userId;
        Long tenantId = TenantContext.getTenantId();
        Instant farFuture = Instant.now().plusSeconds(365L * 24 * 3600L); // 1 year

        var existing = repository.findByJtiAndTenantId(allJti, tenantId);
        if (existing.isEmpty()) {
            RevokedAccessTokenJpaEntity entity = new RevokedAccessTokenJpaEntity(
                    allJti, userId, tenantId, farFuture, Instant.now());
            repository.save(entity);
        }
    }

    @Override
    public void deleteExpired(Instant before) {
        repository.deleteByTenantIdAndExpiresAtBefore(
                TenantContext.getTenantId(), before);
    }
}
