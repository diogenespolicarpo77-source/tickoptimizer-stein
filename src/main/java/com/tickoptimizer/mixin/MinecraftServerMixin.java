package com.tickoptimizer.mixin;

import com.tickoptimizer.TickDiagnostics;

import net.minecraft.server.MinecraftServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.locks.LockSupport;

/**
 * Locks the integrated {@link MinecraftServer} to 20.00 TPS using an absolute nanosecond deadline
 * ({@code nextTickTime += 50_000_000L}), hybrid {@link LockSupport#parkNanos(long)} + 2 ms
 * busy-spin, {@link Thread#MAX_PRIORITY}, 3-tick catch-up cap, and live tick budget tracking.
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {

    private static final long SERVER_TICK_NS = 50_000_000L;
    private static final long SPIN_WINDOW_NS = 2_000_000L;
    private static final int MAX_SERVER_CATCHUP_TICKS = 3;

    @Unique private long tickopt$tickStartNs;
    @Unique private long tickopt$nextTickTime;
    @Unique private long tickopt$expectedTickNs;

    @Inject(method = "run", at = @At("HEAD"), require = 0)
    private void tickopt$onServerRunStart(CallbackInfo ci) {
        Thread.currentThread().setPriority(Thread.MAX_PRIORITY);
        tickopt$nextTickTime = System.nanoTime() + SERVER_TICK_NS;
        tickopt$expectedTickNs = 0L;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void tickopt$beforeServerTick(CallbackInfo ci) {
        tickopt$tickStartNs = System.nanoTime();
        TickDiagnostics.beginServerTick(tickopt$tickStartNs);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void tickopt$afterServerTick(CallbackInfo ci) {
        long endNs = System.nanoTime();
        long deviationNs =
                tickopt$expectedTickNs > 0L
                        ? Math.abs(tickopt$tickStartNs - tickopt$expectedTickNs)
                        : 0L;
        TickDiagnostics.recordServerTick(tickopt$tickStartNs, endNs, deviationNs);
    }

    @Inject(method = "stopServer", at = @At("RETURN"), require = 0)
    private void tickopt$onServerStop(CallbackInfo ci) {
        tickopt$nextTickTime = 0L;
        tickopt$expectedTickNs = 0L;
        TickDiagnostics.resetServer();
    }

    @ModifyConstant(method = "run", constant = @Constant(longValue = 2000L), require = 0)
    private long tickopt$capServerCatchUpWindow(long original) {
        return (long) MAX_SERVER_CATCHUP_TICKS * 50L;
    }

    @Redirect(
            method = "run",
            at = @At(value = "INVOKE", target = "Ljava/lang/Thread;sleep(J)V"),
            require = 0)
    private void tickopt$absoluteDeadlineHybridWait(long millis) throws InterruptedException {
        long now = System.nanoTime();
        if (tickopt$nextTickTime == 0L) {
            tickopt$nextTickTime = now + SERVER_TICK_NS;
        }

        long maxBehindNs = (long) MAX_SERVER_CATCHUP_TICKS * SERVER_TICK_NS;
        if (now - tickopt$nextTickTime > maxBehindNs) {
            tickopt$nextTickTime = now + SERVER_TICK_NS;
        }

        long remaining = tickopt$nextTickTime - now;
        while (remaining > SPIN_WINDOW_NS) {
            LockSupport.parkNanos(remaining - SPIN_WINDOW_NS);
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
            remaining = tickopt$nextTickTime - System.nanoTime();
        }

        while (System.nanoTime() < tickopt$nextTickTime) {
            Thread.onSpinWait();
        }

        tickopt$expectedTickNs = tickopt$nextTickTime;
        tickopt$nextTickTime += SERVER_TICK_NS;
    }
}
