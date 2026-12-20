import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import jdk.jfr.consumer.RecordingFile;

/** Measures interval overlap by dispatcher for the slowest recorded queue starts. */
public final class ChunkDispatchProfile {
    private record Interval(long start, long end) {}
    private record Wait(int dispatcher, String scheduler, long start, long end, long total) {}

    private static long nanos(Instant time) {
        return time.getEpochSecond() * 1_000_000_000L + time.getNano();
    }

    private static void merge(Map<Integer, List<Interval>> groups) {
        groups.replaceAll((id, intervals) -> {
            intervals.sort(Comparator.comparingLong(Interval::start));
            List<Interval> result = new ArrayList<>();
            for (var interval : intervals) {
                if (!result.isEmpty() && result.getLast().end >= interval.start) {
                    var previous = result.removeLast();
                    result.add(new Interval(previous.start, Math.max(previous.end, interval.end)));
                } else {
                    result.add(interval);
                }
            }
            return result;
        });
    }

    private static long overlap(List<Interval> intervals, Wait wait) {
        int low = 0;
        int high = intervals.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (intervals.get(mid).end <= wait.start) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        long total = 0;
        for (int i = low; i < intervals.size(); i++) {
            var interval = intervals.get(i);
            if (interval.start >= wait.end) {
                break;
            }
            total += Math.min(interval.end, wait.end) - Math.max(interval.start, wait.start);
        }
        return total;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            throw new IllegalArgumentException("Expected recording, start instant and end instant");
        }
        long start = nanos(Instant.parse(args[1]));
        long end = nanos(Instant.parse(args[2]));
        if (start >= end) {
            throw new IllegalArgumentException("End must follow start");
        }
        Map<Integer, List<Interval>> batches = new HashMap<>();
        Map<Integer, List<Interval>> deferrals = new HashMap<>();
        List<Wait> waits = new ArrayList<>();
        long batchEvents = 0;
        long deferredEvents = 0;
        try (var recording = new RecordingFile(Path.of(args[0]))) {
            while (recording.hasMoreEvents()) {
                var event = recording.readEvent();
                long eventEnd = nanos(event.getEndTime());
                switch (event.getEventType().getName()) {
                    case "accellium.ChunkBatchPending", "accellium.ChunkPollDeferred" -> {
                        boolean batch = event.getEventType().getName().equals("accellium.ChunkBatchPending");
                        var target = batch ? batches : deferrals;
                        target.computeIfAbsent(event.getInt("dispatcherId"), id -> new ArrayList<>())
                            .add(new Interval(nanos(event.getStartTime()), eventEnd));
                        if (batch) {
                            batchEvents++;
                        } else {
                            deferredEvents++;
                        }
                    }
                    case "accellium.ChunkTaskQueueDelay" -> {
                        if (eventEnd < start || eventEnd >= end || !event.hasField("dispatcherId")
                            || !event.getBoolean("handoffsRecorded")) {
                            continue;
                        }
                        long handoff = eventEnd - event.getLong("executorToStartNanos");
                        long queued = handoff - event.getLong("queueToExecutorNanos");
                        waits.add(new Wait(event.getInt("dispatcherId"), event.getString("scheduler"),
                            queued, handoff, event.getDuration().toNanos()));
                    }
                    default -> { }
                }
            }
        }
        if (waits.isEmpty() || batchEvents == 0) {
            throw new IllegalStateException("Recording lacks task starts or pending-batch events");
        }
        Map<Integer, List<Interval>> combined = new HashMap<>();
        for (var source : List.of(batches, deferrals)) {
            source.forEach((id, intervals) -> combined.computeIfAbsent(id, key -> new ArrayList<>()).addAll(intervals));
        }
        merge(batches);
        merge(deferrals);
        merge(combined);
        waits.sort(Comparator.comparingLong(Wait::total));
        int p95 = (int) Math.ceil(waits.size() * 0.95) - 1;
        Map<String, long[]> totals = new TreeMap<>();
        for (var wait : waits.subList(p95, waits.size())) {
            long[] totalsForScheduler = totals.computeIfAbsent(wait.scheduler, key -> new long[5]);
            totalsForScheduler[0]++;
            totalsForScheduler[1] += wait.end - wait.start;
            totalsForScheduler[2] += overlap(batches.getOrDefault(wait.dispatcher, List.of()), wait);
            totalsForScheduler[3] += overlap(deferrals.getOrDefault(wait.dispatcher, List.of()), wait);
            totalsForScheduler[4] += overlap(combined.getOrDefault(wait.dispatcher, List.of()), wait);
        }
        System.out.printf(Locale.ROOT, "starts=%d p95_ms=%.3f batch_events=%d deferred_poll_events=%d%n",
            waits.size(), waits.get(p95).total / 1e6, batchEvents, deferredEvents);
        System.out.println("scheduler, slow starts, queue ms, pending batch ms, deferred poll ms, union ms");
        totals.forEach((scheduler, value) -> System.out.printf(Locale.ROOT, "%s\t%d\t%.3f\t%.3f\t%.3f\t%.3f%n",
            scheduler, value[0], value[1] / 1e6, value[2] / 1e6, value[3] / 1e6, value[4] / 1e6));
    }
}
