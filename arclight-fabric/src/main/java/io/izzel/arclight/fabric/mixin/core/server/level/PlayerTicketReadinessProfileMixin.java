package io.izzel.arclight.fabric.mixin.core.server.level;

import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.fabric.mod.PlayerTicketSlotEvent;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ThrottlingChunkTaskDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DistanceManager.class)
public abstract class PlayerTicketReadinessProfileMixin {
    @Shadow @Final private ThrottlingChunkTaskDispatcher ticketDispatcher;

    @Inject(method = "runAllUpdates",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkHolder;getEntityTickingChunkFuture()Ljava/util/concurrent/CompletableFuture;"),
        require = 1, allow = 1)
    private void accellium$recordFutureLookup(CallbackInfoReturnable<Boolean> callback, @Local long chunk) {
        PlayerTicketSlotEvent.record(ticketDispatcher, chunk, "future lookup");
    }

    @Inject(method = "lambda$runAllUpdates$1", at = @At("HEAD"), require = 1, allow = 1)
    private void accellium$recordFutureCallback(long chunk, ChunkResult<?> result, CallbackInfo callback) {
        PlayerTicketSlotEvent.record(ticketDispatcher, chunk, "future callback");
    }

    @Inject(method = "lambda$runAllUpdates$2", at = @At("HEAD"), require = 1, allow = 1)
    private void accellium$recordReleaseRequest(long chunk, CallbackInfo callback) {
        PlayerTicketSlotEvent.record(ticketDispatcher, chunk, "release requested");
    }
}
