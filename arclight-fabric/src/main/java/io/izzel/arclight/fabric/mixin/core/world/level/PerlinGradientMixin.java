package io.izzel.arclight.fabric.mixin.core.world.level;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.GradientNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import net.minecraft.world.level.levelgen.synth.SmearedPerlinNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(PerlinNoise.class)
public abstract class PerlinGradientMixin extends GradientNoise {

    @Unique private final Gradient[] accellium$gradients = this.accellium$buildGradientTable();

    protected PerlinGradientMixin(RandomSource random) {
        super(random);
    }

    @Unique
    private Gradient[] accellium$buildGradientTable() {
        Class<?> samplerClass = this.getClass();
        if (samplerClass != PerlinNoise.class && samplerClass != SmearedPerlinNoise.class) {
            return null;
        }
        Gradient[] gradients = new Gradient[256];
        for (int i = 0; i < gradients.length; i++) {
            gradients[i] = super.permuteToGrad(i);
        }
        return gradients;
    }

    @Override
    protected Gradient permuteToGrad(int index) {
        Gradient[] gradients = this.accellium$gradients;
        return gradients == null ? super.permuteToGrad(index) : gradients[index & 255];
    }
}
