package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

public class SkyWarsManager implements Listener {

    private final ShaiMinigamesPlugin plugin;
    private final ArenaBounds bounds;
    private World world;
    private boolean duelMapMode = true; // true = skywars_1v1 (2 opposite islands + Mid), false = skywars (Spire 11 islands)
    private static final String WORLD_1V1 = "skywars_1v1";
    private static final String WORLD_SPIRE = "skywars";
    private static final String GUI_TITLE = "§b§lSkyWars §7— Choisir le mode";

    private static final int[][] SPIRE_ISLANDS = {
        {-52, 24, -21}, {-31, 24, -40}, {2, 24, -47}, {33, 24, -42},
        {52, 24, -21},  {59, 24, 12},   {54, 24, 43}, {6, 24, 70},
        {-31, 24, 64},  {-50, 24, 43},  {-57, 24, 10}
    };

    // HiveMC Oriental pruned to 2 opposite islands (West & East) + Mid (-9, 73, -3)
    private static final int[][] ORIENTAL_1V1_ISLANDS = {
        {-88, 61, -4},  // West island
        {77, 60, -5},   // East island
        {-88, 61, -8},  // West 2v2 teammate
        {77, 60, -1}    // East 2v2 teammate
    };

    private enum State { WAITING, STARTING, PLAYING, ENDING }
    private State state = State.WAITING;
    private boolean soloTestMode = false;
    private int maxPlayers = 4;
    private int minPlayers = 2;

    private final List<UUID> queue = new ArrayList<>();
    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> spectators = new HashSet<>();
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, Long> fallImmuneUntil = new HashMap<>();
    private final List<Location> islandSpawns = new ArrayList<>();
    private final List<Location> islandChests = new ArrayList<>();
    private final List<Location> midChests = new ArrayList<>();
    private final Map<Location, MaterialDataSnap> modifiedBlocks = new LinkedHashMap<>();
    private final List<Location> cageBlocks = new ArrayList<>();

    private BukkitTask countdownTask;
    private int countdown = 10;

    private static class MaterialDataSnap {
        final Material type;
        final byte data;
        MaterialDataSnap(Material type, byte data) { this.type = type; this.data = data; }
    }

    public SkyWarsManager(ShaiMinigamesPlugin plugin, ArenaBounds bounds) {
        this.plugin = plugin;
        this.bounds = bounds;
    }

    private String activeWorldName() {
        return duelMapMode ? WORLD_1V1 : WORLD_SPIRE;
    }

    private void ensureWorld() {
        String wn = activeWorldName();
        if (this.world != null && this.world.getName().equals(wn) && Bukkit.getWorld(wn) != null) return;
        // Unload previous skywars world if switching mode and nobody is inside
        if (this.world != null && !this.world.getName().equals(wn) && this.world.getPlayers().isEmpty()) {
            Bukkit.unloadWorld(this.world, false);
            this.world = null;
        }
        this.world = Bukkit.getWorld(wn);
        if (this.world == null) {
            WorldCreator wc = new WorldCreator(wn);
            wc.generator(new VoidChunkGenerator());
            wc.generateStructures(false);
            this.world = Bukkit.createWorld(wc);
        }
        world.setKeepSpawnInMemory(false);
        world.setAutoSave(false);
        world.setTime(6000);
        world.setStorm(false);
        world.setGameRuleValue("doDaylightCycle", "false");
        world.setGameRuleValue("doMobSpawning", "false");
        world.setGameRuleValue("doWeatherCycle", "false");
        bounds.applyWorldBorder(world);

        islandSpawns.clear();
        int[][] coords = duelMapMode ? ORIENTAL_1V1_ISLANDS : SPIRE_ISLANDS;
        double midX = duelMapMode ? -9.0 : 0.0;
        double midZ = duelMapMode ? -3.0 : 0.0;
        for (int[] c : coords) {
            Location loc = new Location(world, c[0] + 0.5, c[1] + 0.5, c[2] + 0.5);
            double dx = midX - c[0], dz = midZ - c[2];
            loc.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
            islandSpawns.add(loc);
        }
        scanRealChests();
    }

    private void unloadIfEmpty() {
        if (!queue.isEmpty() || !alive.isEmpty() || !spectators.isEmpty()) return;
        if (this.world != null && this.world.getPlayers().isEmpty()) {
            Bukkit.unloadWorld(this.world, false);
            this.world = null;
        }
    }

    private void scanRealChests() {
        islandChests.clear();
        midChests.clear();
        int minCx = duelMapMode ? -7 : -5, maxCx = duelMapMode ? 6 : 4;
        int minCz = duelMapMode ? -2 : -4, maxCz = duelMapMode ? 1 : 4;
        double midX = duelMapMode ? -9.0 : 0.0, midZ = duelMapMode ? -3.0 : 0.0;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                Chunk ch = world.getChunkAt(cx, cz);
                for (BlockState bs : ch.getTileEntities()) {
                    if (bs instanceof Chest) {
                        Location l = bs.getLocation();
                        double dist = Math.hypot(l.getX() - midX, l.getZ() - midZ);
                        if (dist <= 32.0) midChests.add(l);
                        else islandChests.add(l);
                    }
                }
            }
        }
        if (islandChests.isEmpty() && midChests.isEmpty()) {
            int yMin = duelMapMode ? 35 : 18, yMax = duelMapMode ? 75 : 35;
            for (int x = -100; x <= 90; x++) {
                for (int z = (duelMapMode ? -30 : -54); z <= (duelMapMode ? 28 : 74); z++) {
                    for (int y = yMin; y <= yMax; y++) {
                        Block b = world.getBlockAt(x, y, z);
                        if (b.getType() == Material.CHEST) {
                            Location l = b.getLocation();
                            if (Math.hypot(x - midX, z - midZ) <= 32.0) midChests.add(l);
                            else islandChests.add(l);
                        }
                    }
                }
            }
        }
        plugin.getLogger().info("[SkyWars] Map " + activeWorldName() + " : " + islandSpawns.size() + " spawns, " + islandChests.size() + " coffres iles, " + midChests.size() + " coffres Mid.");
    }

    public boolean isInGame(Player p) {
        return queue.contains(p.getUniqueId()) || alive.contains(p.getUniqueId()) || spectators.contains(p.getUniqueId());
    }

    public int getPlayerCount() {
        return state == State.PLAYING ? alive.size() : queue.size();
    }

    public void openGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_TITLE);
        ItemStack glass = WorldUtils.item(Material.STAINED_GLASS_PANE, " ", (short) 7);
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        inv.setItem(11, WorldUtils.item(Material.DIAMOND_SWORD, "§a§lSkyWars 1v1 / 2v2 §7(Oriental Duel)",
                "§7Vraie map à §e2 îles opposées + Mid central §7!",
                "§7Parfait pour jouer à 2 ou 4 potes",
                "§7Démarre dès §a2 joueurs §7!", "", "§a▶ Clic pour rejoindre"));

        inv.setItem(15, WorldUtils.item(Material.EYE_OF_ENDER, "§b§lSkyWars Classique §7(Spire — 11 îles)",
                "§7Map : §eHiveMC Spire (11 îles flottantes)",
                "§7Idéal de 3 à 11 joueurs",
                "§7Démarre dès §a2 joueurs §7!", "", "§e▶ Clic pour rejoindre"));
        p.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        if (!GUI_TITLE.equals(e.getView().getTitle())) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int s = e.getRawSlot();
        if (s == 11) {
            if (queue.isEmpty() && state == State.WAITING) { duelMapMode = true; maxPlayers = 4; }
            p.closeInventory();
            join(p);
        } else if (s == 15) {
            if (queue.isEmpty() && state == State.WAITING) { duelMapMode = false; maxPlayers = 11; }
            p.closeInventory();
            join(p);
        }
    }

    public void setMaxPlayers(Player p, int max) {
        this.maxPlayers = Math.max(2, Math.min(11, max));
        broadcast("§b§lSkyWars §7» Format réglé sur §e" + this.maxPlayers + " joueurs max§7.");
    }

    private Location waitingCenter() {
        return duelMapMode ? new Location(world, -9.5, 88.0, -3.5) : new Location(world, 0.5, 48.0, 0.5);
    }

    public void join(Player p) {
        if (isInGame(p)) {
            p.sendMessage("§b§lSkyWars §7» Tu es déjà en partie ! (§e/sw leave§7 pour quitter)");
            return;
        }
        ensureWorld();
        if (state == State.PLAYING || state == State.ENDING) {
            plugin.leaveAllExcept(p, "skywars");
            spectators.add(p.getUniqueId());
            WorldUtils.resetPlayer(p);
            p.setGameMode(GameMode.SPECTATOR);
            p.teleport(waitingCenter());
            p.sendMessage("§b§lSkyWars §7» Partie en cours — tu es §espectateur§7. (§e/lobby§7 pour quitter)");
            return;
        }
        if (queue.size() >= maxPlayers) {
            p.sendMessage("§cSkyWars est complet (" + queue.size() + "/" + maxPlayers + ") !");
            return;
        }
        plugin.leaveAllExcept(p, "skywars");
        queue.add(p.getUniqueId());
        WorldUtils.resetPlayer(p);
        p.setGameMode(GameMode.ADVENTURE);
        p.setAllowFlight(false);
        Location wc = waitingCenter();
        ensureWaitingCage(wc);
        p.teleport(wc.clone().add(0, 0.5, 0));
        // Lock waiting players inside the sealed glass waiting box (Hypixel-style!)
        bounds.setPlayerBox(p.getUniqueId(), new ArenaBounds.Box(
                wc.getBlockX() - 3, wc.getBlockX() + 4,
                wc.getBlockY() - 1, wc.getBlockY() + 5,
                wc.getBlockZ() - 3, wc.getBlockZ() + 4));

        String modeLabel = duelMapMode ? "1v1/2v2 Oriental (2 îles + Mid)" : "Classique Spire";
        broadcast("§b§lSkyWars §7» §e" + p.getName() + " §aa rejoint §f" + modeLabel + " §7(§f" + queue.size() + "/" + maxPlayers + "§7)");
        ChatButtons.sendBar(p, "§b§lSkyWars §7»",
                ChatButtons.btn("§a§l[▶ Lancer]", "/sw start", "§aLancer la partie maintenant"),
                ChatButtons.btn("§b§l[1v1 Oriental]", "/sw 1v1", "§bMap 1v1/2v2 (2 îles + Mid)"),
                ChatButtons.btn("§e§l[Spire]", "/sw spire", "§eMap Classique Spire"),
                ChatButtons.btn("§c§l[🚪 Quitter]", "/lobby", "§cRetourner au Lobby"));

        if (queue.size() >= minPlayers && state == State.WAITING) {
            startCountdown();
        }
    }

    private void ensureWaitingCage(Location center) {
        int cx = center.getBlockX(), cy = center.getBlockY(), cz = center.getBlockZ();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -1; dy <= 4; dy++) {
                    boolean shell = (dy == -1 || dy == 4 || Math.abs(dx) == 3 || Math.abs(dz) == 3);
                    Block b = world.getBlockAt(cx + dx, cy + dy, cz + dz);
                    b.setType(shell ? Material.GLASS : Material.AIR);
                }
            }
        }
    }

    private void clearWaitingCage(Location center) {
        int cx = center.getBlockX(), cy = center.getBlockY(), cz = center.getBlockZ();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -1; dy <= 4; dy++) {
                    Block b = world.getBlockAt(cx + dx, cy + dy, cz + dz);
                    if (b.getType() == Material.GLASS) b.setType(Material.AIR);
                }
            }
        }
    }

    private void startCountdown() {
        state = State.STARTING;
        countdown = 10;
        countdownTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (queue.size() < minPlayers) {
                    broadcast("§cPas assez de joueurs — compte à rebours annulé.");
                    state = State.WAITING;
                    cancel();
                    return;
                }
                if (countdown <= 0) {
                    cancel();
                    startGame();
                    return;
                }
                if (countdown <= 5 || countdown == 10) {
                    broadcast("§b§lSkyWars §7» Début dans §e" + countdown + "s§7 !");
                    for (UUID u : queue) {
                        Player pl = Bukkit.getPlayer(u);
                        if (pl != null) pl.playSound(pl.getLocation(), Sound.NOTE_PLING, 1f, 1.2f);
                    }
                }
                countdown--;
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    public void forceStart(Player p) {
        if (!queue.contains(p.getUniqueId())) { p.sendMessage("§cRejoins d'abord SkyWars avec /sw !"); return; }
        if (state == State.PLAYING) { p.sendMessage("§cLa partie est déjà en cours !"); return; }
        if (countdownTask != null) { countdownTask.cancel(); countdownTask = null; }
        startGame();
    }

    private void startGame() {
        state = State.PLAYING;
        soloTestMode = (queue.size() <= 1);
        alive.clear();
        kills.clear();
        modifiedBlocks.clear();
        cageBlocks.clear();
        clearWaitingCage(waitingCenter());
        fillChests();

        List<UUID> participants = new ArrayList<>(queue);
        queue.clear();
        for (int i = 0; i < participants.size(); i++) {
            Player pl = Bukkit.getPlayer(participants.get(i));
            if (pl == null || !pl.isOnline()) continue;
            alive.add(pl.getUniqueId());
            kills.put(pl.getUniqueId(), 0);
            bounds.clearPlayerBox(pl.getUniqueId()); // Fall back to strict world box!

            Location sp = islandSpawns.get(i % islandSpawns.size());
            Location cageCenter = sp.clone().add(0, 4, 0);
            buildCage(cageCenter);
            WorldUtils.resetPlayer(pl);
            pl.setGameMode(GameMode.SURVIVAL);
            pl.setAllowFlight(false);
            pl.teleport(cageCenter.clone().add(0, 0.2, 0));
            pl.sendMessage("§b§lSkyWars §7» Ouverture des cages dans §e3 secondes§7 ! Pille tes coffres et rush le Mid !");
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Location l : cageBlocks) l.getBlock().setType(Material.AIR);
            cageBlocks.clear();
            broadcast("§a§l★ GO ! §fLes cages sont ouvertes — bonne chance !");
            for (UUID u : alive) {
                Player pl = Bukkit.getPlayer(u);
                if (pl != null) {
                    pl.setFallDistance(0f);
                    pl.playSound(pl.getLocation(), Sound.ENDERDRAGON_GROWL, 0.7f, 1.4f);
                }
            }
        }, 60L);
    }

    private void buildCage(Location c) {
        int cx = c.getBlockX(), cy = c.getBlockY(), cz = c.getBlockZ();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    boolean shell = (dy == -1 || dy == 3 || Math.abs(dx) == 1 || Math.abs(dz) == 1);
                    if (shell) {
                        Block b = world.getBlockAt(cx + dx, cy + dy, cz + dz);
                        if (b.getType() == Material.AIR) {
                            b.setType(Material.GLASS);
                            cageBlocks.add(b.getLocation());
                        }
                    }
                }
            }
        }
    }

    private void fillChests() {
        Random r = new Random();
        for (Location l : islandChests) {
            if (l.getBlock().getState() instanceof Chest) {
                Chest ch = (Chest) l.getBlock().getState();
                ch.getInventory().clear();
                populateIslandChest(ch.getInventory(), r);
            }
        }
        for (Location l : midChests) {
            if (l.getBlock().getState() instanceof Chest) {
                Chest ch = (Chest) l.getBlock().getState();
                ch.getInventory().clear();
                populateMidChest(ch.getInventory(), r);
            }
        }
    }

    private void populateIslandChest(Inventory inv, Random r) {
        ItemStack[] pool = {
            new ItemStack(Material.STONE_SWORD), new ItemStack(Material.IRON_SWORD),
            new ItemStack(Material.WOOD, 24), new ItemStack(Material.COBBLESTONE, 24),
            new ItemStack(Material.IRON_HELMET), new ItemStack(Material.IRON_CHESTPLATE),
            new ItemStack(Material.IRON_LEGGINGS), new ItemStack(Material.IRON_BOOTS),
            new ItemStack(Material.GOLDEN_APPLE, 1), new ItemStack(Material.SNOW_BALL, 8),
            new ItemStack(Material.BOW), new ItemStack(Material.ARROW, 12),
            new ItemStack(Material.COOKED_BEEF, 8), new ItemStack(Material.WATER_BUCKET),
            new ItemStack(Material.FLINT_AND_STEEL), new ItemStack(Material.TNT, 2 + r.nextInt(3))
        };
        for (int i = 0; i < 6; i++) {
            inv.setItem(r.nextInt(inv.getSize()), pool[r.nextInt(pool.length)].clone());
        }
    }

    private void populateMidChest(Inventory inv, Random r) {
        ItemStack sharpSword = new ItemStack(Material.DIAMOND_SWORD);
        sharpSword.addEnchantment(Enchantment.DAMAGE_ALL, 1);
        ItemStack[] pool = {
            sharpSword, new ItemStack(Material.DIAMOND_CHESTPLATE),
            new ItemStack(Material.DIAMOND_HELMET), new ItemStack(Material.DIAMOND_LEGGINGS),
            new ItemStack(Material.DIAMOND_BOOTS), new ItemStack(Material.ENDER_PEARL, 2),
            new ItemStack(Material.GOLDEN_APPLE, 3), new ItemStack(Material.TNT, 4),
            new ItemStack(Material.FLINT_AND_STEEL),
            new ItemStack(Material.BOW), new ItemStack(Material.ARROW, 24),
            new ItemStack(Material.WOOD, 32)
        };
        for (int i = 0; i < 7; i++) {
            inv.setItem(r.nextInt(inv.getSize()), pool[r.nextInt(pool.length)].clone());
        }
    }

    private void checkWin() {
        if (state != State.PLAYING) return;
        if (soloTestMode) {
            if (alive.isEmpty()) {
                state = State.ENDING;
                Bukkit.getScheduler().runTaskLater(plugin, this::resetArena, 60L);
            }
            return;
        }
        if (alive.size() <= 1) {
            state = State.ENDING;
            String winner = "Personne";
            if (alive.size() == 1) {
                Player w = Bukkit.getPlayer(alive.iterator().next());
                if (w != null) winner = w.getName();
            }
            broadcast("§b§l★ VICTOIRE SKYWARS : §e§l" + winner + " §b§l! ★");
            Bukkit.getScheduler().runTaskLater(plugin, this::resetArena, 100L);
        }
    }

    @SuppressWarnings("deprecation")
    private void resetArena() {
        for (Map.Entry<Location, MaterialDataSnap> en : modifiedBlocks.entrySet()) {
            Block b = en.getKey().getBlock();
            b.setType(en.getValue().type);
            b.setData(en.getValue().data);
        }
        modifiedBlocks.clear();
        Set<UUID> all = new HashSet<>();
        all.addAll(queue); all.addAll(alive); all.addAll(spectators);
        queue.clear(); alive.clear(); spectators.clear();
        for (UUID u : all) {
            bounds.clearPlayerBox(u);
            Player pl = Bukkit.getPlayer(u);
            if (pl != null && pl.isOnline()) WorldUtils.sendToLobby(pl);
        }
        state = State.WAITING;
        unloadIfEmpty();
    }

    public void leave(Player p, boolean notify) {
        boolean was = queue.remove(p.getUniqueId()) | alive.remove(p.getUniqueId()) | spectators.remove(p.getUniqueId());
        if (!was) return;
        bounds.clearPlayerBox(p.getUniqueId());
        if (notify) p.sendMessage("§b§lSkyWars §7» Tu as quitté SkyWars.");
        WorldUtils.sendToLobby(p);
        if (state == State.PLAYING) checkWin();
        else if (queue.isEmpty() && state != State.PLAYING) unloadIfEmpty();
    }

    private void broadcast(String msg) {
        Set<UUID> all = new HashSet<>();
        all.addAll(queue); all.addAll(alive); all.addAll(spectators);
        for (UUID u : all) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) p.sendMessage(msg);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        Player p = (Player) e.getEntity();
        if (!isInGame(p)) return;
        if (state != State.PLAYING) { e.setCancelled(true); return; }
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL) {
            long until = fallImmuneUntil.getOrDefault(p.getUniqueId(), 0L);
            if (System.currentTimeMillis() < until) {
                e.setCancelled(true);
                p.setFallDistance(0f);
                return;
            }
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID) {
            e.setCancelled(true);
            eliminate(p, "est tombé dans le vide");
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!alive.contains(p.getUniqueId())) return;
        e.setDeathMessage(null);
        Player k = p.getKiller();
        if (k != null) kills.put(k.getUniqueId(), kills.getOrDefault(k.getUniqueId(), 0) + 1);
        String reason = (k != null) ? "a été tué par §e" + k.getName() : "est mort";
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            p.spigot().respawn();
            eliminate(p, reason);
        }, 1L);
    }

    private void eliminate(Player p, String reason) {
        if (!alive.remove(p.getUniqueId())) return;
        spectators.add(p.getUniqueId());
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(waitingCenter());
        broadcast("§c☠ §e" + p.getName() + " §7" + reason + " ! (§f" + alive.size() + " survivant(s)§7)");
        checkWin();
    }

    @EventHandler
    @SuppressWarnings("deprecation")
    public void onPlace(BlockPlaceEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        if (alive.contains(e.getPlayer().getUniqueId()) && state == State.PLAYING) {
            Location l = e.getBlock().getLocation();
            modifiedBlocks.putIfAbsent(l, new MaterialDataSnap(Material.AIR, (byte) 0));
        } else if (isInGame(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    @SuppressWarnings("deprecation")
    public void onBreak(BlockBreakEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        if (alive.contains(e.getPlayer().getUniqueId()) && state == State.PLAYING) {
            Location l = e.getBlock().getLocation();
            modifiedBlocks.putIfAbsent(l, new MaterialDataSnap(e.getBlock().getType(), e.getBlock().getData()));
        } else if (isInGame(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    @SuppressWarnings("deprecation")
    public void onExplode(EntityExplodeEvent e) {
        if (world == null || e.getLocation().getWorld() == null) return;
        if (!e.getLocation().getWorld().getName().equals(world.getName())) return;
        if (state != State.PLAYING) {
            e.setCancelled(true);
            return;
        }
        for (Block b : e.blockList()) {
            modifiedBlocks.putIfAbsent(b.getLocation(), new MaterialDataSnap(b.getType(), b.getData()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    @SuppressWarnings("deprecation")
    public void onIgnite(BlockIgniteEvent e) {
        if (world == null || e.getBlock().getWorld() == null) return;
        if (!e.getBlock().getWorld().getName().equals(world.getName())) return;
        if (state != State.PLAYING) {
            if (e.getPlayer() == null || !EditModeManager.isEditing(e.getPlayer())) {
                e.setCancelled(true);
            }
            return;
        }
        modifiedBlocks.putIfAbsent(e.getBlock().getLocation(), new MaterialDataSnap(e.getBlock().getType(), e.getBlock().getData()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    @SuppressWarnings("deprecation")
    public void onBurn(BlockBurnEvent e) {
        if (world == null || e.getBlock().getWorld() == null) return;
        if (!e.getBlock().getWorld().getName().equals(world.getName())) return;
        if (state != State.PLAYING) {
            e.setCancelled(true);
            return;
        }
        modifiedBlocks.putIfAbsent(e.getBlock().getLocation(), new MaterialDataSnap(e.getBlock().getType(), e.getBlock().getData()));
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { leave(e.getPlayer(), false); }
}
