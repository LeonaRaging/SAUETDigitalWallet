package sa.uet.digitalwallet_system.adapter.out.bank;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import sa.uet.digitalwallet_system.application.port.out.BankGatewayPort;

import java.time.Duration;

@Configuration
public class BankConfig {
    @Bean
    BankGatewayPort bankGatewayPort(@Value("${app.bank.base-url}")  String baseUrl) {
        return new HttpBankGatewayAdapter(baseUrl, Duration.ofSeconds(10));
    }
}
