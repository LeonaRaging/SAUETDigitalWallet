package sa.uet.digitalwallet_system.application.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import sa.uet.digitalwallet_system.application.port.in.TransferCommand;
import sa.uet.digitalwallet_system.application.port.out.LoadWalletPort;
import sa.uet.digitalwallet_system.application.port.out.TransferQueuePort;
import sa.uet.digitalwallet_system.application.port.out.TransferStatusPort;
import sa.uet.digitalwallet_system.domain.exception.QueueUnavailableException;
import sa.uet.digitalwallet_system.domain.exception.WalletNotFoundException;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;
import sa.uet.digitalwallet_system.domain.model.TransferStatus.State;
import sa.uet.digitalwallet_system.domain.model.Wallet;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransferSubmissionServiceTest {

    static final String KEY = "3f6c1a2e-8b4d-4e9a-9c7b-5d2e1f0a7b31";

    @Mock LoadWalletPort loadWalletPort;
    @Mock TransferStatusPort statusPort;
    @Mock TransferQueuePort queuePort;
    @InjectMocks TransferSubmissionService service;

    @Test
    void newTransfer_returnsPending_andPublishesOnceWithTheKey() {
        targetExists();
        when(statusPort.createIfAbsent(any())).thenReturn(true);

        TransferStatus status = service.submit(command(KEY));

        assertEquals(KEY, status.referenceCode());
        assertEquals(State.PENDING, status.state());
        assertEquals(10L, status.sourceWalletId());
        assertNotNull(status.submittedAt());
        assertNull(status.finishedAt());

        ArgumentCaptor<TransferCommand> published = ArgumentCaptor.forClass(TransferCommand.class);
        verify(queuePort, times(1)).publish(published.capture());
        assertEquals(KEY, published.getValue().getIdempotencyKey());
        assertEquals(10L, published.getValue().getSourceWalletId());
        assertEquals("WAL20", published.getValue().getTargetWalletNumber());
        assertEquals(250L, published.getValue().getAmount());
        verify(statusPort, never()).save(any());
    }

    @Test
    void noKey_generatesOne_andUsesItForStatusAndMessage() {
        targetExists();
        when(statusPort.createIfAbsent(any())).thenReturn(true);

        TransferStatus status = service.submit(command(null));

        assertNotNull(status.referenceCode());
        ArgumentCaptor<TransferCommand> published = ArgumentCaptor.forClass(TransferCommand.class);
        verify(queuePort).publish(published.capture());
        assertNotNull(published.getValue().getIdempotencyKey());
        assertEquals(status.referenceCode(), published.getValue().getIdempotencyKey());
    }

    @Test
    void keyAlreadySent_returnsCurrentStatus_andDoesNotPublishAgain() {
        targetExists();
        TransferStatus existing = TransferStatus.pending(KEY, 10L).completed();
        when(statusPort.createIfAbsent(any())).thenReturn(false);
        when(statusPort.load(KEY)).thenReturn(Optional.of(existing));

        TransferStatus status = service.submit(command(KEY));

        assertSame(existing, status);
        verifyNoInteractions(queuePort);
        verify(statusPort, never()).save(any());
    }

    @Test
    void missingTarget_throwsWalletNotFound_withoutStatusOrPublish() {
        when(loadWalletPort.loadByWalletNumber("WAL20")).thenReturn(Optional.empty());

        assertThrows(WalletNotFoundException.class, () -> service.submit(command(KEY)));

        verifyNoInteractions(statusPort, queuePort);
    }

    @Test
    void sameWallet_throwsIllegalArgument_withoutStatusOrPublish() {
        when(loadWalletPort.loadByWalletNumber("WAL20")).thenReturn(Optional.of(wallet(10L)));

        assertThrows(IllegalArgumentException.class, () -> service.submit(command(KEY)));

        verifyNoInteractions(statusPort, queuePort);
    }

    @Test
    void publishFails_savesRejected_andThrowsQueueUnavailable() {
        targetExists();
        when(statusPort.createIfAbsent(any())).thenReturn(true);
        doThrow(new QueueUnavailableException("Transfer queue rejected the message"))
                .when(queuePort).publish(any());

        assertThrows(QueueUnavailableException.class, () -> service.submit(command(KEY)));

        ArgumentCaptor<TransferStatus> saved = ArgumentCaptor.forClass(TransferStatus.class);
        verify(statusPort).save(saved.capture());
        assertEquals(KEY, saved.getValue().referenceCode());
        assertEquals(State.REJECTED, saved.getValue().state());
        assertEquals("Queue unavailable", saved.getValue().reason());
        assertNotNull(saved.getValue().finishedAt());
    }

    private void targetExists() {
        when(loadWalletPort.loadByWalletNumber("WAL20")).thenReturn(Optional.of(wallet(20L)));
    }

    private static TransferCommand command(String key) {
        return new TransferCommand(10L, "WAL20", 250L, "coffee", key);
    }

    private static Wallet wallet(Long id) {
        return Wallet.builder().id(id).walletNumber("WAL" + id).balance(500L).status("ACTIVE").build();
    }
}
