package com.komoxyz.hub.history.config;

import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.crs.DefaultCrsService;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 本模块的装配。
 *
 * <p>{@link DefaultCrsService} 按<b>接口</b>注册（entity 也是这么做的）：
 * 历史查询只需要 {@code project}/{@code toLocal}，不需要 anchor 解析
 * （围栏几何与 zone 标定参数都在 Mongo 里，没有"从 anchor 反推 GCP"的场景）。
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(HistoryProperties.class)
public class HistoryBeanConfig {

    @Bean
    public CrsService crsService() {
        return new DefaultCrsService();
    }
}
