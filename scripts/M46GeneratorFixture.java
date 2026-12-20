import java.util.Random;
import org.bukkit.Material;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.plugin.java.JavaPlugin;

public final class M46GeneratorFixture extends JavaPlugin {
    @Override
    public ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        return new ChunkGenerator() {
            @Override
            public void generateSurface(WorldInfo world, Random random, int chunkX, int chunkZ, ChunkData data) {
                data.setRegion(0, 64, 0, 16, 65, 16, Material.STONE);
                data.setBlock(0, 65, 0, Math.floorMod(chunkX + chunkZ, 2) == 0
                    ? Material.EMERALD_BLOCK : Material.GOLD_BLOCK);
            }
        };
    }
}
