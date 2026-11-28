package pl.soplay.paper;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

/** Small static maps, generated once per world. */
final class LobbyMap {
    static final int FLOOR = 80;
    private static final String VERSION = "soplay-map-1";

    private LobbyMap() {}

    static Location spawn(World world) {
        return new Location(world, 0.5, FLOOR + 1, 6.5, 180, 0);
    }

    static Location build(World world, boolean queue) {
        var spawn = queue ? new Location(world, 0.5, FLOOR + 1, 0.5) : spawn(world);
        String marker = VERSION + (queue ? "-queue" : "-lobby");
        var key = new org.bukkit.NamespacedKey("soplay", marker);
        var data = world.getPersistentDataContainer();
        if (!data.has(key)) {
            if (queue) {
                fill(world, -5, FLOOR, -5, 5, FLOOR, 5, Material.BARRIER);
            } else {
                plaza(world);
            }
            data.set(key, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        }
        world.setSpawnLocation(spawn);
        return spawn;
    }

    private static void plaza(World world) {
        // Terraced underside and circular plaza. The map fits within 33 × 33 blocks.
        for (int z = -16; z <= 16; z++) {
            for (int x = -16; x <= 16; x++) {
                int distance = x * x + z * z;
                if (distance > 256) {
                    continue;
                }
                int depth = distance < 64 ? 5 : distance < 144 ? 3 : 1;
                fill(world, x, FLOOR - depth, z, x, FLOOR - 1, z, Material.POLISHED_DEEPSLATE);
                Material top = distance >= 225 ? Material.WAXED_OXIDIZED_CUT_COPPER
                        : Math.abs(x) <= 2 || Math.abs(z) <= 2 ? Material.SMOOTH_QUARTZ
                        : ((x + z) & 1) == 0 ? Material.STONE_BRICKS : Material.SMOOTH_STONE;
                block(world, x, FLOOR, z, top);
            }
        }
        fill(world, -8, FLOOR, -10, 8, FLOOR, -5, Material.DARK_PRISMARINE);
        arch(world, 11);
        for (int x : new int[] {-10, 10}) {
            for (int z : new int[] {-5, 6}) {
                fill(world, x - 1, FLOOR, z - 1, x + 1, FLOOR, z + 1, Material.MOSS_BLOCK);
                block(world, x, FLOOR + 1, z, Material.FLOWERING_AZALEA);
                block(world, x - 1, FLOOR + 1, z + 1, Material.LANTERN);
            }
        }
        for (int x : new int[] {-6, 6}) {
            block(world, x, FLOOR + 1, 2, Material.POLISHED_DEEPSLATE_WALL);
            block(world, x, FLOOR + 2, 2, Material.SEA_LANTERN);
        }
    }

    private static void arch(World world, int z) {
        for (int x : new int[] {-4, 4}) {
            fill(world, x, FLOOR + 1, z, x, FLOOR + 4, z, Material.QUARTZ_PILLAR);
            block(world, x, FLOOR + 5, z, Material.SEA_LANTERN);
        }
        fill(world, -3, FLOOR + 5, z, 3, FLOOR + 5, z, Material.DARK_PRISMARINE);
        fill(world, -2, FLOOR + 6, z, 2, FLOOR + 6, z, Material.WAXED_OXIDIZED_CUT_COPPER);
    }

    private static void fill(World world, int x1, int y1, int z1, int x2, int y2, int z2, Material material) {
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) {
                for (int y = y1; y <= y2; y++) {
                    block(world, x, y, z, material);
                }
            }
        }
    }

    private static void block(World world, int x, int y, int z, Material material) {
        world.getBlockAt(x, y, z).setType(material, false);
    }
}
