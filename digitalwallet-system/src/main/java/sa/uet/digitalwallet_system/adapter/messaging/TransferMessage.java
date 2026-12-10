package sa.uet.digitalwallet_system.adapter.messaging;

public record TransferMessage(Long sourceWalletId, String targetWalletNumber, Long amount, String description, String idempotencyKey) {
}
