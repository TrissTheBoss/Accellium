import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordingFile;

/** Reports weighted JFR allocation samples for one measured route or simulation window. */
public final class AllocationProfile {
    private static final double MIB = 1024.0 * 1024.0;
    private static final Map<String, List<String>> ALLOCATION_PATHS = Map.of(
        "lighting section-map copy", List.of("BlockDataLayerStorageMap.copy", "SkyDataLayerStorageMap.copy"),
        "palette re-encoding", List.of("PalettedContainer.reencodeContents"),
        "chunk serialization", List.of("SerializableChunkData.write", "SerializableChunkData.parse"),
        "chunk packet creation", List.of("ClientboundLevelChunkWithLightPacket.", "ClientboundLevelChunkPacketData."));
    private static final Map<String, List<String>> SIMULATION_PATHS = Map.of(
        "hopper processing", List.of("HopperBlockEntity."),
        "spatial queries and collisions", List.of("EntitySection.getEntities", "EntityGetter.getEntityCollisions",
            "Entity.collide", "Entity.push", "KnownEntityList.getEntities"),
        "mob AI and pathfinding", List.of(".ai.", ".world.level.pathfinder."),
        "scheduled block and redstone", List.of("LevelTicks.", "RedStoneWireBlock.", "DiodeBlock.",
            "RedstoneLampBlock.", "ComparatorBlock."));

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            throw new IllegalArgumentException("Expected recording, start instant and end instant");
        }
        var start = Instant.parse(args[1]);
        var end = Instant.parse(args[2]);
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("End must follow start");
        }
        Map<String, Long> types = new HashMap<>();
        Map<String, Long> sites = new HashMap<>();
        Map<String, Long> paths = new HashMap<>();
        Map<String, Long> allocationGroups = new HashMap<>();
        Map<String, Long> simulationSamples = new HashMap<>();
        long samples = 0;
        long bytes = 0;
        try (var recording = new RecordingFile(Path.of(args[0]))) {
            while (recording.hasMoreEvents()) {
                var event = recording.readEvent();
                if (event.getStartTime().isBefore(start) || !event.getStartTime().isBefore(end)) {
                    continue;
                }
                String eventType = event.getEventType().getName();
                if (eventType.equals("jdk.ExecutionSample")) {
                    var thread = event.getThread("sampledThread");
                    if (thread != null && "Server thread".equals(thread.getJavaName())) {
                        simulationSamples.merge("Server thread Java samples", 1L, Long::sum);
                        for (var entry : SIMULATION_PATHS.entrySet()) {
                            if (contains(frames(event), entry.getValue())) {
                                simulationSamples.merge(entry.getKey(), 1L, Long::sum);
                            }
                        }
                    }
                }
                if (!eventType.equals("jdk.ObjectAllocationSample")) {
                    continue;
                }
                long weight = event.getLong("weight");
                samples++;
                bytes += weight;
                types.merge(event.getClass("objectClass").getName(), weight, Long::sum);
                var frames = frames(event);
                sites.merge(frames.isEmpty() ? "(no stack)" : method(frames.getFirst()), weight, Long::sum);
                paths.merge(path(frames), weight, Long::sum);
                for (var entry : ALLOCATION_PATHS.entrySet()) {
                    if (contains(frames, entry.getValue())) {
                        allocationGroups.merge(entry.getKey(), weight, Long::sum);
                    }
                }
            }
        }
        if (samples == 0) {
            throw new IllegalStateException("No allocation samples in the selected window");
        }
        System.out.printf(Locale.ROOT, "samples=%d estimatedMiB=%.3f%n", samples, bytes / MIB);
        print("allocated type", types);
        print("top stack frame", sites);
        print("path", paths);
        print("allocation group (overlapping)", allocationGroups);
        simulationSamples.entrySet().stream().sorted(Map.Entry.comparingByKey())
            .forEach(entry -> System.out.printf(Locale.ROOT, "Java samples\t%d\t%s%n",
                entry.getValue(), entry.getKey()));
    }

    private static List<RecordedFrame> frames(RecordedEvent event) {
        var stack = event.getStackTrace();
        return stack == null ? List.of() : stack.getFrames();
    }

    private static String method(RecordedFrame frame) {
        var method = frame.getMethod();
        return method.getType().getName() + "." + method.getName();
    }

    private static boolean contains(List<RecordedFrame> frames, List<String> methods) {
        for (var frame : frames) {
            String method = method(frame);
            for (String pattern : methods) {
                if (method.contains(pattern)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String path(List<RecordedFrame> frames) {
        List<String> relevant = new ArrayList<>();
        for (var frame : frames) {
            String method = method(frame);
            if (method.startsWith("net.minecraft.") || method.startsWith("io.izzel.arclight.")
                || method.startsWith("org.bukkit.") || method.startsWith("io.netty.")) {
                relevant.add(method);
                if (relevant.size() == 4) {
                    break;
                }
            }
        }
        return relevant.isEmpty() ? "(outside Minecraft, Arclight, Bukkit and Netty)"
            : String.join(" <- ", relevant);
    }

    private static void print(String label, Map<String, Long> groups) {
        groups.entrySet().stream()
            .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                .thenComparing(Map.Entry.comparingByKey()))
            .limit(20)
            .forEach(entry -> System.out.printf(Locale.ROOT, "%s\t%.3f\t%s%n",
                label, entry.getValue() / MIB, entry.getKey()));
    }
}
