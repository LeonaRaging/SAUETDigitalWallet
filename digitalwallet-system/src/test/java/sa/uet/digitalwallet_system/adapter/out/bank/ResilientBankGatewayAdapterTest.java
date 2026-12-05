package sa.uet.digitalwallet_system.adapter.out.bank;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sa.uet.digitalwallet_system.application.port.out.BankGatewayPort;
import sa.uet.digitalwallet_system.domain.exception.BankUnavailableException;

import java.time.Duration;

import static io.github.resilience4j.circuitbreaker.CircuitBreaker.State.CLOSED;
import static io.github.resilience4j.circuitbreaker.CircuitBreaker.State.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

public class ResilientBankGatewayAdapterTest {
    private final BankGatewayPort delegate = mock(BankGatewayPort.class);
    private CircuitBreaker breaker;
    private ResilientBankGatewayAdapter adapter;

    @BeforeEach
    void setUp() {
        breaker = CircuitBreaker.of("test", CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMinutes(1))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build());
        adapter = new ResilientBankGatewayAdapter(delegate, breaker);
    }

    @Test
    void healthyPassesThrough() {
        adapter.charge(1L, 100, "k1");
        verify(delegate).charge(1L, 100, "k1");
        assertEquals(CLOSED, breaker.getState());
    }

    @Test
    void opensAfterFailureAndStopsCallingBank() {
        doThrow(new BankUnavailableException("down")).when(delegate).charge(any(), anyLong(), any());

        for (int i = 0; i < 4; i++) {
            assertThrows(BankUnavailableException.class, () -> adapter.charge(1L, 100, "k1"));
        }
        assertEquals(OPEN, breaker.getState());
        assertThrows(BankUnavailableException.class, () -> adapter.charge(1L, 100, "k1"));
        verify(delegate, times(4)).charge(any(), anyLong(), any());
    }

    @Test
    void openBreakerAlsoBlocksPayout() {
        doThrow(new BankUnavailableException("down")).when(delegate).charge(any(), anyLong(), any());
        for (int i = 0; i < 4; i++) {
            assertThrows(BankUnavailableException.class, () -> adapter.charge(1L, 100, "k"));
        }

        assertThrows(BankUnavailableException.class, () -> adapter.payout(1L, 100, "k"));
        verify(delegate, never()).payout(any(), anyLong(), any());
    }

    @Test
    void closesAgainWhenBankRecovers() {
        breaker.transitionToOpenState();
        breaker.transitionToHalfOpenState();

        adapter.charge(1L, 100, "k1");
        adapter.charge(1L, 100, "k2");

        assertEquals(CLOSED, breaker.getState());
    }
}
