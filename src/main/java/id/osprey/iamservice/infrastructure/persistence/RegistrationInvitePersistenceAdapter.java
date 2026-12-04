package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.auth.RegistrationInvite;
import id.osprey.iamservice.domain.auth.RegistrationInviteRepository;
import id.osprey.iamservice.domain.tenant.TenantContext;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

/**
 * Adapter that implements {@link RegistrationInviteRepository} using Spring
 * Data JPA.
 *
 * This is the only place that knows RegistrationInvite is mapped to table
 * registration_invites. Use cases never see JPA entities.
 */
@Repository
public class RegistrationInvitePersistenceAdapter
        implements RegistrationInviteRepository {

    private final SpringDataRegistrationInviteRepository repository;

    public RegistrationInvitePersistenceAdapter(
            SpringDataRegistrationInviteRepository repository) {
        this.repository = repository;
    }

    @Override
    public RegistrationInvite save(RegistrationInvite invite) {
        RegistrationInviteJpaEntity entity;
        if (invite.getId() == null) {
            entity = new RegistrationInviteJpaEntity(
                    null,
                    invite.getToken(),
                    invite.getEmail(),
                    invite.getPasswordHash(),
                    invite.getTenantId(),
                    invite.getExpiresAt(),
                    invite.getUsedAt());
        } else {
            entity = repository.findById(invite.getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Registration invite not found: " + invite.getId()));
            entity.applyFrom(invite);
        }
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<RegistrationInvite> findByToken(String token) {
        return repository.findByTokenAndTenantId(
                token, TenantContext.getTenantId())
                .map(RegistrationInviteJpaEntity::toDomain);
    }

    @Override
    public void deleteExpired(Instant before) {
        repository.deleteByTenantIdAndExpiresAtBefore(
                TenantContext.getTenantId(), before);
    }
}
