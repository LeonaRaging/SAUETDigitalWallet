package sa.uet.digitalwallet_system.adapter.out.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import sa.uet.digitalwallet_system.adapter.out.persistence.entity.WalletJpaEntity;
import sa.uet.digitalwallet_system.adapter.out.persistence.mapper.WalletMapper;
import sa.uet.digitalwallet_system.adapter.out.persistence.repository.WalletRepository;
import sa.uet.digitalwallet_system.application.port.out.LoadWalletPort;
import sa.uet.digitalwallet_system.application.port.out.SaveWalletPort;
import sa.uet.digitalwallet_system.adapter.out.cache.ReadCacheEvictor;
import sa.uet.digitalwallet_system.domain.model.Wallet;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class WalletPersistenceAdapter implements LoadWalletPort, SaveWalletPort {

    private final WalletRepository walletRepository;
    private final WalletMapper walletMapper;
    private final ReadCacheEvictor evictor;

    @Override
    public Optional<Wallet> loadByUserId(Long userId) {
        return walletRepository.findByUserId(userId)
                .map(walletMapper::toDomain);
    }

    @Override
    public Optional<Wallet> loadByWalletNumber(String walletNumber) {
        return walletRepository.findByWalletNumber(walletNumber)
                .map(walletMapper::toDomain);
    }

    @Override
    public Optional<Wallet> loadById(Long id) {
        return walletRepository.findById(id)
                .map(walletMapper::toDomain);
    }

    @Override
    public Wallet save(Wallet wallet) {
        WalletJpaEntity entity = walletMapper.toEntity(wallet);
        WalletJpaEntity saved = walletRepository.save(entity);
        evictor.evictWallet(saved.getId());
        return walletMapper.toDomain(saved);
    }

    @Override
    public boolean debitIfSufficient(Long walletId, Long amount) {
        boolean done = walletRepository.debitIfSufficient(walletId, amount) == 1;
        if (done) evictor.evictWallet(walletId);
        return done;
    }

    @Override
    public boolean credit(Long walletId, Long amount) {
        boolean done = walletRepository.credit(walletId, amount) == 1;
        if (done) evictor.evictWallet(walletId);
        return done;
    }
}
