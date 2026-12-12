package com.komoxyz.hub.common.api;

/**
 * omlox 规范路径常量。
 *
 * <p>规范 {@code servers[0].url} 是 {@code http://127.0.0.1:8081/{basePath}}，
 * {@code basePath} 默认 {@code deephub/v1}。本项目业务前缀统一改为 {@code /api/v1}，
 * {@code /deephub/v1}、{@code /deephub/v2} 只在网关层做 {@code RewritePath} 别名 —— 
 * <b>不要在 Controller 上挂第二套 {@code @RequestMapping}</b>。
 */
public final class ApiPaths {

    private ApiPaths() {
    }

    /** 业务统一前缀。改这里等于改全站契约，先确认。 */
    public static final String BASE = "/api/v1";

    public static final String ZONES = BASE + "/zones";
    public static final String TRACKABLES = BASE + "/trackables";
    public static final String PROVIDERS = BASE + "/providers";
    public static final String FENCES = BASE + "/fences";
    public static final String ANCHORS = BASE + "/anchors";

    public static final String STATS = BASE + "/stats";
    public static final String LICENSE = BASE + "/license";
    public static final String ADAPTERS = BASE + "/adapters";
    public static final String VALIDATOR = BASE + "/validator";
    public static final String HEALTH = BASE + "/health";
    public static final String VERSION = BASE + "/version";

    /** omlox socket API（WebSocket）。 */
    public static final String WS_SOCKET = BASE + "/ws/socket";
    /** omlox RPC Interface（私有扩展，不在标准 basePath 语义内，但统一进 /api/v1）。 */
    public static final String WS_RPC = BASE + "/ws/rpc";

    /**
     * 兼容别名前缀。标准 omlox 客户端与 DeepHub 存量集成方按 {@code deephub/v1} 拼路径，
     * 只挂 {@code /api/v1} 会让它们 404。网关按这些前缀做 rewrite。
     *
     * <p>{@code v2} 是 DeepHub 文档标题与实际 WS 路径（{@code /deephub/v2/ws/socket}）
     * 的不一致带来的历史包袱，两个都接。
     */
    public static final String[] COMPAT_PREFIXES = {"/deephub/v1", "/deephub/v2"};

    /** 网关 rewrite 用的正则片段，配合 {@code RewritePath=/deephub/v1/(?<seg>.*), /api/v1/$\{seg}}。 */
    public static final String COMPAT_REWRITE_REGEX = "/deephub/v[12]/(?<seg>.*)";
}
