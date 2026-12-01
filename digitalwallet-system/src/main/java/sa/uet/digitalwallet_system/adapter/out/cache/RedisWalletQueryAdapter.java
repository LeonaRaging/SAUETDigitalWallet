package sa.uet.digitalwallet_system.adapter.out.cache;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import sa.uet.digitalwallet_system.application.port.out.LoadWalletPort;
import sa.uet.digitalwallet_system.application.port.out.WalletQueryPort;
import sa.uet.digitalwallet_system.domain.model.Wallet;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class RedisWalletQueryAdapter implements WalletQueryPort {
    private static final Duration USER_TTL = Duration.ofHours(1);
    private static final Duration WALLET_TTL = Duration.ofSeconds(60);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final LoadWalletPort database;

    @Override
    public Optional<Wallet> findByUserId(Long userId) {
        try {
            String walletId = redis.opsForValue().get(CacheKeys.walletIdOfUser(userId));
            if (walletId != null) {
                String cached = redis.opsForValue().get(CacheKeys.wallet(Long.valueOf(walletId)));
                if (cached != null) {
                    return Optional.of(json.readValue(cached, WalletEntry.class).toDomain()); // cache hit
                }
            }
        } catch (RuntimeException e) {
            log.warn("Redis read failed, using MySQL: {}", e.getMessage());
            return database.loadByUserId(userId);
        }
        Optional<Wallet> wallet = database.loadByUserId(userId);
        wallet.ifPresent(this::store);
        return wallet;
    }

    private void store(Wallet w) {
        try {
            redis.opsForValue().set(CacheKeys.walletIdOfUser(w.getUserId()), w.getId().toString(), USER_TTL);
            redis.opsForValue().set(CacheKeys.wallet(w.getId()), json.writeValueAsString(WalletEntry.from(w)), WALLET_TTL);
        } catch (RuntimeException e) {
            log.warn("Redis write failed: {}", e.getMessage());
        }
    }

    // Stored in Redis, separate from domain Wallet so that domain doesn't depend on jackson
    record WalletEntry(Long id, Long userId, String walletNumber, Long balance, String status,
                       Long version, LocalDateTime createdAt, LocalDateTime updatedAt) {
        static WalletEntry from(Wallet w) {
            return new WalletEntry(w.getId(), w.getUserId(), w.getWalletNumber(), w.getBalance(),
                    w.getStatus(), w.getVersion(), w.getCreatedAt(), w.getUpdatedAt());
        }

        Wallet toDomain() {
            return Wallet.builder().id(id).userId(userId).walletNumber(walletNumber).balance(balance)
                    .status(status).version(version).createdAt(createdAt).updatedAt(updatedAt).build();
        }
    }
}
