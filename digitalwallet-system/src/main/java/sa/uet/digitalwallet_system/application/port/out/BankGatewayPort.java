package sa.uet.digitalwallet_system.application.port.out;

public interface BankGatewayPort {
    void charge(Long linkedBankAccountId, long amount, String reference);
    void payout(Long linkedBankAccountId, long amount, String reference);
}
