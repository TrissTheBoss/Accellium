package io.izzel.arclight.fabric.mod;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.synth.GradientNoise;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NoiseStack;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.slf4j.LoggerFactory;

public final class TerrainOpenCl {
    private static final String WORKER = System.getProperty("accellium.opencl.worker");
    private static final boolean PERSISTENT = Boolean.getBoolean("accellium.opencl.persistent");
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static final AtomicBoolean REPORTED = new AtomicBoolean();
    private static volatile boolean disabled;

    private TerrainOpenCl() {
    }

    public static void compare(Noise noise, DensityVolume volume, double xz, double y, DensityBuffer cpu) {
        int count = cpu.size();
        if (WORKER == null || disabled || count < 256 || count > 131072 || volume.size() != count
                || !Double.isFinite(xz) || !Double.isFinite(y)
                || noise.getClass().getSuperclass() != NoiseStack.class || !BUSY.compareAndSet(false, true)) {
            return;
        }

        boolean submitted = false;
        try {
            if (disabled) {
                return;
            }
            Object[] layers = (Object[]) field(NoiseStack.class, "layers").get(noise);
            if (layers.length == 0 || layers.length > 32) {
                return;
            }
            Class<?> layerType = layers[0].getClass();
            Field sampler = field(layerType, "noise");
            Field frequency = field(layerType, "frequency");
            Field amplitude = field(layerType, "amplitude");
            Field perms = field(GradientNoise.class, "perms");
            Field offsetX = field(GradientNoise.class, "offsetX");
            Field offsetY = field(GradientNoise.class, "offsetY");
            Field offsetZ = field(GradientNoise.class, "offsetZ");
            ByteBuffer input = ByteBuffer.allocate(56 + layers.length * 300).order(ByteOrder.LITTLE_ENDIAN);
            input.putInt(volume.sizeX()).putInt(volume.sizeY()).putInt(volume.sizeZ());
            input.putInt(volume.minBlockX()).putInt(volume.minBlockY()).putInt(volume.minBlockZ());
            input.putInt(volume.stepBlockX()).putInt(volume.stepBlockY()).putInt(volume.stepBlockZ());
            input.putInt(layers.length).putDouble(xz).putDouble(y);
            for (Object layer : layers) {
                Object perlin = sampler.get(layer);
                if (perlin.getClass() != PerlinNoise.class) {
                    return;
                }
                double factor = frequency.getDouble(layer);
                input.put((byte[]) perms.get(perlin));
                input.putDouble(offsetX.getDouble(perlin)).putDouble(offsetY.getDouble(perlin))
                        .putDouble(offsetZ.getDouble(perlin)).putDouble(xz * factor).putDouble(y * factor)
                        .putFloat(amplitude.getFloat(layer));
            }
            // Generation can reuse the sampler and buffer as soon as this hook returns.
            int[] expected = new int[count];
            for (int i = 0; i < count; i++) {
                expected[i] = Float.floatToRawIntBits(cpu.get(i));
            }
            byte[] request = input.array();
            VerificationWorker.EXECUTOR.execute(() -> verify(request, expected));
            submitted = true;
        } catch (RejectedExecutionException ignored) {
            // The worker is finishing another request or shutting down.
        } catch (ReflectiveOperationException | RuntimeException error) {
            disable(error);
        } finally {
            if (!submitted) {
                BUSY.set(false);
            }
        }
    }

    private static void verify(byte[] request, int[] expected) {
        try {
            ByteBuffer gpu = PERSISTENT
                    ? VerificationWorker.SESSION.execute(request, expected.length)
                    : execute(request, expected.length);
            for (int i = 0; i < expected.length; i++) {
                if (gpu.getInt(i * 4) != expected[i]) {
                    throw new IOException("bitwise parity failed at sample " + i);
                }
            }
            if (REPORTED.compareAndSet(false, true)) {
                LoggerFactory.getLogger(TerrainOpenCl.class).info("OpenCL terrain verified its first volume of {} samples", expected.length);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException error) {
            disable(error);
            if (PERSISTENT) {
                VerificationWorker.SESSION.close();
            }
        } finally {
            BUSY.set(false);
        }
    }

    private static class VerificationWorker {
        private static final PersistentWorker SESSION = PERSISTENT ? new PersistentWorker() : null;
        private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(
                0, 1, 30, TimeUnit.SECONDS, new SynchronousQueue<>(),
                Thread.ofPlatform().daemon().name("Accellium OpenCL verifier").factory()) {
            @Override
            protected void terminated() {
                if (SESSION != null) {
                    SESSION.close();
                }
            }
        };

        static {
            try {
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    EXECUTOR.shutdownNow();
                    try {
                        EXECUTOR.awaitTermination(2, TimeUnit.SECONDS);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                    }
                }, "Accellium OpenCL shutdown"));
            } catch (IllegalStateException ignored) {
                EXECUTOR.shutdownNow();
            }
        }
    }

    private static void disable(Exception error) {
        disabled = true;
        LoggerFactory.getLogger(TerrainOpenCl.class).warn("OpenCL terrain disabled for this process. Using CPU volumes", error);
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field result = owner.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }

    private static ByteBuffer execute(byte[] input, int count) throws IOException, InterruptedException {
        Path request = Files.createTempFile("accellium-opencl-", ".request");
        Process process = null;
        try {
            Files.write(request, input);
            process = workerProcess(request, false).start();
            if (!process.waitFor(5, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("OpenCL worker timed out or failed");
            }
            return readResponse(request, count);
        } finally {
            try {
                if (process != null && process.isAlive()) {
                    process.destroyForcibly();
                    process.waitFor(1, TimeUnit.SECONDS);
                }
            } finally {
                Files.deleteIfExists(request);
            }
        }
    }

    private static ProcessBuilder workerProcess(Path path, boolean persistent) {
        var builder = new ProcessBuilder(System.getProperty("accellium.opencl.python", "python"),
                Path.of(WORKER).toAbsolutePath().toString());
        if (persistent) {
            builder.command().add("--persistent");
        }
        builder.command().add(path.toString());
        builder.command().add(System.getProperty("accellium.opencl.device", "0"));
        return builder.redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD);
    }

    private static ByteBuffer readResponse(Path path, int count) throws IOException {
        try (var response = Files.newInputStream(path)) {
            byte[] result = response.readNBytes(count * 4 + 1);
            if (result.length != count * 4) {
                throw new IOException("invalid OpenCL response size");
            }
            return ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN);
        }
    }

    // The verifier serializes all requests and closes the session after its last task.
    private static final class PersistentWorker {
        private Path directory;
        private Process process;

        ByteBuffer execute(byte[] input, int count) throws IOException, InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            if (process == null) {
                directory = Files.createTempDirectory("accellium-opencl-");
                process = workerProcess(directory, true).start();
            }
            Files.write(directory.resolve("request"), input);
            // Only one byte can be outstanding. Payloads travel through the bounded request file.
            var notifications = process.getOutputStream();
            notifications.write(1);
            notifications.flush();

            Path response = directory.resolve("response");
            while (!Files.exists(response)) {
                if (!process.isAlive() || System.nanoTime() - deadline >= 0) {
                    throw new IOException("persistent OpenCL worker timed out or failed");
                }
                Thread.sleep(2);
            }
            ByteBuffer result = readResponse(response, count);
            Files.delete(response);
            return result;
        }

        void close() {
            if (directory == null) {
                return;
            }
            boolean interrupted = Thread.interrupted();
            try {
                if (process != null && process.isAlive()) {
                    process.destroyForcibly();
                    process.waitFor(1, TimeUnit.SECONDS);
                }
            } catch (InterruptedException error) {
                interrupted = true;
            } finally {
                process = null;
                Path workspace = directory;
                directory = null;
                try {
                    Files.deleteIfExists(workspace.resolve("request"));
                    Files.deleteIfExists(workspace.resolve("response.tmp"));
                    Files.deleteIfExists(workspace.resolve("response"));
                    Files.deleteIfExists(workspace);
                } catch (IOException error) {
                    LoggerFactory.getLogger(TerrainOpenCl.class).warn("Unable to clean up OpenCL worker files", error);
                } finally {
                    if (interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        }
    }
}
