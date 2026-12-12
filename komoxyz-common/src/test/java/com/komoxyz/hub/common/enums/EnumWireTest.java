package com.komoxyz.hub.common.enums;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 枚举的 wire 值往返与非法值拒绝。
 *
 * <p>重点不是"能序列化"，而是<b>三套 type 枚举互不接受对方的独占值</b> ——
 * 合并枚举是本项目最容易犯的错。
 */
class EnumWireTest {

    @Test
    void providerTypeRoundTrip() {
        for (ProviderType type : ProviderType.values()) {
            assertThat(ProviderType.from(type.wire())).isSameAs(type);
        }
        assertThat(ProviderType.values()).hasSize(9);
    }

    @Test
    void zoneTypeRoundTrip() {
        for (ZoneType type : ZoneType.values()) {
            assertThat(ZoneType.from(type.wire())).isSameAs(type);
        }
        assertThat(ZoneType.values()).hasSize(9);
    }

    @Test
    void proximityProviderTypeRoundTrip() {
        for (ProximityProviderType type : ProximityProviderType.values()) {
            assertThat(ProximityProviderType.from(type.wire())).isSameAs(type);
        }
        assertThat(ProximityProviderType.values()).hasSize(4);
    }

    @Test
    void healthSourceTypeRoundTrip() {
        for (HealthSourceType type : HealthSourceType.values()) {
            assertThat(HealthSourceType.from(type.wire())).isSameAs(type);
        }
    }

    @Test
    void trackableTypeRoundTrip() {
        for (TrackableType type : TrackableType.values()) {
            assertThat(TrackableType.from(type.wire())).isSameAs(type);
        }
    }

    @Test
    void otherEnumsRoundTrip() {
        for (TransformationType type : TransformationType.values()) {
            assertThat(TransformationType.from(type.wire())).isSameAs(type);
        }
        for (UpdateType type : UpdateType.values()) {
            assertThat(UpdateType.from(type.wire())).isSameAs(type);
        }
        for (FenceEventType type : FenceEventType.values()) {
            assertThat(FenceEventType.from(type.wire())).isSameAs(type);
        }
        for (CollisionEventType type : CollisionEventType.values()) {
            assertThat(CollisionEventType.from(type.wire())).isSameAs(type);
        }
        for (JsonPatchOp op : JsonPatchOp.values()) {
            assertThat(JsonPatchOp.from(op.wire())).isSameAs(op);
        }
        for (ElevationRef ref : ElevationRef.values()) {
            assertThat(ElevationRef.from(ref.wire())).isSameAs(ref);
        }
    }

    @Test
    void zoneAndProviderTypesDoNotOverlapOnExclusiveValues() {
        // Provider 有 gps/virtual，Zone 没有
        assertThatThrownBy(() -> ZoneType.from("gps")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ZoneType.from("virtual")).isInstanceOf(IllegalArgumentException.class);
        // Zone 有 iso-24730/none，Provider 没有
        assertThatThrownBy(() -> ProviderType.from("iso-24730")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ProviderType.from("none")).isInstanceOf(IllegalArgumentException.class);
        // Proximity 是子集，不接受 uwb
        assertThatThrownBy(() -> ProximityProviderType.from("uwb")).isInstanceOf(IllegalArgumentException.class);
        // 业务类型不进入 Trackable.type
        assertThatThrownBy(() -> TrackableType.from("person")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownWireValueIsRejected() {
        assertThatThrownBy(() -> ProviderType.from("5G_MC_RTT")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TransformationType.from("affine")).isInstanceOf(IllegalArgumentException.class);
    }
}
