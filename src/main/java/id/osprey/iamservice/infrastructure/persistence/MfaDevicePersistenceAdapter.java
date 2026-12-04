package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.mfa.MfaDevice;
import id.osprey.iamservice.domain.mfa.MfaRepository;
import id.osprey.iamservice.domain.tenant.TenantContext;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Adapter that implements {@link MfaRepository} using Spring Data JPA.
 *
 * This is the only place that knows MfaDevice is mapped to table
 * mfa_devices. Use cases never see JPA entities.
 */
@Repository
public class MfaDevicePersistenceAdapter implements MfaRepository {

    private final SpringDataMfaRepository repository;

    public MfaDevicePersistenceAdapter(SpringDataMfaRepository repository) {
        this.repository = repository;
    }

    @Override
    public MfaDevice save(MfaDevice device) {
        MfaDeviceJpaEntity entity;
        if (device.getId() == null) {
            entity = new MfaDeviceJpaEntity(
                    null,
                    device.getUserId(),
                    device.getTenantId(),
                    device.getSecretKey(),
                    device.isEnabled(),
                    device.getCreatedAt(),
                    device.getLastVerifiedAt(),
                    device.getBackupCodeHashes());
        } else {
            entity = repository.findById(device.getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "MFA device not found: " + device.getId()));
            entity.applyFrom(device);
        }
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<MfaDevice> findByUserId(Long userId) {
        return repository.findByUserIdAndTenantId(
                userId, TenantContext.getTenantId())
                .map(MfaDeviceJpaEntity::toDomain);
    }

    @Override
    public void deleteByUserId(Long userId) {
        repository.deleteByUserIdAndTenantId(
                userId, TenantContext.getTenantId());
    }
}
