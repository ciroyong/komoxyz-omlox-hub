package com.komoxyz.hub.ops;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 源码级红线守卫。
 *
 * <p>这两条是"读代码时很难发现、出事后代价极大"的约束，用测试钉住：
 * <ul>
 *   <li>stats 只能读 {@code usage_daily}，不能出现分区表 mapper（几十亿行）</li>
 *   <li>Redis 只能 {@code SCAN}，不能出现 {@code keys(...)}（会阻塞单线程 Redis）</li>
 * </ul>
 *
 * <p>扫的是 {@code src/main/java} 的源码而不是运行时行为：运行时断言需要真实 Redis/PG，
 * 而这类"写错一行就引入"的问题在 CI 里越早拦住越好。
 */
class OpsSourceGuardTest {

    private static final Path SOURCE_ROOT = Path.of("src/main/java");

    @Test
    void statsNeverQueriesThePartitionedHistoryTable() throws IOException {
        String code = sources();

        assertThat(code).doesNotContain("LocationHistoryMapper");
        assertThat(code.toLowerCase())
                .doesNotContain("from location_history")
                .doesNotContain("join location_history");
    }

    @Test
    void redisKeysAreScannedNotListed() throws IOException {
        String code = sources();

        assertThat(code).doesNotContain(".keys(");
        assertThat(code).doesNotContain("redis.keys");
    }

    private static String sources() throws IOException {
        try (Stream<Path> files = Files.walk(SOURCE_ROOT)) {
            return files.filter(path -> path.toString().endsWith(".java"))
                    .map(OpsSourceGuardTest::read)
                    .collect(Collectors.joining("\n"));
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + path, e);
        }
    }
}
