package io.izzel.arclight.fabric.mixin.core.world.level;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.BitStorage;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PaletteResize;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.SingleValuePalette;
import net.minecraft.world.level.chunk.Strategy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PalettedContainer.class)
public abstract class PalettedContainerMixin {

    @Unique private static final int[] accellium$noPackedIndices = new int[0];

    @WrapOperation(method = "pack", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/chunk/PalettedContainer;reencodeContents(Lnet/minecraft/util/BitStorage;Lnet/minecraft/world/level/chunk/Palette;Lnet/minecraft/world/level/chunk/Palette;)[I"),
        require = 1, allow = 1)
    private <T> int[] accellium$packSingleValue(BitStorage storage, Palette<T> source, Palette<T> destination,
                                               Operation<int[]> original, Strategy<T> strategy) {
        if (storage.getClass() == ZeroBitStorage.class && storage.getSize() > 0
            && source.getClass() == SingleValuePalette.class && destination.getSize() == 0
            && ((StrategyAccessor) strategy).accellium$configurationForPaletteSize(1).bitsInStorage() == 0) {
            destination.idFor(source.valueFor(0), PaletteResize.noResizeExpected());
            // With zero bits the enclosing pack method never reads the index array.
            return accellium$noPackedIndices;
        }
        return original.call(storage, source, destination);
    }
}
