package io.izzel.arclight.fabric.mixin.core.server.level;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.fabric.mod.ChunkTaskQueueDelay;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import net.minecraft.server.level.ChunkTaskDispatcher;
import net.minecraft.server.level.ChunkTaskPriorityQueue;
import net.minecraft.server.level.ThrottlingChunkTaskDispatcher;
import net.minecraft.util.thread.TaskScheduler;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkTaskDispatcher.class)
public abstract class ChunkTaskQueueProfileMixin {
    @Shadow @Final private ChunkTaskPriorityQueue queue;
    @Shadow @Final private TaskScheduler<Runnable> executor;
    @Unique private ChunkTaskQueueDelay.PollDeferred accellium$deferredPoll;

    @WrapOperation(method = "scheduleForExecution",
        at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;thenAccept(Ljava/util/function/Consumer;)Ljava/util/concurrent/CompletableFuture;"),
        require = 1, allow = 1)
    private CompletableFuture<Void> accellium$profilePendingBatch(CompletableFuture<Void> batch,
                                                                  Consumer<Void> continuation,
                                                                  Operation<CompletableFuture<Void>> original) {
        var event = new ChunkTaskQueueDelay.BatchPending();
        if (!event.isEnabled()) {
            return original.call(batch, continuation);
        }
        event.dispatcherId = System.identityHashCode(this);
        event.begin();
        return original.call(batch, (Consumer<Void>) result -> {
            event.commit();
            continuation.accept(result);
        });
    }

    @WrapOperation(method = "lambda$pollTask$0",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkTaskDispatcher;popTasks()Lnet/minecraft/server/level/ChunkTaskPriorityQueue$TasksForChunk;"),
        require = 1, allow = 1)
    private ChunkTaskPriorityQueue.TasksForChunk accellium$profileDeferredPoll(
        ChunkTaskDispatcher dispatcher, Operation<ChunkTaskPriorityQueue.TasksForChunk> original) {
        if (accellium$deferredPoll != null) {
            accellium$deferredPoll.commit();
            accellium$deferredPoll = null;
        }
        var tasks = original.call(dispatcher);
        if (tasks == null && dispatcher.getClass() == ThrottlingChunkTaskDispatcher.class && queue.hasWork()) {
            var event = new ChunkTaskQueueDelay.PollDeferred();
            if (event.isEnabled()) {
                event.dispatcherId = System.identityHashCode(this);
                event.begin();
                accellium$deferredPoll = event;
            }
        }
        return tasks;
    }

    @ModifyVariable(method = "submit(Ljava/lang/Runnable;JLjava/util/function/IntSupplier;)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 1, allow = 1)
    private Runnable accellium$measureQueueTime(Runnable task, Runnable originalTask,
                                               long chunk, IntSupplier priority) {
        var event = new ChunkTaskQueueDelay();
        if (!event.isEnabled()) {
            return task;
        }
        event.dispatcherId = System.identityHashCode(this);
        event.scheduler = executor.name();
        event.chunkX = ChunkPos.getX(chunk);
        event.chunkZ = ChunkPos.getZ(chunk);
        return new ChunkTaskQueueDelay.ProfiledTask(task, event);
    }

    @ModifyArg(method = "lambda$submit$0",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkTaskPriorityQueue;submit(Ljava/lang/Runnable;JI)V"),
        index = 0, require = 1, allow = 1)
    private Runnable accellium$recordPriorityQueueEntry(Runnable task) {
        if (task instanceof ChunkTaskQueueDelay.ProfiledTask profiled) {
            profiled.queued();
        }
        return task;
    }

    @Inject(method = "lambda$scheduleForExecution$0", at = @At("HEAD"), require = 1, allow = 1)
    private void accellium$recordExecutorHandoff(Runnable task, CallbackInfoReturnable<?> callback) {
        if (task instanceof ChunkTaskQueueDelay.ProfiledTask profiled) {
            profiled.handedOff();
        }
    }
}
