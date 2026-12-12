package com.komoxyz.hub.ingest.config;

import com.komoxyz.hub.common.crs.AnchorResolver;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.ingest.domain.DedupGuard;
import com.komoxyz.hub.ingest.domain.LatestLocationStore;
import com.komoxyz.hub.ingest.domain.LocationPipeline;
import com.komoxyz.hub.ingest.domain.LocationPublisher;
import com.komoxyz.hub.ingest.domain.RuleSetSource;
import com.komoxyz.hub.ingest.domain.ZoneResolver;
import com.komoxyz.hub.ingest.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.ingest.repository.TrackableSnapshotRepository;
import com.komoxyz.hub.ingest.repository.ZoneSnapshotRepository;
import com.komoxyz.hub.ingest.support.NormalizedLocationMapper;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 管线的装配点。
 *
 * <p>管线本身刻意<b>不是</b> {@code @Component}：它是纯逻辑（构造器注入 12 个协作者），
 * 用 {@code new} 就能在单测里跑完整七步，不需要 Spring 上下文、Mongo、Redis、RocketMQ。
 * 一旦给它加上注解，第一个测试就会退化成 {@code @SpringBootTest}。
 *
 * <p>{@link DefaultCrsService} 按<b>具体类型</b>注册而不是 {@code CrsService}：
 * {@code hub_entity_changed} 收到 zone 变更时要调 {@code invalidate()} 清仿射缓存，
 * 那个方法不在接口上。
 */
@Configuration
@EnableConfigurationProperties({IngestProperties.class, MqttProperties.class})
public class IngestBeanConfig {

    @Bean
    public CrsWhitelist crsWhitelist() {
        return CrsWhitelist.defaults();
    }

    @Bean
    public DefaultCrsService crsService(CrsWhitelist whitelist, AnchorResolver anchorResolver) {
        return new DefaultCrsService(whitelist, anchorResolver);
    }

    @Bean
    public Clock clock() {
        // UTC：规范里的时间戳都带 offset，内部比较只用到瞬时，本地时区没有意义
        return Clock.systemUTC();
    }

    @Bean
    public ZoneResolver zoneResolver(ZoneSnapshotRepository zones) {
        return new ZoneResolver(zones);
    }

    @Bean
    public DedupGuard dedupGuard(LatestLocationStore store) {
        return new DedupGuard(store);
    }

    @Bean
    public LocationPipeline locationPipeline(CrsWhitelist whitelist, DefaultCrsService crsService,
                                             ZoneResolver zoneResolver, ProviderSnapshotRepository providers,
                                             TrackableSnapshotRepository trackables, DedupGuard dedupGuard,
                                             LatestLocationStore store, RuleSetSource ruleSetSource,
                                             LocationPublisher publisher, NormalizedLocationMapper messages,
                                             IngestProperties properties, Clock clock) {
        return new LocationPipeline(whitelist, crsService, zoneResolver, providers, trackables,
                dedupGuard, store, ruleSetSource, publisher, messages, properties, clock);
    }
}
