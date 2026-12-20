package io.izzel.arclight.fabric.mixin.core.server.level;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import io.izzel.arclight.fabric.mod.ChunkReadinessEvent;

@Mixin(ChunkMap.class)
public abstract class ChunkReadinessProfileMixin {
    @Shadow @Final private ServerLevel level;

    @WrapOperation(method = "prepareEntityTickingChunk",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkMap;getChunkRangeFuture(Lnet/minecraft/server/level/ChunkHolder;ILjava/util/function/IntFunction;)Ljava/util/concurrent/CompletableFuture;"),
        require = 1, allow = 1)
    private CompletableFuture<ChunkResult<List<ChunkAccess>>> accellium$profileEntityRange(
        ChunkMap map, ChunkHolder holder, int radius, IntFunction<ChunkStatus> status,
        Operation<CompletableFuture<ChunkResult<List<ChunkAccess>>>> original) {
        return accellium$profile("entity range", holder.getPos(), radius,
            () -> original.call(map, holder, radius, status));
    }

    @WrapMethod(method = "scheduleChunkLoad")
    private CompletableFuture<ChunkAccess> accellium$profileLoad(
        ChunkPos position, Operation<CompletableFuture<ChunkAccess>> original) {
        return accellium$profile("load pipeline", position, 0, () -> original.call(position));
    }

    @Unique
    private <T> CompletableFuture<T> accellium$profile(String stage, ChunkPos position, int radius,
                                                      Supplier<CompletableFuture<T>> operation) {
        var event = new ChunkReadinessEvent();
        if (!event.isEnabled()) {
            return operation.get();
        }
        event.stage = stage;
        event.dimension = level.dimension().toString();
        event.chunkX = position.x();
        event.chunkZ = position.z();
        event.radius = radius;
        event.begin();
        var result = operation.get();
        result.whenComplete((value, error) -> {
            event.exceptional = error != null;
            event.commit();
        });
        return result;
    }
}
