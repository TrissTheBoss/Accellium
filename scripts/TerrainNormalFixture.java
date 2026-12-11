/* Research fixture using locally supplied Minecraft server classes. */
import java.io.BufferedOutputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctionCompiler;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.synth.GradientNoise;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NoiseStack;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

public final class TerrainNormalFixture {
    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field result = owner.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 8 && args.length != 9) {
            throw new IllegalArgumentException("Expected seed, width, x, z, warmups, repeats, y and scale");
        }
        long seed = Long.parseLong(args[0]);
        int width = Integer.parseInt(args[1]);
        int originX = Integer.parseInt(args[2]);
        int originZ = Integer.parseInt(args[3]);
        int warmups = Integer.parseInt(args[4]);
        int repeats = Integer.parseInt(args[5]);
        double originY = Double.parseDouble(args[6]);
        double scale = Double.parseDouble(args[7]);
        if (width < 1 || width > 512 || warmups < 1 || warmups > 50 || repeats < 1 || repeats > 50
                || !Double.isFinite(originY) || Math.abs(originY) > 30000000.0
                || !Double.isFinite(scale) || scale <= 0.0 || scale > 16.0) {
            throw new IllegalArgumentException("Invalid fixture parameters");
        }

        boolean density = args.length == 9 && args[8].equals("density");
        if (args.length == 9 && !density) {
            throw new IllegalArgumentException("Unknown fixture mode");
        }
        if (density && (originY != Math.rint(originY)
                || (long) originX + width - 1 > Integer.MAX_VALUE
                || (long) originZ + width - 1 > Integer.MAX_VALUE)) {
            throw new IllegalArgumentException("Density coordinates must fit integer block positions");
        }

        NormalNoise parameters = NormalNoise.createParity(-3, 1.0, 1.0, 1.0);
        Noise noise = parameters.create(RandomSource.create(seed));
        DensitySampler sampler = null;
        if (density) {
            DensityFunction function = DensityFunctions.square(
                    DensityFunctions.noise(Holder.direct(parameters), scale, scale));
            DensityFunction.CompileContext context = new DensityFunction.CompileContext() {
                public Noise createNoiseSampler(Holder<NormalNoise> holder) {
                    return noise;
                }
                public RandomSource createRandom(Identifier id) {
                    return RandomSource.create(seed);
                }
                public RandomSource createEndIslandRandom() {
                    return RandomSource.create(seed);
                }
            };
            sampler = new DensityFunctionCompiler(context).getSampler(function);
        }
        if (!(noise instanceof NoiseStack stack)) {
            throw new IllegalStateException("Normal noise did not produce a noise stack");
        }
        NoiseStack.Layer[] layers = (NoiseStack.Layer[]) field(NoiseStack.class, "layers").get(stack);
        if (layers.length < 1 || layers.length > 32) {
            throw new IllegalStateException("Unsupported noise layer count: " + layers.length);
        }
        Field perms = field(GradientNoise.class, "perms");
        Field offsetX = field(GradientNoise.class, "offsetX");
        Field offsetY = field(GradientNoise.class, "offsetY");
        Field offsetZ = field(GradientNoise.class, "offsetZ");
        int count = width * width;
        float[] results = new float[count];
        long[] elapsed = new long[repeats];
        for (int run = -warmups; run < repeats; run++) {
            long start = System.nanoTime();
            for (int row = 0; row < width; row++) {
                for (int column = 0; column < width; column++) {
                    double x = ((double) originX + column) * scale;
                    double z = ((double) originZ + row) * scale;
                    results[row * width + column] = density
                            ? sampler.sampleValue(SamplerContext.EMPTY_UNCACHED,
                                    originX + column, (int) originY, originZ + row)
                            : noise.get(x, originY, z);
                }
            }
            long duration = System.nanoTime() - start;
            if (run >= 0) {
                elapsed[run] = duration;
            }
        }
        ByteBuffer data = ByteBuffer.allocate(count * 4 + 4 + layers.length * 292)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (float result : results) {
            data.putFloat(result);
        }
        data.putInt(layers.length);
        for (NoiseStack.Layer layer : layers) {
            if (!(layer.noise() instanceof PerlinNoise)) {
                throw new IllegalStateException("Unsupported normal noise layer");
            }
            Object layerNoise = layer.noise();
            byte[] permutation = (byte[]) perms.get(layerNoise);
            if (permutation.length != 256) {
                throw new IllegalStateException("Unexpected permutation length");
            }
            data.put(permutation);
            data.putDouble(offsetX.getDouble(layerNoise));
            data.putDouble(offsetY.getDouble(layerNoise));
            data.putDouble(offsetZ.getDouble(layerNoise));
            data.putDouble(layer.frequency());
            data.putFloat(layer.amplitude());
        }
        System.err.println(java.util.Arrays.toString(elapsed));
        try (BufferedOutputStream output = new BufferedOutputStream(System.out)) {
            output.write(data.array());
        }
    }
}
