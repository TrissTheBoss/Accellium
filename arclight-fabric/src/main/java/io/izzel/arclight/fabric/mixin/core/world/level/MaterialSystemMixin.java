package io.izzel.arclight.fabric.mixin.core.world.level;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.fabric.mod.SurfaceDensityScratch;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Set;

@Mixin(MaterialSystem.class)
public abstract class MaterialSystemMixin {
    @WrapMethod(method = "buildSurface", require = 1, allow = 1)
    private void accellium$scopeDensityScratch(RandomState randomState, BiomeManager biomes,
                                              WorldGenerationContext generation, ChunkAccess chunk,
                                              NoiseChunk noise, MaterialRule rule, Set<Holder<Biome>> possibleBiomes,
                                              Operation<Void> original) {
        var previous = SurfaceDensityScratch.current();
        var scope = SurfaceDensityScratch.enter();
        try {
            original.call(randomState, biomes, generation, chunk, noise, rule, possibleBiomes);
        } finally {
            scope.leave(previous);
        }
    }

    @WrapOperation(method = "buildSurface", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/levelgen/material/rule/MaterialRule;compile(Lnet/minecraft/world/level/levelgen/material/MaterialRuleContext;)Lnet/minecraft/world/level/levelgen/material/rule/RuleEvaluator;"),
        require = 1, allow = 1)
    private RuleEvaluator accellium$bindDensityScratch(MaterialRule rule, MaterialRuleContext context,
                                                       Operation<RuleEvaluator> original) {
        var scope = SurfaceDensityScratch.current();
        if (scope != null) {
            scope.bind(context, rule);
        }
        return original.call(rule, context);
    }
}
