package com.tickoptimizer;

/**
 * Zero-allocation, lock-free diagnostic tracker for Integrated Server TPS, MSPT, real nanosecond
 * deadline jitter against the {@code 50_000_000L} ns (20.00 TPS) target, and adaptive
 * TickDynamic-style entity time-slicing state.
 */
public final class TickDiagnostics {

    private static final int SAMPLE_WINDOW = 20;

    private static final long[] SERVER_TICK_NS = new long[SAMPLE_WINDOW];
    private static final long[] SERVER_INTERVAL_NS = new long[SAMPLE_WINDOW];
    private static final long[] SERVER_JITTER_NS = new long[SAMPLE_WINDOW];
    private static int serverIndex;
    private static int serverSamples;
    private static long lastServerTickStartNs;

    private static long currentServerTickStartNs;

    private static volatile double serverTps = 20.0D;
    private static volatile double serverMspt = 0.0D;
    private static volatile double serverJitterMs = 0.0D;
    private static volatile boolean serverActive;
    private static volatile long totalSlicedObjects;

    private static double emaFrameNs;
    private static double emaClientJitterNs;
    private static volatile double clientJitterMs;

    private TickDiagnostics() {}

    /** Marks the start of an integrated server tick for live time-budget checks. */
    public static void beginServerTick(long startNs) {
        currentServerTickStartNs = startNs;
    }

    /** Returns nanoseconds elapsed in the current integrated server tick. */
    public static long getServerTickElapsedNs() {
        long start = currentServerTickStartNs;
        return start > 0L ? Math.max(0L, System.nanoTime() - start) : 0L;
    }

    /** Increments the counter of entities/tile-entities deferred by adaptive time-slicing. */
    public static void recordSlicedObject() {
        totalSlicedObjects++;
    }

    /**
     * Records a completed integrated server tick on the server thread, including the exact
     * nanosecond deviation from the {@code 50_000_000L} ns absolute deadline.
     */
    public static void recordServerTick(long startNs, long endNs, long deadlineDeviationNs) {
        long durationNs = Math.max(0L, endNs - startNs);
        long intervalNs = 50_000_000L;
        if (lastServerTickStartNs > 0L) {
            long diff = startNs - lastServerTickStartNs;
            if (diff > 0L && diff < 5_000_000_000L) {
                intervalNs = diff;
            }
        }
        lastServerTickStartNs = startNs;

        long absDevNs = Math.max(0L, deadlineDeviationNs);

        int idx = serverIndex;
        SERVER_TICK_NS[idx] = durationNs;
        SERVER_INTERVAL_NS[idx] = intervalNs;
        SERVER_JITTER_NS[idx] = absDevNs;
        serverIndex = (idx + 1) % SAMPLE_WINDOW;
        if (serverSamples < SAMPLE_WINDOW) {
            serverSamples++;
        }

        long sumDur = 0L;
        long sumInt = 0L;
        long sumJit = 0L;
        int count = serverSamples;
        for (int i = 0; i < count; i++) {
            sumDur += SERVER_TICK_NS[i];
            sumInt += SERVER_INTERVAL_NS[i];
            sumJit += SERVER_JITTER_NS[i];
        }
        double avgDurMs = (sumDur / (double) count) / 1_000_000.0D;
        double avgIntSec = (sumInt / (double) count) / 1_000_000_000.0D;
        double avgJitMs = (sumJit / (double) count) / 1_000_000.0D;
        double tps = avgIntSec > 0.0D ? Math.min(20.0D, 1.0D / avgIntSec) : 20.0D;

        serverMspt = avgDurMs;
        serverJitterMs = avgJitMs;
        serverTps = tps;
        serverActive = true;
    }

    /** Clears integrated server metrics when shutting down or playing multiplayer. */
    public static void resetServer() {
        serverActive = false;
        serverSamples = 0;
        serverIndex = 0;
        lastServerTickStartNs = 0L;
        currentServerTickStartNs = 0L;
        totalSlicedObjects = 0L;
        serverTps = 20.0D;
        serverMspt = 0.0D;
        serverJitterMs = 0.0D;
    }

    /** Records a client Timer update delta in nanoseconds on the render thread. */
    public static void recordClientFrame(long deltaNanos) {
        if (deltaNanos <= 0L || deltaNanos > 500_000_000L) {
            return;
        }
        double d = (double) deltaNanos;
        if (emaFrameNs <= 0.0D) {
            emaFrameNs = d;
            emaClientJitterNs = 0.0D;
        } else {
            double diff = Math.abs(d - emaFrameNs);
            emaFrameNs += 0.1D * (d - emaFrameNs);
            emaClientJitterNs += 0.1D * (diff - emaClientJitterNs);
        }
        clientJitterMs = emaClientJitterNs / 1_000_000.0D;
    }

    /** Returns a chat-formatted diagnostic snapshot for the {@code /tickopt} command. */
    public static String formatChatSummary() {
        if (serverActive) {
            return String.format(
                    "§b[TickOptimizer] §fTPS: §a%.2f §f| MSPT: §e%.2f ms §f| Tick Jitter: §b%.2f ms §f| Client Jitter: §b%.2f ms",
                    serverTps, serverMspt, serverJitterMs, clientJitterMs);
        }
        return String.format(
                "§b[TickOptimizer] §fMultiplayer (20.00 TPS) | Client Timer Jitter: §b%.2f ms",
                clientJitterMs);
    }
}
