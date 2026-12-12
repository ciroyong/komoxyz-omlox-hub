package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** 规范 {@code LicenseKey}：{@code GET /license/key} 的响应。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LicenseKey(
        @JsonProperty("license_key") @NotNull UUID licenseKey) {
}
