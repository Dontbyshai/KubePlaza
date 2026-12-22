package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;

/**
 * Mineral Contest v6 — Map Officielle Chateau (Synchroneyes) :
 * - Zone fixe 2500x2500 autour du chateau (226, -87)
 * - Duree reglable de 15 min a 60 min (boutons cliquables dans le chat)
 * - Choix des equipes avant le depart (GUI + hotbar + /mc team + boutons chat) avec liste des joueurs
 * - 4 bases symetriques : 1 seul coffre de depot d'equipe par base (plus d'Ender Chests parasites), portes ouvertes sur les 4 bases
 * - Acces aux bases ennemies strictement bloque (mouvement, TP/EnderPearl, interactions)
 * - Protection complete du spawn d'attente, des 4 bases et de l'arene centrale (casse/pose/seaux/feu/explosions)
 * - PvP actif dans toute la zone jouable entre equipes differentes (friendly fire desactive)
 * - Commande /base (/mineral base) avec TP instantane hors combat (3s en combat)
 * - Coffre Central officiel (3x par partie, dont 1 vers la fin) au centre (226, 61, -87) + capture 5s sans se faire toucher
 */
public class MineralContestManager implements Listener {

    private final ShaiMinigamesPlugin plugin;
    private final ArenaBounds bounds;
    private World world;
    private static final String WORLD_NAME = "mineral";
    private static final String TEMPLATE_DIR = "maps_templates/mineral_chateau";
    private static final String GUI_TITLE = "§6§lMineral Contest §7— Château";
    private static final String TEAM_GUI_TITLE = "§6§lChoisir une équipe";

    // Official mc_chateau coordinates (verified block-by-block on maps_templates/mineral_chateau)
    private static final int CENTER_X = 226, CENTER_Y = 61, CENTER_Z = -87;
    private static final int TPL_MIN_X = 112, TPL_MAX_X = 351, TPL_MIN_Z = -208, TPL_MAX_Z = 31;

    // Team spawns: {x, y, z, yaw} facing the central courtyard
    private static final double[][] TEAM_SPAWNS = {
        {185.5, 69.5, -87.5, -90.0}, // 0 Bleu (Ouest)
        {267.5, 69.5, -87.5,  90.0}, // 1 Rouge (Est)
        {226.5, 69.5, -46.5, 180.0}, // 2 Vert (Sud)
        {226.5, 69.5, -128.5,  0.0}  // 3 Jaune (Nord)
    };

    // Original single Team Deposit Chest in each castle (no extra Ender Chests)
    private static final int[][] TEAM_CHEST_POS = {
        {178, 70, -87},  // 0 Bleu
        {274, 70, -87},  // 1 Rouge
        {226, 70, -39},  // 2 Vert
        {226, 70, -135}  // 3 Jaune
    };

    // Exact bounding boxes of the 4 castles (block-aligned: [min, maxExclusive) on X/Z, [minY, maxY] on Y)
    private static final ArenaBounds.Box[] TEAM_BASE_BOXES = {
        new ArenaBounds.Box(174, 196, 55, 100, -98, -76),   // 0 Bleu (Ouest: X=174..195, Z=-98..-77)
        new ArenaBounds.Box(257, 279, 55, 100, -98, -76),   // 1 Rouge (Est: X=257..278, Z=-98..-77)
        new ArenaBounds.Box(215, 237, 55, 100, -56, -35),   // 2 Vert (Sud: X=215..236, Z=-56..-36)
        new ArenaBounds.Box(215, 237, 55, 100, -139, -117)  // 3 Jaune (Nord: X=215..236, Z=-139..-118)
    };

    // Central arena + waiting cage above it (X=212..240, Y=55..95, Z=-102..-73)
    private static final ArenaBounds.Box ARENA_BOX =
        new ArenaBounds.Box(212, 241, 55, 95, -102, -72);

    private static final String[] TEAM_NAMES = {"Bleu", "Rouge", "Vert", "Jaune"};
    private static final String[] TEAM_COLORS = {"§9§l", "§c§l", "§a§l", "§e§l"};
    private static final short[] TEAM_WOOL_DATA = {11, 14, 5, 4};

    private enum State { WAITING, PLAYING, ENDING }
    private State state = State.WAITING;
    private int durationMinutes = 30;
    private int remainingSeconds = 1800;

    private final Set<UUID> participants = new LinkedHashSet<>();
    private final Map<UUID, Integer> scores = new HashMap<>();
    private final Map<UUID, Integer> chosenTeam = new HashMap<>(); // explicit choice in waiting room (absent = random)
    private final Map<UUID, Integer> teamIndex = new HashMap<>();  // active team during game
    private final int[] teamScores = new int[4];
    private final Map<UUID, Long> lastCombatMs = new HashMap<>();
    private final Map<UUID, Long> lastWarnMs = new HashMap<>();
    private final Map<UUID, BukkitTask> pendingBaseTp = new HashMap<>();

    private final List<ArmorStand> teamHolograms = new ArrayList<>();
    private ArmorStand centralChestHologram = null;

    private Location centralChestLoc;
    private BukkitTask gameTask;

    // Official Central Chest Drop state (3x per game)
    private final Set<Integer> dropAtRemainingSeconds = new HashSet<>();
    private boolean centralChestActive = false;
    private UUID capturingPlayer = null;
    private int captureSteps = 0; // 10 steps * 0.5s = 5.0 seconds
    private BukkitTask captureTask = null;

    private static final Map<Material, Integer> POINTS = new EnumMap<>(Material.class);
    static {
        POINTS.put(Material.COAL, 1);
        POINTS.put(Material.COAL_ORE, 1);
        POINTS.put(Material.IRON_INGOT, 5);
        POINTS.put(Material.IRON_ORE, 5);
        POINTS.put(Material.REDSTONE, 8);
        POINTS.put(Material.REDSTONE_ORE, 8);
        POINTS.put(Material.INK_SACK, 8); // Lapis (durability 4)
        POINTS.put(Material.LAPIS_ORE, 8);
        POINTS.put(Material.GOLD_INGOT, 15);
        POINTS.put(Material.GOLD_ORE, 15);
        POINTS.put(Material.DIAMOND, 50);
        POINTS.put(Material.DIAMOND_ORE, 50);
        POINTS.put(Material.EMERALD, 100);
        POINTS.put(Material.EMERALD_ORE, 100);
    }

    public MineralContestManager(ShaiMinigamesPlugin plugin, ArenaBounds bounds) {
        this.plugin = plugin;
        this.bounds = bounds;
    }

    public void shutdown() {
        if (gameTask != null) { gameTask.cancel(); gameTask = null; }
        cancelCapture(null);
        clearHolograms();
        for (BukkitTask t : pendingBaseTp.values()) if (t != null) t.cancel();
        pendingBaseTp.clear();
    }

    private void copyDir(Path src, Path dst) throws IOException {
        Files.walk(src).forEach(s -> {
            try {
                Path target = dst.resolve(src.relativize(s));
                if (Files.isDirectory(s)) Files.createDirectories(target);
                else Files.copy(s, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {}
        });
    }

    private void deleteDir(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) deleteDir(f);
        dir.delete();
    }

    private void ensureWorld() {
        if (world != null && Bukkit.getWorld(WORLD_NAME) != null) return;
        File container = Bukkit.getWorldContainer();
        File wDir = new File(container, WORLD_NAME);
        File tplDir = new File(container, TEMPLATE_DIR);

        if (wDir.exists()) deleteDir(wDir);
        if (tplDir.exists()) {
            try { copyDir(tplDir.toPath(), wDir.toPath()); } catch (IOException ignored) {}
            new File(wDir, "uid.dat").delete();
            new File(wDir, "session.lock").delete();
            plugin.getLogger().info("[Mineral] Map officielle Chateau copiee depuis " + TEMPLATE_DIR);
        }

        WorldCreator wc = new WorldCreator(WORLD_NAME);
        wc.environment(World.Environment.NORMAL);
        wc.type(WorldType.NORMAL);
        wc.generateStructures(true);
        world = wc.createWorld();
        if (world == null) return;

        world.setDifficulty(Difficulty.NORMAL);
        world.setPVP(true);
        world.setTime(1000);
        world.setStorm(false);
        world.setGameRuleValue("keepInventory", "false");
        world.setGameRuleValue("doDaylightCycle", "true");
        world.setGameRuleValue("doMobSpawning", "true");
        world.getWorldBorder().setCenter(0.0, 0.0);
        world.getWorldBorder().setSize(60000000.0);
        bounds.registerWorld(WORLD_NAME, new ArenaBounds.Box(CENTER_X - 1250, CENTER_X + 1250, 0, 260, CENTER_Z - 1250, CENTER_Z + 1250));

        // Central arena: clean platform at (226, 61, -87), NO parasite Ender Chest at (229, 61, -87)
        this.centralChestLoc = new Location(world, CENTER_X, CENTER_Y, CENTER_Z);
        world.getBlockAt(CENTER_X, CENTER_Y, CENTER_Z).setType(Material.AIR);
        Block oldCentralEc = world.getBlockAt(CENTER_X + 3, CENTER_Y, CENTER_Z);
        if (oldCentralEc.getType() == Material.ENDER_CHEST) {
            oldCentralEc.setType(Material.AIR);
        }

        // Open all 4 base gates cleanly and setup the 4 single Team Deposit Chests + holograms
        openAllBaseGates();
        setupTeamChestsAndHolograms();

        // Smooth the outer edge of the castle template so there is no abrupt cliff
        smoothCastleEdges();

        world.setSpawnLocation(CENTER_X, CENTER_Y + 2, CENTER_Z);
    }

    /**
     * Opens the spruce-fence gates on ALL 4 bases completely (Y=69..72, width 3).
     * Exact verified coordinates on maps_templates/mineral_chateau:
     * - West/Blue:   X=192, Y=69..72, Z=-88..-86
     * - East/Red:    X=260, Y=69..72, Z=-88..-86
     * - South/Green: X=225..227, Y=69..72, Z=-53
     * - North/Yellow:X=225..227, Y=69..72, Z=-121
     */
    private void openAllBaseGates() {
        if (world == null) return;
        for (int y = 69; y <= 72; y++) {
            for (int z = -88; z <= -86; z++) {
                clearIfBarrier(world.getBlockAt(192, y, z));
                clearIfBarrier(world.getBlockAt(260, y, z));
            }
            for (int x = 225; x <= 227; x++) {
                clearIfBarrier(world.getBlockAt(x, y, -53));
                clearIfBarrier(world.getBlockAt(x, y, -121));
            }
        }
    }

    private void clearIfBarrier(Block b) {
        Material m = b.getType();
        if (m == Material.FENCE || m == Material.SPRUCE_FENCE || m == Material.BIRCH_FENCE
                || m == Material.JUNGLE_FENCE || m == Material.DARK_OAK_FENCE || m == Material.ACACIA_FENCE
                || m == Material.IRON_FENCE || m == Material.IRON_DOOR_BLOCK
                || m == Material.FENCE_GATE || m == Material.SPRUCE_FENCE_GATE
                || m == Material.BIRCH_FENCE_GATE || m == Material.JUNGLE_FENCE_GATE
                || m == Material.DARK_OAK_FENCE_GATE || m == Material.ACACIA_FENCE_GATE) {
            b.setType(Material.AIR);
        }
    }

    private void setupTeamChestsAndHolograms() {
        if (world == null) return;
        clearHolograms();
        for (int i = 0; i < TEAM_CHEST_POS.length; i++) {
            int cx = TEAM_CHEST_POS[i][0];
            int cy = TEAM_CHEST_POS[i][1];
            int cz = TEAM_CHEST_POS[i][2];
            Block b = world.getBlockAt(cx, cy, cz);
            if (b.getType() != Material.CHEST) {
                b.setType(Material.CHEST);
            }
            if (b.getState() instanceof Chest) {
                ((Chest) b.getState()).getBlockInventory().clear();
            }
            Location holoLoc = new Location(world, cx + 0.5, cy + 1.15, cz + 0.5);
            teamHolograms.add(spawnHologram(holoLoc, TEAM_COLORS[i] + "COFFRE " + TEAM_NAMES[i].toUpperCase() + " §7(Clic droit = Déposer)"));
        }
    }

    private ArmorStand spawnHologram(Location loc, String text) {
        ArmorStand as = (ArmorStand) world.spawnEntity(loc, EntityType.ARMOR_STAND);
        as.setVisible(false);
        as.setGravity(false);
        as.setSmall(true);
        as.setMarker(true);
        as.setBasePlate(false);
        as.setCustomName(text);
        as.setCustomNameVisible(true);
        return as;
    }

    private void clearHolograms() {
        for (ArmorStand as : teamHolograms) {
            if (as != null && !as.isDead()) as.remove();
        }
        teamHolograms.clear();
        clearCentralChestHologram();
        if (world != null) {
            for (Entity ent : world.getEntities()) {
                if (ent instanceof ArmorStand && !((ArmorStand) ent).isVisible()) {
                    ent.remove();
                }
            }
        }
    }

    private void clearCentralChestHologram() {
        if (centralChestHologram != null && !centralChestHologram.isDead()) {
            centralChestHologram.remove();
        }
        centralChestHologram = null;
    }

    private void smoothCastleEdges() {
        int band = 12;
        for (int z = TPL_MIN_Z; z <= TPL_MAX_Z; z++) {
            blendStripX(TPL_MIN_X, -1, band, z);
            blendStripX(TPL_MAX_X, 1, band, z);
        }
        for (int x = TPL_MIN_X; x <= TPL_MAX_X; x++) {
            blendStripZ(TPL_MIN_Z, -1, band, x);
            blendStripZ(TPL_MAX_Z, 1, band, x);
        }
    }

    private void blendStripX(int edgeX, int dir, int band, int z) {
        int hIn = surfaceY(edgeX, z);
        int hOut = surfaceY(edgeX + dir * (band + 1), z);
        if (Math.abs(hIn - hOut) <= 2) return;
        for (int d = 1; d <= band; d++) {
            double t = (double) d / (double) (band + 1);
            int targetY = (int) Math.round(hIn * (1.0 - t) + hOut * t);
            applyColumn(edgeX + dir * d, z, targetY);
        }
    }

    private void blendStripZ(int edgeZ, int dir, int band, int x) {
        int hIn = surfaceY(x, edgeZ);
        int hOut = surfaceY(x, edgeZ + dir * (band + 1));
        if (Math.abs(hIn - hOut) <= 2) return;
        for (int d = 1; d <= band; d++) {
            double t = (double) d / (double) (band + 1);
            int targetY = (int) Math.round(hIn * (1.0 - t) + hOut * t);
            applyColumn(x, edgeZ + dir * d, targetY);
        }
    }

    private int surfaceY(int x, int z) {
        int y = world.getHighestBlockYAt(x, z);
        while (y > 40) {
            Material m = world.getBlockAt(x, y, z).getType();
            if (m != Material.AIR && m != Material.LEAVES && m != Material.LEAVES_2 && m != Material.LOG && m != Material.LOG_2 && m != Material.LONG_GRASS) {
                return y;
            }
            y--;
        }
        return 62;
    }

    private void applyColumn(int x, int z, int targetY) {
        int curTop = world.getHighestBlockYAt(x, z);
        for (int y = targetY + 1; y <= Math.max(curTop, targetY + 6); y++) {
            Block b = world.getBlockAt(x, y, z);
            if (b.getType() != Material.AIR) b.setType(Material.AIR, false);
        }
        if (targetY >= 62) {
            world.getBlockAt(x, targetY, z).setType(Material.GRASS, false);
            for (int y = targetY - 1; y >= Math.max(48, targetY - 4); y--) {
                world.getBlockAt(x, y, z).setType(Material.DIRT, false);
            }
            for (int y = targetY - 5; y >= 48; y--) {
                Block b = world.getBlockAt(x, y, z);
                if (b.getType() == Material.AIR || b.getType() == Material.WATER || b.getType() == Material.STATIONARY_WATER) {
                    b.setType(Material.STONE, false);
                }
            }
        }
    }

    private void unloadWorldIfEmpty() {
        if (world != null && world.getPlayers().isEmpty()) {
            clearHolograms();
            Bukkit.unloadWorld(world, false);
            world = null;
            plugin.getLogger().info("[Mineral] Monde decharge (RAM liberee).");
        }
    }

    public boolean isInGame(Player p) { return participants.contains(p.getUniqueId()); }
    public int getPlayerCount() { return participants.size(); }

    // --- ZONE HELPERS ---
    private boolean containsLocation(ArenaBounds.Box box, Location loc) {
        if (loc == null) return false;
        double x = loc.getX(), y = loc.getY(), z = loc.getZ();
        return x >= box.minX && x < box.maxX && y >= box.minY && y <= box.maxY && z >= box.minZ && z < box.maxZ;
    }

    private boolean containsBlock(ArenaBounds.Box box, Block b) {
        if (b == null) return false;
        int x = b.getX(), y = b.getY(), z = b.getZ();
        return x >= box.minX && x < box.maxX && y >= box.minY && y <= box.maxY && z >= box.minZ && z < box.maxZ;
    }

    private int getBaseTeamAt(Location loc) {
        if (loc == null || world == null || !world.equals(loc.getWorld())) return -1;
        for (int i = 0; i < TEAM_BASE_BOXES.length; i++) {
            if (containsLocation(TEAM_BASE_BOXES[i], loc)) return i;
        }
        return -1;
    }

    private int getBaseTeamAtBlock(Block b) {
        if (b == null || world == null || !world.equals(b.getWorld())) return -1;
        for (int i = 0; i < TEAM_BASE_BOXES.length; i++) {
            if (containsBlock(TEAM_BASE_BOXES[i], b)) return i;
        }
        return -1;
    }

    private int getTeamChestIndex(Block b) {
        if (b == null || world == null || !world.equals(b.getWorld())) return -1;
        for (int i = 0; i < TEAM_CHEST_POS.length; i++) {
            if (b.getX() == TEAM_CHEST_POS[i][0] && b.getY() == TEAM_CHEST_POS[i][1] && b.getZ() == TEAM_CHEST_POS[i][2]) {
                return i;
            }
        }
        return -1;
    }

    private boolean isProtectedBlock(Block b) {
        if (b == null || world == null || !world.equals(b.getWorld())) return false;
        if (containsBlock(ARENA_BOX, b)) return true;
        return getBaseTeamAtBlock(b) != -1;
    }

    private boolean canWarn(UUID uid) {
        long now = System.currentTimeMillis();
        if (now - lastWarnMs.getOrDefault(uid, 0L) > 2000L) {
            lastWarnMs.put(uid, now);
            return true;
        }
        return false;
    }

    // --- MAIN GUI ---
    public void openGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_TITLE);
        inv.setItem(10, WorldUtils.item(Material.IRON_PICKAXE, "§e§lPartie — 15 min",
                "§7Château + zone §e2500×2500", "§7Choix des équipes avant départ", "§73 Coffres Centraux", "", "§e▶ Clic pour rejoindre"));
        inv.setItem(12, WorldUtils.item(Material.DIAMOND_PICKAXE, "§6§lPartie — 30 min (Officiel)",
                "§7Château + zone §e2500×2500", "§7Choix des équipes avant départ", "§73 Coffres Centraux", "", "§e▶ Clic pour rejoindre"));
        inv.setItem(14, WorldUtils.item(Material.GOLD_PICKAXE, "§c§lPartie — 45 min",
                "§7Bases Bleu / Rouge / Vert / Jaune", "§7Choix des équipes avant départ", "§7Zone §e2500×2500 §7+ 3 Coffres Centraux", "", "§e▶ Clic pour rejoindre"));
        inv.setItem(16, WorldUtils.item(Material.WATCH, "§b§lPartie — 60 min (Longue)",
                "§7Grande session de minage 1 heure !", "§7Choix des équipes avant départ", "§7Zone §e2500×2500 §7+ 3 Coffres Centraux", "", "§e▶ Clic pour rejoindre"));
        inv.setItem(22, WorldUtils.item(Material.EMERALD_BLOCK, "§a§lLancer la partie",
                "§7Durée actuelle : §e" + durationMinutes + " min §7| Zone : §e2500×2500",
                "§7Lançable dès 1 joueur !", "", "§a▶ Clic pour démarrer"));
        p.openInventory(inv);
    }

    // --- TEAM SELECTOR GUI (WAITING ROOM) ---
    public void openTeamGui(Player p) {
        if (!isInGame(p)) {
            p.sendMessage("§cRejoins d'abord le Mineral Contest avec §e/mineral join §c!");
            return;
        }
        if (state != State.WAITING) {
            p.sendMessage("§cLa partie a déjà commencé, tu ne peux plus changer d'équipe !");
            return;
        }
        Inventory inv = Bukkit.createInventory(null, 27, TEAM_GUI_TITLE);
        populateTeamGui(inv, p);
        p.openInventory(inv);
    }

    private void populateTeamGui(Inventory inv, Player viewer) {
        int[] slots = {10, 12, 14, 16};
        Integer myChoice = chosenTeam.get(viewer.getUniqueId());
        for (int t = 0; t < 4; t++) {
            List<String> members = getPlayersInChosenTeam(t);
            List<String> lore = new ArrayList<>();
            lore.add("§7Joueurs (§f" + members.size() + "§7) :");
            if (members.isEmpty()) {
                lore.add("§8  • (Aucun joueur)");
            } else {
                for (String m : members) {
                    lore.add("  " + TEAM_COLORS[t] + "• §f" + m);
                }
            }
            lore.add("");
            if (myChoice != null && myChoice == t) {
                lore.add("§a✔ Ton équipe actuelle");
            } else {
                lore.add("§e▶ Clic pour rejoindre " + TEAM_COLORS[t] + TEAM_NAMES[t]);
            }
            inv.setItem(slots[t], WorldUtils.item(Material.WOOL, Math.max(1, members.size()), TEAM_WOOL_DATA[t],
                    TEAM_COLORS[t] + "Équipe " + TEAM_NAMES[t], lore.toArray(new String[0])));
        }

        List<String> randoms = getPlayersInChosenTeam(-1);
        List<String> rLore = new ArrayList<>();
        rLore.add("§7Équilibrage automatique au départ.");
        rLore.add("§7En aléatoire (§f" + randoms.size() + "§7) :");
        if (randoms.isEmpty()) {
            rLore.add("§8  • (Aucun)");
        } else {
            for (String m : randoms) rLore.add("  §f• " + m);
        }
        rLore.add("");
        rLore.add(myChoice == null ? "§a✔ Sélectionné" : "§e▶ Clic pour passer en Aléatoire");
        inv.setItem(22, WorldUtils.item(Material.NETHER_STAR, 1, (short) 0,
                "§f§lÉquipe Aléatoire", rLore.toArray(new String[0])));
    }

    private List<String> getPlayersInChosenTeam(int t) {
        List<String> list = new ArrayList<>();
        for (UUID u : participants) {
            Integer c = chosenTeam.get(u);
            if ((t == -1 && c == null) || (t >= 0 && c != null && c == t)) {
                Player pl = Bukkit.getPlayer(u);
                if (pl != null) list.add(pl.getName());
            }
        }
        return list;
    }

    private void refreshOpenTeamGuis() {
        for (UUID u : participants) {
            Player pl = Bukkit.getPlayer(u);
            if (pl == null || pl.getOpenInventory() == null) continue;
            Inventory top = pl.getOpenInventory().getTopInventory();
            if (top != null && TEAM_GUI_TITLE.equals(top.getTitle())) {
                populateTeamGui(top, pl);
                pl.updateInventory();
            }
        }
    }

    public void selectTeamByName(Player p, String raw) {
        if (raw == null) { openTeamGui(p); return; }
        String s = raw.toLowerCase(Locale.ROOT).trim();
        if (s.equals("bleu") || s.equals("blue") || s.equals("b") || s.equals("0")) selectTeam(p, 0);
        else if (s.equals("rouge") || s.equals("red") || s.equals("r") || s.equals("1")) selectTeam(p, 1);
        else if (s.equals("vert") || s.equals("green") || s.equals("v") || s.equals("2")) selectTeam(p, 2);
        else if (s.equals("jaune") || s.equals("yellow") || s.equals("j") || s.equals("3")) selectTeam(p, 3);
        else if (s.equals("random") || s.equals("aleatoire") || s.equals("aléatoire") || s.equals("auto")) selectTeam(p, -1);
        else p.sendMessage("§cÉquipe inconnue ! Utilise : §e/mc team <bleu|rouge|vert|jaune|random>");
    }

    public void selectTeam(Player p, int t) {
        if (!isInGame(p)) {
            p.sendMessage("§cRejoins d'abord le Mineral Contest avec §e/mineral join §c!");
            return;
        }
        if (state != State.WAITING) {
            p.sendMessage("§cImpossible de changer d'équipe en pleine partie !");
            return;
        }
        if (t < 0 || t > 3) {
            chosenTeam.remove(p.getUniqueId());
            p.playSound(p.getLocation(), Sound.CLICK, 1f, 1.2f);
            broadcast("§6§lMineral Contest §7» §e" + p.getName() + " §7est en équipe §fAléatoire§7.");
        } else {
            chosenTeam.put(p.getUniqueId(), t);
            teamIndex.put(p.getUniqueId(), t);
            p.playSound(p.getLocation(), Sound.NOTE_PLING, 1f, 1.4f);
            broadcast("§6§lMineral Contest §7» §e" + p.getName() + " §fa rejoint l'équipe " + TEAM_COLORS[t] + TEAM_NAMES[t] + " §7!");
        }
        giveWaitingItems(p);
        refreshOpenTeamGuis();
        updateAllScoreboards();
    }

    private void giveWaitingItems(Player p) {
        p.getInventory().clear();
        Integer c = chosenTeam.get(p.getUniqueId());
        short woolData = (c != null && c >= 0 && c < 4) ? TEAM_WOOL_DATA[c] : (short) 0;
        String label = (c != null && c >= 0 && c < 4)
                ? "§e§lÉquipe : " + TEAM_COLORS[c] + TEAM_NAMES[c] + " §7(Clic droit)"
                : "§e§lChoisir une équipe §7(Clic droit)";
        p.getInventory().setItem(0, WorldUtils.item(Material.WOOL, 1, woolData, label,
                "§7Ouvre le menu des équipes", "§7pour voir qui est dans chaque équipe !"));
        p.getInventory().setItem(4, WorldUtils.item(Material.EMERALD, "§a§lLancer la partie §7(Clic droit)",
                "§7Durée : §e" + durationMinutes + " min", "§7Lançable dès 1 joueur !"));
        p.getInventory().setItem(8, WorldUtils.item(Material.BED, "§c§lQuitter §7(Clic droit)",
                "§7Retourner au Lobby"));
        p.updateInventory();
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player p = (Player) e.getWhoClicked();
        Inventory inv = e.getInventory();
        if (inv != null && GUI_TITLE.equals(inv.getTitle())) {
            e.setCancelled(true);
            int s = e.getRawSlot();
            if (s == 10) { p.closeInventory(); durationMinutes = 15; join(p); }
            else if (s == 12) { p.closeInventory(); durationMinutes = 30; join(p); }
            else if (s == 14) { p.closeInventory(); durationMinutes = 45; join(p); }
            else if (s == 16) { p.closeInventory(); durationMinutes = 60; join(p); }
            else if (s == 22) { p.closeInventory(); if (!isInGame(p)) join(p); startGame(p); }
            return;
        }
        if (inv != null && TEAM_GUI_TITLE.equals(inv.getTitle())) {
            e.setCancelled(true);
            int s = e.getRawSlot();
            if (s == 10) selectTeam(p, 0);
            else if (s == 12) selectTeam(p, 1);
            else if (s == 14) selectTeam(p, 2);
            else if (s == 16) selectTeam(p, 3);
            else if (s == 22) selectTeam(p, -1);
            return;
        }
        if (isInGame(p) && state == State.WAITING && !EditModeManager.isEditing(p)) {
            e.setCancelled(true);
        }
    }

    public void setTime(Player p, int mins) {
        if (state == State.PLAYING) { p.sendMessage("§cImpossible en pleine partie."); return; }
        this.durationMinutes = Math.max(15, Math.min(60, mins));
        broadcast("§6§lMineral Contest §7» Durée réglée sur §e" + durationMinutes + " minutes§7.");
        for (UUID u : participants) {
            Player pl = Bukkit.getPlayer(u);
            if (pl != null) giveWaitingItems(pl);
        }
        updateAllScoreboards();
        sendWaitingButtons(p);
    }

    public void setSize(Player p, int size) {
        p.sendMessage("§6§lMineral Contest §7» La zone est fixée à §e2500×2500 blocs §7autour du château.");
    }

    public void join(Player p) {
        if (isInGame(p)) {
            if (state == State.WAITING) {
                giveWaitingItems(p);
                sendWaitingButtons(p);
            } else {
                sendInGameButtons(p);
            }
            return;
        }
        plugin.leaveAll(p);
        ensureWorld();
        if (world == null) { p.sendMessage("§cImpossible de charger le monde Mineral Contest."); return; }

        participants.add(p.getUniqueId());
        scores.putIfAbsent(p.getUniqueId(), 0);
        WorldUtils.resetPlayer(p);

        if (state == State.WAITING) {
            p.setGameMode(GameMode.ADVENTURE);
            ArenaBounds.buildGlassCage(world, CENTER_X, CENTER_Y + 6, CENTER_Z);
            p.teleport(new Location(world, CENTER_X + 0.5, CENTER_Y + 7.2, CENTER_Z + 0.5));
            bounds.setPlayerBox(p.getUniqueId(), new ArenaBounds.Box(
                    CENTER_X - 2, CENTER_X + 3, CENTER_Y + 6, CENTER_Y + 11, CENTER_Z - 2, CENTER_Z + 3));
            giveWaitingItems(p);
            broadcast("§6§lMineral Contest §7» §e" + p.getName() + " §aa rejoint la salle d'attente §7(§e" + participants.size() + " §7joueur(s), " + durationMinutes + " min).");
            sendWaitingButtons(p);
            refreshOpenTeamGuis();
        } else {
            int t = pickBalancedTeam();
            teamIndex.put(p.getUniqueId(), t);
            bounds.clearPlayerBox(p.getUniqueId());
            p.setGameMode(GameMode.SURVIVAL);
            giveStarterKit(p);
            p.teleport(getBaseLoc(t));
            p.sendMessage("§6§lMineral Contest §7» Tu as rejoint la partie en cours ! Base " + TEAM_COLORS[t] + TEAM_NAMES[t] + "§7.");
            sendInGameButtons(p);
        }
        updateAllScoreboards();
    }

    private int pickBalancedTeam() {
        int[] counts = new int[4];
        for (UUID u : participants) {
            Integer t = teamIndex.get(u);
            if (t != null && t >= 0 && t < 4) counts[t]++;
        }
        int best = 0;
        for (int i = 1; i < 4; i++) {
            if (counts[i] < counts[best]) best = i;
        }
        return best;
    }

    private void sendWaitingButtons(Player p) {
        ChatButtons.sendBar(p, "§6§lÉquipe §7»",
                ChatButtons.btn("§9§l[Bleu]", "/mc team bleu", "§9Rejoindre l'équipe Bleue"),
                ChatButtons.btn("§c§l[Rouge]", "/mc team rouge", "§cRejoindre l'équipe Rouge"),
                ChatButtons.btn("§a§l[Vert]", "/mc team vert", "§aRejoindre l'équipe Verte"),
                ChatButtons.btn("§e§l[Jaune]", "/mc team jaune", "§eRejoindre l'équipe Jaune"),
                ChatButtons.btn("§f[Aléatoire]", "/mc team random", "§fÉquilibrage automatique"));
        ChatButtons.sendBar(p, "§6§lDurée §7»",
                ChatButtons.btn("§e[⏱ 15m]", "/mineral time 15", "§eRégler sur 15 minutes"),
                ChatButtons.btn("§e[⏱ 30m]", "/mineral time 30", "§eRégler sur 30 minutes"),
                ChatButtons.btn("§e[⏱ 45m]", "/mineral time 45", "§eRégler sur 45 minutes"),
                ChatButtons.btn("§e[⏱ 60m]", "/mineral time 60", "§eRégler sur 1 heure"));
        ChatButtons.sendBar(p, "§6§lAction §7»",
                ChatButtons.btn("§a§l[▶ Lancer (" + durationMinutes + "m)]", "/mineral start", "§aDémarrer la partie maintenant"),
                ChatButtons.btn("§c§l[🚪 Quitter]", "/lobby", "§cRetourner au Lobby"));
    }

    private void sendInGameButtons(Player p) {
        ChatButtons.sendBar(p, "§6§lMineral §7»",
                ChatButtons.btn("§b§l[🏠 Retour Base]", "/base", "§bTe téléporter à ta base"),
                ChatButtons.btn("§e§l[💎 Déposer]", "/mineral depose", "§eDéposer tes minerais"),
                ChatButtons.btn("§c§l[🚪 Quitter]", "/lobby", "§cQuitter la partie"));
    }

    private Location getBaseLoc(int t) {
        double[] sp = TEAM_SPAWNS[t % 4];
        return new Location(world, sp[0], sp[1], sp[2], (float) sp[3], 0f);
    }

    private void giveStarterKit(Player p) {
        p.getInventory().clear();
        p.getInventory().addItem(
                new ItemStack(Material.IRON_PICKAXE),
                new ItemStack(Material.IRON_SPADE),
                new ItemStack(Material.IRON_AXE),
                new ItemStack(Material.TORCH, 32),
                new ItemStack(Material.COOKED_BEEF, 16),
                new ItemStack(Material.WORKBENCH, 1)
        );
        p.updateInventory();
    }

    public void startGame(Player starter) {
        if (state == State.PLAYING) { starter.sendMessage("§cLa partie est déjà lancée !"); return; }
        if (participants.isEmpty()) { starter.sendMessage("§cRejoins d'abord avec /mineral join !"); return; }

        state = State.PLAYING;
        remainingSeconds = durationMinutes * 60;
        Arrays.fill(teamScores, 0);

        // Ensure waiting cage is completely removed and all 4 base gates are wide open
        ArenaBounds.clearGlassCage(world, CENTER_X, CENTER_Y + 6, CENTER_Z);
        openAllBaseGates();
        world.setPVP(true);
        world.getWorldBorder().setCenter(0.0, 0.0);
        world.getWorldBorder().setSize(60000000.0);
        bounds.registerWorld(WORLD_NAME, new ArenaBounds.Box(CENTER_X - 1250, CENTER_X + 1250, 0, 260, CENTER_Z - 1250, CENTER_Z + 1250));
        world.setTime(1000);

        // Assign teams: honor every player's chosen team first, then balance random players
        teamIndex.clear();
        int[] counts = new int[4];
        List<UUID> unchosen = new ArrayList<>();
        for (UUID u : participants) {
            Integer c = chosenTeam.get(u);
            if (c != null && c >= 0 && c < 4) {
                teamIndex.put(u, c);
                counts[c]++;
            } else {
                unchosen.add(u);
            }
        }
        Collections.shuffle(unchosen);
        for (UUID u : unchosen) {
            int best = 0;
            for (int i = 1; i < 4; i++) {
                if (counts[i] < counts[best]) best = i;
            }
            teamIndex.put(u, best);
            counts[best]++;
        }

        // Schedule 3 official Central Chest drops (1st third, 2nd third, and guaranteed near the end ~82% elapsed)
        dropAtRemainingSeconds.clear();
        Random r = new Random();
        int total = remainingSeconds;
        int d1 = (int) (total * (0.64 + r.nextDouble() * 0.14));
        int d2 = (int) (total * (0.35 + r.nextDouble() * 0.15));
        int d3 = Math.max(90, (int) (total * 0.18));
        dropAtRemainingSeconds.add(d1);
        dropAtRemainingSeconds.add(d2);
        dropAtRemainingSeconds.add(d3);

        for (UUID u : participants) {
            scores.put(u, 0);
            bounds.clearPlayerBox(u);
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                p.closeInventory();
                WorldUtils.resetPlayer(p);
                p.setGameMode(GameMode.SURVIVAL);
                giveStarterKit(p);
                int t = teamIndex.getOrDefault(u, 0);
                p.teleport(getBaseLoc(t));
                p.addPotionEffect(new PotionEffect(PotionEffectType.FAST_DIGGING, 20 * 180, 0));
                p.playSound(p.getLocation(), Sound.ENDERDRAGON_GROWL, 0.8f, 1.1f);
                sendTitle(p, "§6§lMINERAL CONTEST", "§eÉquipe " + TEAM_COLORS[t] + TEAM_NAMES[t] + " §7— §f" + durationMinutes + " min • PvP ON", 10, 60, 15);
                sendInGameButtons(p);
            }
        }
        broadcast("§6§l★ MINERAL CONTEST LANCÉ ! §fZone §e2500×2500 §f— §e" + durationMinutes + " min §f— §cPvP ACTIVÉ §f— §63 Coffres Centraux !");
        updateAllScoreboards();

        if (gameTask != null) gameTask.cancel();
        gameTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (state != State.PLAYING || participants.isEmpty()) { cancel(); return; }
                remainingSeconds--;
                if (dropAtRemainingSeconds.remove(remainingSeconds)) {
                    triggerCentralChestDrop();
                }
                if (remainingSeconds == 300 || remainingSeconds == 60 || remainingSeconds == 10) {
                    broadcast("§6§lMineral Contest §7» Plus que §e" + formatTime(remainingSeconds) + " §7! Rentre déposer tes minerais !");
                }
                updateAllScoreboards();
                if (remainingSeconds <= 0) {
                    cancel();
                    endGame();
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    // --- OFFICIAL CENTRAL CHEST DROP (3x per game, 5s uninterrupted capture) ---
    private void triggerCentralChestDrop() {
        if (world == null) return;
        cancelCapture(null);
        centralChestActive = true;
        Block b = world.getBlockAt(CENTER_X, CENTER_Y, CENTER_Z);
        b.setType(Material.CHEST);
        clearCentralChestHologram();
        centralChestHologram = spawnHologram(
                new Location(world, CENTER_X + 0.5, CENTER_Y + 1.25, CENTER_Z + 0.5),
                "§6§l★ COFFRE CENTRAL ★ §e(Clic droit 5s)");

        broadcast("§6§l========================================");
        broadcast("§6§l★ COFFRE AU CENTRE DU CHÂTEAU ! ★");
        broadcast("§eCoordonnées : §f(" + CENTER_X + ", " + CENTER_Y + ", " + CENTER_Z + ") §7— Clic droit & tiens §e5 secondes §7sans te faire toucher !");
        broadcast("§6§l========================================");
        for (UUID u : participants) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                sendTitle(p, "§6§l★ COFFRE AU CENTRE ! ★", "§eRendez-vous au château (" + CENTER_X + ", " + CENTER_Z + ") !", 10, 70, 20);
                p.playSound(p.getLocation(), Sound.ENDERDRAGON_GROWL, 0.9f, 1.0f);
                p.playSound(p.getLocation(), Sound.AMBIENCE_THUNDER, 0.7f, 1.2f);
            }
        }
    }

    private void startCapture(Player p) {
        if (!centralChestActive) return;
        if (capturingPlayer != null && capturingPlayer.equals(p.getUniqueId())) return;
        if (capturingPlayer != null) {
            Player prev = Bukkit.getPlayer(capturingPlayer);
            if (prev != null && prev.isOnline() && prev.getLocation().distanceSquared(centralChestLoc) <= 12.25) {
                p.sendMessage("§c" + prev.getName() + " est déjà en train de capturer le coffre ! Frappe-le pour l'interrompre !");
                return;
            }
        }
        cancelCapture(null);
        capturingPlayer = p.getUniqueId();
        captureSteps = 0;
        broadcast("§6§lCoffre Central §7» §e" + p.getName() + " §fcommence la capture (§e5s§f) !");

        captureTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!centralChestActive || capturingPlayer == null) { cancel(); return; }
                Player cap = Bukkit.getPlayer(capturingPlayer);
                if (cap == null || !cap.isOnline() || cap.isDead() || !cap.getWorld().equals(world)
                        || cap.getLocation().distanceSquared(centralChestLoc) > 12.25) {
                    cancelCapture("§cCapture interrompue (trop loin du coffre) !");
                    cancel();
                    return;
                }
                captureSteps++;
                StringBuilder bar = new StringBuilder("§6§lCapture : ");
                for (int i = 0; i < 10; i++) bar.append(i < captureSteps ? "§a█" : "§7░");
                double left = (10 - captureSteps) * 0.5;
                bar.append(String.format(" §e%.1fs", Math.max(0.0, left)));
                sendActionBar(cap, bar.toString());
                world.playEffect(centralChestLoc.clone().add(0.5, 1.2, 0.5), Effect.MOBSPAWNER_FLAMES, 0);
                cap.playSound(cap.getLocation(), Sound.NOTE_PLING, 0.7f, 0.8f + captureSteps * 0.1f);

                if (captureSteps >= 10) {
                    cancel();
                    completeCapture(cap);
                }
            }
        }.runTaskTimer(plugin, 10L, 10L);
    }

    private void cancelCapture(String reason) {
        if (captureTask != null) { captureTask.cancel(); captureTask = null; }
        if (capturingPlayer != null && reason != null) {
            Player cap = Bukkit.getPlayer(capturingPlayer);
            if (cap != null) {
                cap.sendMessage(reason);
                cap.playSound(cap.getLocation(), Sound.VILLAGER_NO, 1f, 0.9f);
                sendActionBar(cap, "§c§lCapture interrompue !");
            }
        }
        capturingPlayer = null;
        captureSteps = 0;
    }

    private void completeCapture(Player winner) {
        centralChestActive = false;
        capturingPlayer = null;
        captureSteps = 0;
        if (captureTask != null) { captureTask.cancel(); captureTask = null; }
        world.getBlockAt(CENTER_X, CENTER_Y, CENTER_Z).setType(Material.AIR);
        clearCentralChestHologram();

        Random r = new Random();
        List<ItemStack> loot = Arrays.asList(
                new ItemStack(Material.DIAMOND, 3 + r.nextInt(4)),
                new ItemStack(Material.EMERALD, 1 + r.nextInt(2)),
                new ItemStack(Material.GOLD_INGOT, 8 + r.nextInt(9)),
                new ItemStack(Material.IRON_INGOT, 16 + r.nextInt(9)),
                new ItemStack(Material.GOLDEN_APPLE, 1)
        );
        for (ItemStack it : loot) {
            HashMap<Integer, ItemStack> left = winner.getInventory().addItem(it);
            for (ItemStack drop : left.values()) world.dropItemNaturally(winner.getLocation(), drop);
        }
        winner.updateInventory();
        winner.playSound(winner.getLocation(), Sound.LEVEL_UP, 1f, 1.2f);
        broadcast("§6§l★ " + winner.getName() + " §ea capturé le Coffre Central ! §7(Diamants, Émeraudes, Or, Fer & Pomme d'Or)");
        for (UUID u : participants) {
            Player pl = Bukkit.getPlayer(u);
            if (pl != null) sendTitle(pl, "§e§lCOFFRE CAPTURÉ !", "§fPar §a" + winner.getName(), 5, 40, 10);
        }
    }

    // --- /base TELEPORT ---
    public void tpBase(Player p) {
        if (!isInGame(p) || world == null || state != State.PLAYING) {
            p.sendMessage("§cTu n'es pas dans une partie de Mineral Contest en cours !");
            return;
        }
        int t = teamIndex.getOrDefault(p.getUniqueId(), 0);
        long sinceCombat = System.currentTimeMillis() - lastCombatMs.getOrDefault(p.getUniqueId(), 0L);
        if (sinceCombat > 5000L) {
            p.teleport(getBaseLoc(t));
            p.playSound(p.getLocation(), Sound.ENDERMAN_TELEPORT, 0.8f, 1.2f);
            p.sendMessage("§6§lMineral Contest §7» Téléporté à ta base " + TEAM_COLORS[t] + TEAM_NAMES[t] + " §7!");
            return;
        }
        if (pendingBaseTp.containsKey(p.getUniqueId())) {
            p.sendMessage("§eTéléportation déjà en cours, ne bouge pas !");
            return;
        }
        Location start = p.getLocation().clone();
        p.sendMessage("§6§lMineral Contest §7» Téléportation vers ta base dans §e3 secondes §7(ne bouge pas)...");
        BukkitTask task = new BukkitRunnable() {
            int sec = 3;
            @Override
            public void run() {
                if (!p.isOnline() || !isInGame(p) || state != State.PLAYING || p.getLocation().distanceSquared(start) > 1.5) {
                    p.sendMessage("§cTéléportation annulée (tu as bougé) !");
                    pendingBaseTp.remove(p.getUniqueId());
                    cancel();
                    return;
                }
                sec--;
                if (sec <= 0) {
                    pendingBaseTp.remove(p.getUniqueId());
                    p.teleport(getBaseLoc(t));
                    p.playSound(p.getLocation(), Sound.ENDERMAN_TELEPORT, 0.8f, 1.2f);
                    p.sendMessage("§6§lMineral Contest §7» Téléporté à ta base " + TEAM_COLORS[t] + TEAM_NAMES[t] + " §7!");
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
        pendingBaseTp.put(p.getUniqueId(), task);
    }

    public void deposit(Player p) {
        if (!isInGame(p) || state != State.PLAYING) { p.sendMessage("§cTu n'es pas en partie !"); return; }
        int t = teamIndex.getOrDefault(p.getUniqueId(), 0);
        int gained = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack is = inv.getItem(i);
            if (is == null || is.getType() == Material.AIR) continue;
            if (is.getType() == Material.INK_SACK && is.getDurability() != 4) continue;
            Integer val = POINTS.get(is.getType());
            if (val != null) {
                gained += val * is.getAmount();
                inv.setItem(i, null);
            }
        }
        p.updateInventory();
        if (gained == 0) {
            p.sendMessage("§6§lMineral Contest §7» Aucun minerai dans ton inventaire ! (Charbon 1, Fer 5, Lapis/Redstone 8, Or 15, Diamant 50, Émeraude 100)");
            return;
        }
        int total = scores.getOrDefault(p.getUniqueId(), 0) + gained;
        scores.put(p.getUniqueId(), total);
        teamScores[t] += gained;
        p.playSound(p.getLocation(), Sound.LEVEL_UP, 1f, 1.3f);
        broadcast("§6§lMineral Contest §7» " + TEAM_COLORS[t] + "[" + TEAM_NAMES[t] + "] §e" + p.getName()
                + " §aa déposé §6+" + gained + " pts §7(Équipe : §e" + teamScores[t] + " pts§7) !");
        updateAllScoreboards();
    }

    private void endGame() {
        state = State.ENDING;
        cancelCapture(null);
        clearCentralChestHologram();

        // Team ranking (only teams that had at least 1 player)
        Set<Integer> activeTeams = new HashSet<>(teamIndex.values());
        List<Integer> rankedTeams = new ArrayList<>(activeTeams);
        rankedTeams.sort((a, b) -> Integer.compare(teamScores[b], teamScores[a]));

        List<Map.Entry<UUID, Integer>> ranking = new ArrayList<>(scores.entrySet());
        ranking.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));

        broadcast("§6§l========================================");
        broadcast("§6§l★ FIN DU MINERAL CONTEST (CHÂTEAU) ! ★");
        if (!rankedTeams.isEmpty()) {
            broadcast("§eClassement Équipes :");
            int pos = 1;
            for (int t : rankedTeams) {
                broadcast("§e#" + pos + " " + TEAM_COLORS[t] + "Équipe " + TEAM_NAMES[t] + " §7— §6§l" + teamScores[t] + " pts");
                pos++;
            }
        }
        broadcast("§eTop Joueurs :");
        int pos = 1;
        for (Map.Entry<UUID, Integer> entry : ranking) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(entry.getKey());
            String name = op.getName() != null ? op.getName() : "Joueur";
            broadcast("§e#" + pos + " §f" + name + " §7— §6§l" + entry.getValue() + " pts");
            pos++;
        }
        broadcast("§6§l========================================");

        new BukkitRunnable() {
            @Override
            public void run() {
                for (UUID u : new ArrayList<>(participants)) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null) {
                        bounds.clearPlayerBox(u);
                        WorldUtils.sendToLobby(p);
                    }
                }
                participants.clear();
                scores.clear();
                chosenTeam.clear();
                teamIndex.clear();
                Arrays.fill(teamScores, 0);
                lastCombatMs.clear();
                lastWarnMs.clear();
                centralChestActive = false;
                state = State.WAITING;
                unloadWorldIfEmpty();
            }
        }.runTaskLater(plugin, 120L);
    }

    private void updateAllScoreboards() {
        List<Map.Entry<UUID, Integer>> top = new ArrayList<>(scores.entrySet());
        top.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));

        for (UUID u : participants) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
            Objective o = sb.registerNewObjective("mineral", "dummy");
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            o.setDisplayName("§6§lMINERAL CONTEST");

            if (state == State.WAITING) {
                Integer c = chosenTeam.get(u);
                String myTeamStr = (c != null && c >= 0 && c < 4) ? TEAM_COLORS[c] + TEAM_NAMES[c] : "§fAléatoire";
                o.getScore("§7Statut : §eAttente").setScore(10);
                o.getScore("§7Durée : §e" + durationMinutes + " min").setScore(9);
                o.getScore("§7Ton équipe : " + myTeamStr).setScore(8);
                o.getScore("§r ").setScore(7);
                o.getScore("§9Bleu : §f" + getPlayersInChosenTeam(0).size() + "  §cRouge : §f" + getPlayersInChosenTeam(1).size()).setScore(6);
                o.getScore("§aVert : §f" + getPlayersInChosenTeam(2).size() + "  §eJaune : §f" + getPlayersInChosenTeam(3).size()).setScore(5);
                o.getScore("§7Aléatoire : §f" + getPlayersInChosenTeam(-1).size()).setScore(4);
                o.getScore("§r  ").setScore(3);
                o.getScore("§eClic droit Laine : Équipe").setScore(2);
                o.getScore("§a/mineral start §7: Lancer").setScore(1);
            } else {
                int t = teamIndex.getOrDefault(u, 0);
                o.getScore("§7Temps : §e" + formatTime(remainingSeconds)).setScore(11);
                o.getScore("§7Base : " + TEAM_COLORS[t] + TEAM_NAMES[t]).setScore(10);
                o.getScore("§7Équipe : §6§l" + teamScores[t] + " pts").setScore(9);
                o.getScore("§7Tes pts : §a§l" + scores.getOrDefault(u, 0)).setScore(8);
                o.getScore("§7Coffre : " + (centralChestActive ? "§a§lACTIF !" : "§7En attente")).setScore(7);
                o.getScore("§r ").setScore(6);
                int s = 5;
                for (int i = 0; i < Math.min(3, top.size()); i++) {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(top.get(i).getKey());
                    String n = op.getName() != null ? op.getName() : "J" + (i + 1);
                    if (n.length() > 11) n = n.substring(0, 11);
                    o.getScore("§e" + (i + 1) + ". §f" + n + " §6" + top.get(i).getValue()).setScore(s--);
                }
                o.getScore("§e/base §7| §e/mineral depose").setScore(1);
            }
            p.setScoreboard(sb);
        }
    }

    private String formatTime(int sec) {
        return String.format("%02d:%02d", sec / 60, sec % 60);
    }

    private void broadcast(String msg) {
        for (UUID u : participants) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) p.sendMessage(msg);
        }
    }

    public void leave(Player p, boolean notify) {
        if (!participants.remove(p.getUniqueId())) return;
        BukkitTask tp = pendingBaseTp.remove(p.getUniqueId());
        if (tp != null) tp.cancel();
        if (p.getUniqueId().equals(capturingPlayer)) cancelCapture(null);
        bounds.clearPlayerBox(p.getUniqueId());
        chosenTeam.remove(p.getUniqueId());
        lastCombatMs.remove(p.getUniqueId());
        lastWarnMs.remove(p.getUniqueId());
        WorldUtils.sendToLobby(p);
        if (notify) p.sendMessage("§6§lMineral Contest §7» Tu as quitté la partie.");
        if (participants.isEmpty()) {
            if (gameTask != null) { gameTask.cancel(); gameTask = null; }
            cancelCapture(null);
            centralChestActive = false;
            state = State.WAITING;
            scores.clear();
            chosenTeam.clear();
            teamIndex.clear();
            Arrays.fill(teamScores, 0);
            Bukkit.getScheduler().runTaskLater(plugin, this::unloadWorldIfEmpty, 20L);
        } else {
            refreshOpenTeamGuis();
            updateAllScoreboards();
        }
    }

    // --- ENEMY BASE ACCESS BLOCKING (MOVE + TELEPORT) ---
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (state != State.PLAYING || world == null) return;
        Location to = e.getTo();
        Location from = e.getFrom();
        if (to == null || !world.equals(to.getWorld())) return;
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        Player p = e.getPlayer();
        if (!isInGame(p) || EditModeManager.isEditing(p)) return;
        int myTeam = teamIndex.getOrDefault(p.getUniqueId(), 0);
        int enteredBase = getBaseTeamAt(to);
        if (enteredBase != -1 && enteredBase != myTeam) {
            ArenaBounds.Box box = TEAM_BASE_BOXES[enteredBase];
            if (getBaseTeamAt(from) != enteredBase) {
                Location back = from.clone();
                back.setYaw(to.getYaw());
                back.setPitch(to.getPitch());
                e.setTo(back);
            } else {
                e.setTo(nearestOutsideLocation(box, to));
            }
            Vector push = new Vector(to.getX() - box.centerX, 0.0, to.getZ() - box.centerZ);
            if (push.lengthSquared() < 0.01) push = new Vector(CENTER_X - box.centerX, 0.0, CENTER_Z - box.centerZ);
            push.normalize().multiply(0.45).setY(0.18);
            p.setVelocity(push);
            if (canWarn(p.getUniqueId())) {
                p.sendMessage("§cTu ne peux pas entrer dans la base de l'équipe " + TEAM_COLORS[enteredBase] + TEAM_NAMES[enteredBase] + " §c!");
                p.playSound(p.getLocation(), Sound.VILLAGER_NO, 0.8f, 1.0f);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (state != State.PLAYING || world == null) return;
        Location to = e.getTo();
        if (to == null || !world.equals(to.getWorld())) return;
        Player p = e.getPlayer();
        if (!isInGame(p) || EditModeManager.isEditing(p)) return;
        int myTeam = teamIndex.getOrDefault(p.getUniqueId(), 0);
        int enteredBase = getBaseTeamAt(to);
        if (enteredBase != -1 && enteredBase != myTeam) {
            e.setCancelled(true);
            if (canWarn(p.getUniqueId())) {
                p.sendMessage("§cTu ne peux pas te téléporter dans la base de l'équipe " + TEAM_COLORS[enteredBase] + TEAM_NAMES[enteredBase] + " §c!");
                p.playSound(p.getLocation(), Sound.VILLAGER_NO, 0.8f, 1.0f);
            }
        }
    }

    private Location nearestOutsideLocation(ArenaBounds.Box box, Location cur) {
        double dMinX = Math.abs(cur.getX() - box.minX);
        double dMaxX = Math.abs(box.maxX - cur.getX());
        double dMinZ = Math.abs(cur.getZ() - box.minZ);
        double dMaxZ = Math.abs(box.maxZ - cur.getZ());
        double nx = cur.getX(), nz = cur.getZ();
        double min = Math.min(Math.min(dMinX, dMaxX), Math.min(dMinZ, dMaxZ));
        if (min == dMinX) nx = box.minX - 1.5;
        else if (min == dMaxX) nx = box.maxX + 1.5;
        else if (min == dMinZ) nz = box.minZ - 1.5;
        else nz = box.maxZ + 1.5;
        double ny = Math.max(69.5, world.getHighestBlockYAt((int) Math.floor(nx), (int) Math.floor(nz)) + 0.5);
        return new Location(world, nx, ny, nz, cur.getYaw(), cur.getPitch());
    }

    // --- INTERACTIONS (WAITING HOTBAR, TEAM DEPOSIT CHESTS, CENTRAL CHEST, ENEMY BASE BLOCK) ---
    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!isInGame(p)) return;

        // Waiting room hotbar items
        if (state == State.WAITING) {
            if (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) {
                ItemStack hand = e.getItem();
                if (hand != null) {
                    if (hand.getType() == Material.WOOL) {
                        e.setCancelled(true);
                        openTeamGui(p);
                        return;
                    } else if (hand.getType() == Material.EMERALD) {
                        e.setCancelled(true);
                        startGame(p);
                        return;
                    } else if (hand.getType() == Material.BED) {
                        e.setCancelled(true);
                        leave(p, true);
                        return;
                    }
                }
            }
            if (!EditModeManager.isEditing(p)) e.setCancelled(true);
            return;
        }

        if (e.getClickedBlock() == null || e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block b = e.getClickedBlock();
        int myTeam = teamIndex.getOrDefault(p.getUniqueId(), 0);

        // Block any interaction inside an enemy base
        int baseAt = getBaseTeamAtBlock(b);
        if (baseAt != -1 && baseAt != myTeam && !EditModeManager.isEditing(p)) {
            e.setCancelled(true);
            if (canWarn(p.getUniqueId())) {
                p.sendMessage("§cTu ne peux pas interagir dans la base de l'équipe " + TEAM_COLORS[baseAt] + TEAM_NAMES[baseAt] + " §c!");
                p.playSound(p.getLocation(), Sound.VILLAGER_NO, 0.8f, 1.0f);
            }
            return;
        }

        // Team Deposit Chest (original single chest in each base)
        int chestTeam = getTeamChestIndex(b);
        if (chestTeam != -1) {
            e.setCancelled(true);
            if (state != State.PLAYING) return;
            if (chestTeam != myTeam) {
                p.sendMessage("§cCe coffre appartient à l'équipe " + TEAM_COLORS[chestTeam] + TEAM_NAMES[chestTeam] + " §c!");
                p.playSound(p.getLocation(), Sound.VILLAGER_NO, 0.8f, 1.0f);
                return;
            }
            deposit(p);
            return;
        }

        // Central Drop Chest capture
        if (b.getType() == Material.CHEST && state == State.PLAYING && centralChestActive
                && b.getX() == CENTER_X && b.getY() == CENTER_Y && b.getZ() == CENTER_Z) {
            e.setCancelled(true);
            startCapture(p);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isInGame(e.getPlayer()) && state != State.PLAYING && !EditModeManager.isEditing(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (world != null && world.equals(e.getRightClicked().getWorld()) && !e.getRightClicked().isVisible()) {
            e.setCancelled(true);
        }
    }

    // --- FULL PROTECTION OF SPAWN / 4 BASES / CENTRAL ARENA ---
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (EditModeManager.isEditing(p)) return;
        if (world == null || !world.equals(e.getBlock().getWorld())) return;
        if (!isInGame(p) || state != State.PLAYING) {
            e.setCancelled(true);
            return;
        }
        if (isProtectedBlock(e.getBlock())) {
            e.setCancelled(true);
            if (canWarn(p.getUniqueId())) {
                p.sendMessage("§cImpossible de casser des blocs dans les bases ou l'arène centrale !");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (EditModeManager.isEditing(p)) return;
        if (world == null || !world.equals(e.getBlock().getWorld())) return;
        if (!isInGame(p) || state != State.PLAYING) {
            e.setCancelled(true);
            return;
        }
        if (isProtectedBlock(e.getBlock())) {
            e.setCancelled(true);
            if (canWarn(p.getUniqueId())) {
                p.sendMessage("§cImpossible de poser des blocs dans les bases ou l'arène centrale !");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        Player p = e.getPlayer();
        if (EditModeManager.isEditing(p)) return;
        if (world == null || !world.equals(e.getBlockClicked().getWorld())) return;
        Block target = e.getBlockClicked().getRelative(e.getBlockFace());
        if (!isInGame(p) || state != State.PLAYING || isProtectedBlock(target) || isProtectedBlock(e.getBlockClicked())) {
            e.setCancelled(true);
            if (canWarn(p.getUniqueId())) {
                p.sendMessage("§cImpossible d'utiliser un seau dans les bases ou l'arène centrale !");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        Player p = e.getPlayer();
        if (EditModeManager.isEditing(p)) return;
        if (world == null || !world.equals(e.getBlockClicked().getWorld())) return;
        if (!isInGame(p) || state != State.PLAYING || isProtectedBlock(e.getBlockClicked())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (world == null || !world.equals(e.getBlock().getWorld())) return;
        if (e.getPlayer() != null && EditModeManager.isEditing(e.getPlayer())) return;
        if (state != State.PLAYING || isProtectedBlock(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (world == null || !world.equals(e.getLocation().getWorld())) return;
        if (state != State.PLAYING) {
            e.blockList().clear();
            return;
        }
        e.blockList().removeIf(this::isProtectedBlock);
    }

    // --- PVP ENABLED BETWEEN DIFFERENT TEAMS (MELEE + PROJECTILES) ---
    @EventHandler(priority = EventPriority.HIGH)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        Player v = (Player) e.getEntity();
        if (!isInGame(v)) return;

        Player a = null;
        if (e.getDamager() instanceof Player) {
            a = (Player) e.getDamager();
        } else if (e.getDamager() instanceof Projectile) {
            ProjectileSource src = ((Projectile) e.getDamager()).getShooter();
            if (src instanceof Player) a = (Player) src;
        }

        if (state != State.PLAYING) {
            e.setCancelled(true);
            return;
        }

        if (a != null) {
            if (!isInGame(a)) {
                e.setCancelled(true);
                return;
            }
            // Friendly fire disabled between teammates; PvP enabled between different teams
            if (!a.getUniqueId().equals(v.getUniqueId())
                    && Objects.equals(teamIndex.get(v.getUniqueId()), teamIndex.get(a.getUniqueId()))) {
                e.setCancelled(true);
                return;
            }
            lastCombatMs.put(v.getUniqueId(), System.currentTimeMillis());
            lastCombatMs.put(a.getUniqueId(), System.currentTimeMillis());
            if (v.getUniqueId().equals(capturingPlayer)) {
                cancelCapture("§cCapture interrompue par §e" + a.getName() + " §c!");
            }
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        if (isInGame(e.getPlayer()) && world != null) {
            int t = teamIndex.getOrDefault(e.getPlayer().getUniqueId(), 0);
            e.setRespawnLocation(getBaseLoc(t));
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (isInGame(e.getEntity())) {
            e.setKeepInventory(false);
            if (e.getEntity().getUniqueId().equals(capturingPlayer)) cancelCapture(null);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { leave(e.getPlayer(), false); }

    // --- 1.8.8 Title & ActionBar via NMS reflection ---
    private void sendTitle(Player p, String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        try {
            String ver = Bukkit.getServer().getClass().getPackage().getName().split("\\.")[3];
            Class<?> chatComp = Class.forName("net.minecraft.server." + ver + ".IChatBaseComponent");
            Class<?> chatSer = Class.forName("net.minecraft.server." + ver + ".IChatBaseComponent$ChatSerializer");
            Class<?> titlePkt = Class.forName("net.minecraft.server." + ver + ".PacketPlayOutTitle");
            Class<?> titleAct = Class.forName("net.minecraft.server." + ver + ".PacketPlayOutTitle$EnumTitleAction");
            Method a = chatSer.getMethod("a", String.class);
            Object handle = p.getClass().getMethod("getHandle").invoke(p);
            Object conn = handle.getClass().getField("playerConnection").get(handle);
            Method send = conn.getClass().getMethod("sendPacket", Class.forName("net.minecraft.server." + ver + ".Packet"));

            Constructor<?> timesCtor = titlePkt.getConstructor(int.class, int.class, int.class);
            send.invoke(conn, timesCtor.newInstance(fadeIn, stay, fadeOut));

            Constructor<?> textCtor = titlePkt.getConstructor(titleAct, chatComp);
            Object tJson = a.invoke(null, "{\"text\":\"" + title.replace("\"", "") + "\"}");
            send.invoke(conn, textCtor.newInstance(Enum.valueOf((Class<Enum>) titleAct, "TITLE"), tJson));
            if (subtitle != null) {
                Object sJson = a.invoke(null, "{\"text\":\"" + subtitle.replace("\"", "") + "\"}");
                send.invoke(conn, textCtor.newInstance(Enum.valueOf((Class<Enum>) titleAct, "SUBTITLE"), sJson));
            }
        } catch (Throwable ignored) {}
    }

    private void sendActionBar(Player p, String msg) {
        try {
            String ver = Bukkit.getServer().getClass().getPackage().getName().split("\\.")[3];
            Class<?> chatComp = Class.forName("net.minecraft.server." + ver + ".IChatBaseComponent");
            Class<?> chatSer = Class.forName("net.minecraft.server." + ver + ".IChatBaseComponent$ChatSerializer");
            Class<?> chatPkt = Class.forName("net.minecraft.server." + ver + ".PacketPlayOutChat");
            Object json = chatSer.getMethod("a", String.class).invoke(null, "{\"text\":\"" + msg.replace("\"", "") + "\"}");
            Object pkt = chatPkt.getConstructor(chatComp, byte.class).newInstance(json, (byte) 2);
            Object handle = p.getClass().getMethod("getHandle").invoke(p);
            Object conn = handle.getClass().getField("playerConnection").get(handle);
            conn.getClass().getMethod("sendPacket", Class.forName("net.minecraft.server." + ver + ".Packet")).invoke(conn, pkt);
        } catch (Throwable ignored) {}
    }
}
