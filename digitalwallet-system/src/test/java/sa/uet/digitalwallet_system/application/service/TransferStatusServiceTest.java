package sa.uet.digitalwallet_system.application.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import sa.uet.digitalwallet_system.application.port.out.TransferStatusPort;
import sa.uet.digitalwallet_system.domain.exception.TransferNotFoundException;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferStatusServiceTest {

    @Mock
    private TransferStatusPort statusPort;

    @InjectMocks
    private TransferStatusService service;

    @Test
    void returnsStatusWhenOwnedByWallet() {
        TransferStatus status = TransferStatus.pending("ref-1", 10L);
        when(statusPort.load("ref-1")).thenReturn(Optional.of(status));

        TransferStatus result = service.getStatus("ref-1", 10L);

        assertEquals("ref-1", result.referenceCode());
        assertEquals(TransferStatus.State.PENDING, result.state());
    }

    @Test
    void throwsNotFoundWhenOwnedByAnotherWallet() {
        TransferStatus status = TransferStatus.pending("ref-1", 99L);
        when(statusPort.load("ref-1")).thenReturn(Optional.of(status));

        assertThrows(TransferNotFoundException.class, () -> service.getStatus("ref-1", 10L));
    }

    @Test
    void throwsNotFoundWhenMissingInRedis() {
        when(statusPort.load("ref-404")).thenReturn(Optional.empty());

        assertThrows(TransferNotFoundException.class, () -> service.getStatus("ref-404", 10L));
    }
}