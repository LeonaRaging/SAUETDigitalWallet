package sa.uet.digitalwallet_system.adapter.out.bank;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import sa.uet.digitalwallet_system.application.port.out.BankGatewayPort;
import sa.uet.digitalwallet_system.domain.exception.BankUnavailableException;

import java.time.Duration;
import java.util.Map;

public class HttpBankGatewayAdapter implements BankGatewayPort {
    private final RestClient client;

    public HttpBankGatewayAdapter(String baseUrl, Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(500));
        factory.setReadTimeout(readTimeout);
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    @Override
    public void charge(Long linkedBankAccountId, long amount, String reference) {
        call("/charge", linkedBankAccountId, amount, reference);
    }

    @Override
    public void payout(Long linkedBankAccountId, long amount, String reference) {
        call("/payout", linkedBankAccountId, amount, reference);
    }

    private void call(String path, Long linkedBankAccountId, Long amount, String reference) {
        try {
            client.post().uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("linkedBankAccountId", linkedBankAccountId, "amount", amount,
                            "reference", reference))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new BankUnavailableException("Bank unavailable: " + e.getMessage());
        }
    }
}
