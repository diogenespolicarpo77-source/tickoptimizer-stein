package com.tickoptimizer.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;
import java.util.concurrent.FutureTask;

/**
 * Applies recommended frame-loop optimizations: 2 ms per-frame time budget for {@code
 * mc.scheduledTasks}, per-frame GUI input polling, and {@code Thread.yield()} removal.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    private static final long TASK_BUDGET_NS = 2_000_000L; // 2 ms per frame

    @Shadow public GuiScreen currentScreen;
    @Shadow @Final private Queue<FutureTask<?>> scheduledTasks;

    @Unique private long tickopt$taskBudgetStartNs;

    @Inject(method = "runGameLoop", at = @At("HEAD"))
    private void tickopt$pollGuiInputPerFrame(CallbackInfo ci) {
        if (currentScreen != null) {
            currentScreen.handleInput();
        }
    }

    @Redirect(
            method = "runGameLoop",
            at = @At(value = "INVOKE", target = "Ljava/util/Queue;isEmpty()Z"),
            require = 0)
    private boolean tickopt$budgetScheduledTasks(Queue<?> queue) {
        if (queue.isEmpty()) {
            return true;
        }
        if (queue == this.scheduledTasks) {
            long now = System.nanoTime();
            if (tickopt$taskBudgetStartNs == 0L) {
                tickopt$taskBudgetStartNs = now;
            } else if (now - tickopt$taskBudgetStartNs >= TASK_BUDGET_NS) {
                tickopt$taskBudgetStartNs = 0L;
                return true;
            }
        }
        return false;
    }

    @Inject(method = "runGameLoop", at = @At("RETURN"))
    private void tickopt$resetTaskBudget(CallbackInfo ci) {
        tickopt$taskBudgetStartNs = 0L;
    }

    @Redirect(
            method = "runGameLoop",
            at = @At(value = "INVOKE", target = "Ljava/lang/Thread;yield()V"),
            require = 0)
    private void tickopt$skipYieldInGameLoop() {
        // Intentionally skipped to avoid OS scheduler frame-pacing jitter.
    }
}
