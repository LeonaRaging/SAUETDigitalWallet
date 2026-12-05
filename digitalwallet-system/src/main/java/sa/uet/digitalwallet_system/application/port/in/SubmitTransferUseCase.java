package sa.uet.digitalwallet_system.application.port.in;

import sa.uet.digitalwallet_system.domain.model.TransferStatus;

public interface SubmitTransferUseCase {
    TransferStatus submit(TransferCommand command);
}
