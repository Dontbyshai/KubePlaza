package fr.jielos.deacoudre.components;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.plugin.java.JavaPlugin;

public class ArenaBuilder {

    public static final String WORLD_NAME = "deacoudre";

    public static World ensureArena(JavaPlugin plugin) {
        World world = Bukkit.getWorld(WORLD_NAME);
        if (world == null) {
            WorldCreator wc = new WorldCreator(WORLD_NAME);
            wc.type(WorldType.FLAT);
            wc.generateStructures(false);
            wc.generator(new VoidChunkGenerator());
            world = Bukkit.createWorld(wc);
        }

        world.setDifficulty(Difficulty.PEACEFUL);
        world.setGameRuleValue("doDaylightCycle", "false");
        world.setGameRuleValue("doMobSpawning", "false");
        world.setGameRuleValue("doFireTick", "false");
        world.setGameRuleValue("keepInventory", "true");
        world.setTime(6000L);
        world.setStorm(false);
        world.setThundering(false);
        world.setSpawnLocation(0, 92, 16);

        buildStructure(world);
        plugin.getLogger().info("Arene De a Coudre prete dans le monde '" + WORLD_NAME + "'.");
        return world;
    }

    private static void buildStructure(World w) {
        // 1. Pool floor (y=61) + border (y=62) + water (y=62)
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 8; z++) {
                boolean isInner = (x >= -6 && x <= 6 && z >= -6 && z <= 6);
                boolean isRim = (x >= -7 && x <= 7 && z >= -7 && z <= 7) && !isInner;
                boolean isOuter = !isInner && !isRim;

                if (isInner) {
                    boolean lantern = (x == 0 && z == 0) || (Math.abs(x) == 4 && Math.abs(z) == 4);
                    w.getBlockAt(x, 61, z).setType(lantern ? Material.SEA_LANTERN : Material.PRISMARINE);
                    w.getBlockAt(x, 62, z).setType(Material.STATIONARY_WATER);
                } else if (isRim) {
                    w.getBlockAt(x, 61, z).setType(Material.QUARTZ_BLOCK);
                    w.getBlockAt(x, 62, z).setType(Material.QUARTZ_BLOCK);
                } else if (isOuter) {
                    w.getBlockAt(x, 62, z).setType(Material.SMOOTH_BRICK);
                    if (Math.abs(x) == 8 && Math.abs(z) == 8) {
                        w.getBlockAt(x, 63, z).setType(Material.SEA_LANTERN);
                    }
                }
            }
        }

        // 2. Diving board (plongeoir) at y=87, z=-11..-7, x=-1..1
        for (int x = -1; x <= 1; x++) {
            for (int z = -11; z <= -7; z++) {
                Material mat = (x == 0 && z == -9) ? Material.SEA_LANTERN : Material.QUARTZ_BLOCK;
                w.getBlockAt(x, 87, z).setType(mat);
            }
        }
        // Diving board back & side railings (open toward z=-6 / pool)
        for (int x = -1; x <= 1; x++) {
            w.getBlockAt(x, 88, -11).setType(Material.STAINED_GLASS);
        }
        w.getBlockAt(-1, 88, -10).setType(Material.STAINED_GLASS);
        w.getBlockAt(1, 88, -10).setType(Material.STAINED_GLASS);

        // 3. Waiting / observation deck at y=91, x=-4..4, z=12..20
        for (int x = -4; x <= 4; x++) {
            for (int z = 12; z <= 20; z++) {
                boolean border = (x == -4 || x == 4 || z == 12 || z == 20);
                boolean frontGlass = (z >= 13 && z <= 14 && x >= -3 && x <= 3);
                Material floorMat;
                if (border) {
                    floorMat = Material.QUARTZ_BLOCK;
                } else if (frontGlass) {
                    floorMat = Material.GLASS;
                } else if (x == 0 && z == 16) {
                    floorMat = Material.SEA_LANTERN;
                } else {
                    floorMat = Material.WOOD;
                }
                w.getBlockAt(x, 91, z).setType(floorMat);

                if (border) {
                    boolean corner = (Math.abs(x) == 4 && (z == 12 || z == 20));
                    Block rail = w.getBlockAt(x, 92, z);
                    rail.setType(corner ? Material.SEA_LANTERN : Material.GLASS);
                    if (corner) {
                        w.getBlockAt(x, 93, z).setType(Material.QUARTZ_BLOCK);
                    }
                }
            }
        }
    }
}
