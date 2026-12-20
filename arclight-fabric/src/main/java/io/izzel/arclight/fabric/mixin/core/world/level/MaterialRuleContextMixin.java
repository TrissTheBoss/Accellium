package io.izzel.arclight.fabric.mixin.core.world.level;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.fabric.mod.SurfaceDensityScratch;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MaterialRuleContext.class)
public abstract class MaterialRuleContextMixin {
    @WrapOperation(method = "getDensitiesInChunk", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/levelgen/densityfunction/DensityBuffer;createUnpooled(I)Lnet/minecraft/world/level/levelgen/densityfunction/DensityBuffer;"),
        require = 1, allow = 1)
    private DensityBuffer accellium$borrowDensityBuffer(int size, Operation<DensityBuffer> original) {
        var scope = SurfaceDensityScratch.current();
        if (scope != null) {
            var buffer = scope.acquire((MaterialRuleContext) (Object) this, size);
            if (buffer != null) {
                return buffer;
            }
        }
        return original.call(size);
    }
}
