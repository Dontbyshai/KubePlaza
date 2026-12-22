package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.*;

/**
 * The Bridge — Map officielle open-source 1.8.8 "Mister Cheesy" (Hypixel style).
 * - Pont central : X = -19..19, Z = 0 (largeur exacte : 1 bloc), Y = 84..92
 * - Base Bleue (-X) : X = -35..-20, Portail X = -29..-25, Z = -2..2, Y = 90
 * - Base Rouge (+X) : X = 20..35,  Portail X = 25..29,  Z = -2..2, Y = 90
 * - Cages de spawn intégrées : sol en verre à Y = 101, directement au-dessus
 *   de la plateforme pleine en bois à Y = 96 (impossible de tomber dans le vide ou le portail).
 * - 0 dégât de chute en permanence dans le monde The Bridge.
 */
public class BridgeManager implements Listener {

    public static final String WORLD_NAME = "bridge";
    private static final String GUI_TITLE = "§9§lThe Bridge §8— §7Format";
    private static final int BRIDGE_TOP_Y = 92;
    private static final int BRIDGE_MIN_Y = 84;
    private static final int BUILD_MAX_Y = 99;   // 7 blocs au-dessus du pont
    private static final int BUILD_MAX_X = 19;   // Strictement entre les deux bases
    private static final int BUILD_MAX_Z = 15;
    private static final int VOID_Y = 74;
    private static final int CAGE_FLOOR_Y = 101;
    private static final int GOALS_TO_WIN = 5;

    private enum State { WAITING, STARTING, CAGE, RUNNING, ENDING }

    private final ShaiMinigamesPlugin plugin;
    private World world;
    private State state = State.WAITING;
    private boolean soloTestMode = false;
    private int maxPlayers = 12;
    private String modeLabel = "Libre (12j)";
    private int countdown = 8;
    private BukkitTask timerTask;
    private BukkitTask cageTask;

    private final List<UUID> players = new ArrayList<>();
    private final Set<UUID> redTeam = new LinkedHashSet<>();
    private final Set<UUID> blueTeam = new LinkedHashSet<>();
    private int redScore = 0;
    private int blueScore = 0;
    private final Map<Location, WorldUtils.BlockSnapshot> modifiedBlocks = new LinkedHashMap<>();
    private final Set<Location> playerPlacedBlocks = new HashSet<>();

    public BridgeManager(ShaiMinigamesPlugin plugin) {
        this.plugin = plugin;
        this.world = WorldUtils.getOrCreateVoidWorld(WORLD_NAME, null);
        setSpawnCage(true, false);
        setSpawnCage(false, false);

        // Régénération de flèche toutes les 3,5 secondes
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (state != State.RUNNING) return;
            for (UUID id : players) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && p.isOnline() && !p.getInventory().contains(Material.ARROW)) {
                    p.getInventory().setItem(8, new ItemStack(Material.ARROW, 1));
                }
            }
        }, 70L, 70L);
    }

    /**
     * Ouvre ou ferme uniquement le sol en verre (Y = 101) des cages de spawn intégrées
     * de la map Mister Cheesy. Le cadre décoratif reste intact et les joueurs tombent
     * droit sur la plateforme 100 % solide en bois à Y = 96.
     */
    @SuppressWarnings("deprecation")
    private void setSpawnCage(boolean red, boolean open) {
        if (world == null) return;
        Material mat = open ? Material.AIR : Material.STAINED_GLASS;
        int data = open ? 0 : 8; // Light Gray Stained Glass d'origine de Mister Cheesy
        int xMin = red ? 24 : -28;
        int xMax = red ? 28 : -24;
        for (int x = xMin; x <= xMax; x++) {
            int zLim = (x == xMin || x == xMax) ? 2 : 3;
            for (int z = -zLim; z <= zLim; z++) {
                Block b = world.getBlockAt(x, CAGE_FLOOR_Y, z);
                b.setType(mat, false);
                b.setData((byte) data, false);
            }
        }
    }

    private Location getWaitingSpawn() {
        return new Location(world, 0.5, BRIDGE_TOP_Y + 1.2, 0.5, 0f, 0f);
    }

    private Location getCageSpawn(boolean red) {
        return red
                ? new Location(world, 26.5, CAGE_FLOOR_Y + 1.2, 0.5, 90f, 10f)
                : new Location(world, -25.5, CAGE_FLOOR_Y + 1.2, 0.5, -90f, 10f);
    }

    private Location getPlatformSpawn(boolean red) {
        return red
                ? new Location(world, 26.5, 97.0, 0.5, 90f, 0f)
                : new Location(world, -25.5, 97.0, 0.5, -90f, 0f);
    }

    private void safeTeleport(Player p, Location loc) {
        p.setFallDistance(0f);
        p.setVelocity(new Vector(0, 0, 0));
        p.teleport(loc);
        p.setFallDistance(0f);
    }

    public boolean isInGame(Player p) {
        return players.contains(p.getUniqueId());
    }

    public void openGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_TITLE);
        ItemStack glass = WorldUtils.item(Material.STAINED_GLASS_PANE, 1, (short) 7, " ");
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        inv.setItem(10, WorldUtils.item(Material.STAINED_CLAY, 2, (short) 14, "§c§lThe Bridge — 1v1 (2j)",
                "§7Map : §fMister Cheesy §8(pont 1 bloc)", "§7Duel classique sur le pont", "", "§e▸ Cliquer pour rejoindre"));
        inv.setItem(12, WorldUtils.item(Material.STAINED_CLAY, 4, (short) 11, "§9§lThe Bridge — 2v2 (4j)",
                "§7Map : §fMister Cheesy §8(pont 1 bloc)", "§72 contre 2 équilibré", "", "§e▸ Cliquer pour rejoindre"));
        inv.setItem(14, WorldUtils.item(Material.STAINED_CLAY, 8, (short) 4, "§e§lThe Bridge — 4v4 (8j)",
                "§7Map : §fMister Cheesy §8(pont 1 bloc)", "§74 contre 4 stratégique", "", "§e▸ Cliquer pour rejoindre"));
        inv.setItem(16, WorldUtils.item(Material.STAINED_CLAY, 12, (short) 5, "§a§lThe Bridge — Libre (12j)",
                "§7Map : §fMister Cheesy §8(pont 1 bloc)", "§7Équilibrage auto (1v1 à 6v6)",
                "§7En jeu : §e" + players.size() + "§7/§e" + maxPlayers, "", "§e▸ Cliquer pour rejoindre"));
        p.openInventory(inv);
    }

    public void setMode(Player p, String mode) {
        if (state == State.RUNNING || state == State.CAGE) {
            p.sendMessage("§cUne partie de The Bridge est déjà en cours !");
            return;
        }
        switch (mode.toLowerCase()) {
            case "1v1": maxPlayers = 2; modeLabel = "1v1 (2j)"; break;
            case "2v2": maxPlayers = 4; modeLabel = "2v2 (4j)"; break;
            case "3v3": maxPlayers = 6; modeLabel = "3v3 (6j)"; break;
            case "4v4": maxPlayers = 8; modeLabel = "4v4 (8j)"; break;
            default: maxPlayers = 12; modeLabel = "Libre (12j)"; break;
        }
        broadcast("§9[The Bridge] §7Format réglé sur §e" + modeLabel + "§7.");
        updateScoreboards();
    }

    public void join(Player p) {
        plugin.leaveAllExcept(p, "bridge");
        if (isInGame(p)) {
            p.sendMessage("§eTu es déjà dans The Bridge ! Tape §c/bridge leave §epour quitter.");
            return;
        }
        if (state == State.ENDING) {
            p.sendMessage("§cL'arène se réinitialise, réessaie dans 3 secondes !");
            return;
        }
        if (players.size() >= maxPlayers) {
            p.sendMessage("§cLa partie est pleine (" + maxPlayers + "/" + maxPlayers + ") ! Utilise §e/bridge mode libre§c.");
            return;
        }
        players.add(p.getUniqueId());
        if (redTeam.size() <= blueTeam.size()) {
            redTeam.add(p.getUniqueId());
        } else {
            blueTeam.add(p.getUniqueId());
        }

        WorldUtils.clearPlayer(p);
        p.setGameMode(GameMode.ADVENTURE);
        boolean red = redTeam.contains(p.getUniqueId());
        if (state == State.RUNNING) {
            giveKit(p);
            p.setGameMode(GameMode.SURVIVAL);
            safeTeleport(p, getPlatformSpawn(red));
            broadcast("§9[The Bridge] §a" + p.getName() + " §7a rejoint en cours de partie !");
        } else if (state == State.CAGE) {
            giveKit(p);
            p.setGameMode(GameMode.SURVIVAL);
            safeTeleport(p, getCageSpawn(red));
            broadcast("§9[The Bridge] §a" + p.getName() + " §7a rejoint la manche !");
        } else {
            safeTeleport(p, getWaitingSpawn());
            broadcast("§9[The Bridge] §a" + p.getName() + " §7a rejoint (§e" + players.size() + "§7/§e" + maxPlayers + " §7• " + modeLabel + ")");
            ChatButtons.sendBar(p, "§9§lThe Bridge §7»",
                ChatButtons.btn("§a§l[▶ Lancer]", "/bridge start", "§aLancer la partie maintenant"),
                ChatButtons.btn("§e§l[1v1]", "/bridge mode 1v1", "§eMode 1v1"),
                ChatButtons.btn("§e§l[2v2]", "/bridge mode 2v2", "§eMode 2v2"),
                ChatButtons.btn("§c§l[🚪 Quitter]", "/lobby", "§cRetourner au Lobby"));
            if (players.size() >= 2 && state == State.WAITING) {
                startCountdown();
            }
        }
        updateScoreboards();
    }

    private void startCountdown() {
        state = State.STARTING;
        countdown = 8;
        if (timerTask != null) timerTask.cancel();
        timerTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (players.size() < 2) {
                state = State.WAITING;
                timerTask.cancel();
                updateScoreboards();
                return;
            }
            if (countdown <= 0) {
                timerTask.cancel();
                startMatch();
                return;
            }
            if (countdown <= 5) broadcast("§9[The Bridge] §7Début dans §e" + countdown + "s§7...");
            countdown--;
            updateScoreboards();
        }, 0L, 20L);
    }

    public void forceStart(Player p) {
        if (state == State.RUNNING || state == State.CAGE || state == State.ENDING) {
            p.sendMessage("§cUne partie est déjà en cours !");
            return;
        }
        if (!isInGame(p)) join(p);
        if (timerTask != null) timerTask.cancel();
        startMatch();
    }

    private void startMatch() {
        soloTestMode = (players.size() <= 1);
        redScore = 0;
        blueScore = 0;
        redTeam.clear();
        blueTeam.clear();
        List<UUID> shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled);
        for (int i = 0; i < shuffled.size(); i++) {
            if (i % 2 == 0) redTeam.add(shuffled.get(i));
            else blueTeam.add(shuffled.get(i));
        }
        startRound();
    }

    private void startRound() {
        state = State.CAGE;
        if (cageTask != null) cageTask.cancel();
        setSpawnCage(true, false);
        setSpawnCage(false, false);
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                giveKit(p);
                p.setGameMode(GameMode.SURVIVAL);
                safeTeleport(p, getCageSpawn(redTeam.contains(id)));
            }
        }
        updateScoreboards();
        broadcast("§9[The Bridge] §eOuverture des cages dans 3 secondes !");
        cageTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (state != State.CAGE) return;
            setSpawnCage(true, true);
            setSpawnCage(false, true);
            state = State.RUNNING;
            broadcast("§9[The Bridge] §a§lGO ! §7Marque §e" + GOALS_TO_WIN + " buts §7pour gagner !");
            for (UUID id : players) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && p.isOnline()) {
                    p.setFallDistance(0f);
                    p.playSound(p.getLocation(), Sound.NOTE_PLING, 1f, 2f);
                }
            }
        }, 60L);
    }

    private ItemStack makeUnbreakable(ItemStack is) {
        ItemMeta meta = is.getItemMeta();
        if (meta != null) {
            meta.spigot().setUnbreakable(true);
            is.setItemMeta(meta);
        }
        return is;
    }

    private void giveKit(Player p) {
        WorldUtils.clearPlayer(p);
        boolean red = redTeam.contains(p.getUniqueId());
        Color c = red ? Color.RED : Color.BLUE;
        short clay = (short) (red ? 14 : 11);
        p.getInventory().setHelmet(WorldUtils.leather(Material.LEATHER_HELMET, c, null));
        p.getInventory().setChestplate(WorldUtils.leather(Material.LEATHER_CHESTPLATE, c, null));
        p.getInventory().setLeggings(WorldUtils.leather(Material.LEATHER_LEGGINGS, c, null));
        p.getInventory().setBoots(WorldUtils.leather(Material.LEATHER_BOOTS, c, null));
        p.getInventory().setItem(0, makeUnbreakable(WorldUtils.item(Material.IRON_SWORD, "§fÉpée")));
        p.getInventory().setItem(1, makeUnbreakable(WorldUtils.item(Material.BOW, "§fArc")));
        p.getInventory().setItem(2, makeUnbreakable(WorldUtils.enchant(
                WorldUtils.item(Material.DIAMOND_PICKAXE, "§fPioche"), Enchantment.DIG_SPEED, 2)));
        p.getInventory().setItem(3, new ItemStack(Material.STAINED_CLAY, 64, clay));
        p.getInventory().setItem(4, new ItemStack(Material.STAINED_CLAY, 64, clay));
        p.getInventory().setItem(5, new ItemStack(Material.GOLDEN_APPLE, 8));
        p.getInventory().setItem(8, new ItemStack(Material.ARROW, 1));
    }

    private void scoreGoal(Player scorer, boolean scoredByRed) {
        if (state != State.RUNNING) return;
        if (scoredByRed) redScore++;
        else blueScore++;
        broadcast("§6§lBUT ! " + (scoredByRed ? "§c" : "§9") + scorer.getName()
                + " §7a marqué ! (§c" + redScore + " §7- §9" + blueScore + "§7)");
        for (UUID id : players) {
            Player pl = Bukkit.getPlayer(id);
            if (pl != null && pl.isOnline()) pl.playSound(pl.getLocation(), Sound.LEVEL_UP, 1f, 1.2f);
        }
        if (redScore >= GOALS_TO_WIN || blueScore >= GOALS_TO_WIN) {
            state = State.ENDING;
            String winTeam = redScore >= GOALS_TO_WIN ? "§c§lÉQUIPE ROUGE" : "§9§lÉQUIPE BLEUE";
            broadcast("§6§l✦ VICTOIRE ! " + winTeam + " §aremporte The Bridge (§c" + redScore + "§7-§9" + blueScore + "§a) !");
            Firework fw = world.spawn(scorer.getLocation(), Firework.class);
            FireworkMeta fm = fw.getFireworkMeta();
            fm.addEffect(FireworkEffect.builder().withColor(redScore >= GOALS_TO_WIN ? Color.RED : Color.BLUE).build());
            fm.setPower(1);
            fw.setFireworkMeta(fm);
            Bukkit.getScheduler().runTaskLater(plugin, this::resetArena, 100L);
        } else {
            startRound();
        }
    }

    public void leave(Player p, boolean toLobby) {
        if (!isInGame(p)) return;
        players.remove(p.getUniqueId());
        redTeam.remove(p.getUniqueId());
        blueTeam.remove(p.getUniqueId());
        if (p.isOnline()) {
            WorldUtils.clearPlayer(p);
            p.setGameMode(GameMode.ADVENTURE);
            if (toLobby) plugin.sendToLobby(p);
        }
        if (players.isEmpty() && (state == State.RUNNING || state == State.CAGE || state == State.STARTING)) {
            resetArena();
        }
        updateScoreboards();
    }

    @SuppressWarnings("deprecation")
    private void resetArena() {
        if (timerTask != null) { timerTask.cancel(); timerTask = null; }
        if (cageTask != null) { cageTask.cancel(); cageTask = null; }
        List<UUID> copy = new ArrayList<>(players);
        players.clear();
        redTeam.clear();
        blueTeam.clear();
        redScore = 0;
        blueScore = 0;
        for (UUID id : copy) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                WorldUtils.clearPlayer(p);
                p.setGameMode(GameMode.ADVENTURE);
                plugin.sendToLobby(p);
            }
        }
        List<Map.Entry<Location, WorldUtils.BlockSnapshot>> entries = new ArrayList<>(modifiedBlocks.entrySet());
        Collections.reverse(entries);
        for (Map.Entry<Location, WorldUtils.BlockSnapshot> e : entries) {
            Block b = e.getKey().getBlock();
            b.setType(e.getValue().type, false);
            b.setData(e.getValue().data, false);
        }
        modifiedBlocks.clear();
        playerPlacedBlocks.clear();
        for (Entity ent : world.getEntities()) {
            if (ent instanceof Item || ent instanceof Arrow) ent.remove();
        }
        setSpawnCage(true, false);
        setSpawnCage(false, false);
        state = State.WAITING;
    }

    private void updateScoreboards() {
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) continue;
            List<String> lines = Arrays.asList(
                    "§7§m----------------",
                    "§fMap : §bMister Cheesy",
                    "§fFormat : §e" + modeLabel,
                    "§cRouge : §f" + redScore + "§7/" + GOALS_TO_WIN,
                    "§9Bleu : §f" + blueScore + "§7/" + GOALS_TO_WIN,
                    "§fJoueurs : §a" + players.size() + "§7/§a" + maxPlayers,
                    " ",
                    "§eKubePlaza"
            );
            WorldUtils.setScoreboard(p, "§9§lTHE BRIDGE", lines);
        }
    }

    private void broadcast(String msg) {
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) p.sendMessage(msg);
        }
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        if (!GUI_TITLE.equals(e.getView().getTitle())) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        if (slot == 10) { p.closeInventory(); setMode(p, "1v1"); join(p); }
        else if (slot == 12) { p.closeInventory(); setMode(p, "2v2"); join(p); }
        else if (slot == 14) { p.closeInventory(); setMode(p, "4v4"); join(p); }
        else if (slot == 16) { p.closeInventory(); setMode(p, "libre"); join(p); }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        if (!e.getPlayer().getWorld().getName().equals(WORLD_NAME)) return;
        if (state != State.RUNNING) { e.setCancelled(true); return; }
        Location loc = e.getBlock().getLocation();
        int bx = loc.getBlockX();
        int by = loc.getBlockY();
        int bz = loc.getBlockZ();
        if (Math.abs(bx) > BUILD_MAX_X || Math.abs(bz) > BUILD_MAX_Z || by < BRIDGE_MIN_Y || by > BUILD_MAX_Y) {
            e.setCancelled(true);
            e.getPlayer().sendMessage("§cTu ne peux pas poser de blocs ici !");
            return;
        }
        modifiedBlocks.putIfAbsent(loc, new WorldUtils.BlockSnapshot(Material.AIR, (byte) 0));
        playerPlacedBlocks.add(loc);
    }

    @EventHandler
    @SuppressWarnings("deprecation")
    public void onBreak(BlockBreakEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        if (!e.getPlayer().getWorld().getName().equals(WORLD_NAME)) return;
        if (state != State.RUNNING) { e.setCancelled(true); return; }
        Block b = e.getBlock();
        Location loc = b.getLocation();
        if (playerPlacedBlocks.contains(loc)) {
            playerPlacedBlocks.remove(loc);
            return;
        }
        // En The Bridge classique : autoriser la casse de la terracotta du pont central uniquement
        int bx = loc.getBlockX();
        int by = loc.getBlockY();
        int bz = loc.getBlockZ();
        if (bz == 0 && Math.abs(bx) <= BUILD_MAX_X && by >= BRIDGE_MIN_Y && by <= BRIDGE_TOP_Y
                && b.getType() == Material.STAINED_CLAY) {
            modifiedBlocks.putIfAbsent(loc, new WorldUtils.BlockSnapshot(b.getType(), b.getData()));
            return;
        }
        e.setCancelled(true);
    }

    @EventHandler
    public void onPortal(PlayerPortalEvent e) {
        if (e.getPlayer().getWorld().getName().equals(WORLD_NAME)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        Location loc = p.getLocation();
        boolean isRed = redTeam.contains(p.getUniqueId());

        if (loc.getY() < VOID_Y) {
            if (state == State.RUNNING) {
                giveKit(p);
                safeTeleport(p, getPlatformSpawn(isRed));
            } else if (state == State.CAGE) {
                safeTeleport(p, getCageSpawn(isRed));
            } else {
                safeTeleport(p, getWaitingSpawn());
            }
            return;
        }

        if (state == State.RUNNING) {
            Material feet = loc.getBlock().getType();
            Material below = loc.clone().subtract(0, 0.4, 0).getBlock().getType();
            if (feet == Material.ENDER_PORTAL || below == Material.ENDER_PORTAL) {
                if (loc.getX() < 0) {
                    // Portail Bleu (-X) : Rouge marque, Bleu respawn sur sa plateforme
                    if (isRed) {
                        scoreGoal(p, true);
                    } else {
                        giveKit(p);
                        safeTeleport(p, getPlatformSpawn(false));
                    }
                } else {
                    // Portail Rouge (+X) : Bleu marque, Rouge respawn sur sa plateforme
                    if (!isRed) {
                        scoreGoal(p, false);
                    } else {
                        giveKit(p);
                        safeTeleport(p, getPlatformSpawn(true));
                    }
                }
            }
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        Player p = (Player) e.getEntity();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;

        // 0 dégât de chute à tout moment dans The Bridge
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL) {
            e.setCancelled(true);
            return;
        }

        if (state != State.RUNNING) {
            e.setCancelled(true);
            return;
        }

        if (e instanceof EntityDamageByEntityEvent) {
            Entity damager = ((EntityDamageByEntityEvent) e).getDamager();
            Player att = null;
            if (damager instanceof Player) {
                att = (Player) damager;
            } else if (damager instanceof Projectile && ((Projectile) damager).getShooter() instanceof Player) {
                att = (Player) ((Projectile) damager).getShooter();
            }
            if (att != null && !att.getUniqueId().equals(p.getUniqueId())) {
                if ((redTeam.contains(p.getUniqueId()) && redTeam.contains(att.getUniqueId())) ||
                    (blueTeam.contains(p.getUniqueId()) && blueTeam.contains(att.getUniqueId()))) {
                    e.setCancelled(true);
                    return;
                }
            }
        }

        if (p.getHealth() - e.getFinalDamage() <= 0) {
            e.setCancelled(true);
            giveKit(p);
            safeTeleport(p, getPlatformSpawn(redTeam.contains(p.getUniqueId())));
        }
    }

    @EventHandler
    public void onConsume(PlayerItemConsumeEvent e) {
        if (e.getPlayer().getWorld().getName().equals(WORLD_NAME) && e.getItem().getType() == Material.GOLDEN_APPLE) {
            e.getPlayer().setHealth(20.0);
        }
    }

    @EventHandler
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity().getWorld().getName().equals(WORLD_NAME)) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        if (e.getPlayer().getWorld().getName().equals(WORLD_NAME)) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (isInGame(e.getPlayer())) leave(e.getPlayer(), false);
    }
}
