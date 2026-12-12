package com.komoxyz.hub.ingest.domain;

import com.komoxyz.hub.ingest.support.NormalizedLocationMessage;

/**
 * 管线处理结果。
 *
 * <p>为什么"丢弃"不是异常：乱序与择优未命中都是<b>正常业务结果</b>
 * —— 上报方没问题，只是这条数据不该被采纳。异常只用于真正的参数错误（4xx）
 * 与投递失败（503，让上报方重传）。
 *
 * @param message 仅 {@link Status#ACCEPTED} 时非 null
 * @param reason  {@link Status#DROPPED} 的机器可读原因（{@code out-of-order} / {@code no-rule-matched}）
 */
public record PipelineResult(Status status, String reason, NormalizedLocationMessage message) {

    public enum Status {
        ACCEPTED,
        DROPPED
    }

    public static PipelineResult accepted(NormalizedLocationMessage message) {
        return new PipelineResult(Status.ACCEPTED, null, message);
    }

    /**
     * @param reason 必须是固定短串而不是自由文本：它会进指标标签，
     *               带 userId/时间戳会让 label 基数爆炸
     */
    public static PipelineResult dropped(String reason) {
        return new PipelineResult(Status.DROPPED, reason, null);
    }

    public boolean isAccepted() {
        return status == Status.ACCEPTED;
    }
}
