/* Research fixture using locally supplied Minecraft server classes. */
import java.io.BufferedOutputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.util.RandomSource;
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
        if (args.length != 8) {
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

        Noise noise = NormalNoise.createParity(-3, 1.0, 1.0, 1.0).create(RandomSource.create(seed));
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
                    results[row * width + column] = noise.get(x, originY, z);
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
            Object sampler = layer.noise();
            byte[] permutation = (byte[]) perms.get(sampler);
            if (permutation.length != 256) {
                throw new IllegalStateException("Unexpected permutation length");
            }
            data.put(permutation);
            data.putDouble(offsetX.getDouble(sampler));
            data.putDouble(offsetY.getDouble(sampler));
            data.putDouble(offsetZ.getDouble(sampler));
            data.putDouble(layer.frequency());
            data.putFloat(layer.amplitude());
        }
        System.err.println(java.util.Arrays.toString(elapsed));
        try (BufferedOutputStream output = new BufferedOutputStream(System.out)) {
            output.write(data.array());
        }
    }
}
