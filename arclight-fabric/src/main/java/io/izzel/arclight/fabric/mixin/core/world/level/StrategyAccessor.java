package io.izzel.arclight.fabric.mixin.core.world.level;

import net.minecraft.world.level.chunk.Configuration;
import net.minecraft.world.level.chunk.Strategy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Strategy.class)
public interface StrategyAccessor {

    @Invoker("getConfigurationForPaletteSize")
    Configuration accellium$configurationForPaletteSize(int size);
}
