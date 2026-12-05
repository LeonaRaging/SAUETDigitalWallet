package sa.uet.digitalwallet_system.application.port.out;

import sa.uet.digitalwallet_system.application.port.in.TransferCommand;

public interface TransferQueuePort {
    void publish(TransferCommand command);
}
