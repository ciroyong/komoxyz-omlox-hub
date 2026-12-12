package com.komoxyz.hub.ingest.domain;

/**
 * 上报进入管线的通道。
 *
 * <p>只用于日志与排障：四条通道（REST / MQTT / WS / RPC）<b>走同一条管线</b>，
 * 行为不允许按通道分叉 —— 分叉过一次之后，"为什么同一个 UWB 标签走 MQTT 对了、
 * 走 REST 偏了半米"这类问题就再也没有单一答案。
 */
public enum IngestSource {
    REST,
    MQTT,
    WS,
    RPC
}
