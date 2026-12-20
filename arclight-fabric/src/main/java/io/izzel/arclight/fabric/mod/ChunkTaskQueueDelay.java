package io.izzel.arclight.fabric.mod;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;
import jdk.jfr.Threshold;
import jdk.jfr.Timespan;

@Name("accellium.ChunkTaskQueueDelay")
@Label("Chunk Task Submission to Start")
@Category("Accellium")
@StackTrace(false)
@Threshold("2 ms")
public final class ChunkTaskQueueDelay extends Event {
    @Label("Dispatcher")
    public int dispatcherId;

    @Label("Scheduler")
    public String scheduler;

    @Label("Chunk X")
    public int chunkX;
    @Label("Chunk Z")
    public int chunkZ;

    @Label("Submission to Priority Queue")
    @Timespan(Timespan.NANOSECONDS)
    public long submissionToQueueNanos;

    @Label("Priority Queue to Executor Handoff")
    @Timespan(Timespan.NANOSECONDS)
    public long queueToExecutorNanos;

    @Label("Executor Handoff to Task Start")
    @Timespan(Timespan.NANOSECONDS)
    public long executorToStartNanos;

    @Label("Handoffs Recorded")
    public boolean handoffsRecorded;

    @Name("accellium.ChunkBatchPending")
    @Label("Chunk Batch Pending After Handoff")
    @Category("Accellium")
    @StackTrace(false)
    public static final class BatchPending extends Event {
        public int dispatcherId;
    }

    @Name("accellium.ChunkPollDeferred")
    @Label("Chunk Poll Deferred With Work Available")
    @Category("Accellium")
    @StackTrace(false)
    public static final class PollDeferred extends Event {
        public int dispatcherId;
    }

    public static final class ProfiledTask implements Runnable {
        private final Runnable task;
        private final ChunkTaskQueueDelay event;
        private final long submittedAt;
        private long queuedAt;
        private long handedOffAt;
        private boolean queued;
        private boolean handedOff;

        public ProfiledTask(Runnable task, ChunkTaskQueueDelay event) {
            this.task = task;
            this.event = event;
            this.submittedAt = System.nanoTime();
            event.begin();
        }

        public void queued() {
            queuedAt = System.nanoTime();
            queued = true;
        }

        public void handedOff() {
            handedOffAt = System.nanoTime();
            handedOff = true;
        }

        @Override
        public void run() {
            long startedAt = System.nanoTime();
            event.end();
            if (queued && handedOff) {
                event.submissionToQueueNanos = queuedAt - submittedAt;
                event.queueToExecutorNanos = handedOffAt - queuedAt;
                event.executorToStartNanos = startedAt - handedOffAt;
                event.handoffsRecorded = true;
            }
            event.commit();
            task.run();
        }
    }
}
