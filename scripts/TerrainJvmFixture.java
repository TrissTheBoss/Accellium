/*
 * Generates a small research fixture using the locally supplied Minecraft server.
 * The server jar and its libraries are intentionally not distributed with this tool.
 */
import java.io.BufferedOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

public final class TerrainJvmFixture extends PerlinNoise {
    private TerrainJvmFixture(long seed) {
        super(RandomSource.create(seed));
    }

    private int gradient(int x, int y, int z) {
        return permute(permute(permute(x) + y) + z) & 15;
    }

    private void sample(ByteBuffer result, int index, int count, double x, double y, double z) {
        double shiftedX = wrap(x) + offsetX;
        double shiftedY = wrap(y) + offsetY;
        double shiftedZ = wrap(z) + offsetZ;
        int cellX = (int) Math.floor(shiftedX);
        int cellY = (int) Math.floor(shiftedY);
        int cellZ = (int) Math.floor(shiftedZ);
        float fractionX = (float) (shiftedX - cellX);
        float fractionY = (float) (shiftedY - cellY);
        float fractionZ = (float) (shiftedZ - cellZ);
        int packed = 0;
        for (int corner = 0; corner < 8; corner++) {
            int value = gradient(cellX + (corner & 1), cellY + ((corner >> 1) & 1),
                    cellZ + ((corner >> 2) & 1));
            packed |= value << (corner * 4);
        }
        result.putFloat(index * 4, fractionX);
        result.putFloat((count + index) * 4, fractionY);
        result.putFloat((2 * count + index) * 4, fractionZ);
        result.putFloat((3 * count + index) * 4, fractionY);
        result.putInt((4 * count + index) * 4, packed);
        result.putFloat((5 * count + index) * 4, get(x, y, z));
        result.putInt((6 * count + index) * 4, cellX);
        result.putInt((7 * count + index) * 4, cellY);
        result.putInt((8 * count + index) * 4, cellZ);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 8) {
            throw new IllegalArgumentException("Expected seed, width, x origin, z origin, warmups, repeats, y and scale");
        }
        long seed = Long.parseLong(args[0]);
        int width = Integer.parseInt(args[1]);
        int originX = Integer.parseInt(args[2]);
        int originZ = Integer.parseInt(args[3]);
        int warmups = Integer.parseInt(args[4]);
        int repeats = Integer.parseInt(args[5]);
        double originY = Double.parseDouble(args[6]);
        double scale = Double.parseDouble(args[7]);
        if (!Double.isFinite(originY) || Math.abs(originY) > 30000000.0
                || !Double.isFinite(scale) || scale <= 0.0 || scale > 16.0) {
            throw new IllegalArgumentException("Invalid y coordinate or scale");
        }
        if (warmups < 1 || warmups > 50 || repeats < 1 || repeats > 50) {
            throw new IllegalArgumentException("Warmups and repeats must be between 1 and 50");
        }
        if (width < 1 || width > 512) {
            throw new IllegalArgumentException("Width must be between 1 and 512");
        }
        int count = width * width;
        ByteBuffer data = ByteBuffer.allocate(count * 36 + 280).order(ByteOrder.LITTLE_ENDIAN);
        TerrainJvmFixture noise = new TerrainJvmFixture(seed);
        for (int row = 0; row < width; row++) {
            for (int column = 0; column < width; column++) {
                double x = ((double) originX + column) * scale;
                double z = ((double) originZ + row) * scale;
                noise.sample(data, row * width + column, count, x, originY, z);
            }
        }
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
        for (int index = 0; index < count; index++) {
            if (Float.floatToRawIntBits(results[index]) != data.getInt((5 * count + index) * 4)) {
                throw new IllegalStateException("JVM output changed at sample " + index);
            }
        }
        System.err.println(java.util.Arrays.toString(elapsed));
        data.position(count * 36);
        data.put(noise.perms);
        data.putDouble(noise.offsetX);
        data.putDouble(noise.offsetY);
        data.putDouble(noise.offsetZ);
        try (BufferedOutputStream output = new BufferedOutputStream(System.out)) {
            output.write(data.array());
        }
    }
}
