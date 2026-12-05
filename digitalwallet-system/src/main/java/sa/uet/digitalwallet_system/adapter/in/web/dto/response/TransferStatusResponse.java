package sa.uet.digitalwallet_system.adapter.in.web.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TransferStatusResponse {
    private String referenceCode;
    private String state;
    private String reason;
    private Instant submittedAt;
    private Instant finishedAt;

    public static TransferStatusResponse fromDomain(TransferStatus s) {
        return new TransferStatusResponse(s.referenceCode(), s.state().name(), s.reason(), s.submittedAt(), s.finishedAt());
    }
}
