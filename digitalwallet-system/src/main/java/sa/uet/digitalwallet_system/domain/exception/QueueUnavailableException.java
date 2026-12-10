package sa.uet.digitalwallet_system.domain.exception;

public class QueueUnavailableException extends RuntimeException {
    public QueueUnavailableException(String message) {
        super(message);
    }
}
