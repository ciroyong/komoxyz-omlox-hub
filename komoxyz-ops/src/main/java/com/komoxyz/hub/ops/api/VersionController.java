package com.komoxyz.hub.ops.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.ops.Version;
import com.komoxyz.hub.ops.config.OpsProperties;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 版本（规范 Version 组）。
 *
 * <p>三个字段语义不同，不能互相替代：
 * {@code hub_version} 是本产品版本，{@code api_version} 是实现的 omlox API 版本
 * （规范实现版本固定 {@code 1.2.1}），{@code vendor} 是厂商标识。
 */
@RestController
@RequestMapping(ApiPaths.VERSION)
public class VersionController {

    private final OpsProperties properties;

    public VersionController(OpsProperties properties) {
        this.properties = properties;
    }

    @GetMapping
    public Version version() {
        return new Version(properties.version(), properties.vendor(), properties.apiVersion());
    }
}
