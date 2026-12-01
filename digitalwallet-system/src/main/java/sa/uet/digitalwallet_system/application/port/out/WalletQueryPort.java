package sa.uet.digitalwallet_system.application.port.out;

import sa.uet.digitalwallet_system.domain.model.Wallet;

import java.util.Optional;

public interface WalletQueryPort {
    Optional<Wallet> findByUserId(Long userId);
}
