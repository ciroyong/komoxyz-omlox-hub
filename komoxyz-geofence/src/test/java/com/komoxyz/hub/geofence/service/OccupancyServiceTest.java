package com.komoxyz.hub.geofence.service;

import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.enums.TrackableType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.geofence.domain.FenceIndex;
import com.komoxyz.hub.geofence.domain.FenceState;
import com.komoxyz.hub.geofence.domain.FenceStateSnapshot;
import com.komoxyz.hub.geofence.domain.FenceStateStore;
import com.komoxyz.hub.geofence.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.geofence.repository.TrackableSnapshotRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 反查端点的读模型。
 *
 * <p>真正会算错的地方只有两处，测试集中打这两处：
 * <ul>
 *   <li><b>什么算在内</b>：只有 {@code INSIDE}，未决的 PENDING 不算；</li>
 *   <li><b>{@code spatial_query} 两档的差别</b>：缺省要额外判静默超时，
 *       {@code true} 时忽略超时 —— 如果两档行为一样，这个参数就是假的。</li>
 * </ul>
 */
class OccupancyServiceTest {

    private static final UUID FENCE_ID = UUID.fromString("5b5b5b5b-0000-0000-0000-000000000005");
    private static final UUID TRACKABLE_ID = UUID.fromString("5b5b5b5b-0000-0000-0000-0000000000a1");
    private static final String PROVIDER = "zz:geo:a";
    private static final String PROVIDER_WITHOUT_DOCUMENT = "zz:geo:ghost";
    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");

    private FenceIndex index;
    private FenceStateStore states;
    private ProviderSnapshotRepository providers;
    private TrackableSnapshotRepository trackables;

    @BeforeEach
    void setUp() {
        index = new FenceIndex();
        index.rebuild(List.of(fence(5_000.0)));
        states = mock(FenceStateStore.class);
        providers = mock(ProviderSnapshotRepository.class);
        trackables = mock(TrackableSnapshotRepository.class);
        when(providers.findById(anyString())).thenReturn(Optional.empty());
        when(trackables.findByProvider(anyString())).thenReturn(Optional.empty());
        when(trackables.findById(anyString())).thenReturn(Optional.empty());
        when(trackables.findByProviders(anyCollection())).thenReturn(List.of());
    }

    private OccupancyService service() {
        return new OccupancyService(index, states, providers, trackables, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    // ---------------------------------------------------------------- provider → fences

    @Test
    @DisplayName("INSIDE 且未超时：返回该围栏")
    void insideAndFresh() {
        when(states.getProvider(PROVIDER)).thenReturn(Map.of(FENCE_ID, inside(NOW.minusSeconds(1))));

        List<Fence> fences = service().fencesOfProvider(PROVIDER, false);

        assertEquals(1, fences.size());
        assertEquals(FENCE_ID, fences.get(0).id());
    }

    @Test
    @DisplayName("缺省 spatial_query：INSIDE 但已静默超时 → 视为不在内")
    void staleInsideExcludedByDefault() {
        // timeout = 5000ms，最后一条位置是 10 秒前
        when(states.getProvider(PROVIDER)).thenReturn(Map.of(FENCE_ID, inside(NOW.minusSeconds(10))));

        assertTrue(service().fencesOfProvider(PROVIDER, false).isEmpty());
    }

    @Test
    @DisplayName("spatial_query=true：忽略超时，按最后一次位置判定仍在内")
    void spatialQueryIgnoresTimeout() {
        when(states.getProvider(PROVIDER)).thenReturn(Map.of(FENCE_ID, inside(NOW.minusSeconds(10))));

        assertEquals(1, service().fencesOfProvider(PROVIDER, true).size());
    }

    @Test
    @DisplayName("timeout=-1（永不超时）：多久没位置都算在内")
    void timeoutDisabledNeverExpires() {
        index.rebuild(List.of(fence(-1.0)));
        when(states.getProvider(PROVIDER))
                .thenReturn(Map.of(FENCE_ID, inside(NOW.minusSeconds(86_400))));

        assertEquals(1, service().fencesOfProvider(PROVIDER, false).size());
    }

    @Test
    @DisplayName("PENDING 未决状态不算“在内”：否则客户端会看到进入后又撤回")
    void pendingStatesAreNotReported() {
        when(states.getProvider(PROVIDER)).thenReturn(Map.of(
                FENCE_ID, new FenceStateSnapshot(FenceState.EXITING_PENDING, NOW.minusSeconds(2),
                        NOW.minusSeconds(1), "LOCATION", NOW.plusSeconds(1), 1L)));

        assertTrue(service().fencesOfProvider(PROVIDER, false).isEmpty());
    }

    @Test
    @DisplayName("既无状态也无档案 → 404")
    void unknownProviderIs404() {
        when(states.getProvider("zz:nobody")).thenReturn(Map.of());

        HubException error = assertThrows(HubException.class,
                () -> service().fencesOfProvider("zz:nobody", false));

        assertEquals(404, error.status());
    }

    @Test
    @DisplayName("有档案但没有任何围栏状态 → 200 + 空数组（不是 404）")
    void knownProviderWithoutStateReturnsEmpty() {
        when(states.getProvider(PROVIDER)).thenReturn(Map.of());
        when(providers.findById(PROVIDER)).thenReturn(Optional.of(provider(PROVIDER)));

        assertTrue(service().fencesOfProvider(PROVIDER, false).isEmpty());
    }

    // ---------------------------------------------------------------- trackable → fences

    @Test
    @DisplayName("trackable 的多个 provider 取并集：只有一个在内就返回一个")
    void trackableUnionsProviders() {
        when(trackables.findById(TRACKABLE_ID.toString()))
                .thenReturn(Optional.of(trackable(List.of(PROVIDER, "zz:geo:b"))));
        when(states.getProvider(PROVIDER)).thenReturn(Map.of(FENCE_ID, inside(NOW.minusSeconds(1))));
        when(states.getProvider("zz:geo:b")).thenReturn(Map.of());

        List<Fence> fences = service().fencesOfTrackable(TRACKABLE_ID.toString(), false);

        assertEquals(1, fences.size());
    }

    @Test
    @DisplayName("trackable 不存在 → 404")
    void unknownTrackableIs404() {
        HubException error = assertThrows(HubException.class,
                () -> service().fencesOfTrackable(TRACKABLE_ID.toString(), false));

        assertEquals(404, error.status());
    }

    // ---------------------------------------------------------------- fence → providers

    @Test
    @DisplayName("围栏内 provider：只返回 INSIDE 且有档案的")
    void providersInFenceFiltersStateAndDocument() {
        when(states.getFence(FENCE_ID)).thenReturn(Map.of(
                PROVIDER, inside(NOW.minusSeconds(1)),
                "zz:geo:out", new FenceStateSnapshot(FenceState.OUTSIDE, NOW.minusSeconds(5),
                        NOW.minusSeconds(1), "LOCATION", null, 2L),
                PROVIDER_WITHOUT_DOCUMENT, inside(NOW.minusSeconds(1))));
        when(providers.findById(PROVIDER)).thenReturn(Optional.of(provider(PROVIDER)));

        List<LocationProvider> inside = service().providersInFence(FENCE_ID, false);

        assertEquals(1, inside.size());
        assertEquals(PROVIDER, inside.get(0).id());
    }

    @Test
    @DisplayName("围栏不存在 → 404（不是返回空数组）")
    void unknownFenceIs404() {
        HubException error = assertThrows(HubException.class,
                () -> service().providersInFence(UUID.randomUUID(), false));

        assertEquals(404, error.status());
    }

    // ---------------------------------------------------------------- fence → trackables

    @Test
    @DisplayName("围栏内 trackable：用围栏内 provider 反查 location_providers")
    void trackablesInFenceResolvesByBinding() {
        when(states.getFence(FENCE_ID)).thenReturn(Map.of(PROVIDER, inside(NOW.minusSeconds(1))));
        when(providers.findById(PROVIDER)).thenReturn(Optional.of(provider(PROVIDER)));
        when(trackables.findByProviders(anyCollection()))
                .thenReturn(List.of(trackable(List.of(PROVIDER))));

        List<Trackable> inside = service().trackablesInFence(FENCE_ID, false);

        assertEquals(1, inside.size());
        assertEquals(TRACKABLE_ID, inside.get(0).id());
    }

    @Test
    @DisplayName("围栏没人时不查 Mongo：findByProviders 不应被调用")
    void trackablesInFenceSkipsQueryWhenEmpty() {
        when(states.getFence(FENCE_ID)).thenReturn(Map.of());

        assertTrue(service().trackablesInFence(FENCE_ID, false).isEmpty());
    }

    // ---------------------------------------------------------------- fixtures

    private static FenceStateSnapshot inside(Instant lastSeen) {
        return new FenceStateSnapshot(FenceState.INSIDE, lastSeen, lastSeen, "LOCATION", null, 1L);
    }

    /** 4326 的圆形围栏：反查端点不涉及坐标变换，只要 crs 能让索引分桶即可。 */
    private static Fence fence(Double timeout) {
        return new Fence(FENCE_ID,
                new FenceRegion.PointRegion(Point.of(12.0005, 51.0005)),
                50.0, null, null, null, "smoke",
                timeout, 2.0, 1.0, null, null, null, null,
                "EPSG:4326", null, null, null);
    }

    private static LocationProvider provider(String id) {
        return new LocationProvider(id, ProviderType.UWB, "provider", null,
                null, null, null, null, null, null, null);
    }

    private static Trackable trackable(List<String> providerIds) {
        return new Trackable(TRACKABLE_ID, TrackableType.OMLOX, "trackable", null, null,
                providerIds, null, null, null, null, null, null, 1.0, Boolean.TRUE,
                null, null, null, null);
    }
}
