package sa.uet.digitalwallet_system.adapter.out.cache;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReadCacheEvictor {
    private final StringRedisTemplate redis;

    public void evictWallet(Long walletId) {
        deleteAfterCommit(CacheKeys.wallet(walletId));
    }

    public void evictBanks(Long walletId) {
        deleteAfterCommit(CacheKeys.banks(walletId));
    }

    private void deleteAfterCommit(String key) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            delete(key);
                        }
                    }
            );
        } else {
            delete(key);
        }
    }

    private void delete(String key) {
        try {
            redis.delete(key);
        } catch (RuntimeException e) {
            log.warn("Redis delete failed for {} (TTL will expire it): {}", key, e.getMessage());
        }
    }
}

