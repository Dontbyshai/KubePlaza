package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.*;

public class PvpFfaManager implements Listener {

    public static final String WORLD_NAME = "pvp_ffa";
    private static final String GUI_TITLE = "§4§lPvP FFA §8— §7Choisir un Kit";
    private static final int BASE_Y = 80;
    private static final int SPAWN_Y = 94;

    private final ShaiMinigamesPlugin plugin;
    private World world;
    private final Set<UUID> inFfa = new LinkedHashSet<>();
    private final Map<UUID, Integer> streak = new HashMap<>();
    private final Map<UUID, String> chosenKit = new HashMap<>();

    public PvpFfaManager(ShaiMinigamesPlugin plugin) {
        this.plugin = plugin;
        this.world = WorldUtils.getOrCreateVoidWorld(WORLD_NAME, () -> buildArena(Bukkit.getWorld(WORLD_NAME)));
        if (world.getBlockAt(0, BASE_Y, 0).getType() == Material.AIR) {
            buildArena(world);
            world.save();
        }
    }

    private void buildArena(World w) {
        if (w == null) return;
        // Main circular combat arena radius 26
        for (int x = -26; x <= 26; x++) {
            for (int z = -26; z <= 26; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d <= 26.2) {
                    Material mat;
                    int data = 0;
                    if (d >= 25.0) {
                        mat = Material.SMOOTH_BRICK;
                        // Low border wall
                        WorldUtils.setBlock(w, x, BASE_Y + 1, z, Material.COBBLE_WALL, 0);
                    } else if (d <= 4.0) {
                        mat = Material.QUARTZ_BLOCK;
                    } else if (Math.abs(x) <= 2 || Math.abs(z) <= 2) {
                        mat = Material.STONE;
                        data = 6;
                    } else {
                        mat = ((x + z) & 1) == 0 ? Material.GRASS : Material.SMOOTH_BRICK;
                    }
                    WorldUtils.setBlock(w, x, BASE_Y, z, mat, data);
                    WorldUtils.setBlock(w, x, BASE_Y - 1, z, Material.STONE, 0);
                }
            }
        }
        // Decorative cover pillars
        int[][] pillars = {{10, 10}, {-10, 10}, {10, -10}, {-10, -10}, {18, 0}, {-18, 0}, {0, 18}, {0, -18}};
        for (int[] p : pillars) {
            for (int y = 1; y <= 4; y++) {
                WorldUtils.setBlock(w, p[0], BASE_Y + y, p[1], y == 4 ? Material.SEA_LANTERN : Material.QUARTZ_BLOCK, 0);
            }
        }
        // Elevated Safe Spawn Platform at (0, 94, 0)
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                boolean edge = Math.abs(x) == 4 || Math.abs(z) == 4;
                WorldUtils.setBlock(w, x, SPAWN_Y - 1, z, edge ? Material.QUARTZ_BLOCK : Material.STAINED_GLASS, edge ? 0 : 0);
            }
        }
    }

    public boolean isInGame(Player p) {
        return inFfa.contains(p.getUniqueId());
    }

    public void openGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_TITLE);
        ItemStack glass = WorldUtils.item(Material.STAINED_GLASS_PANE, 1, (short) 7, " ");
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        inv.setItem(10, WorldUtils.item(Material.IRON_SWORD, "§f§lKit Fer", "§7Armure fer, épée fer, pommes d'or", "", "§e▸ Cliquer pour équiper"));
        inv.setItem(12, WorldUtils.item(Material.DIAMOND_SWORD, "§b§lKit Diamant", "§7Armure diamant, épée diamant", "", "§e▸ Cliquer pour équiper"));
        inv.setItem(14, WorldUtils.item(Material.BOW, "§a§lKit Archer", "§7Arc Puissance II, 32 flèches, épée pierre", "", "§e▸ Cliquer pour équiper"));
        inv.setItem(16, WorldUtils.item(Material.MUSHROOM_SOUP, "§e§lKit Soupe", "§7Épée diamant + soupes instantanées", "", "§e▸ Cliquer pour équiper"));
        p.openInventory(inv);
    }

    public void join(Player p, String kitName) {
        plugin.leaveAllExcept(p, "pvp_ffa");
        inFfa.add(p.getUniqueId());
        streak.putIfAbsent(p.getUniqueId(), 0);
        String k = kitName == null ? chosenKit.getOrDefault(p.getUniqueId(), "fer") : kitName.toLowerCase();
        chosenKit.put(p.getUniqueId(), k);
        spawnPlayer(p, k);
        p.sendMessage("§4[PvP FFA] §aTu as rejoint l'arène avec le kit §e" + k + " §a! Saute dans l'arène pour combattre !");
        ChatButtons.sendBar(p, "§4§lPvP FFA §7»",
                ChatButtons.btn("§e§l[🛡 Changer de kit]", "/pvp gui", "§eOuvrir le menu des kits"),
                ChatButtons.btn("§c§l[🚪 Lobby]", "/lobby", "§cRetourner au Lobby"));
        updateScoreboard(p);
    }

    private void spawnPlayer(Player p, String kit) {
        WorldUtils.clearPlayer(p);
        p.setGameMode(GameMode.ADVENTURE);
        p.teleport(new Location(world, 0.5, SPAWN_Y + 0.2, 0.5));
        switch (kit) {
            case "diamant":
                p.getInventory().setArmorContents(new ItemStack[]{
                        new ItemStack(Material.DIAMOND_BOOTS), new ItemStack(Material.DIAMOND_LEGGINGS),
                        new ItemStack(Material.DIAMOND_CHESTPLATE), new ItemStack(Material.DIAMOND_HELMET)
                });
                p.getInventory().setItem(0, new ItemStack(Material.DIAMOND_SWORD));
                p.getInventory().setItem(1, new ItemStack(Material.GOLDEN_APPLE, 2));
                break;
            case "arc":
                p.getInventory().setArmorContents(new ItemStack[]{
                        new ItemStack(Material.CHAINMAIL_BOOTS), new ItemStack(Material.CHAINMAIL_LEGGINGS),
                        new ItemStack(Material.IRON_CHESTPLATE), new ItemStack(Material.CHAINMAIL_HELMET)
                });
                p.getInventory().setItem(0, new ItemStack(Material.STONE_SWORD));
                p.getInventory().setItem(1, WorldUtils.enchant(new ItemStack(Material.BOW), Enchantment.ARROW_DAMAGE, 2));
                p.getInventory().setItem(2, new ItemStack(Material.GOLDEN_APPLE, 2));
                p.getInventory().setItem(8, new ItemStack(Material.ARROW, 32));
                break;
            case "soupe":
                p.getInventory().setArmorContents(new ItemStack[]{
                        new ItemStack(Material.IRON_BOOTS), new ItemStack(Material.IRON_LEGGINGS),
                        new ItemStack(Material.IRON_CHESTPLATE), new ItemStack(Material.IRON_HELMET)
                });
                p.getInventory().setItem(0, new ItemStack(Material.DIAMOND_SWORD));
                for (int i = 1; i < 36; i++) p.getInventory().setItem(i, new ItemStack(Material.MUSHROOM_SOUP));
                break;
            default:
                p.getInventory().setArmorContents(new ItemStack[]{
                        new ItemStack(Material.IRON_BOOTS), new ItemStack(Material.IRON_LEGGINGS),
                        new ItemStack(Material.IRON_CHESTPLATE), new ItemStack(Material.IRON_HELMET)
                });
                p.getInventory().setItem(0, new ItemStack(Material.IRON_SWORD));
                p.getInventory().setItem(1, new ItemStack(Material.FISHING_ROD));
                p.getInventory().setItem(2, new ItemStack(Material.GOLDEN_APPLE, 3));
                break;
        }
    }

    public void leave(Player p, boolean toLobby) {
        if (!inFfa.remove(p.getUniqueId())) return;
        streak.remove(p.getUniqueId());
        if (p.isOnline()) {
            WorldUtils.clearPlayer(p);
            if (toLobby) plugin.sendToLobby(p);
        }
    }

    private void updateScoreboard(Player p) {
        List<String> lines = Arrays.asList(
                "§7§m----------------",
                "§fKit : §e" + chosenKit.getOrDefault(p.getUniqueId(), "fer"),
                "§fSérie : §a" + streak.getOrDefault(p.getUniqueId(), 0) + " kills",
                "§fEn arène : §b" + inFfa.size(),
                " ",
                "§eKubePlaza"
        );
        WorldUtils.setScoreboard(p, "§4§lPVP FFA", lines);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        if (!GUI_TITLE.equals(e.getView().getTitle())) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        if (slot == 10) { p.closeInventory(); join(p, "fer"); }
        else if (slot == 12) { p.closeInventory(); join(p, "diamant"); }
        else if (slot == 14) { p.closeInventory(); join(p, "arc"); }
        else if (slot == 16) { p.closeInventory(); join(p, "soupe"); }
    }

    @EventHandler
    public void onSoup(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack hand = p.getItemInHand();
        if (hand != null && hand.getType() == Material.MUSHROOM_SOUP && p.getHealth() < p.getMaxHealth()) {
            e.setCancelled(true);
            p.setHealth(Math.min(p.getMaxHealth(), p.getHealth() + 7.0));
            p.setItemInHand(new ItemStack(Material.BOWL));
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        Player p = (Player) e.getEntity();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        // Safe zone on spawn platform or fall damage
        if (p.getLocation().getY() >= SPAWN_Y - 2 || e.getCause() == EntityDamageEvent.DamageCause.FALL) {
            e.setCancelled(true);
            return;
        }
        if (p.getHealth() - e.getFinalDamage() <= 0) {
            e.setCancelled(true);
            Player killer = null;
            if (e instanceof EntityDamageByEntityEvent) {
                Entity d = ((EntityDamageByEntityEvent) e).getDamager();
                if (d instanceof Player) killer = (Player) d;
            }
            if (killer == null) killer = p.getKiller();
            if (killer != null && !killer.equals(p)) {
                int ns = streak.getOrDefault(killer.getUniqueId(), 0) + 1;
                streak.put(killer.getUniqueId(), ns);
                killer.setHealth(Math.min(killer.getMaxHealth(), killer.getHealth() + 8.0));
                killer.getInventory().addItem(new ItemStack(Material.GOLDEN_APPLE, 1));
                killer.playSound(killer.getLocation(), Sound.ORB_PICKUP, 1f, 1.5f);
                killer.sendMessage("§4[PvP FFA] §aKill sur §f" + p.getName() + " §7(Série : §e" + ns + "§7) !");
                updateScoreboard(killer);
            }
            streak.put(p.getUniqueId(), 0);
            p.sendMessage("§4[PvP FFA] §cTu as été éliminé ! Respawn immédiat.");
            spawnPlayer(p, chosenKit.getOrDefault(p.getUniqueId(), "fer"));
            updateScoreboard(p);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        if (p.getLocation().getY() < BASE_Y - 12) {
            streak.put(p.getUniqueId(), 0);
            spawnPlayer(p, chosenKit.getOrDefault(p.getUniqueId(), "fer"));
            updateScoreboard(p);
        }
    }

    @EventHandler public void onBreak(BlockBreakEvent e) { if (e.getPlayer().getWorld().getName().equals(WORLD_NAME) && !EditModeManager.isEditing(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onPlace(BlockPlaceEvent e) { if (e.getPlayer().getWorld().getName().equals(WORLD_NAME) && !EditModeManager.isEditing(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onFood(FoodLevelChangeEvent e) { if (e.getEntity().getWorld().getName().equals(WORLD_NAME)) e.setCancelled(true); }
    @EventHandler public void onDrop(PlayerDropItemEvent e) { if (e.getPlayer().getWorld().getName().equals(WORLD_NAME) && !EditModeManager.isEditing(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { if (isInGame(e.getPlayer())) leave(e.getPlayer(), false); }
}
