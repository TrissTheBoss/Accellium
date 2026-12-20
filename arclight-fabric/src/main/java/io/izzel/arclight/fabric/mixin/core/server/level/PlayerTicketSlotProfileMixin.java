package io.izzel.arclight.fabric.mixin.core.server.level;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.fabric.mod.PlayerTicketSlotEvent;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ThrottlingChunkTaskDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ThrottlingChunkTaskDispatcher.class)
public abstract class PlayerTicketSlotProfileMixin {
    @WrapOperation(method = "scheduleForExecution",
        at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/LongSet;add(J)Z"),
        require = 1, allow = 1)
    private boolean accellium$recordAcquisition(LongSet positions, long chunk, Operation<Boolean> original) {
        boolean acquired = original.call(positions, chunk);
        if (acquired) {
            PlayerTicketSlotEvent.record(this, chunk, "acquired");
        }
        return acquired;
    }

    @WrapOperation(method = "onRelease",
        at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/LongSet;remove(J)Z"),
        require = 1, allow = 1)
    private boolean accellium$recordRelease(LongSet positions, long chunk, Operation<Boolean> original) {
        boolean released = original.call(positions, chunk);
        if (released) {
            PlayerTicketSlotEvent.record(this, chunk, "released");
        }
        return released;
    }
}
