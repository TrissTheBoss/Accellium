/* Standalone fixture using the locally supplied Minecraft server classes. */
import java.io.BufferedOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.NoiseStack;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

public final class TerrainStackFixture extends PerlinNoise {
    private TerrainStackFixture(RandomSource random) {
        super(random);
    }

    private void writeState(ByteBuffer data) {
        data.put(perms);
        data.putDouble(offsetX);
        data.putDouble(offsetY);
        data.putDouble(offsetZ);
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

        RandomSource random = RandomSource.create(seed);
        TerrainStackFixture first = new TerrainStackFixture(random);
        TerrainStackFixture second = new TerrainStackFixture(random);
        NoiseStack stack = NoiseStack.builder().add(first, 1.0, 1.0f).add(second, 2.0, 0.5f).build();
        int count = width * width;
        float[] results = new float[count];
        long[] elapsed = new long[repeats];
        for (int run = -warmups; run < repeats; run++) {
            long start = System.nanoTime();
            for (int row = 0; row < width; row++) {
                for (int column = 0; column < width; column++) {
                    double x = ((double) originX + column) * scale;
                    double z = ((double) originZ + row) * scale;
                    results[row * width + column] = stack.get(x, originY, z);
                }
            }
            long duration = System.nanoTime() - start;
            if (run >= 0) {
                elapsed[run] = duration;
            }
        }
        ByteBuffer data = ByteBuffer.allocate(count * 4 + 560).order(ByteOrder.LITTLE_ENDIAN);
        for (float result : results) {
            data.putFloat(result);
        }
        first.writeState(data);
        second.writeState(data);
        System.err.println(java.util.Arrays.toString(elapsed));
        try (BufferedOutputStream output = new BufferedOutputStream(System.out)) {
            output.write(data.array());
        }
    }
}
