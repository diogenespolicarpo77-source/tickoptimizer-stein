package com.tickoptimizer.mixin;

import net.minecraft.profiler.PlayerUsageSnooper;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents {@link PlayerUsageSnooper} from allocating memory/stat maps and running background
 * reporting timers during gameplay.
 */
@Mixin(PlayerUsageSnooper.class)
public abstract class SnooperMixin {

    @Inject(method = "startSnooper", at = @At("HEAD"), cancellable = true, require = 0)
    private void tickopt$skipStartSnooper(CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "addMemoryStatsToSnooper", at = @At("HEAD"), cancellable = true, require = 0)
    private void tickopt$skipMemoryStats(CallbackInfo ci) {
        ci.cancel();
    }
}
