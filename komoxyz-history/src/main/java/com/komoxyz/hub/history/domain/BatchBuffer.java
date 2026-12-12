package com.komoxyz.hub.history.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 攒批缓冲：满 {@code batchSize} 条或到 {@code flushInterval} 先到先发。
 *
 * <p><b>两个参数缺一不可</b>：只按条数攒，低流量场景（现场 5 个标签）一条轨迹要等半天
 * 才落库；只按时间刷，峰值时单条 INSERT 会把 PG 打满。
 *
 * <p><b>队列满时阻塞消费线程</b>（{@code put} 而不是 {@code offer}）：丢弃会让"至少一次"
 * 的投递语义变成静默丢数据，而阻塞只是把背压传回 RocketMQ —— 这正是不用无界队列的原因。
 *
 * <p><b>刷写失败重试 3 次后放弃并</b>{@code ERROR}：反复失败通常意味着 PG 不可用或 SQL 有 bug，
 * 阻塞在这里会拖死整个消费者；而历史数据不是权威数据源（权威在 {@code loc:latest}），
 * 丢一批可以接受，但必须能在日志里看到。
 */
public final class BatchBuffer<T> implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(BatchBuffer.class);

    private static final int MAX_ATTEMPTS = 3;
    private static final long ATTEMPT_BACKOFF_MILLIS = 200;
    private static final long CLOSE_TIMEOUT_MILLIS = 10_000;

    private final String name;
    private final BlockingQueue<T> queue;
    private final int batchSize;
    private final Duration flushInterval;
    private final Consumer<List<T>> sink;
    private final AtomicLong flushed = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();

    private volatile boolean running = true;
    private Thread worker;

    public BatchBuffer(String name, int queueCapacity, int batchSize, Duration flushInterval,
                       Consumer<List<T>> sink) {
        this.name = name;
        this.queue = new ArrayBlockingQueue<>(Math.max(1, queueCapacity));
        this.batchSize = Math.max(1, batchSize);
        this.flushInterval = flushInterval;
        this.sink = sink;
    }

    /** 守护线程：不阻止 JVM 退出，停机由 {@link #close()} 负责收尾。 */
    public synchronized void start() {
        if (worker != null) {
            return;
        }
        worker = new Thread(this::loop, "history-batch-" + name);
        worker.setDaemon(true);
        worker.start();
    }

    /** 阻塞入队；缓冲已关闭时返回 false（调用方记日志，不要重试）。 */
    public boolean offer(T item) {
        if (!running) {
            return false;
        }
        try {
            queue.put(item);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public long flushedCount() {
        return flushed.get();
    }

    public long droppedCount() {
        return dropped.get();
    }

    private void loop() {
        while (running || !queue.isEmpty()) {
            List<T> batch = new ArrayList<>(Math.min(batchSize, 256));
            try {
                T first = running
                        ? queue.poll(flushInterval.toMillis(), TimeUnit.MILLISECONDS)
                        : queue.poll();
                if (first == null) {
                    continue;
                }
                batch.add(first);
                long deadline = System.nanoTime() + flushInterval.toNanos();
                while (batch.size() < batchSize) {
                    long wait = deadline - System.nanoTime();
                    if (wait <= 0) {
                        break;
                    }
                    T next = queue.poll(wait, TimeUnit.NANOSECONDS);
                    if (next == null) {
                        break;
                    }
                    batch.add(next);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            flush(batch);
        }
        log.info("batch buffer {} stopped, flushed={}, dropped={}", name, flushed.get(), dropped.get());
    }

    private void flush(List<T> batch) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                sink.accept(batch);
                flushed.addAndGet(batch.size());
                return;
            } catch (RuntimeException e) {
                if (attempt == MAX_ATTEMPTS) {
                    dropped.addAndGet(batch.size());
                    log.error("batch {} flush failed after {} attempts, {} records dropped: {}",
                            name, MAX_ATTEMPTS, batch.size(), e.getMessage(), e);
                    return;
                }
                log.warn("batch {} flush failed (attempt {}), retrying: {}", name, attempt, e.getMessage());
                try {
                    Thread.sleep(ATTEMPT_BACKOFF_MILLIS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    dropped.addAndGet(batch.size());
                    return;
                }
            }
        }
    }

    /**
     * 优雅停机：先停止接收，再把队列里剩下的刷完。
     *
     * <p>不直接 {@code interrupt} 工作线程：正在执行的 INSERT 被中断会留下半批，
     * 而 {@code ON CONFLICT DO NOTHING} 只能保证不重复，不能保证半批一定回滚。
     */
    @Override
    public synchronized void close() {
        running = false;
        if (worker == null) {
            return;
        }
        try {
            worker.join(CLOSE_TIMEOUT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (worker.isAlive()) {
            log.warn("batch buffer {} did not drain within {}ms, remaining={}",
                    name, CLOSE_TIMEOUT_MILLIS, queue.size());
            worker.interrupt();
        }
    }
}
