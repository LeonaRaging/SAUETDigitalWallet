package sa.uet.digitalwallet_system.adapter.out.cache;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import sa.uet.digitalwallet_system.application.port.out.LoadWalletPort;
import sa.uet.digitalwallet_system.domain.model.Wallet;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class RedisWalletQueryAdapterTest {
    @Mock StringRedisTemplate redis;
    @Mock ValueOperations<String, String> values;
    @Mock LoadWalletPort database;
    RedisWalletQueryAdapter adapter;

    final Wallet wallet = Wallet.builder().id(10L).userId(1L).walletNumber("WAL10")
            .balance(500L).status("ACTIVE").version(0L).build();

    @BeforeEach
    void setUp() {
        lenient().when(redis.opsForValue()).thenReturn(values);
        adapter = new RedisWalletQueryAdapter(redis, JsonMapper.builder().build(), database);
    }

    @Test
    void miss_readsMySqlAndStoresBothKeys() {
        when(values.get("wallet:user:1")).thenReturn(null);
        when(database.loadByUserId(1L)).thenReturn(Optional.of(wallet));

        assertEquals(500L, adapter.findByUserId(1L).orElseThrow().getBalance());
        verify(values).set(eq("wallet:user:1"), eq("10"), any(Duration.class));
        verify(values).set(eq("wallet:10"), contains("\"balance\":500"), any(Duration.class));
    }

    @Test
    void hit_doesNotTouchMySql() {
        when(values.get("wallet:user:1")).thenReturn("10");
        when(values.get("wallet:10")).thenReturn(
                "{\"id\":10,\"userId\":1,\"walletNumber\":\"WAL10\",\"balance\":500,\"status\":\"ACTIVE\",\"version\":0}");

        assertEquals(500L, adapter.findByUserId(1L).orElseThrow().getBalance());
        verifyNoInteractions(database);
    }

    @Test
    void redisDown_fallsBackToMySql() {
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        when(database.loadByUserId(1L)).thenReturn(Optional.of(wallet));

        assertTrue(adapter.findByUserId(1L).isPresent());
    }
}
