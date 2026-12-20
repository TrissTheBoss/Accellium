/* Research fixture using locally supplied Minecraft server classes. */
import java.io.BufferedOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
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
        if (args.length != 8 && args.length != 10 && args.length != 11) {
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

        boolean density = args.length == 10 && args[8].equals("density");
        boolean volume = args.length == 11 && args[8].equals("volume");
        if (args.length > 8 && !density && !volume) {
            throw new IllegalArgumentException("Unknown fixture mode");
        }
        if ((density || volume) && (originY != Math.rint(originY)
                || (long) originX + width - 1 > Integer.MAX_VALUE
                || (long) originZ + width - 1 > Integer.MAX_VALUE)) {
            throw new IllegalArgumentException("Density coordinates must fit integer block positions");
        }

        NormalNoise parameters = NormalNoise.createParity(-3, 1.0, 1.0, 1.0);
        Noise noise = parameters.create(RandomSource.create(seed));
        DensitySampler sampler = null;
        if (density) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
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
        Object[] layers = (Object[]) field(NoiseStack.class, "layers").get(stack);
        if (layers.length < 1 || layers.length > 32) {
            throw new IllegalStateException("Unsupported noise layer count: " + layers.length);
        }
        Class<?> layerClass = layers[0].getClass();
        Field layerSampler = field(layerClass, "noise");
        Field layerFrequency = field(layerClass, "frequency");
        Field layerAmplitude = field(layerClass, "amplitude");
        Field perms = field(GradientNoise.class, "perms");
        Field offsetX = field(GradientNoise.class, "offsetX");
        Field offsetY = field(GradientNoise.class, "offsetY");
        Field offsetZ = field(GradientNoise.class, "offsetZ");
        int height = volume ? Integer.parseInt(args[10]) : 1;
        if (height < 1 || height > 32 || (long) width * width * height > 4_000_000L
                || (volume && originY + height - 1 > Integer.MAX_VALUE)) {
            throw new IllegalArgumentException("Invalid volume height or size");
        }
        int count = width * width * height;
        float[] results = new float[count];
        DensityVolume sampleVolume = new DensityVolume(width, height, width, originX, (int) originY, originZ);
        DensityBuffer sampleBuffer = DensityBuffer.createUnpooled(count);
        long[] elapsed = new long[repeats];
        for (int run = -warmups; run < repeats; run++) {
            long start = System.nanoTime();
            if (volume) {
                sampleBuffer.fill(0.0f);
                noise.addToVolume(sampleBuffer, sampleVolume, scale, scale, 1.0f);
                for (int index = 0; index < count; index++) {
                    results[index] = sampleBuffer.get(index);
                }
            } else {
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
        for (Object layer : layers) {
            Object layerNoise = layerSampler.get(layer);
            if (!(layerNoise instanceof PerlinNoise)) {
                throw new IllegalStateException("Unsupported normal noise layer");
            }
            byte[] permutation = (byte[]) perms.get(layerNoise);
            if (permutation.length != 256) {
                throw new IllegalStateException("Unexpected permutation length");
            }
            data.put(permutation);
            data.putDouble(offsetX.getDouble(layerNoise));
            data.putDouble(offsetY.getDouble(layerNoise));
            data.putDouble(offsetZ.getDouble(layerNoise));
            data.putDouble(layerFrequency.getDouble(layer));
            data.putFloat(layerAmplitude.getFloat(layer));
        }
        try (java.io.PrintStream timings = new java.io.PrintStream(new FileOutputStream(FileDescriptor.err))) {
            timings.println(java.util.Arrays.toString(elapsed));
        }
        try (BufferedOutputStream output = new BufferedOutputStream(
                (density || volume) ? Files.newOutputStream(Path.of(args[9])) : new FileOutputStream(FileDescriptor.out))) {
            output.write(data.array());
        }
    }
}
