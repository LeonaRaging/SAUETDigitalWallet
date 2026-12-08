package sa.uet.digitalwallet_system.application.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import sa.uet.digitalwallet_system.application.port.in.GetTransferStatusUseCase;
import sa.uet.digitalwallet_system.application.port.out.TransferStatusPort;
import sa.uet.digitalwallet_system.domain.exception.TransferNotFoundException;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;

@Service
@RequiredArgsConstructor
public class TransferStatusService implements GetTransferStatusUseCase {

    private final TransferStatusPort statusPort;

    @Override
    public TransferStatus getStatus(String referenceCode, Long walletId) {
        return statusPort.load(referenceCode)
                .filter(s -> s.sourceWalletId().equals(walletId))
                .orElseThrow(() -> new TransferNotFoundException("Transfer not found: " + referenceCode));
    }
}