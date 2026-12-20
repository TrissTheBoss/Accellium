package io.izzel.arclight.fabric.mod;

/** Scratch space for synchronous palette encoding on one thread. */
public final class PalettePackScratch {

    private static final ThreadLocal<PalettePackScratch> CURRENT = ThreadLocal.withInitial(PalettePackScratch::new);

    private int depth;
    private int[] blockIndices;

    private PalettePackScratch() {
    }

    public static PalettePackScratch enter() {
        PalettePackScratch scratch = CURRENT.get();
        ++scratch.depth;
        return scratch;
    }

    public void leave() {
        --this.depth;
    }

    public static int[] blockIndices() {
        PalettePackScratch scratch = CURRENT.get();
        if (scratch.depth != 1) {
            return null;
        }
        if (scratch.blockIndices == null) {
            scratch.blockIndices = new int[4096];
        }
        return scratch.blockIndices;
    }
}
