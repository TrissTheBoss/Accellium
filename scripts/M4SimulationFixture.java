import io.papermc.paper.world.chunk.ChunkGenerationState;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.type.Comparator;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public final class M4SimulationFixture extends JavaPlugin implements Listener {
    private static final int GRID = 16;
    private static final int Y = 200;
    private static final int ITEMS = 16;
    private static final int ARENA_Y = Y + 12;
    private static final int ZOMBIES = 32;
    private static final String ARENA_TAG = "m4-simulation-arena";
    private World world;
    private int transfers;
    private int cancellations;
    private int conversions;
    private boolean wrongThread;
    private Instant start;
    private Zombie observedZombie;
    private Location initialPosition;
    private long previousTransferTick = -1;
    private long minimumTransferInterval = Long.MAX_VALUE;

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTask(this, () -> {
            world = Bukkit.getWorlds().getFirst();
            if (world.getBlockAt(15, Y + 3, 15).getType() == Material.GOLD_BLOCK) {
                checked(() -> verifyInventories(true));
            } else {
                checked(this::prepare);
            }
        });
    }

    private void prepare() {
        world.setChunkForceLoaded(0, 0, true);
        for (int x = 0; x < GRID; x++) {
            for (int z = 0; z < GRID; z++) {
                world.getBlockAt(x, Y + 2, z).setType(Material.BARREL, false);
                world.getBlockAt(x, Y + 1, z).setBlockData(
                    Bukkit.createBlockData("minecraft:hopper[facing=down,enabled=true]"), false);
                world.getBlockAt(x, Y, z).setType(Material.BARREL, false);
                inventory(x, Y + 2, z).setItem(0, new ItemStack(Material.COBBLESTONE, ITEMS));
            }
        }
        prepareBlockChecks();
        start = Instant.now();
        getLogger().info("M4_SIMULATION begin " + start);
        Bukkit.getScheduler().runTaskLater(this, () -> checked(() -> verifyInventories(false)), 400);
    }

    @EventHandler
    public void onTransfer(InventoryMoveItemEvent event) {
        var source = event.getSource().getLocation();
        var destination = event.getDestination().getLocation();
        if (source == null || destination == null || source.getWorld() != world ||
            source.getBlockY() != Y + 1 || destination.getBlockY() != Y ||
            source.getBlockX() < 0 || source.getBlockX() >= GRID ||
            source.getBlockZ() < 0 || source.getBlockZ() >= GRID) {
            return;
        }
        wrongThread |= !Bukkit.isPrimaryThread() || event.isAsynchronous();
        transfers++;
        if (source.getBlockX() == 2 && source.getBlockZ() == 0) {
            long tick = world.getFullTime();
            if (previousTransferTick >= 0) {
                minimumTransferInterval = Math.min(minimumTransferInterval, tick - previousTransferTick);
            }
            previousTransferTick = tick;
        }
        if (source.getBlockX() % 3 == 0) {
            event.setCancelled(true);
            cancellations++;
        } else if (source.getBlockX() % 3 == 1) {
            event.setItem(new ItemStack(Material.ANDESITE, event.getItem().getAmount()));
            conversions++;
        }
    }

    private void verifyInventories(boolean reopened) {
        for (int x = 0; x < GRID; x++) {
            for (int z = 0; z < GRID; z++) {
                Inventory source = inventory(x, Y + 2, z);
                Inventory hopper = inventory(x, Y + 1, z);
                Inventory destination = inventory(x, Y, z);
                int stored = count(destination, Material.COBBLESTONE) + count(destination, Material.ANDESITE);
                require(count(source, Material.COBBLESTONE) + count(hopper, Material.COBBLESTONE) + stored == ITEMS,
                    "Item count at " + x + "," + z);
                if (x % 3 == 0) {
                    require(stored == 0, "Cancelled hopper delivered items");
                } else {
                    Material expected = x % 3 == 1 ? Material.ANDESITE : Material.COBBLESTONE;
                    require(count(destination, expected) == ITEMS, "Incomplete hopper transfer at " + x + "," + z);
                }
            }
        }
        verifyBlockChecks();
        if (reopened) {
            require(arenaEntityCount() == ZOMBIES + 1, "Saved arena entity count");
            getLogger().info("M4_SIMULATION reopened");
            return;
        }
        require(cancellations > 0 && conversions > 0 && !wrongThread, "Transfer event contract");
        require(minimumTransferInterval == 8, "Default hopper transfer cooldown: " + minimumTransferInterval);
        getLogger().info("M4_SIMULATION checked transfers=" + transfers + " cancelled=" + cancellations
            + " converted=" + conversions + " minimumTransferInterval=" + minimumTransferInterval
            + " start=" + start + " end=" + Instant.now());
        prepareArena();
    }

    private void prepareBlockChecks() {
        world.getBlockAt(4, ARENA_Y, 4).setType(Material.FURNACE, false);
        world.getBlockAt(4, ARENA_Y + 1, 4).setBlockData(
            Bukkit.createBlockData("minecraft:hopper[facing=down]"), false);
        world.getBlockAt(5, ARENA_Y, 4).setBlockData(
            Bukkit.createBlockData("minecraft:hopper[facing=west]"), false);
        inventory(4, ARENA_Y + 1, 4).setItem(0, new ItemStack(Material.COBBLESTONE, 8));
        inventory(5, ARENA_Y, 4).setItem(0, new ItemStack(Material.COAL, 1));
        world.getBlockAt(12, ARENA_Y - 1, 4).setType(Material.STONE, false);
        world.getBlockAt(11, ARENA_Y, 4).setType(Material.BARREL, false);
        world.getBlockAt(12, ARENA_Y, 4).setBlockData(
            Bukkit.createBlockData("minecraft:comparator[facing=west]"));
        inventory(11, ARENA_Y, 4).setItem(0, new ItemStack(Material.COBBLESTONE, 64));
        world.getBlockAt(9, ARENA_Y, 9).setType(Material.REDSTONE_LAMP, false);
        world.getBlockAt(10, ARENA_Y, 9).setType(Material.REDSTONE_BLOCK);
        Bukkit.getScheduler().runTaskLater(this, () -> checked(() -> {
            require(lampLit(), "Redstone lamp did not power on");
            require(comparatorPowered(), "Comparator did not observe a filled barrel");
            inventory(11, ARENA_Y, 4).clear();
            world.getBlockAt(10, ARENA_Y, 9).setType(Material.AIR);
            require(lampLit(), "Redstone lamp switched off before its scheduled tick");
            Bukkit.getScheduler().runTaskLater(this, () -> checked(() -> {
                require(!lampLit(), "Redstone lamp did not switch off after its scheduled tick");
                require(!comparatorPowered(), "Comparator did not observe an empty barrel");
            }), 8);
        }), 8);
    }

    private boolean lampLit() {
        return ((Lightable) world.getBlockAt(9, ARENA_Y, 9).getBlockData()).isLit();
    }

    private boolean comparatorPowered() {
        return ((Comparator) world.getBlockAt(12, ARENA_Y, 4).getBlockData()).isPowered();
    }

    private void verifyBlockChecks() {
        var furnace = inventory(4, ARENA_Y, 4);
        int input = count(furnace, Material.COBBLESTONE);
        int output = count(furnace, Material.STONE);
        require(output > 0 && input + output == 8, "Sided furnace input, fuel, and item accounting");
        require(!lampLit() && !comparatorPowered(), "Redstone state should remain off");
    }

    private void prepareArena() {
        int floor = ARENA_Y + 8;
        for (int x = 0; x < GRID; x++) {
            for (int z = 0; z < GRID; z++) {
                world.getBlockAt(x, floor, z).setType(Material.STONE, false);
                world.getBlockAt(x, floor + 4, z).setType(Material.STONE, false);
                if (x == 0 || z == 0 || x == GRID - 1 || z == GRID - 1) {
                    for (int y = floor + 1; y < floor + 4; y++) {
                        world.getBlockAt(x, y, z).setType(Material.STONE, false);
                    }
                }
            }
        }
        var target = world.spawn(new Location(world, 12.5, floor + 1, 8.5), Villager.class, villager -> {
            villager.setPersistent(true);
            villager.setInvulnerable(true);
            villager.addScoreboardTag(ARENA_TAG);
        });
        for (int i = 0; i < ZOMBIES; i++) {
            var location = new Location(world, 2.5 + i % 4, floor + 1, 2.5 + i / 4);
            var zombie = world.spawn(location, Zombie.class, entity -> {
                entity.setPersistent(true);
                entity.setRemoveWhenFarAway(false);
                entity.setAdult();
                entity.addScoreboardTag(ARENA_TAG);
            });
            zombie.setTarget(target);
            if (i == 0) {
                observedZombie = zombie;
                initialPosition = location;
            }
        }
        Instant arenaStart = Instant.now();
        Bukkit.getScheduler().runTaskLater(this, () -> checked(() -> {
            require(arenaEntityCount() == ZOMBIES + 1, "Arena entity count");
            require(observedZombie.getLocation().distanceSquared(initialPosition) > 1, "Zombie did not move");
            getLogger().info("M4_SIMULATION arena checked entities=" + arenaEntityCount()
                + " start=" + arenaStart + " end=" + Instant.now());
            verifyChunks();
        }), 400);
    }

    private long arenaEntityCount() {
        return java.util.Arrays.stream(world.getChunkAt(0, 0).getEntities())
            .filter(entity -> entity.getScoreboardTags().contains(ARENA_TAG))
            .count();
    }

    private void verifyChunks() {
        int x = 128;
        int z = -128;
        long start = System.nanoTime();
        world.getChunkGenerationStateAsync(x, z).whenComplete((state, error) ->
            Bukkit.getScheduler().runTask(this, () -> checked(() -> {
                require(error == null, "Async chunk-state request failed: " + error);
                require(state == ChunkGenerationState.NOT_GENERATED, "Fresh chunk state: " + state);
                require(Bukkit.isPrimaryThread(), "Scheduler ran off the primary thread");
                long asyncMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                long syncStart = System.nanoTime();
                var chunk = world.getChunkAt(x, z);
                long syncMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - syncStart);
                require(chunk.getX() == x && chunk.getZ() == z, "Wrong synchronous chunk");
                require(world.getChunkGenerationState(x, z) == ChunkGenerationState.GENERATED,
                    "Loaded chunk state");
                world.getBlockAt(15, Y + 3, 15).setType(Material.GOLD_BLOCK, false);
                world.save();
                getLogger().info("M4_SIMULATION passed asyncStateMs=" + asyncMillis
                    + " syncGenerateMs=" + syncMillis);
            })));
    }

    private Inventory inventory(int x, int y, int z) {
        Block block = world.getBlockAt(x, y, z);
        return ((Container) block.getState()).getInventory();
    }

    private static int count(Inventory inventory, Material material) {
        int total = 0;
        for (ItemStack item : inventory.getContents()) {
            if (item != null && item.getType() == material) {
                total += item.getAmount();
            }
        }
        return total;
    }

    private void checked(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException error) {
            getLogger().severe("M4_SIMULATION failed " + error);
            throw error;
        }
    }

    private static void require(boolean condition, String reason) {
        if (!condition) {
            throw new IllegalStateException(reason);
        }
    }
}
