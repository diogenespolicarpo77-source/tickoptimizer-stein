package com.tickoptimizer.mixin;

import com.tickoptimizer.TickDiagnostics;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Timer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces vanilla millisecond-truncated {@link Timer#updateTimer()} with monotonic nanosecond
 * pacing ({@code 50_000_000L} ns per 20 TPS tick), smooth {@code [0.0f, 1.0f)} {@code
 * renderPartialTicks}, recommended 3-tick catch-up limit, and pause-state freeze.
 */
@Mixin(Timer.class)
public abstract class TimerMixin {

    private static final long TICK_NS = 50_000_000L; // 50 ms = exact 20.00 TPS
    private static final int MAX_CLIENT_CATCHUP_TICKS = 3;

    @Shadow public int elapsedTicks;
    @Shadow public float renderPartialTicks;
    @Shadow public float timerSpeed;
    @Shadow public float elapsedPartialTicks;

    @Unique private long tickopt$lastNanoTime = -1L;
    @Unique private long tickopt$accumNanos = 0L;

    @Inject(method = "updateTimer", at = @At("HEAD"), cancellable = true)
    private void tickopt$nanoUpdateTimer(CallbackInfo ci) {
        long now = System.nanoTime();
        if (tickopt$lastNanoTime < 0L) {
            tickopt$lastNanoTime = now;
            tickopt$accumNanos = 0L;
            this.elapsedTicks = 0;
            this.elapsedPartialTicks = 0.0F;
            this.renderPartialTicks = 0.0F;
            ci.cancel();
            return;
        }

        long deltaNanos = now - tickopt$lastNanoTime;
        tickopt$lastNanoTime = now;
        if (deltaNanos < 0L) {
            deltaNanos = 0L;
        }

        TickDiagnostics.recordClientFrame(deltaNanos);

        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.isGamePaused()) {
            this.elapsedTicks = 0;
            this.elapsedPartialTicks = 0.0F;
            ci.cancel();
            return;
        }

        float speed = this.timerSpeed;
        long scaledDelta =
                (speed == 1.0F) ? deltaNanos : (long) (deltaNanos * (double) Math.max(0.0F, speed));

        tickopt$accumNanos += scaledDelta;

        int ticks = (int) (tickopt$accumNanos / TICK_NS);
        tickopt$accumNanos -= (long) ticks * TICK_NS;

        if (ticks > MAX_CLIENT_CATCHUP_TICKS) {
            ticks = MAX_CLIENT_CATCHUP_TICKS;
        }

        float partial = (float) ((double) tickopt$accumNanos / (double) TICK_NS);
        if (partial < 0.0F) {
            partial = 0.0F;
        } else if (partial >= 1.0F) {
            partial = 0.9999999F;
        }

        float deltaPartial = (float) ticks + partial - this.renderPartialTicks;
        if (deltaPartial < 0.0F) {
            deltaPartial = 0.0F;
        }

        this.elapsedTicks = ticks;
        this.elapsedPartialTicks = deltaPartial;
        this.renderPartialTicks = partial;
        ci.cancel();
    }
}
