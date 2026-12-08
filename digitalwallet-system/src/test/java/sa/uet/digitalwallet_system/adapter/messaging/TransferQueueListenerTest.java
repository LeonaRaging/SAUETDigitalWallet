package sa.uet.digitalwallet_system.adapter.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import sa.uet.digitalwallet_system.application.port.in.TransferCommand;
import sa.uet.digitalwallet_system.application.port.in.TransferUseCase;
import sa.uet.digitalwallet_system.application.port.out.TransferStatusPort;
import sa.uet.digitalwallet_system.domain.exception.InsufficientBalanceException;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class TransferQueueListenerTest {
    private final TransferUseCase transferUseCase = mock(TransferUseCase.class);
    private final TransferStatusPort statusPort = mock(TransferStatusPort.class);
    private final TransferQueueListener listener = new TransferQueueListener(transferUseCase, statusPort);
    private final TransferMessage msg = new TransferMessage(1L, "WAL2", 100L, "test", "key-1");

    @BeforeEach
    void pendingInRedis() {
        when(statusPort.load("key-1")).thenReturn(Optional.of(TransferStatus.pending("key-1", 1L)));
    }

    private TransferStatus savedStatus() {
        ArgumentCaptor<TransferStatus> saved = ArgumentCaptor.forClass(TransferStatus.class);
        verify(statusPort).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void successSavesCompletedWithSameKey() {
        listener.handle(msg);

        ArgumentCaptor<TransferCommand> cmd = ArgumentCaptor.forClass(TransferCommand.class);
        verify(transferUseCase).transfer(cmd.capture());
        assertEquals("key-1", cmd.getValue().getIdempotencyKey());   // I1 depends on this key

        TransferStatus s = savedStatus();
        assertEquals(TransferStatus.State.COMPLETED, s.state());
        assertNotNull(s.finishedAt());
    }

    @Test
    void businessErrorSavesRejectedAndDoesNotThrow() {
        when(transferUseCase.transfer(any())).thenThrow(new InsufficientBalanceException());

        assertDoesNotThrow(() -> listener.handle(msg));   // no throw = message acked, not retried

        TransferStatus s = savedStatus();
        assertEquals(TransferStatus.State.REJECTED, s.state());
        assertEquals("Insufficient balance", s.reason());
    }

    @Test
    void infrastructureErrorIsRethrownSoSpringRetries() {
        when(transferUseCase.transfer(any())).thenThrow(new RuntimeException("db down"));

        assertThrows(RuntimeException.class, () -> listener.handle(msg));
        verify(statusPort, never()).save(any());
    }

    @Test
    void missingStatusInRedisStillCompletes() {
        when(statusPort.load("key-1")).thenReturn(Optional.empty());   // e.g. the 24 h TTL expired

        listener.handle(msg);

        TransferStatus s = savedStatus();
        assertEquals(TransferStatus.State.COMPLETED, s.state());
        assertEquals(1L, s.sourceWalletId());
    }
}
