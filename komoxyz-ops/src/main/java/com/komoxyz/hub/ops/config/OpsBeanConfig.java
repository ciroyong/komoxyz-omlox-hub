package com.komoxyz.hub.ops.config;

import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.crs.DefaultCrsService;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Clock;

/**
 * 运维面的装配点。
 *
 * <p>{@link DefaultCrsService} 按<b>接口</b>注册（与 history 一致）：Cisco 适配器需要把
 * 楼层平面图的 local 坐标变换到 WGS84，用的必须是与 ingest 同源的实现，否则同一个
 * 楼层点会被两条链路算到两个位置。
 *
 * <p>{@link RestClient} 只用于向 stream 实例的 actuator 拉 WS 指标。必须设置超时：
 * 默认无超时，一个卡住的 stream 实例会把 {@code /health/ws} 一起拖死。
 */
@Configuration
@EnableConfigurationProperties(OpsProperties.class)
public class OpsBeanConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public HubInstance hubInstance(Clock clock) {
        return new HubInstance(clock);
    }

    @Bean
    public CrsService crsService() {
        return new DefaultCrsService();
    }

    @Bean
    public RestClient wsMetricsRestClient(OpsProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        int timeout = (int) Math.max(1L, properties.wsMetricsTimeout().toMillis());
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(factory).build();
    }
}
