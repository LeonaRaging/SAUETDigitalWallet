package sa.uet.digitalwallet_system.application.port.out;

import sa.uet.digitalwallet_system.domain.model.LinkedBankAccount;

import java.util.List;

public interface LinkedBankQueryPort {
    List<LinkedBankAccount> findActiveByWalletId(Long walletId);
}
