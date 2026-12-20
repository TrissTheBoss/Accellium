package io.izzel.arclight.fabric.mixin.core.world.level;

import io.izzel.arclight.fabric.mod.TerrainOpenCl;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.synth.Noise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction$Sampler")
public abstract class DensityVolumeMixin {
    @Shadow public abstract Noise noise();
    @Shadow public abstract double xzScale();
    @Shadow public abstract double yScale();

    @Inject(method = "sampleVolume", at = @At("RETURN"))
    private void accellium$validateGpuVolume(SamplerContext context, DensityBuffer buffer,
                                             DensityVolume volume, CallbackInfo callback) {
        TerrainOpenCl.compare(noise(), volume, xzScale(), yScale(), buffer);
    }
}
