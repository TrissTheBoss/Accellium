package io.izzel.arclight.fabric.mixin.core.world.level;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.fabric.mod.PalettePackScratch;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.chunk.HashMapPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PaletteResize;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.Strategy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PalettedContainer.class)
public abstract class PaletteScratchMixin {

    @WrapMethod(method = "pack", require = 1, allow = 1)
    private <T> PalettedContainerRO.PackedData<T> accellium$packWithScratch(
        Strategy<T> strategy, Operation<PalettedContainerRO.PackedData<T>> original) {
        if (strategy.entryCount() != 4096) {
            return original.call(strategy);
        }
        PalettePackScratch scratch = PalettePackScratch.enter();
        try {
            return original.call(strategy);
        } finally {
            scratch.leave();
        }
    }

    @WrapOperation(method = "pack", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/chunk/PalettedContainer;reencodeContents(Lnet/minecraft/util/BitStorage;Lnet/minecraft/world/level/chunk/Palette;Lnet/minecraft/world/level/chunk/Palette;)[I"),
        require = 1, allow = 1)
    private <T> int[] accellium$reencodeForPack(BitStorage storage, Palette<T> source, Palette<T> destination,
                                               Operation<int[]> original, Strategy<T> strategy) {
        if (strategy.entryCount() == 4096 && storage.getSize() == 4096
            && storage.getClass() == SimpleBitStorage.class
            && destination.getClass() == HashMapPalette.class) {
            int[] indices = PalettePackScratch.blockIndices();
            if (indices != null) {
                storage.unpack(indices);
                PaletteResize<T> noResize = PaletteResize.noResizeExpected();
                int previousId = -1;
                int packedId = -1;
                for (int i = 0; i < indices.length; ++i) {
                    int id = indices[i];
                    if (id != previousId) {
                        previousId = id;
                        packedId = destination.idFor(source.valueFor(id), noResize);
                    }
                    indices[i] = packedId;
                }
                // pack consumes these indices synchronously into a separate long array.
                return indices;
            }
        }
        return original.call(storage, source, destination);
    }
}
