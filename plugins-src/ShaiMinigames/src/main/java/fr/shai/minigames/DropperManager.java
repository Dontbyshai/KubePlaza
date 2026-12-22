package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.entity.Firework;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;

import java.util.*;

/**
 * The Dropper — Course de 5 maps du plus facile au plus dur (9 vraies maps Bigre en 1 seul monde charge a la demande).
 */
public class DropperManager implements Listener {

    private static final String WORLD_NAME = "dropper";
    private static final String GUI_TITLE = "§d§lThe Dropper §7— Choisir un mode";

    private static class DropLevel {
        final String name;
        final String diffLabel;
        final int diff; // 1=Facile, 2=Moyen, 3=Difficile
        final int sx, sy, sz;
        final int waterCenterX, waterCenterZ, maxWaterY;
        final float yaw;

        DropLevel(String name, String diffLabel, int diff, int sx, int sy, int sz, int wcx, int wcz, int maxWy) {
            this.name = name;
            this.diffLabel = diffLabel;
            this.diff = diff;
            this.sx = sx; this.sy = sy; this.sz = sz;
            this.waterCenterX = wcx; this.waterCenterZ = wcz; this.maxWaterY = maxWy;
            double dx = wcx - sx, dz = wcz - sz;
            this.yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        }

        ArenaBounds.Box box() {
            int minX = Math.min(sx, waterCenterX) - 38;
            int maxX = Math.max(sx, waterCenterX) + 38;
            int minZ = Math.min(sz, waterCenterZ) - 38;
            int maxZ = Math.max(sz, waterCenterZ) + 38;
            return new ArenaBounds.Box(minX, maxX, 0, sy + 10, minZ, maxZ);
        }
    }

    private static final List<DropLevel> ALL_LEVELS = Arrays.asList(
        new DropLevel("Folie",         "§aFacile",    1, -609, 252, -747, -625, -761, 6),
        new DropLevel("Automne",       "§aFacile",    1, -636, 252, -687, -645, -685, 6),
        new DropLevel("Dans le mille", "§aFacile",    1, -582, 252, -703, -583, -685, 5),
        new DropLevel("Voitures",      "§eMoyen",     2, -557, 252, -755, -567, -748, 5),
        new DropLevel("La Mine",       "§eMoyen",     2, -526, 252, -759, -515, -755, 18),
        new DropLevel("Les Trains",    "§6Moyen+",    2, -447, 252, -627, -427, -626, 9),
        new DropLevel("Enfer",         "§cDifficile", 3, -418, 252, -632, -418, -627, 10),
        new DropLevel("La Mort",       "§cDifficile", 3, -365, 252, -645, -364, -643, 5),
        new DropLevel("Couleurs",      "§4Extrême",   3, -246, 253, -495, -240, -519, 11)
    );

    private enum State { IDLE, WAITING, RUNNING, ENDING }

    private final JavaPlugin plugin;
    private final ArenaBounds bounds;
    private State state = State.IDLE;
    private World world;

    private final List<UUID> players = new ArrayList<>();
    private final Map<UUID, Integer> stageIndex = new HashMap<>();
    private final Map<UUID, Integer> fails = new HashMap<>();
    private final Map<UUID, Long> finishMs = new HashMap<>();
    private final Map<UUID, Long> clearCooldown = new HashMap<>();
    private final List<UUID> finishOrder = new ArrayList<>();
    private final Set<UUID> editModePlayers = new HashSet<>();
    private List<DropLevel> course = new ArrayList<>();

    private int courseSize = 5;
    private long startMs = 0L;
    private int countdown = 10;
    private BukkitTask loopTask;

    public DropperManager(JavaPlugin plugin, ArenaBounds bounds) {
        this.plugin = plugin;
        this.bounds = bounds;
    }

    public boolean isInGame(Player p) {
        return players.contains(p.getUniqueId());
    }

    private World ensureWorld() {
        if (world != null && Bukkit.getWorld(WORLD_NAME) != null) return world;
        world = Bukkit.getWorld(WORLD_NAME);
        if (world == null) {
            WorldCreator wc = new WorldCreator(WORLD_NAME);
            wc.generator(new VoidChunkGenerator());
            world = wc.createWorld();
        }
        if (world != null) {
            world.setTime(6000);
            world.setStorm(false);
            world.setThundering(false);
            world.setGameRuleValue("doDaylightCycle", "false");
            world.setGameRuleValue("doWeatherCycle", "false");
            world.setGameRuleValue("doMobSpawning", "false");
            world.setGameRuleValue("doFireTick", "false");
        }
        return world;
    }

    private void unloadWorldIfEmpty() {
        if (!players.isEmpty()) return;
        if (loopTask != null) { loopTask.cancel(); loopTask = null; }
        state = State.IDLE;
        if (world != null) {
            for (Player p : new ArrayList<>(world.getPlayers())) {
                p.teleport(Bukkit.getWorld("world").getSpawnLocation());
            }
            Bukkit.unloadWorld(world, false);
            world = null;
        }
    }

    private ItemStack item(Material m, String name, String... lore) {
        ItemStack is = new ItemStack(m);
        ItemMeta im = is.getItemMeta();
        im.setDisplayName(name);
        if (lore.length > 0) im.setLore(Arrays.asList(lore));
        is.setItemMeta(im);
        return is;
    }

    public void openGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_TITLE);
        ItemStack g = new ItemStack(Material.STAINED_GLASS_PANE, 1, (short) 2);
        ItemMeta gm = g.getItemMeta(); gm.setDisplayName("§7"); g.setItemMeta(gm);
        for (int i = 0; i < 27; i++) inv.setItem(i, g);

        inv.setItem(11, item(Material.WATER_BUCKET, "§d§lCourse 5 Maps §7(Facile → Difficile)",
                "§75 vraies maps Dropper tirées par difficulté :",
                "§a2 Faciles §7→ §e2 Moyennes §7→ §c1 Difficile",
                "§7Le premier qui finit les 5 gagne !",
                "§7Joueurs en attente : §f" + players.size(), "", "§e▶ Clic pour rejoindre"));

        inv.setItem(15, item(Material.DIAMOND_BOOTS, "§b§lMarathon 9 Maps §7(Toutes les maps)",
                "§7Enchaîne les 9 maps Dropper complètes",
                "§7de Folie (Facile) à Couleurs (Extrême) !", "", "§e▶ Clic pour lancer (9 maps)"));

        p.openInventory(inv);
    }

    private void buildCourse(int size) {
        course.clear();
        if (size >= ALL_LEVELS.size()) {
            course.addAll(ALL_LEVELS);
            return;
        }
        List<DropLevel> easy = new ArrayList<>();
        List<DropLevel> med = new ArrayList<>();
        List<DropLevel> hard = new ArrayList<>();
        for (DropLevel dl : ALL_LEVELS) {
            if (dl.diff == 1) easy.add(dl);
            else if (dl.diff == 2) med.add(dl);
            else hard.add(dl);
        }
        Collections.shuffle(easy);
        Collections.shuffle(med);
        Collections.shuffle(hard);
        course.add(easy.get(0));
        course.add(easy.get(1));
        course.add(med.get(0));
        course.add(med.get(1));
        course.add(hard.get(0));
    }

    public void join(Player p, int size) {
        if (isInGame(p)) {
            p.sendMessage("§d§lDROPPER §8» §7Tu es déjà dans la partie !");
            return;
        }
        if (state == State.RUNNING || state == State.ENDING) {
            p.sendMessage("§d§lDROPPER §8» §cUne course est déjà en cours ! Attends la fin.");
            return;
        }
        World w = ensureWorld();
        if (w == null) {
            p.sendMessage("§cErreur : monde Dropper introuvable.");
            return;
        }
        if (players.isEmpty()) {
            this.courseSize = size;
            buildCourse(size);
            state = State.WAITING;
            countdown = 10;
            DropLevel first = course.get(0);
            ArenaBounds.buildGlassCage(w, first.sx, first.sy + 1, first.sz);
        }

        players.add(p.getUniqueId());
        stageIndex.put(p.getUniqueId(), 0);
        fails.put(p.getUniqueId(), 0);

        DropLevel first = course.get(0);
        Location cage = new Location(w, first.sx + 0.5, first.sy + 1.1, first.sz + 0.5, first.yaw, 25f);
        p.teleport(cage);
        bounds.setPlayerBox(p.getUniqueId(), new ArenaBounds.Box(first.sx - 2, first.sx + 2, first.sy, first.sy + 5, first.sz - 2, first.sz + 2));
        p.setGameMode(GameMode.ADVENTURE);
        p.setHealth(20.0);
        p.setFoodLevel(20);
        p.setAllowFlight(false);
        p.setFlying(false);
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);
        p.getInventory().setItem(0, item(Material.NETHER_STAR, "§a§lLancer maintenant §7(/dropper start)"));
        p.getInventory().setItem(8, item(Material.BED, "§c§lQuitter §7(/dropper leave)"));
        p.updateInventory();

        broadcast("§d§lDROPPER §8» §e" + p.getName() + " §fa rejoint la course (§b" + course.size() + " maps§f) ! (§a" + players.size() + " joueur(s)§f)");
        p.sendMessage("§7Tape §e/dropper start §7pour lancer tout de suite (même seul !).");
        updateAllScoreboards();

        if (players.size() >= 2 && loopTask == null) {
            startCountdown();
        }
    }

    private void startCountdown() {
        countdown = 10;
        loopTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (state != State.WAITING || players.isEmpty()) { cancel(); loopTask = null; return; }
                if (countdown <= 0) {
                    cancel(); loopTask = null;
                    startRace();
                    return;
                }
                if (countdown <= 5 || countdown == 10) {
                    broadcast("§d§lDROPPER §8» §fDépart dans §e" + countdown + "s§f !");
                    for (UUID u : players) {
                        Player pl = Bukkit.getPlayer(u);
                        if (pl != null) pl.playSound(pl.getLocation(), Sound.NOTE_PLING, 1f, 1.2f);
                    }
                }
                countdown--;
                updateAllScoreboards();
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    public void forceStart(Player p) {
        if (!isInGame(p)) { p.sendMessage("§cRejoins d'abord avec /dropper !"); return; }
        if (state != State.WAITING) { p.sendMessage("§cLa course a déjà commencé !"); return; }
        if (loopTask != null) { loopTask.cancel(); loopTask = null; }
        startRace();
    }

    private void startRace() {
        if (world == null || course.isEmpty()) return;
        state = State.RUNNING;
        startMs = System.currentTimeMillis();
        finishOrder.clear();
        finishMs.clear();

        DropLevel first = course.get(0);
        ArenaBounds.clearGlassCage(world, first.sx, first.sy + 1, first.sz);

        for (UUID u : new ArrayList<>(players)) {
            Player pl = Bukkit.getPlayer(u);
            if (pl == null) continue;
            stageIndex.put(u, 0);
            fails.put(u, 0);
            sendToStage(pl, 0);
            pl.getInventory().clear();
            pl.getInventory().setItem(0, item(Material.FEATHER, "§e§lRecommencer ce stage §7(Clic droit)"));
            pl.getInventory().setItem(4, item(Material.ARROW, "§6§lPasser le stage §7(+30s /dropper skip)"));
            pl.getInventory().setItem(8, item(Material.BED, "§c§lQuitter §7(/dropper leave)"));
            pl.updateInventory();
            pl.playSound(pl.getLocation(), Sound.ENDERDRAGON_GROWL, 0.7f, 1.5f);
        }
        broadcast("§d§l★ GO ! §fSautez et atterrissez dans l'eau pour passer au niveau suivant !");

        loopTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (state != State.RUNNING || players.isEmpty()) { cancel(); loopTask = null; return; }
                updateAllScoreboards();
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    private void sendToStage(Player p, int idx) {
        DropLevel dl = course.get(idx);
        bounds.clearPlayerBox(p.getUniqueId());
        Location loc = new Location(world, dl.sx + 0.5, dl.sy + 0.5, dl.sz + 0.5, dl.yaw, 30f);
        p.teleport(loc);
        p.setFallDistance(0f);
        p.setHealth(20.0);
        p.setFireTicks(0);
        p.sendMessage("§d§lSTAGE " + (idx + 1) + "/" + course.size() + " §8» §f" + dl.name + " §8(" + dl.diffLabel + "§8)");
    }

    public void skipStage(Player p) {
        if (!isInGame(p) || state != State.RUNNING) return;
        if (finishMs.containsKey(p.getUniqueId())) return;
        int idx = stageIndex.getOrDefault(p.getUniqueId(), 0);
        fails.put(p.getUniqueId(), fails.getOrDefault(p.getUniqueId(), 0) + 5);
        p.sendMessage("§6Stage passé ! (+5 essais)");
        advancePlayer(p, idx);
    }

    private void advancePlayer(Player p, int currentIdx) {
        int next = currentIdx + 1;
        if (next >= course.size()) {
            long elapsed = System.currentTimeMillis() - startMs;
            finishMs.put(p.getUniqueId(), elapsed);
            finishOrder.add(p.getUniqueId());
            int rank = finishOrder.size();
            double secs = elapsed / 1000.0;
            p.playSound(p.getLocation(), Sound.LEVEL_UP, 1f, 1.2f);
            spawnFirework(p.getLocation());
            broadcast(String.format("§d§l#%d §e%s §fa terminé les %d maps en §a%.2fs §7(%d chutes) !",
                    rank, p.getName(), course.size(), secs, fails.getOrDefault(p.getUniqueId(), 0)));
            p.setGameMode(GameMode.SPECTATOR);
            updateAllScoreboards();

            if (finishOrder.size() >= players.size()) {
                endRace();
            } else if (finishOrder.size() == 1) {
                broadcast("§7Fin de la course dans §e30 secondes §7pour les autres joueurs !");
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (state == State.RUNNING) endRace();
                }, 600L);
            }
        } else {
            stageIndex.put(p.getUniqueId(), next);
            p.playSound(p.getLocation(), Sound.ORB_PICKUP, 1f, 1.5f);
            sendToStage(p, next);
            updateAllScoreboards();
        }
    }

    private void endRace() {
        if (state == State.ENDING || state == State.IDLE) return;
        state = State.ENDING;
        if (loopTask != null) { loopTask.cancel(); loopTask = null; }
        broadcast("§8§m----------------------------------------");
        broadcast("§d§l★ CLASSEMENT THE DROPPER ★");
        for (int i = 0; i < finishOrder.size(); i++) {
            UUID u = finishOrder.get(i);
            Player pl = Bukkit.getPlayer(u);
            String nm = pl != null ? pl.getName() : "Joueur";
            double s = finishMs.getOrDefault(u, 0L) / 1000.0;
            broadcast(String.format("  §e#%d §f%s §7— §a%.2fs §7(%d chutes)", i + 1, nm, s, fails.getOrDefault(u, 0)));
        }
        broadcast("§8§m----------------------------------------");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (UUID u : new ArrayList<>(players)) {
                Player pl = Bukkit.getPlayer(u);
                if (pl != null) leave(pl, false);
            }
            players.clear();
            unloadWorldIfEmpty();
        }, 100L);
    }

    public void leave(Player p, boolean notify) {
        if (!players.remove(p.getUniqueId())) return;
        bounds.clearPlayerBox(p.getUniqueId());
        stageIndex.remove(p.getUniqueId());
        fails.remove(p.getUniqueId());
        finishMs.remove(p.getUniqueId());
        p.setGameMode(GameMode.ADVENTURE);
        p.setHealth(20.0);
        p.setFallDistance(0f);
        World lobby = Bukkit.getWorld("world");
        if (lobby != null) p.teleport(new Location(lobby, 0.5, 22.0, 0.5, 180f, 0f));
        if (notify) p.sendMessage("§d§lDROPPER §8» §7Tu as quitté The Dropper.");
        if (players.isEmpty()) {
            unloadWorldIfEmpty();
        } else {
            updateAllScoreboards();
        }
    }

    private void spawnFirework(Location loc) {
        Firework fw = (Firework) loc.getWorld().spawnEntity(loc, EntityType.FIREWORK);
        FireworkMeta fm = fw.getFireworkMeta();
        fm.addEffect(FireworkEffect.builder().withColor(Color.FUCHSIA, Color.AQUA).with(FireworkEffect.Type.BALL).build());
        fm.setPower(0);
        fw.setFireworkMeta(fm);
    }

    private void broadcast(String msg) {
        for (UUID u : players) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) p.sendMessage(msg);
        }
    }

    private void updateAllScoreboards() {
        ScoreboardManager sm = Bukkit.getScoreboardManager();
        if (sm == null) return;
        long sec = (state == State.RUNNING) ? (System.currentTimeMillis() - startMs) / 1000L : countdown;
        for (UUID u : players) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            Scoreboard sb = sm.getNewScoreboard();
            Objective o = sb.registerNewObjective("dropper", "dummy");
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            o.setDisplayName("§d§lTHE DROPPER");
            int idx = stageIndex.getOrDefault(u, 0);
            DropLevel dl = (idx < course.size()) ? course.get(idx) : course.get(course.size() - 1);
            o.getScore("§8§m----------------").setScore(9);
            o.getScore(state == State.WAITING ? "§7Départ : §e" + countdown + "s" : "§7Chrono : §a" + sec + "s").setScore(8);
            o.getScore("§7Stage : §b" + Math.min(idx + 1, course.size()) + "/" + course.size()).setScore(7);
            o.getScore("§7Map : §f" + dl.name).setScore(6);
            o.getScore("§7Diff : " + dl.diffLabel).setScore(5);
            o.getScore("§7Chutes : §c" + fails.getOrDefault(u, 0)).setScore(4);
            o.getScore("§1").setScore(3);
            o.getScore("§7Joueurs : §f" + players.size()).setScore(2);
            o.getScore("§eKubePlaza").setScore(1);
            p.setScoreboard(sb);
        }
    }

    // --- EVENTS ---
    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!isInGame(p) || state != State.RUNNING || finishMs.containsKey(p.getUniqueId())) return;
        Location to = e.getTo();
        if (to == null) return;
        int idx = stageIndex.getOrDefault(p.getUniqueId(), 0);
        if (idx >= course.size()) return;
        DropLevel dl = course.get(idx);

        // Water landing detection at the bottom of the shaft!
        Material feet = to.getBlock().getType();
        Material below = to.clone().subtract(0, 0.5, 0).getBlock().getType();
        boolean inWater = (feet == Material.WATER || feet == Material.STATIONARY_WATER
                || below == Material.WATER || below == Material.STATIONARY_WATER);
        if (inWater && to.getY() <= Math.max(dl.maxWaterY + 14, 40)) {
            long now = System.currentTimeMillis();
            if (now - clearCooldown.getOrDefault(p.getUniqueId(), 0L) < 1500L) return;
            clearCooldown.put(p.getUniqueId(), now);
            advancePlayer(p, idx);
        } else if (to.getY() < 0.5) {
            // Fell into void -> instant respawn at top
            fails.put(p.getUniqueId(), fails.getOrDefault(p.getUniqueId(), 0) + 1);
            sendToStage(p, idx);
            p.playSound(p.getLocation(), Sound.HURT_FLESH, 0.8f, 0.8f);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        Player p = (Player) e.getEntity();
        if (!isInGame(p)) return;
        if (state != State.RUNNING || finishMs.containsKey(p.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        // Instant respawn on lethal fall/lava damage (zero death screen!)
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL || e.getCause() == EntityDamageEvent.DamageCause.LAVA
                || e.getFinalDamage() >= p.getHealth()) {
            e.setCancelled(true);
            int idx = stageIndex.getOrDefault(p.getUniqueId(), 0);
            fails.put(p.getUniqueId(), fails.getOrDefault(p.getUniqueId(), 0) + 1);
            p.playSound(p.getLocation(), Sound.HURT_FLESH, 0.9f, 0.8f);
            sendToStage(p, idx);
            updateAllScoreboards();
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!isInGame(p) || e.getItem() == null) return;
        Material m = e.getItem().getType();
        if (m == Material.NETHER_STAR) { e.setCancelled(true); forceStart(p); }
        else if (m == Material.FEATHER && state == State.RUNNING) {
            e.setCancelled(true);
            sendToStage(p, stageIndex.getOrDefault(p.getUniqueId(), 0));
        } else if (m == Material.ARROW && state == State.RUNNING) {
            e.setCancelled(true);
            skipStage(p);
        } else if (m == Material.BED) {
            e.setCancelled(true);
            leave(p, true);
        }
    }

    @EventHandler
    public void onInvClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player p = (Player) e.getWhoClicked();
        if (GUI_TITLE.equals(e.getView().getTitle())) {
            e.setCancelled(true);
            int s = e.getRawSlot();
            if (s == 11) { p.closeInventory(); join(p, 5); }
            else if (s == 15) { p.closeInventory(); join(p, 9); }
        } else if (isInGame(p)) {
            e.setCancelled(true);
        }
    }

    @EventHandler public void onBreak(BlockBreakEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return; if (isInGame(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onPlace(BlockPlaceEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return; if (isInGame(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onDrop(PlayerDropItemEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return; if (isInGame(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onFood(FoodLevelChangeEvent e) { if (e.getEntity() instanceof Player && isInGame((Player) e.getEntity())) e.setCancelled(true); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { leave(e.getPlayer(), false); }

    // --- OP EDIT MODE (/dropper edit [1-9], /dropper save) ---
    public void editLevel(Player p, int levelNum) {
        if (!p.isOp()) {
            p.sendMessage("§cCommande réservée aux opérateurs.");
            return;
        }
        int idx = Math.max(0, Math.min(ALL_LEVELS.size() - 1, levelNum - 1));
        World w = ensureWorld();
        if (w == null) { p.sendMessage("§cMonde Dropper introuvable."); return; }
        if (isInGame(p)) leave(p, false);
        editModePlayers.add(p.getUniqueId());
        bounds.clearPlayerBox(p.getUniqueId());
        bounds.setBypass(p.getUniqueId(), true);
        DropLevel dl = ALL_LEVELS.get(idx);
        p.setGameMode(GameMode.CREATIVE);
        p.setAllowFlight(true);
        p.setFlying(true);
        p.teleport(new Location(w, dl.sx + 0.5, dl.sy + 1.0, dl.sz + 0.5, dl.yaw, 25f));
        p.sendMessage("§d§lDropper [Édition] §7» Niveau §e" + (idx + 1) + "/9 §7: §b" + dl.name + " §7(Créatif, sans limites).");
        ChatButtons.sendBar(p, "§d§lÉdition §7»",
                ChatButtons.btn("§a§l[💾 Sauvegarder]", "/dropper save", "§aSauvegarder les modifications de la map"),
                ChatButtons.btn("§e§l[Niv. Suivant]", "/dropper edit " + ((idx + 1) % ALL_LEVELS.size() + 1), "§eAller au niveau suivant"),
                ChatButtons.btn("§c§l[🚪 Lobby]", "/lobby", "§cQuitter le mode édition"));
    }

    public void saveWorld(Player p) {
        if (!p.isOp()) { p.sendMessage("§cCommande réservée aux opérateurs."); return; }
        if (world != null) {
            world.save();
            p.sendMessage("§a§lDropper §7» Carte sauvegardée avec succès !");
        } else {
            p.sendMessage("§cLe monde Dropper n'est pas chargé.");
        }
    }

    public void exitEdit(Player p) {
        if (editModePlayers.remove(p.getUniqueId())) {
            bounds.setBypass(p.getUniqueId(), false);
            if (world != null && players.isEmpty() && editModePlayers.isEmpty()) {
                world.save();
            }
        }
    }
}
