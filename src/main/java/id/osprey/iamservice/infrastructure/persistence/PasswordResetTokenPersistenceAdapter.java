package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.auth.PasswordResetToken;
import id.osprey.iamservice.domain.auth.PasswordResetTokenRepository;
import id.osprey.iamservice.domain.tenant.TenantContext;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

/**
 * Adapter that implements {@link PasswordResetTokenRepository} using Spring
 * Data JPA.
 *
 * This is the only place that knows PasswordResetToken is mapped to table
 * password_reset_tokens. Use cases never see JPA entities.
 */
@Repository
public class PasswordResetTokenPersistenceAdapter
        implements PasswordResetTokenRepository {

    private final SpringDataPasswordResetTokenRepository repository;

    public PasswordResetTokenPersistenceAdapter(
            SpringDataPasswordResetTokenRepository repository) {
        this.repository = repository;
    }

    @Override
    public PasswordResetToken save(PasswordResetToken token) {
        PasswordResetTokenJpaEntity entity;
        if (token.getId() == null) {
            entity = new PasswordResetTokenJpaEntity(
                    null,
                    token.getToken(),
                    token.getUserId(),
                    token.getTenantId(),
                    token.getExpiresAt(),
                    token.getUsedAt());
        } else {
            entity = repository.findById(token.getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Password reset token not found: " + token.getId()));
            entity.applyFrom(token);
        }
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<PasswordResetToken> findByToken(String token) {
        return repository.findByTokenAndTenantId(
                token, TenantContext.getTenantId())
                .map(PasswordResetTokenJpaEntity::toDomain);
    }

    @Override
    public void deleteExpired(Instant before) {
        repository.deleteByTenantIdAndExpiresAtBefore(
                TenantContext.getTenantId(), before);
    }
}
