package sa.uet.digitalwallet_system.adapter.out.bank;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import sa.uet.digitalwallet_system.application.port.out.BankGatewayPort;
import sa.uet.digitalwallet_system.domain.exception.BankUnavailableException;

public class ResilientBankGatewayAdapter implements BankGatewayPort {
    private final BankGatewayPort delegate;
    private final CircuitBreaker breaker;

    public ResilientBankGatewayAdapter(BankGatewayPort delegate, CircuitBreaker breaker) {
        this.delegate = delegate;
        this.breaker = breaker;
    }

    @Override
    public void charge(Long linkedBankAccountId, long amount, String reference) {
        run(() -> delegate.charge(linkedBankAccountId, amount, reference));
    }

    @Override
    public void payout(Long linkedBankAccountId, long amount, String reference) {
        run(() -> delegate.payout(linkedBankAccountId, amount, reference));
    }

    private void run(Runnable call) {
        try {
            breaker.executeRunnable(call);
        } catch (CallNotPermittedException e) {
            throw new BankUnavailableException(("Bank circuit is open"));
        }
    }
}
