package com.komoxyz.hub.ops.api;

import com.komoxyz.hub.common.model.ops.Version;
import com.komoxyz.hub.ops.config.OpsProperties;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code GET /version} 的三个字段语义不同，缺一不可。 */
class VersionControllerTest {

    @Test
    void reportsHubVendorAndApiVersion() {
        OpsProperties properties = new OpsProperties("default", "1.0.0-SNAPSHOT", "1.2.1", "komoxyz",
                Duration.ofSeconds(30), Duration.ofHours(24), Duration.ofDays(7), Duration.ofDays(30),
                "trial@komoxyz.local", "lock:license:lease", "komoxyz-stream",
                "hub_location_normalized", 500, Duration.ofSeconds(2));

        Version version = new VersionController(properties).version();

        assertThat(version.hubVersion()).isNotBlank();
        assertThat(version.vendor()).isEqualTo("komoxyz");
        assertThat(version.apiVersion()).isEqualTo("1.2.1");
    }
}
