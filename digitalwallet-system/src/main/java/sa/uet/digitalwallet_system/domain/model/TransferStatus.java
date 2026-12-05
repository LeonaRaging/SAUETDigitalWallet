package sa.uet.digitalwallet_system.domain.model;

import java.time.Instant;

public record TransferStatus(String referenceCode, Long sourceWalletId, State state, String reason, Instant submittedAt, Instant finishedAt) {
    public enum State{ PENDING, COMPLETED, REJECTED}

    public static TransferStatus pending(String referenceCode, Long sourceWalletId) {
        return new TransferStatus(referenceCode, sourceWalletId, State.PENDING, null, Instant.now(), null);
    }

    public TransferStatus completed() {
        return new TransferStatus(referenceCode, sourceWalletId, State.COMPLETED, null, submittedAt, Instant.now());
    }

    public TransferStatus rejected(String reason) {
        return new TransferStatus(referenceCode, sourceWalletId, State.REJECTED, reason, submittedAt, Instant.now());
    }
}
