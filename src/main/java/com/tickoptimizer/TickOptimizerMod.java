package com.tickoptimizer;

import dev.xavier.stein.loader.api.SteinMod;
import dev.xavier.stein.loader.api.event.ChatSend;
import dev.xavier.stein.loader.api.event.Events;
import dev.xavier.stein.loader.api.event.GameStarted;
import dev.xavier.stein.loader.api.event.GameStopping;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

/**
 * TickOptimizer mod for Stein Loader (Minecraft 1.8.9).
 *
 * <p>Zero-config, pre-tuned with recommended settings: monotonic nanosecond client {@code Timer},
 * absolute 50 ms deadline + hybrid {@code parkNanos} / 2 ms spin-wait on the integrated server,
 * {@link Thread#MAX_PRIORITY}, 1 ms Windows timer resolution, Snooper suppression, 2 ms {@code
 * scheduledTasks} time budget, per-frame GUI input, {@code Thread.yield()} removal, and
 * TickDynamic-inspired adaptive entity/tile-entity time-slicing on overloaded integrated server
 * ticks.
 */
public final class TickOptimizerMod implements SteinMod {

    static final String ID = "tickoptimizer";

    public TickOptimizerMod() {
        Events.on(
                GameStarted.class,
                e -> {
                    Thread.currentThread().setPriority(Thread.MAX_PRIORITY);
                    WindowsTimerHelper.start();
                });

        Events.on(GameStopping.class, e -> WindowsTimerHelper.stop());

        Events.on(
                ChatSend.class,
                e -> {
                    if (e.message().trim().equalsIgnoreCase("/tickopt")) {
                        say(TickDiagnostics.formatChatSummary());
                        e.cancel();
                    }
                });
    }

    static void say(String text) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.ingameGUI != null) {
            mc.ingameGUI.getChatGUI().printChatMessage(new ChatComponentText(text));
        }
    }
}
