package sa.uet.digitalwallet_system.adapter.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import sa.uet.digitalwallet_system.application.port.in.TransferCommand;
import sa.uet.digitalwallet_system.application.port.out.TransferQueuePort;
import sa.uet.digitalwallet_system.domain.exception.QueueUnavailableException;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Publishes a transfer into RabbitMQ and waits for the broker to confirm it.
 * Once this returns, the transfer is in the queue; otherwise QueueUnavailableException.
 */
@Component
@RequiredArgsConstructor
public class RabbitTransferQueueAdapter implements TransferQueuePort {

    private static final long CONFIRM_TIMEOUT_SECONDS = 2;

    private final RabbitTemplate rabbit;

    @Override
    public void publish(TransferCommand c) {
        CorrelationData confirm = new CorrelationData(c.getIdempotencyKey());
        // Every transfer of one wallet goes to the same queue -> processed in the order it was sent
        rabbit.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.routingKey(c.getSourceWalletId()),
                new TransferMessage(c.getSourceWalletId(), c.getTargetWalletNumber(), c.getAmount(),
                        c.getDescription(), c.getIdempotencyKey()),
                confirm);
        try {
            // convertAndSend returns before the broker has accepted the message: wait for its ack (usually a few ms)
            CorrelationData.Confirm result = confirm.getFuture().get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!result.ack()) {
                // nack: queue full (reject-publish overflow) or a broker-side error
                throw new QueueUnavailableException("Transfer queue rejected the message: " + result.reason());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new QueueUnavailableException("Interrupted while waiting for the transfer queue");
        } catch (ExecutionException | TimeoutException e) {
            throw new QueueUnavailableException("Transfer queue did not confirm the message");
        }
    }
}
