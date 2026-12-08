package sa.uet.digitalwallet_system.adapter.messaging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import sa.uet.digitalwallet_system.application.port.in.TransferCommand;
import sa.uet.digitalwallet_system.application.port.in.TransferUseCase;
import sa.uet.digitalwallet_system.application.port.out.TransferStatusPort;
import sa.uet.digitalwallet_system.domain.exception.IdempotencyKeyReusedException;
import sa.uet.digitalwallet_system.domain.exception.InsufficientBalanceException;
import sa.uet.digitalwallet_system.domain.exception.WalletNotActiveException;
import sa.uet.digitalwallet_system.domain.exception.WalletNotFoundException;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;

@Slf4j
@Component
@RequiredArgsConstructor
public class TransferQueueListener {
    private final TransferUseCase transferUseCase;
    private final TransferStatusPort statusPort;

    @RabbitListener(queues = "transfers.0", concurrency = "1", autoStartup = "${app.transfer.async}")
    @RabbitListener(queues = "transfers.1", concurrency = "1", autoStartup = "${app.transfer.async}")
    @RabbitListener(queues = "transfers.2", concurrency = "1", autoStartup = "${app.transfer.async}")
    @RabbitListener(queues = "transfers.3", concurrency = "1", autoStartup = "${app.transfer.async}")
    public void handle(TransferMessage m) {
        TransferStatus status = statusPort.load(m.idempotencyKey())
                .orElseGet(() -> TransferStatus.pending(m.idempotencyKey(), m.sourceWalletId()));
        try {
            transferUseCase.transfer(new TransferCommand(m.sourceWalletId(), m.targetWalletNumber(), m.amount(),
                    m.description(), m.idempotencyKey()));
            statusPort.save(status.completed());
        } catch (InsufficientBalanceException | WalletNotFoundException | WalletNotActiveException |
                IdempotencyKeyReusedException | IllegalArgumentException e) {
            statusPort.save(status.rejected(e.getMessage()));
        }
    }
}
