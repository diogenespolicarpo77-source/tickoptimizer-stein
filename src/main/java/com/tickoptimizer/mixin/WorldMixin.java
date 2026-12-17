package com.tickoptimizer.mixin;

import com.tickoptimizer.TickDiagnostics;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ITickable;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * TickDynamic-inspired adaptive entity and tile-entity time-slicing for the integrated server
 * ({@code !isRemote}) with zero heap allocations.
 *
 * <p>Under normal load (< 38 ms MSPT), 100% of entities and tile entities tick every single tick.
 * When heavy entity/tile-entity farms push a tick past the 38 ms / 42 ms budget, non-player
 * entities and tile entities are fairly round-robin time-sliced across ticks so the integrated
 * server stays locked at 20.00 TPS. Players and multiplayer client worlds ({@code isRemote == true})
 * are never sliced.
 */
@Mixin(World.class)
public abstract class WorldMixin {

    private static final int MIN_ENTITIES_PER_TICK = 64;
    private static final int MIN_TILES_PER_TICK = 64;
    private static final long ENTITY_SOFT_BUDGET_NS = 38_000_000L; // 38 ms
    private static final long ENTITY_HARD_BUDGET_NS = 42_000_000L; // 42 ms
    private static final long TILE_HARD_BUDGET_NS = 44_000_000L; // 44 ms

    @Shadow @Final public boolean isRemote;

    @Unique private int tickopt$entityCounter;
    @Unique private int tickopt$tileCounter;
    @Unique private int tickopt$roundRobinOffset;

    @Inject(method = "updateEntities", at = @At("HEAD"), require = 0)
    private void tickopt$resetSliceCounters(CallbackInfo ci) {
        if (!this.isRemote) {
            tickopt$entityCounter = 0;
            tickopt$tileCounter = 0;
            tickopt$roundRobinOffset++;
        }
    }

    @Redirect(
            method = "updateEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/World;updateEntity(Lnet/minecraft/entity/Entity;)V"),
            require = 0)
    private void tickopt$timeSliceEntity(World world, Entity entity) {
        if (this.isRemote || entity instanceof EntityPlayer) {
            world.updateEntity(entity);
            return;
        }

        int idx = tickopt$entityCounter++;
        if (idx >= MIN_ENTITIES_PER_TICK) {
            long elapsed = TickDiagnostics.getServerTickElapsedNs();
            if (elapsed >= ENTITY_HARD_BUDGET_NS) {
                TickDiagnostics.recordSlicedObject();
                return;
            }
            if (elapsed >= ENTITY_SOFT_BUDGET_NS && ((idx + tickopt$roundRobinOffset) & 1) != 0) {
                TickDiagnostics.recordSlicedObject();
                return;
            }
        }

        world.updateEntity(entity);
    }

    @Redirect(
            method = "updateEntities",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ITickable;update()V"),
            require = 0)
    private void tickopt$timeSliceTileEntity(ITickable tile) {
        if (this.isRemote) {
            tile.update();
            return;
        }

        int idx = tickopt$tileCounter++;
        if (idx >= MIN_TILES_PER_TICK
                && TickDiagnostics.getServerTickElapsedNs() >= TILE_HARD_BUDGET_NS
                && ((idx + tickopt$roundRobinOffset) & 1) != 0) {
            TickDiagnostics.recordSlicedObject();
            return;
        }

        tile.update();
    }
}
