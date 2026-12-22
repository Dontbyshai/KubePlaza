package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.util.Vector;

import java.util.*;

/**
 * Hypixel-style strict arena boundaries for ALL minigames (players + spectators).
 * Also provides sealed glass waiting cages and OP edit-mode bypass.
 */
public class ArenaBounds implements Listener {

    public static class Box {
        public final double minX, maxX, minY, maxY, minZ, maxZ;
        public final double centerX, centerZ;
        public Box(double minX, double maxX, double minY, double maxY, double minZ, double maxZ) {
            this.minX = minX; this.maxX = maxX;
            this.minY = minY; this.maxY = maxY;
            this.minZ = minZ; this.maxZ = maxZ;
            this.centerX = (minX + maxX) / 2.0;
            this.centerZ = (minZ + maxZ) / 2.0;
        }
    }

    private final Map<String, Box> worldBoxes = new HashMap<>();
    private final Map<UUID, Box> playerBoxes = new HashMap<>();
    private final Set<UUID> bypassPlayers = new HashSet<>();
    private final Map<UUID, Long> warnCooldown = new HashMap<>();

    public ArenaBounds() {
        registerWorld("skywars",      new Box(-105, 105, 5, 120, -105, 105));
        registerWorld("skywars_1v1",  new Box(-112, 102, 15, 115, -36, 32));
        registerWorld("bridge",       new Box(-45, 45, 65, 125, -45, 45));
        registerWorld("loupgarou",    new Box(-90, 90, 40, 120, -90, 90));
        registerWorld("duels",        new Box(-55, 55, 50, 110, -55, 55));
        registerWorld("pvp_ffa",      new Box(-65, 65, 50, 115, -65, 65));
        registerWorld("deacoudre",    new Box(-45, 45, 40, 120, -45, 45));
        registerWorld("treino_ponte", new Box(-50, 50, 50, 115, -50, 150));
        registerWorld("bw_1v1",       new Box(-115, 115, 40, 165, -90, 90));
        registerWorld("bw_4teams",    new Box(-90, 90, 70, 168, -90, 90));
        registerWorld("dropper",      new Box(-1050, 600, 0, 260, -1220, 450));
    }

    public void registerWorld(String worldName, Box box) {
        worldBoxes.put(worldName.toLowerCase(), box);
    }

    public void applyWorldBorder(World w) {
        if (w == null) return;
        // Disable visible vanilla striped WorldBorder on all arenas (invisible ArenaBounds protects bounds silently)
        w.getWorldBorder().setCenter(0.0, 0.0);
        w.getWorldBorder().setSize(60000000.0);
    }

    public void setPlayerBox(UUID uid, Box box) {
        if (box == null) playerBoxes.remove(uid);
        else playerBoxes.put(uid, box);
    }

    public void clearPlayerBox(UUID uid) {
        playerBoxes.remove(uid);
    }

    public void setBypass(UUID uid, boolean enable) {
        if (enable) bypassPlayers.add(uid);
        else bypassPlayers.remove(uid);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMove(PlayerMoveEvent e) {
        Location to = e.getTo();
        if (to == null || to.getWorld() == null) return;
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE || bypassPlayers.contains(p.getUniqueId())) return;

        Box box = playerBoxes.get(p.getUniqueId());
        if (box == null) {
            box = worldBoxes.get(to.getWorld().getName().toLowerCase());
        }
        if (box == null) return;

        double x = to.getX(), y = to.getY(), z = to.getZ();
        boolean outHoriz = (x < box.minX || x > box.maxX || z < box.minZ || z > box.maxZ);
        boolean outTop = (y > box.maxY);

        if (outHoriz || outTop) {
            double cx = Math.max(box.minX + 0.5, Math.min(box.maxX - 0.5, x));
            double cz = Math.max(box.minZ + 0.5, Math.min(box.maxZ - 0.5, z));
            double cy = Math.min(box.maxY - 0.5, y);
            Location clamped = new Location(to.getWorld(), cx, cy, cz, to.getYaw(), to.getPitch());
            e.setTo(clamped);
            Vector push = new Vector(box.centerX - x, 0.1, box.centerZ - z);
            if (push.lengthSquared() > 0.01) push.normalize().multiply(0.35);
            p.setVelocity(push);

            long now = System.currentTimeMillis();
            if (now - warnCooldown.getOrDefault(p.getUniqueId(), 0L) > 2500L) {
                warnCooldown.put(p.getUniqueId(), now);
                p.sendMessage("§cTu as atteint les limites de l'arène !");
            }
        }
    }

    public static void buildGlassCage(World w, int cx, int floorY, int cz) {
        if (w == null) return;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                w.getBlockAt(cx + dx, floorY, cz + dz).setType(Material.GLASS);
                w.getBlockAt(cx + dx, floorY + 4, cz + dz).setType(Material.GLASS);
                for (int dy = 1; dy <= 3; dy++) {
                    boolean wall = (Math.abs(dx) == 2 || Math.abs(dz) == 2);
                    w.getBlockAt(cx + dx, floorY + dy, cz + dz).setType(wall ? Material.GLASS : Material.AIR);
                }
            }
        }
    }

    public static void clearGlassCage(World w, int cx, int floorY, int cz) {
        if (w == null) return;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 4; dy++) {
                    if (w.getBlockAt(cx + dx, floorY + dy, cz + dz).getType() == Material.GLASS) {
                        w.getBlockAt(cx + dx, floorY + dy, cz + dz).setType(Material.AIR);
                    }
                }
            }
        }
    }
}
