package sa.uet.digitalwallet_system.application.port.out;

import sa.uet.digitalwallet_system.domain.model.TransferStatus;

import java.util.Optional;

public interface TransferStatusPort {
    boolean createIfAbsent(TransferStatus status);
    Optional<TransferStatus> load(String referenceCode);
    void save(TransferStatus status);
}
