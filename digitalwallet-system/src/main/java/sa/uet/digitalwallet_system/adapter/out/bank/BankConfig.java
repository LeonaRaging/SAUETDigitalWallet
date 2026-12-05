package sa.uet.digitalwallet_system.adapter.out.bank;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import sa.uet.digitalwallet_system.application.port.out.BankGatewayPort;

import java.time.Duration;

@Slf4j
@Configuration
public class BankConfig {
    @Bean
    BankGatewayPort bankGatewayPort(@Value("${app.bank.base-url}")  String baseUrl,
                                    @Value("${app.bank.resilience-enabled}") boolean resilient) {
        if (!resilient) {
            return new HttpBankGatewayAdapter(baseUrl, Duration.ofSeconds(10));
        }
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowSize(20)
                .minimumNumberOfCalls(10)
                .failureRateThreshold(50)
                .slowCallDurationThreshold(Duration.ofMillis(500))
                .slowCallRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(5))
                .permittedNumberOfCallsInHalfOpenState(3)
                .build();
        CircuitBreaker breaker = CircuitBreaker.of("bank", config);
        breaker.getEventPublisher().onStateTransition(
                e -> log.info("Bank circuit breaker: {}", e.getStateTransition())
        );
        return new ResilientBankGatewayAdapter(
                new HttpBankGatewayAdapter(baseUrl, Duration.ofSeconds(1)),
                breaker
        );
    }
}
