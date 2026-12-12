package com.komoxyz.hub.geofence.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * {@link FenceStateStore} 的 Redis 实现：{@code fence:state:{provider_id}} Hash。
 *
 * <p>CAS 用 Lua 脚本而不是 {@code WATCH/MULTI}：脚本在 Redis 单线程里执行，
 * "读旧值 → 比对 → 写新值 → 刷 TTL"天然原子，也不需要客户端重连管理 watch 生命周期。
 *
 * <p>TTL 由调用方给：{@code 2 × timeout}（{@code -1} 时退化成 1h）。状态过期等价于
 * "这条围栏的历史被遗忘，下一次位置从头判定"，比保留一份永远不更新的 INSIDE 更安全。
 */
@Component
public class RedisFenceStateStore implements FenceStateStore {

    public static final String STATE_PREFIX = "fence:state:";

    private static final int SCAN_COUNT = 500;

    /**
     * KEYS[1] = hash key；ARGV = field, expectedJson("\u0000" 表示不存在), nextJson, ttlSeconds。
     *
     * <p>用 NUL 作为"不存在"的哨兵：正常 JSON 永远不会以它开头，
     * 也不会和空字符串（脏数据）混淆。
     */
    private static final String CAS_SCRIPT = """
            local key = KEYS[1]
            local field = ARGV[1]
            local expected = ARGV[2]
            local next = ARGV[3]
            local ttl = tonumber(ARGV[4])
            local current = redis.call('HGET', key, field)
            if expected == '\\0' then
              if current then return 0 end
            else
              if current ~= expected then return 0 end
            end
            redis.call('HSET', key, field, next)
            if ttl and ttl > 0 then redis.call('EXPIRE', key, ttl) end
            return 1
            """;

    private static final String ABSENT = "\u0000";

    private static final Logger log = LoggerFactory.getLogger(RedisFenceStateStore.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final RedisScript<Long> casScript = new DefaultRedisScript<>(CAS_SCRIPT, Long.class);

    public RedisFenceStateStore(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    @Override
    public Optional<FenceStateSnapshot> get(String providerId, UUID fenceId) {
        String raw = (String) redis.opsForHash().get(STATE_PREFIX + providerId, fenceId.toString());
        return raw == null ? Optional.empty() : decode(providerId, fenceId, raw);
    }

    @Override
    public Map<UUID, FenceStateSnapshot> getProvider(String providerId) {
        Map<Object, Object> entries = redis.opsForHash().entries(STATE_PREFIX + providerId);
        Map<UUID, FenceStateSnapshot> result = new HashMap<>(entries.size() * 2);
        entries.forEach((field, value) -> {
            try {
                UUID fenceId = UUID.fromString(field.toString());
                decode(providerId, fenceId, value.toString()).ifPresent(snapshot -> result.put(fenceId, snapshot));
            } catch (IllegalArgumentException e) {
                log.warn("ignoring {} field with non-uuid fence id: {}", STATE_PREFIX + providerId, field);
            }
        });
        return result;
    }

    @Override
    public Map<String, FenceStateSnapshot> getFence(UUID fenceId) {
        List<String> providers = providerIds();
        if (providers.isEmpty()) {
            return Map.of();
        }
        String field = fenceId.toString();
        // 用 SessionCallback 而不是裸 RedisCallback：前者走模板 API，结果已经过 valueSerializer
        // 反序列化成 String；后者拿到的是原始 byte[]，混用会在 (byte[]) 强转上炸。
        List<Object> values = redis.executePipelined(new SessionCallback<Object>() {
            @Override
            @SuppressWarnings("unchecked")
            public <K, V> Object execute(RedisOperations<K, V> operations) {
                RedisOperations<String, String> ops = (RedisOperations<String, String>) operations;
                for (String providerId : providers) {
                    ops.opsForHash().get(STATE_PREFIX + providerId, field);
                }
                return null;
            }
        });
        Map<String, FenceStateSnapshot> result = new HashMap<>(providers.size() * 2);
        for (int i = 0; i < providers.size() && i < values.size(); i++) {
            Object raw = values.get(i);
            if (raw == null) {
                continue;
            }
            String providerId = providers.get(i);
            decode(providerId, fenceId, raw.toString()).ifPresent(snapshot -> result.put(providerId, snapshot));
        }
        return result;
    }

    @Override
    public boolean compareAndSet(String providerId, UUID fenceId, FenceStateSnapshot expected,
                                 FenceStateSnapshot next, Duration ttl) {
        String key = STATE_PREFIX + providerId;
        String expectedJson = expected == null ? ABSENT : encode(expected);
        String nextJson = encode(next);
        Long applied = redis.execute(casScript, List.of(key),
                fenceId.toString(), expectedJson, nextJson, Long.toString(Math.max(1L, ttl.toSeconds())));
        return applied != null && applied == 1L;
    }

    @Override
    public List<String> providerIds() {
        Set<String> providers = new HashSet<>();
        redis.execute((RedisCallback<Void>) connection -> {
            ScanOptions options = ScanOptions.scanOptions().match(STATE_PREFIX + "*").count(SCAN_COUNT).build();
            try (Cursor<byte[]> cursor = connection.keyCommands().scan(options)) {
                while (cursor.hasNext()) {
                    String key = new String(cursor.next(), StandardCharsets.UTF_8);
                    providers.add(key.substring(STATE_PREFIX.length()));
                }
            }
            return null;
        });
        return new ArrayList<>(providers);
    }

    @Override
    public void deleteProvider(String providerId) {
        redis.delete(STATE_PREFIX + providerId);
    }

    private String encode(FenceStateSnapshot snapshot) {
        try {
            return mapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("fence state is not serializable: " + e.getMessage(), e);
        }
    }

    private Optional<FenceStateSnapshot> decode(String providerId, UUID fenceId, String raw) {
        try {
            FenceStateSnapshot snapshot = mapper.readValue(raw, FenceStateSnapshot.class);
            return Optional.ofNullable(snapshot);
        } catch (JsonProcessingException e) {
            // 脏值当作"没有状态"：从头判定比按坏状态继续算安全
            log.warn("corrupted fence state for {}/{}, restarting from OUTSIDE: {}",
                    providerId, fenceId, e.getMessage());
            return Optional.empty();
        }
    }
}
