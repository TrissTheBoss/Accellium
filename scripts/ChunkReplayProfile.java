import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedObject;
import jdk.jfr.consumer.RecordedThread;
import jdk.jfr.consumer.RecordingFile;

/** Reports recorded waits, I/O, generation work and heap samples in specified windows. */
public final class ChunkReplayProfile {
    private static final long NANOS = 1_000_000_000L;
    private static final Set<String> WINDOW_EVENTS = Set.of(
        "jdk.ThreadPark", "jdk.JavaMonitorEnter", "jdk.FileRead", "jdk.FileWrite",
        "jdk.FileForce", "minecraft.ChunkGeneration", "jdk.ExecutionSample",
        "jdk.GCHeapSummary", "jdk.GCPhasePause", "jdk.NativeMethodSample", "accellium.ChunkTaskQueueDelay");

    private static final class Sample {
        long count;
        long total;
        long max;

        void add(long value) {
            count++;
            total += value;
            max = Math.max(max, value);
        }
    }

    private record QueueWait(long total, long submission, long priority, long executor, boolean carryIn) {
        static QueueWait read(RecordedEvent event, long total, boolean carryIn) {
            if (event.hasField("handoffsRecorded") && event.getBoolean("handoffsRecorded")) {
                return new QueueWait(total, event.getLong("submissionToQueueNanos"),
                    event.getLong("queueToExecutorNanos"), event.getLong("executorToStartNanos"), carryIn);
            }
            return new QueueWait(total, -1, -1, -1, carryIn);
        }
    }

    private record Window(String name, long start, long end, Map<String, Sample> groups, List<Long> heap, List<QueueWait> queue) {
        Window(String name, long start, long end) {
            this(name, start, end, new TreeMap<>(), new ArrayList<>(), new ArrayList<>());
            if (start >= end) {
                throw new IllegalArgumentException("Invalid window " + name);
            }
        }

        void add(String key, long value) {
            groups.computeIfAbsent(key, ignored -> new Sample()).add(value);
        }

        private static void printHandoffs(String cohort, List<QueueWait> waits) {
            long count = 0, carryIn = 0, submission = 0, priority = 0, executor = 0;
            for (var wait : waits) {
                if (wait.submission < 0) {
                    continue;
                }
                count++;
                if (wait.carryIn) {
                    carryIn++;
                }
                submission += wait.submission;
                priority += wait.priority;
                executor += wait.executor;
            }
            System.out.printf(Locale.ROOT, "queue handoffs (%s)\t%d/%d\t%d carry-in\t%.3f\t%.3f\t%.3f%n",
                cohort, count, waits.size(), carryIn, submission / 1e6, priority / 1e6, executor / 1e6);
        }

        void print() {
            System.out.println("WINDOW " + name);
            groups.forEach((key, sample) -> System.out.printf(Locale.ROOT,
                "%s\t%d\t%.3f\t%.3f%n", key, sample.count, sample.total / 1e6, sample.max / 1e6));
            if (!queue.isEmpty()) {
                queue.sort(java.util.Comparator.comparingLong(QueueWait::total));
                int p95Index = (int) Math.ceil(queue.size() * 0.95) - 1;
                System.out.printf(Locale.ROOT, "queue ms (recorded only)\t%d\t%.3f\t%.3f\t%.3f%n",
                    queue.size(), queue.get((int) Math.ceil(queue.size() * 0.50) - 1).total / 1e6,
                    queue.get(p95Index).total / 1e6, queue.getLast().total / 1e6);
                if (queue.stream().anyMatch(wait -> wait.submission >= 0)) {
                    printHandoffs("all starts", queue);
                    printHandoffs("P95 and slower", queue.subList(p95Index, queue.size()));
                }
            }
            if (!heap.isEmpty()) {
                heap.sort(Long::compare);
                double median = (heap.get((heap.size() - 1) / 2) + heap.get(heap.size() / 2)) / 2.0;
                System.out.printf(Locale.ROOT, "after-GC heap MiB\t%d\t%.1f\t%.1f\t%.1f%n",
                    heap.size(), heap.getFirst() / 1048576.0, median / 1048576, heap.getLast() / 1048576.0);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Pass a recording path and provide NAME START_EPOCH END_EPOCH lines on stdin");
        }
        List<Window> windows = new ArrayList<>();
        try (var input = new BufferedReader(new InputStreamReader(System.in))) {
            for (String line; (line = input.readLine()) != null;) {
                if (line.isBlank()) {
                    continue;
                }
                var fields = line.strip().split("\\s+");
                windows.add(new Window(fields[0], epoch(fields[1]), epoch(fields[2])));
            }
        }
        Map<String, Integer> roots = new TreeMap<>();
        long oldSamples = 0;
        long suppliedRoots = 0;
        try (var recording = new RecordingFile(Path.of(args[0]))) {
            while (recording.hasMoreEvents()) {
                var event = recording.readEvent();
                String type = event.getEventType().getName();
                if (type.equals("jdk.OldObjectSample")) {
                    oldSamples++;
                    RecordedObject root = event.getValue("root");
                    if (root != null) {
                        suppliedRoots++;
                    }
                    String path = retainingPath(event);
                    if (path != null) {
                        roots.merge(path, 1, Integer::sum);
                    }
                    continue;
                }
                if (!WINDOW_EVENTS.contains(type)) {
                    continue;
                }
                long start = nanos(event.getStartTime());
                long end = nanos(event.getEndTime());
                for (var window : windows) {
                    if (start < window.end && end >= window.start) {
                        long duration = Math.max(0, Math.min(end, window.end) - Math.max(start, window.start));
                        if (type.equals("accellium.ChunkTaskQueueDelay")) {
                            if (end >= window.start && end < window.end) {
                                window.queue.add(QueueWait.read(event, end - start, start < window.start));
                            }
                        } else {
                            addEvent(window, type, event, duration);
                        }
                    }
                }
            }
        }
        System.out.println("RECORDING " + args[0]);
        System.out.println("TIME GROUPS: label, count, sum ms, max ms (sample groups use count only)");
        windows.forEach(Window::print);
        System.out.printf("OLD OBJECT SAMPLES: %d total, %d with GC roots%n", oldSamples, suppliedRoots);
        roots.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(16)
            .forEach(entry -> System.out.println(entry.getValue() + "\t" + entry.getKey()));
    }

    private static void addEvent(Window window, String type, RecordedEvent event, long duration) {
        switch (type) {
            case "jdk.ThreadPark", "jdk.JavaMonitorEnter" -> {
                if (threadName(event.getThread()).equals("Server thread")) {
                    window.add((type.equals("jdk.ThreadPark") ? "main park/" : "main monitor/") + waitKind(event), duration);
                }
            }
            case "jdk.FileRead", "jdk.FileWrite", "jdk.FileForce" -> {
                String path = event.getString("path");
                if (path != null && (path.endsWith(".mca") || path.endsWith(".mcc"))) {
                    String directory = path.replace('\\', '/');
                    String storage = directory.contains("/entities/") ? "entities"
                        : directory.contains("/poi/") ? "poi" : "chunk";
                    String operation = regionOperation(event);
                    window.add("region/" + storage + "/" + operation, duration);
                }
            }
            case "minecraft.ChunkGeneration" -> {
                String stage = event.getString("status");
                window.add("generation/" + stage, duration);
                if (threadName(event.getThread()).equals("Server thread")) {
                    window.add("generation committed on main/" + stage, duration);
                }
            }
            case "jdk.NativeMethodSample" -> addNetworkSamples(window, event, "Native samples/");
            case "jdk.ExecutionSample" -> {
                addNetworkSamples(window, event, "Java samples/");
                RecordedThread thread = event.getValue("sampledThread");
                String name = threadName(thread);
                if (name.startsWith("Worker-Main") || name.startsWith("IO-Worker") || name.equals("Server thread")) {
                    window.add("Java samples/" + name, 0);
                    if (name.equals("Server thread")) {
                        window.add("main execution/" + waitKind(event), 0);
                    }
                }
            }
            case "jdk.GCHeapSummary" -> {
                if ("After GC".equals(event.getString("when"))) {
                    window.heap.add(event.getLong("heapUsed"));
                }
            }
            case "jdk.GCPhasePause" -> window.add("GC pause", duration);
            default -> { }
        }
    }

    private static void addNetworkSamples(Window window, RecordedEvent event, String prefix) {
        var stack = event.getStackTrace();
        if (stack == null) {
            return;
        }
        boolean compression = false;
        boolean encode = false;
        boolean chunkPacket = false;
        boolean tracking = false;
        for (var frame : stack.getFrames()) {
            var owner = frame.getMethod().getType().getName();
            compression |= owner.equals("net.minecraft.network.CompressionEncoder");
            encode |= owner.equals("net.minecraft.network.PacketEncoder");
            chunkPacket |= owner.endsWith(".ClientboundLevelChunkWithLightPacket")
                || owner.endsWith(".ClientboundLevelChunkPacketData");
            tracking |= owner.endsWith(".ChunkMap$TrackedEntity") || owner.endsWith(".ServerEntity");
        }
        if (compression) window.add(prefix + "outbound compression", 0);
        if (encode) window.add(prefix + "packet encoding", 0);
        if (chunkPacket) window.add(prefix + "chunk packet preparation or encoding", 0);
        if (tracking) window.add(prefix + "entity tracking", 0);
    }

    private static String regionOperation(RecordedEvent event) {
        String type = event.getEventType().getName();
        if (!type.equals("jdk.FileWrite")) {
            return type.equals("jdk.FileRead") ? "read" : "force";
        }
        var stack = event.getStackTrace();
        if (stack == null) {
            return "write unknown";
        }
        for (var frame : stack.getFrames()) {
            var method = frame.getMethod();
            if (method.getType().getName().endsWith(".RegionFile") && method.getName().equals("writeHeader")) {
                return "write header";
            }
        }
        return "write other";
    }

    private static String waitKind(RecordedEvent event) {
        var stack = event.getStackTrace();
        if (stack == null) {
            return "unknown";
        }
        boolean pacing = false;
        for (var frame : stack.getFrames()) {
            var method = frame.getMethod();
            var owner = method.getType().getName();
            var name = method.getName();
            if (owner.endsWith(".ChunkMap") && name.contains("GenerationState")) {
                return "Bukkit generation-state lookup";
            }
            if (owner.endsWith(".ServerChunkCache") && name.equals("getChunk")) {
                return "synchronous chunk";
            }
            if (owner.endsWith(".MinecraftServer") && (name.equals("waitForTasks") || name.equals("waitUntilNextTick"))) {
                pacing = true;
            }
        }
        return pacing ? "tick pacing" : "other";
    }

    private static String retainingPath(RecordedEvent event) {
        RecordedObject object = event.getValue("object");
        var path = new ArrayList<String>();
        boolean chunkRelated = false;
        for (int depth = 0; object != null && depth < 8; depth++) {
            var type = object.getClass("type").getName();
            chunkRelated |= type.contains(".world.level.chunk.") || type.endsWith(".ChunkHolder")
                || type.endsWith(".DataLayer");
            path.add(type);
            RecordedObject reference = object.getValue("referrer");
            object = reference == null ? null : reference.getValue("object");
        }
        return chunkRelated ? String.join(" <- ", path) : null;
    }

    private static String threadName(RecordedThread thread) {
        return thread == null || thread.getJavaName() == null ? "<unavailable>" : thread.getJavaName();
    }

    private static long epoch(String value) {
        return new BigDecimal(value).movePointRight(9).longValue();
    }

    private static long nanos(Instant time) {
        return time.getEpochSecond() * NANOS + time.getNano();
    }
}
