package io.izzel.arclight.fabric.mod;

import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.condition.AbovePreliminarySurfaceCondition;
import net.minecraft.world.level.levelgen.material.condition.BiomeCondition;
import net.minecraft.world.level.levelgen.material.condition.HoleCondition;
import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.condition.NoiseThresholdCondition;
import net.minecraft.world.level.levelgen.material.condition.SteepCondition;
import net.minecraft.world.level.levelgen.material.condition.StoneDepthCondition;
import net.minecraft.world.level.levelgen.material.condition.TemperatureCondition;
import net.minecraft.world.level.levelgen.material.condition.VerticalGradientCondition;
import net.minecraft.world.level.levelgen.material.condition.WaterCondition;
import net.minecraft.world.level.levelgen.material.condition.YCondition;
import net.minecraft.world.level.levelgen.material.condition.NotCondition;
import net.minecraft.world.level.levelgen.material.rule.BandlandsRule;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.OreVeinRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;

/** Bounded scratch for the synchronous evaluation of built-in material rules. */
public final class SurfaceDensityScratch {
    private static final int MAX_SAMPLES = 131_072;
    private static final DensityBuffer[] AVAILABLE = new DensityBuffer[8];
    private static final ThreadLocal<SurfaceDensityScratch> CURRENT = new ThreadLocal<>();

    // The built-in copper and iron rules each sample density and richness.
    private final DensityBuffer[] borrowed = new DensityBuffer[4];
    private MaterialRuleContext context;
    private int count;
    private int remainingChecks = 8192;

    private SurfaceDensityScratch() {
    }

    public static SurfaceDensityScratch enter() {
        var scope = new SurfaceDensityScratch();
        CURRENT.set(scope);
        return scope;
    }

    public static SurfaceDensityScratch current() {
        return CURRENT.get();
    }

    public void bind(MaterialRuleContext context, MaterialRule rule) {
        if (supported(rule, 0)) {
            this.context = context;
        }
    }

    public DensityBuffer acquire(MaterialRuleContext context, int size) {
        if (this.context != context || count == borrowed.length || size <= 0 || size > MAX_SAMPLES) {
            return null;
        }
        DensityBuffer buffer = take(size);
        if (buffer == null) {
            buffer = DensityBuffer.createUnpooled(size);
        } else {
            buffer.fill(0.0F);
        }
        borrowed[count++] = buffer;
        return buffer;
    }

    private static synchronized DensityBuffer take(int size) {
        for (int i = 0; i < AVAILABLE.length; i++) {
            var buffer = AVAILABLE[i];
            if (buffer != null && buffer.size() == size) {
                AVAILABLE[i] = null;
                return buffer;
            }
        }
        return null;
    }

    public void leave(SurfaceDensityScratch previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
        // A failed or nested surface pass still returns only its own buffers.
        synchronized (SurfaceDensityScratch.class) {
            for (int i = 0; i < AVAILABLE.length && count != 0; i++) {
                if (AVAILABLE[i] == null) {
                    AVAILABLE[i] = borrowed[--count];
                }
            }
        }
    }

    private boolean supported(MaterialRule rule, int depth) {
        if (depth == 64 || remainingChecks-- <= 0) {
            return false;
        }
        return switch (rule) {
            case MaterialRule.HolderHolder reference -> supported(reference.holder().value(), depth + 1);
            case SequenceRule sequence -> sequence.sequence().size() <= 64
                && sequence.sequence().stream().allMatch(child -> supported(child, depth + 1));
            case ConditionRule condition -> supportedCondition(condition.ifTrue(), depth + 1)
                && supported(condition.thenRun(), depth + 1);
            case BandlandsRule ignored -> true;
            case BlockRule ignored -> true;
            case OreVeinRule ignored -> true;
            default -> false;
        };
    }

    private boolean supportedCondition(MaterialCondition condition, int depth) {
        if (depth == 64 || remainingChecks-- <= 0) {
            return false;
        }
        return switch (condition) {
            case MaterialCondition.HolderHolder reference -> supportedCondition(reference.holder().value(), depth + 1);
            case NotCondition not -> supportedCondition(not.target(), depth + 1);
            case AbovePreliminarySurfaceCondition ignored -> true;
            case BiomeCondition ignored -> true;
            case HoleCondition ignored -> true;
            case NoiseThresholdCondition ignored -> true;
            case SteepCondition ignored -> true;
            case StoneDepthCondition ignored -> true;
            case TemperatureCondition ignored -> true;
            case VerticalGradientCondition ignored -> true;
            case WaterCondition ignored -> true;
            case YCondition ignored -> true;
            default -> false;
        };
    }
}
