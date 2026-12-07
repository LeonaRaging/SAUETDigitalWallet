package sa.uet.digitalwallet_system.application.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import sa.uet.digitalwallet_system.application.port.in.SubmitTransferUseCase;
import sa.uet.digitalwallet_system.application.port.in.TransferCommand;
import sa.uet.digitalwallet_system.application.port.out.LoadWalletPort;
import sa.uet.digitalwallet_system.application.port.out.TransferQueuePort;
import sa.uet.digitalwallet_system.application.port.out.TransferStatusPort;
import sa.uet.digitalwallet_system.domain.exception.QueueUnavailableException;
import sa.uet.digitalwallet_system.domain.exception.WalletNotFoundException;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;
import sa.uet.digitalwallet_system.domain.model.Wallet;

import java.util.UUID;

/**
 * Accepts a transfer into the queue (I5). Only cheap checks run here; the balance
 * check and the debit are done later by the consumer through TransferUseCase.
 */
@Service
@RequiredArgsConstructor
public class TransferSubmissionService implements SubmitTransferUseCase {

    private final LoadWalletPort loadWalletPort;
    private final TransferStatusPort statusPort;
    private final TransferQueuePort queuePort;

    @Override
    public TransferStatus submit(TransferCommand command) {
        // Every queued transfer needs a key: it is also the referenceCode used to look up its status
        String key = command.getIdempotencyKey() != null
                ? command.getIdempotencyKey()
                : UUID.randomUUID().toString();

        // Cheap checks now, so obvious mistakes get 404/400 right away instead of REJECTED later
        Wallet target = loadWalletPort.loadByWalletNumber(command.getTargetWalletNumber())
                .orElseThrow(() -> new WalletNotFoundException(
                        "Target wallet not found: " + command.getTargetWalletNumber()));
        if (target.getId().equals(command.getSourceWalletId())) {
            throw new IllegalArgumentException("Cannot transfer to the same wallet");
        }

        TransferStatus pending = TransferStatus.pending(key, command.getSourceWalletId());
        if (!statusPort.createIfAbsent(pending)) {
            // Same key sent again: return the current status and do NOT queue it a second time (I1 at the API)
            return statusPort.load(key).orElse(pending);
        }

        try {
            queuePort.publish(new TransferCommand(command.getSourceWalletId(), command.getTargetWalletNumber(),
                    command.getAmount(), command.getDescription(), key));
        } catch (RuntimeException e) {
            // Could not enqueue: do not leave the transfer stuck in PENDING
            statusPort.save(pending.rejected("Queue unavailable"));
            throw new QueueUnavailableException("Transfer queue unavailable");
        }
        return pending;
    }
}
