package sa.uet.digitalwallet_system.adapter.out.status;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import sa.uet.digitalwallet_system.application.port.out.TransferStatusPort;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class RedisTransferStatusAdapter implements TransferStatusPort {

    private static final Duration TTL = Duration.ofHours(24);

    private final StringRedisTemplate redis;
    private final JsonMapper json;

    private static String key(String referenceCode) {
        return "transfer:" + referenceCode;
    }

    @Override
    public boolean createIfAbsent(TransferStatus status) {
        Boolean created = redis.opsForValue().setIfAbsent(
                key(status.referenceCode()),
                json.writeValueAsString(status),
                TTL
        );
        return Boolean.TRUE.equals(created);
    }

    @Override
    public Optional<TransferStatus> load(String referenceCode) {
        String value = redis.opsForValue().get(key(referenceCode));
        return value == null ? Optional.empty() : Optional.of(json.readValue(value, TransferStatus.class));
    }

    @Override
    public void save(TransferStatus status) {
        redis.opsForValue().set(key(status.referenceCode()), json.writeValueAsString(status), TTL);
    }
}