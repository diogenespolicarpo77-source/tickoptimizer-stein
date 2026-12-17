package com.tickoptimizer;

import java.util.Locale;

/**
 * Optional Windows high-resolution timer helper.
 *
 * <p>On Windows, keeping a sleeping daemon thread inside {@code Thread.sleep(Long.MAX_VALUE)}
 * prompts HotSpot to request 1 ms OS timer resolution ({@code timeBeginPeriod(1)}), drastically
 * reducing {@code LockSupport.parkNanos} overshoot without burning CPU.
 */
public final class WindowsTimerHelper {

    private static Thread sleeperThread;
    private static volatile boolean running;

    private WindowsTimerHelper() {}

    public static synchronized void setEnabled(boolean enable) {
        if (enable && isWindows()) {
            start();
        } else {
            stop();
        }
    }

    public static synchronized void start() {
        if (running || !isWindows()) {
            return;
        }
        running = true;
        Thread t =
                new Thread(
                        () -> {
                            try {
                                while (running) {
                                    Thread.sleep(Long.MAX_VALUE);
                                }
                            } catch (InterruptedException ignored) {
                                // Clean shutdown requested.
                            }
                        },
                        "TickOptimizer-WinTimer");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        sleeperThread = t;
        t.start();
    }

    public static synchronized void stop() {
        running = false;
        Thread t = sleeperThread;
        sleeperThread = null;
        if (t != null) {
            t.interrupt();
        }
    }

    private static boolean isWindows() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase(Locale.ROOT).contains("win");
    }
}
