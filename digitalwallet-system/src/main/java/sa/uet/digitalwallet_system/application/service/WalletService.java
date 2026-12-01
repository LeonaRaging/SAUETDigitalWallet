package sa.uet.digitalwallet_system.application.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import sa.uet.digitalwallet_system.application.port.in.GetWalletUseCase;
import sa.uet.digitalwallet_system.application.port.out.WalletQueryPort;
import sa.uet.digitalwallet_system.domain.exception.WalletNotFoundException;
import sa.uet.digitalwallet_system.domain.model.Wallet;

@Service
@RequiredArgsConstructor
public class WalletService implements GetWalletUseCase {

    private final WalletQueryPort walletQueryPort;

    @Override
    public Wallet getWallet(Long userId) {
        return walletQueryPort.findByUserId(userId)
                .orElseThrow(WalletNotFoundException::new);
    }
}
