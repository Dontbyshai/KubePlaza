package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class BridgePracticeManager implements Listener {

    public static final String WORLD_NAME = "treino_ponte";
    private static final int LANES = 10;
    private static final int SPACING = 16;
    private static final int BASE_Y = 80;
    private static final int GOAL_Z = 40;

    private final ShaiMinigamesPlugin plugin;
    private World world;
    private final Map<UUID, Integer> playerLane = new HashMap<>();
    private final Map<UUID, Long> startTimes = new HashMap<>();
    private final Map<UUID, List<Location>> placedBlocks = new HashMap<>();
    private final File recordsFile;
    private final YamlConfiguration records;

    public BridgePracticeManager(ShaiMinigamesPlugin plugin) {
        this.plugin = plugin;
        this.recordsFile = new File(plugin.getDataFolder(), "bridge_records.yml");
        this.records = YamlConfiguration.loadConfiguration(recordsFile);
        this.world = WorldUtils.getOrCreateVoidWorld(WORLD_NAME, () -> buildLanes(Bukkit.getWorld(WORLD_NAME)));
        if (world.getBlockAt(0, BASE_Y, 0).getType() == Material.AIR) {
            buildLanes(world);
            world.save();
        }
    }

    private void buildLanes(World w) {
        if (w == null) return;
        for (int lane = 0; lane < LANES; lane++) {
            int cx = lane * SPACING;
            // Start island z = 0..4
            for (int dx = -2; dx <= 2; dx++) {
                for (int z = 0; z <= 4; z++) {
                    WorldUtils.setBlock(w, cx + dx, BASE_Y, z, (Math.abs(dx) == 2 || z == 0) ? Material.QUARTZ_BLOCK : Material.SMOOTH_BRICK, 0);
                }
            }
            WorldUtils.setBlock(w, cx, BASE_Y, 2, Material.SEA_LANTERN, 0);
            // Finish island z = 40..44
            for (int dx = -2; dx <= 2; dx++) {
                for (int z = GOAL_Z; z <= GOAL_Z + 4; z++) {
                    WorldUtils.setBlock(w, cx + dx, BASE_Y, z, (Math.abs(dx) == 2 || z == GOAL_Z + 4) ? Material.EMERALD_BLOCK : Material.QUARTZ_BLOCK, 0);
                }
            }
            WorldUtils.setBlock(w, cx, BASE_Y + 1, GOAL_Z + 1, Material.GOLD_PLATE, 0);
        }
    }

    public boolean isInGame(Player p) {
        return playerLane.containsKey(p.getUniqueId());
    }

    public void join(Player p) {
        plugin.leaveAllExcept(p, "treino_ponte");
        if (isInGame(p)) {
            resetRun(p, false);
            return;
        }
        int lane = findFreeLane();
        playerLane.put(p.getUniqueId(), lane);
        placedBlocks.put(p.getUniqueId(), new ArrayList<>());
        resetRun(p, false);
        p.sendMessage("§e§lENTRAÎNEMENT PONT §8» §aPose ton premier bloc pour démarrer le chrono ! Atteins la plaque d'or à 35 blocs.");
        p.sendMessage("§7Tape §c/lobby §7ou clique sur le lit pour revenir au Lobby.");
    }

    private int findFreeLane() {
        Set<Integer> used = new HashSet<>(playerLane.values());
        for (int i = 0; i < LANES; i++) if (!used.contains(i)) return i;
        return 0;
    }

    private void resetRun(Player p, boolean silent) {
        UUID id = p.getUniqueId();
        clearBlocks(id);
        startTimes.remove(id);
        int lane = playerLane.getOrDefault(id, 0);
        int cx = lane * SPACING;
        WorldUtils.clearPlayer(p);
        p.setGameMode(GameMode.SURVIVAL);
        p.teleport(new Location(world, cx + 0.5, BASE_Y + 1.2, 2.5, 0f, 15f));
        p.getInventory().setItem(0, new ItemStack(Material.SANDSTONE, 64));
        p.getInventory().setItem(1, new ItemStack(Material.SANDSTONE, 64));
        p.getInventory().setItem(2, WorldUtils.item(Material.IRON_PICKAXE, "§fPioche"));
        p.getInventory().setItem(8, WorldUtils.item(Material.BED, "§c§lRetour au Lobby §7(Clic Droit)"));
        updateScoreboard(p);
    }

    private void clearBlocks(UUID id) {
        List<Location> list = placedBlocks.get(id);
        if (list != null) {
            for (Location loc : list) {
                loc.getBlock().setType(Material.AIR, false);
            }
            list.clear();
        }
    }

    public void leave(Player p, boolean toLobby) {
        UUID id = p.getUniqueId();
        if (!playerLane.containsKey(id)) return;
        clearBlocks(id);
        placedBlocks.remove(id);
        playerLane.remove(id);
        startTimes.remove(id);
        if (p.isOnline()) {
            WorldUtils.clearPlayer(p);
            p.setGameMode(GameMode.ADVENTURE);
            if (toLobby) plugin.sendToLobby(p);
        }
    }

    private void updateScoreboard(Player p) {
        double best = records.getDouble(p.getUniqueId().toString(), -1.0);
        String bestStr = best > 0 ? String.format(Locale.US, "%.2fs", best) : "Aucun";
        List<String> lines = Arrays.asList(
                "§7§m----------------",
                "§fDistance : §e35 blocs",
                "§fRecord : §a" + bestStr,
                "§fPiste : §b#" + (playerLane.getOrDefault(p.getUniqueId(), 0) + 1),
                " ",
                "§eKubePlaza"
        );
        WorldUtils.setScoreboard(p, "§e§lTREINO PONTE", lines);
    }

    private void saveRecords() {
        try {
            plugin.getDataFolder().mkdirs();
            records.save(recordsFile);
        } catch (IOException ignored) {}
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        Player p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        UUID id = p.getUniqueId();
        if (!playerLane.containsKey(id)) { e.setCancelled(true); return; }
        Location loc = e.getBlock().getLocation();
        if (loc.getBlockZ() <= 4 || loc.getBlockZ() >= GOAL_Z || loc.getBlockY() > BASE_Y + 8) {
            e.setCancelled(true);
            return;
        }
        if (!startTimes.containsKey(id)) {
            startTimes.put(id, System.currentTimeMillis());
        }
        placedBlocks.computeIfAbsent(id, k -> new ArrayList<>()).add(loc);
        // Keep sandstone infinite
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && playerLane.containsKey(id)) {
                p.getInventory().setItem(0, new ItemStack(Material.SANDSTONE, 64));
                p.getInventory().setItem(1, new ItemStack(Material.SANDSTONE, 64));
            }
        });
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        Player p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        List<Location> list = placedBlocks.get(p.getUniqueId());
        if (list == null || !list.contains(e.getBlock().getLocation())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        UUID id = p.getUniqueId();
        if (!playerLane.containsKey(id)) return;
        Location loc = p.getLocation();
        if (loc.getY() < BASE_Y - 8) {
            p.playSound(loc, Sound.NOTE_BASS, 1f, 0.7f);
            resetRun(p, true);
            return;
        }
        if (loc.getBlockZ() >= GOAL_Z && loc.getBlock().getType() == Material.GOLD_PLATE) {
            Long start = startTimes.get(id);
            if (start != null) {
                double sec = (System.currentTimeMillis() - start) / 1000.0;
                double best = records.getDouble(id.toString(), -1.0);
                boolean isNew = best < 0 || sec < best;
                if (isNew) {
                    records.set(id.toString(), sec);
                    saveRecords();
                }
                p.playSound(loc, Sound.LEVEL_UP, 1f, 1.5f);
                p.sendMessage("§e§lTREINO PONTE §8» §aArrivée en §e" + String.format(Locale.US, "%.2fs", sec) + (isNew ? " §6§l(NOUVEAU RECORD !)" : " §7(Record : " + String.format(Locale.US, "%.2fs", best) + ")"));
            }
            resetRun(p, true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        if (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            ItemStack hand = p.getItemInHand();
            if (hand != null && hand.getType() == Material.BED) {
                e.setCancelled(true);
                leave(p, true);
            }
        }
    }

    @EventHandler public void onDamage(EntityDamageEvent e) { if (e.getEntity().getWorld().getName().equals(WORLD_NAME)) e.setCancelled(true); }
    @EventHandler public void onFood(FoodLevelChangeEvent e) { if (e.getEntity().getWorld().getName().equals(WORLD_NAME)) e.setCancelled(true); }
    @EventHandler public void onDrop(PlayerDropItemEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return; if (e.getPlayer().getWorld().getName().equals(WORLD_NAME)) e.setCancelled(true); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { if (isInGame(e.getPlayer())) leave(e.getPlayer(), false); }
}
