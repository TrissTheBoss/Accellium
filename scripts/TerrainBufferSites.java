import java.nio.file.Path;
import java.util.Arrays;
import jdk.jfr.consumer.RecordingFile;

/** Groups JFR allocation sample weights by density-buffer ownership. */
public final class TerrainBufferSites {
    private static final String[] GROUPS = {"ore-vein outputs", "surface scratch misses",
        "vanilla pool misses", "biome outputs", "other buffers"};

    public static void main(String[] args) throws Exception {
        for (String file : args) {
            long[] weights = new long[GROUPS.length];
            long[] samples = new long[GROUPS.length];
            try (var recording = new RecordingFile(Path.of(file))) {
                while (recording.hasMoreEvents()) {
                    var event = recording.readEvent();
                    if (!event.getEventType().getName().equals("jdk.ObjectAllocationSample")
                        || event.getStackTrace() == null) {
                        continue;
                    }
                    boolean buffer = false;
                    boolean ore = false;
                    boolean scratch = false;
                    boolean pooled = false;
                    boolean biome = false;
                    for (var frame : event.getStackTrace().getFrames()) {
                        var method = frame.getMethod();
                        var owner = method.getType().getName();
                        buffer |= owner.endsWith(".DensityBuffer") && method.getName().equals("<init>");
                        ore |= owner.endsWith(".OreVeinRule") && method.getName().equals("compile");
                        scratch |= owner.endsWith(".SurfaceDensityScratch");
                        pooled |= owner.endsWith(".DensityBufferPool") && method.getName().equals("acquire");
                        biome |= owner.endsWith(".MultiNoiseBiomeSource");
                    }
                    if (buffer) {
                        int group = scratch ? 1 : pooled ? 2 : ore ? 0 : biome ? 3 : 4;
                        weights[group] += event.getLong("weight");
                        samples[group]++;
                    }
                }
            }
            System.out.printf("%s%n  total sample weight: %d bytes%n", file, Arrays.stream(weights).sum());
            for (int i = 0; i < GROUPS.length; i++) {
                System.out.printf("  %s: %d bytes, %d samples%n", GROUPS[i], weights[i], samples[i]);
            }
        }
    }
}
