package io.izzel.arclight.fabric.mod;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;

@Name("accellium.ChunkReadinessDependency")
@Label("Chunk Readiness Dependency")
@Category("Accellium")
@StackTrace(false)
public final class ChunkReadinessEvent extends Event {
    public String stage;
    public String dimension;
    public int chunkX;
    public int chunkZ;
    public int radius;
    public boolean exceptional;
}
