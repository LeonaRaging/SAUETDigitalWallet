package sa.uet.digitalwallet_system.adapter.out.cache;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import sa.uet.digitalwallet_system.application.port.out.LinkedBankQueryPort;
import sa.uet.digitalwallet_system.application.port.out.LoadLinkedBankPort;
import sa.uet.digitalwallet_system.domain.model.LinkedBankAccount;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class RedisLinkedBankQueryAdapter implements LinkedBankQueryPort {
    private static final Duration BANKS_TTL = Duration.ofSeconds(60);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final LoadLinkedBankPort database;

    @Override
    public List<LinkedBankAccount> findActiveByWalletId(Long walletId) {
        String key = CacheKeys.banks(walletId);
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                return Arrays.stream(json.readValue(cached, BankEntry[].class))
                        .map(BankEntry::toDomain)
                        .toList();
            }
        } catch (RuntimeException e) {
            log.warn("Redis read failed for {}, using MySQL: {}", key, e.getMessage());
            return database.loadActiveByWalletId(walletId);
        }
        List<LinkedBankAccount> banks = database.loadActiveByWalletId(walletId);
        store(key, banks);
        return banks;
    }

    private void store(String key, List<LinkedBankAccount> banks) {
        try {
            BankEntry[] entries = banks.stream().map(BankEntry::from).toArray(BankEntry[]::new);
            redis.opsForValue().set(key, json.writeValueAsString(entries), BANKS_TTL);
        } catch (RuntimeException e) {
            log.warn("Redis store failed for {}: {}", key, e.getMessage());
        }
    }

    /** What is stored in Redis. Kept separate from the domain model so the domain does not depend on Jackson. */
    record BankEntry(Long id, Long walletId, String bankCode, String bankName, String accountNumberMasked,
                     String holderName, String status, LocalDateTime linkedAt, LocalDateTime unlinkedAt) {

        static BankEntry from(LinkedBankAccount b) {
            return new BankEntry(b.getId(), b.getWalletId(), b.getBankCode(), b.getBankName(),
                    b.getAccountNumberMasked(), b.getHolderName(), b.getStatus(),
                    b.getLinkedAt(), b.getUnlinkedAt());
        }

        LinkedBankAccount toDomain() {
            return LinkedBankAccount.builder()
                    .id(id).walletId(walletId).bankCode(bankCode).bankName(bankName)
                    .accountNumberMasked(accountNumberMasked).holderName(holderName).status(status)
                    .linkedAt(linkedAt).unlinkedAt(unlinkedAt)
                    .build();
        }
    }
}
