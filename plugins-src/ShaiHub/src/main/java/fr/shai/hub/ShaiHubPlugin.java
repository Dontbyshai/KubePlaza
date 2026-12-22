package fr.shai.hub;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.*;
import org.bukkit.util.Vector;

import java.util.*;

public class ShaiHubPlugin extends JavaPlugin implements Listener {

    private static final String LOBBY_WORLD = "world";
    private static final String COMPASS_TITLE = "§6§lMini-Jeux §7— KubePlaza";
    private static final String BW_TITLE = "§c§lBedWars §7— Choisir la map";
    private static final String GADGETS_TITLE = "§d§lGadgets & Fun §7— Lobby";
    private static final String SKIN_TITLE = "§b§lChanger de Skin";

    private final Set<UUID> hiddenPlayers = new HashSet<>();
    private ModdedClientFilter modFilter;
    private final Map<UUID, Long> gadgetCooldown = new HashMap<>();
    private final Map<UUID, Long> jumpPadCooldown = new HashMap<>();
    private final Map<UUID, Long> boundWarnCooldown = new HashMap<>();

    // --- JUMP PARKOUR STATE ---
    private final Map<UUID, Integer> jumpCheckpoint = new HashMap<>();
    private final Map<UUID, Long> jumpStartMs = new HashMap<>();
    private final Map<UUID, Long> jumpBestMs = new HashMap<>();

    // Dedicated scenic parkour in HiveMC Hub NE courtyard (solid blocks built on startup)
    // Index 0 = Start, 1..5 = Checkpoints, 6 = Finish
    // Real HiveMC Hub Jump from Shai's F3 screenshots (no map blocks modified!)
    // Index 0 = Start (existing gold plate), 1..4 = Checkpoints, 5 = Finish (High Bee)
    private static final int[][] JUMP_POINTS = {
        {-58, 20, 63},  // Start (Plaque d'or deja presente)
        {-46, 44, 51},  // CP 1
        {-39, 51, 52},  // CP 2
        {-37, 63, 38},  // CP 3 (Abeille 1)
        {-22, 76, -29}, // CP 4 (Abeille 2)
        {27,  83, 15}   // Arrivee (Abeille haute)
    };

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        modFilter = new ModdedClientFilter(this);
        modFilter.enable();

        World w = Bukkit.getWorld(LOBBY_WORLD);
        if (w != null) {
            w.setSpawnLocation(0, 22, 0);
            w.setTime(6000);
            w.setStorm(false);
            w.setThundering(false);
            w.setGameRuleValue("doDaylightCycle", "false");
            w.setGameRuleValue("doWeatherCycle", "false");
            w.setGameRuleValue("doMobSpawning", "false");
            w.setGameRuleValue("doFireTick", "false");
            w.getWorldBorder().setCenter(0.5, 0.5);
            w.getWorldBorder().setSize(60000000.0);

            Bukkit.getScheduler().runTaskLater(this, () -> {
                // Clean up old Villager NPCs from v3 (now replaced by real ZNPCsPlus human NPCs)
                for (Entity e : w.getEntities()) {
                    if (e.getType() == EntityType.VILLAGER || e.getType() == EntityType.ARMOR_STAND) {
                        e.remove();
                    }
                }
                buildJumpCourse(w);
            }, 30L);
        }

        new BukkitRunnable() {
            @Override
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (isInLobby(p)) updateScoreboard(p);
                }
            }
        }.runTaskTimer(this, 40L, 40L);

        getLogger().info("ShaiHub v4.1.0 charge : Hotbar unifiee, Grappin/Gadgets fun, Jump Checkpoints, Jump Pads, Limites Hypixel.");
    }

    @Override
    public void onDisable() {
        if (modFilter != null) modFilter.disable();
    }

    private boolean isInLobby(Player p) {
        return p != null && p.getWorld() != null && LOBBY_WORLD.equals(p.getWorld().getName());
    }

    private Location getSpawn() {
        World w = Bukkit.getWorld(LOBBY_WORLD);
        return new Location(w, 0.5, 22.0, 0.5, 180.0f, 0.0f);
    }

    private void buildJumpCourse(World w) {
        // Place clean floating holograms over the REAL HiveMC Hub Jump checkpoints (zero block changes!)
        for (int i = 0; i < JUMP_POINTS.length; i++) {
            int cx = JUMP_POINTS[i][0], cy = JUMP_POINTS[i][1], cz = JUMP_POINTS[i][2];
            String label = (i == 0) ? "§a§lDÉPART JUMP §7(Plaque d'or)"
                    : (i == JUMP_POINTS.length - 1) ? "§b§l★ ARRIVÉE JUMP ★"
                    : "§e§lCHECKPOINT §f" + i + "/" + (JUMP_POINTS.length - 2);
            ArmorStand holo = (ArmorStand) w.spawnEntity(new Location(w, cx + 0.5, cy + 2.2, cz + 0.5), EntityType.ARMOR_STAND);
            holo.setVisible(false);
            holo.setGravity(false);
            holo.setCustomName(label);
            holo.setCustomNameVisible(true);
            holo.setSmall(true);
        }
    }

    private void sendChatBar(Player p, String prefix, String... trios) {
        TextComponent root = new TextComponent(prefix);
        for (int i = 0; i + 2 < trios.length; i += 3) {
            root.addExtra(new TextComponent(" "));
            TextComponent b = new TextComponent(trios[i]);
            b.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, trios[i + 1]));
            b.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ComponentBuilder(trios[i + 2]).create()));
            root.addExtra(b);
        }
        p.spigot().sendMessage(root);
    }

    private ItemStack item(Material mat, String name, String... lore) {
        return item(mat, (short) 0, name, lore);
    }

    private ItemStack item(Material mat, short data, String name, String... lore) {
        ItemStack is = new ItemStack(mat, 1, data);
        ItemMeta im = is.getItemMeta();
        im.setDisplayName(name);
        if (lore.length > 0) im.setLore(Arrays.asList(lore));
        is.setItemMeta(im);
        return is;
    }

    /**
     * Unified hotbar for Lobby — always identical on join AND on return from any minigame!
     */
    private void giveLobbyItems(Player p) {
        if (!isInLobby(p)) return;
        if (jumpCheckpoint.containsKey(p.getUniqueId())) {
            giveJumpItems(p);
            return;
        }
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);

        p.getInventory().setItem(0, item(Material.COMPASS, "§6§lMenu Mini-Jeux §7(Clic droit)",
                "§7Ouvre le menu de tous les jeux :",
                "§eBedWars, SkyWars, Dropper, Bridge,",
                "§eLoup-Garou, Mineral Contest, DAC, Duels"));

        ItemStack grapple = item(Material.FISHING_ROD, "§b§lGrappin Fun §7(Clic droit)",
                "§7Lance ton grappin pour voler",
                "§7dans tout le Lobby !");
        ItemMeta gm = grapple.getItemMeta();
        gm.spigot().setUnbreakable(true);
        grapple.setItemMeta(gm);
        p.getInventory().setItem(2, grapple);

        p.getInventory().setItem(4, item(Material.CHEST, "§d§lGadgets & Fun §7(Clic droit)",
                "§7Fusée, Ender Pearl chevauchable,",
                "§7Canon à moutons, Trampoline, Skins !"));

        p.getInventory().setItem(6, item(Material.GOLD_BOOTS, "§a§lJump du Lobby §7(Clic droit)",
                "§7Téléporte au départ du Jump",
                "§7avec 5 checkpoints & chrono !"));

        boolean hidden = hiddenPlayers.contains(p.getUniqueId());
        p.getInventory().setItem(8, item(Material.INK_SACK, (short) (hidden ? 8 : 10),
                hidden ? "§7Joueurs : §cCachés §7(Clic droit)" : "§7Joueurs : §aVisibles §7(Clic droit)"));

        p.getInventory().setHeldItemSlot(0);
        p.updateInventory();
    }

    private void giveJumpItems(Player p) {
        p.getInventory().clear();
        p.getInventory().setItem(0, item(Material.FEATHER, "§e§lDernier Checkpoint §7(Clic droit)"));
        p.getInventory().setItem(4, item(Material.GOLD_PLATE, "§6§lRecommencer le Jump §7(Clic droit)"));
        p.getInventory().setItem(8, item(Material.BARRIER, "§c§lQuitter le Jump §7(Clic droit)"));
        p.updateInventory();
    }

    private void scheduleUnifiedLobbySetup(Player p) {
        // Apply immediately AND 3 ticks later so BedWars1058 or any other plugin can NEVER overwrite our hotbar
        applyLobbyState(p);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (p.isOnline() && isInLobby(p)) applyLobbyState(p);
        }, 3L);
    }

    private void applyLobbyState(Player p) {
        if (!isInLobby(p)) return;
        p.setGameMode(GameMode.ADVENTURE);
        p.setHealth(20.0);
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setFireTicks(0);
        p.setExp(0f);
        p.setLevel(0);
        for (PotionEffect pe : p.getActivePotionEffects()) p.removePotionEffect(pe.getType());
        if (!jumpCheckpoint.containsKey(p.getUniqueId())) {
            p.setAllowFlight(true);
            p.setFlying(false);
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 999999, 0, true, false));
        } else {
            p.setAllowFlight(false);
            p.setFlying(false);
        }
        giveLobbyItems(p);
        updateScoreboard(p);
    }

    private void updateScoreboard(Player p) {
        ScoreboardManager sm = Bukkit.getScoreboardManager();
        if (sm == null) return;
        Scoreboard sb = sm.getNewScoreboard();
        Objective o = sb.registerNewObjective("shaihub", "dummy");
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        o.setDisplayName("§6§lKUBEPLAZA");
        o.getScore("§8§m------------------").setScore(11);
        o.getScore("§7Joueur : §f" + p.getName()).setScore(10);
        o.getScore("§7En ligne : §a" + Bukkit.getOnlinePlayers().size()).setScore(9);
        o.getScore("§1").setScore(8);
        if (jumpCheckpoint.containsKey(p.getUniqueId())) {
            int cp = jumpCheckpoint.get(p.getUniqueId());
            long sec = (System.currentTimeMillis() - jumpStartMs.getOrDefault(p.getUniqueId(), System.currentTimeMillis())) / 1000L;
            o.getScore("§a§lJUMP EN COURS").setScore(7);
            o.getScore("§7Checkpoint : §e" + cp + "/5").setScore(6);
            o.getScore("§7Temps : §f" + sec + "s").setScore(5);
        } else {
            o.getScore("§e§lMINI-JEUX :").setScore(7);
            o.getScore("§7• §cBedWars §7/ §bSkyWars").setScore(6);
            o.getScore("§7• §dDropper §7/ §9Bridge").setScore(5);
            o.getScore("§7• §4Loup-Garou §7/ §6Mineral").setScore(4);
            o.getScore("§7• §3Dé à Coudre §7/ §aJump").setScore(3);
        }
        o.getScore("§2").setScore(2);
        o.getScore("§eKubePlaza").setScore(1);
        p.setScoreboard(sb);
    }

    private int countWorld(String prefix) {
        int n = 0;
        for (Player pl : Bukkit.getOnlinePlayers()) {
            if (pl.getWorld() != null && pl.getWorld().getName().toLowerCase().startsWith(prefix.toLowerCase())) n++;
        }
        return n;
    }

    private void openCompass(Player p) {
        Inventory inv = Bukkit.createInventory(null, 45, COMPASS_TITLE);
        ItemStack glass = item(Material.STAINED_GLASS_PANE, (short) 7, "§7");
        for (int i = 0; i < 45; i++) inv.setItem(i, glass);

        inv.setItem(10, item(Material.BED, "§c§lBedWars §7(Hypixel Maps)",
                "§7Protège ton lit et détruis les autres !",
                "§a• 1v1 / 2 Équipes §7(Gardens)",
                "§e• 4 Équipes §7(Dreamgrove)",
                "§7En jeu : §f" + countWorld("bw_"), "", "§e▶ Clic pour choisir la map"));

        inv.setItem(12, item(Material.EYE_OF_ENDER, "§b§lSkyWars §7(1v1/2v2 & Spire)",
                "§7Combat sur îles flottantes !",
                "§a• 1v1 / 2v2 §7(2 îles opposées + Mid)",
                "§e• Classique §7(Spire, 11 îles)",
                "§7En jeu : §f" + countWorld("skywars"), "", "§e▶ Clic pour choisir le mode"));

        inv.setItem(14, item(Material.WATER_BUCKET, "§d§lThe Dropper §7(NOUVEAU !)",
                "§7Course de 5 maps du plus facile au plus dur !",
                "§79 vraies maps faites main (Bigre)",
                "§aJouable seul ou en course entre potes",
                "§7En jeu : §f" + countWorld("dropper"), "", "§e▶ Clic pour lancer (/dropper)"));

        inv.setItem(16, item(Material.STAINED_CLAY, (short) 11, "§9§lThe Bridge §7(Mister Cheesy)",
                "§7Pont d'1 bloc, 5 points pour gagner !",
                "§7Zéro dégât de chute, 1v1 à 6v6",
                "§7En jeu : §f" + countWorld("bridge"), "", "§e▶ Clic pour rejoindre (/bridge)"));

        inv.setItem(20, item(Material.BONE, "§4§lLoup-Garou §7(Mineville)",
                "§7Loup-Garou façon Squeezie !",
                "§aTestable seul (avec bots) + choix des rôles !",
                "§7En jeu : §f" + countWorld("loupgarou"), "", "§e▶ Clic pour rejoindre (/lg)"));

        inv.setItem(22, item(Material.GOLD_PICKAXE, "§6§lMineral Contest §7(Château)",
                "§7Vraie map officielle Château !",
                "§7Zone de minage géante 1000×1000, 30 min",
                "§7En jeu : §f" + countWorld("mineral"), "", "§e▶ Clic pour rejoindre (/mineral)"));

        inv.setItem(24, item(Material.WOOL, (short) 3, "§3§lDé à Coudre §7(/dac)",
                "§7Saute dans le bassin sans toucher les blocs !",
                "§7En jeu : §f" + countWorld("deacoudre"), "", "§e▶ Clic pour rejoindre (/dac)"));

        inv.setItem(29, item(Material.DIAMOND_SWORD, "§e§lDuels 1v1 / 2v2 §7(/duel)",
                "§7Classic, UHC, Soup, Sumo, Archer",
                "§7En jeu : §f" + countWorld("duels"), "", "§e▶ Clic pour choisir un duel"));

        inv.setItem(31, item(Material.IRON_SWORD, "§c§lPvP FFA §7(/pvp)",
                "§7Arène PvP libre avec 4 kits",
                "§7En jeu : §f" + countWorld("pvp_ffa"), "", "§e▶ Clic pour combattre"));

        inv.setItem(33, item(Material.GOLD_BOOTS, "§a§lJump du Lobby §7(/jump)",
                "§7Parcours avec 5 checkpoints & chrono !", "", "§e▶ Clic pour te téléporter"));

        p.openInventory(inv);
    }

    private void openBedWarsGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, BW_TITLE);
        ItemStack glass = item(Material.STAINED_GLASS_PANE, (short) 15, "§7");
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        inv.setItem(11, item(Material.BED, "§a§lBedWars 1v1 / 2 Équipes §7(Gardens)",
                "§7Idéal pour jouer à 2, 4 ou 6 potes !",
                "§7Map : §fHypixel Gardens (2 îles face à face)",
                "§7Démarre dès §a2 joueurs §7(ou /bw start)",
                "§7En jeu : §f" + countWorld("bw_1v1"), "", "§a▶ Clic pour entrer en salle d'attente"));

        inv.setItem(15, item(Material.BED, "§e§lBedWars 4 Équipes §7(Dreamgrove)",
                "§7Idéal à partir de 4 joueurs (jusqu'à 16) !",
                "§7Map : §fHypixel Dreamgrove (4 équipes)",
                "§7Démarre dès §a2 joueurs §7(ou /bw start)",
                "§7En jeu : §f" + countWorld("bw_4teams"), "", "§e▶ Clic pour entrer en salle d'attente"));

        inv.setItem(22, item(Material.ARROW, "§7← Retour au Menu"));
        p.openInventory(inv);
    }

    private void openGadgetsGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GADGETS_TITLE);
        ItemStack glass = item(Material.STAINED_GLASS_PANE, (short) 10, "§7");
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        inv.setItem(10, item(Material.FIREWORK, "§c§lFusée Feu d'Artifice",
                "§7Décolle dans les airs avec un feu d'artifice !", "", "§e▶ Clic pour lancer"));
        inv.setItem(12, item(Material.ENDER_PEARL, "§5§lEnder Pearl Chevauchable",
                "§7Chevauche une Ender Pearl à travers le Lobby !", "", "§e▶ Clic pour tirer"));
        inv.setItem(14, item(Material.WOOL, (short) 14, "§d§lCanon à Moutons",
                "§7Tire un mouton arc-en-ciel explosif (inoffensif) !", "", "§e▶ Clic pour tirer"));
        inv.setItem(16, item(Material.SLIME_BLOCK, "§a§lSuper Trampoline",
                "§7Jump Boost V + Speed II pendant 15s !", "", "§e▶ Clic pour activer"));
        inv.setItem(22, item(Material.SKULL_ITEM, (short) 3, "§b§lChanger de Skin",
                "§7Choisis ton skin parmi les skins populaires !", "", "§e▶ Clic pour ouvrir"));

        p.openInventory(inv);
    }

    private void openSkinGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, SKIN_TITLE);
        String[] skins = {"Notch", "Dream", "Technoblade", "Squeezie", "FuzeIII", "Aypierre", "Ninja", "Herobrine", "Steve"};
        for (int i = 0; i < skins.length; i++) {
            ItemStack skull = new ItemStack(Material.SKULL_ITEM, 1, (short) 3);
            SkullMeta sm = (SkullMeta) skull.getItemMeta();
            sm.setOwner(skins[i]);
            sm.setDisplayName("§b§lSkin : §f" + skins[i]);
            sm.setLore(Collections.singletonList("§e▶ Clic pour appliquer"));
            skull.setItemMeta(sm);
            inv.setItem(9 + i, skull);
        }
        p.openInventory(inv);
    }

    private boolean checkCooldown(Player p, long ms) {
        long now = System.currentTimeMillis();
        long prev = gadgetCooldown.getOrDefault(p.getUniqueId(), 0L);
        if (now - prev < ms) return false;
        gadgetCooldown.put(p.getUniqueId(), now);
        return true;
    }

    // --- JUMP COURSE LOGIC ---
    private void startJump(Player p, boolean tpToStart) {
        World w = Bukkit.getWorld(LOBBY_WORLD);
        if (w == null) return;
        if (!isInLobby(p)) p.teleport(getSpawn());
        jumpCheckpoint.put(p.getUniqueId(), 0);
        jumpStartMs.put(p.getUniqueId(), System.currentTimeMillis());
        p.setAllowFlight(false);
        p.setFlying(false);
        p.removePotionEffect(PotionEffectType.SPEED);
        p.removePotionEffect(PotionEffectType.JUMP);
        giveJumpItems(p);
        if (tpToStart) {
            int[] pt = JUMP_POINTS[0];
            p.teleport(new Location(w, pt[0] + 0.5, pt[1] + 1.2, pt[2] + 0.5, -55f, 0f));
        }
        p.playSound(p.getLocation(), Sound.NOTE_PLING, 1f, 1.5f);
        p.sendMessage("§a§lJUMP §8» §fParcours démarré ! Atteins les §e5 checkpoints §fpuis la plaque §bDiamant §f!");
        updateScoreboard(p);
    }

    private void tpToCheckpoint(Player p) {
        Integer cp = jumpCheckpoint.get(p.getUniqueId());
        if (cp == null) return;
        World w = Bukkit.getWorld(LOBBY_WORLD);
        int[] pt = JUMP_POINTS[Math.min(cp, JUMP_POINTS.length - 1)];
        p.teleport(new Location(w, pt[0] + 0.5, pt[1] + 1.2, pt[2] + 0.5, p.getLocation().getYaw(), 0f));
        p.setFallDistance(0f);
        p.playSound(p.getLocation(), Sound.ENDERMAN_TELEPORT, 0.8f, 1.3f);
    }

    private void quitJump(Player p, boolean silent) {
        if (jumpCheckpoint.remove(p.getUniqueId()) != null) {
            jumpStartMs.remove(p.getUniqueId());
            if (!silent) p.sendMessage("§a§lJUMP §8» §7Tu as quitté le parcours.");
            applyLobbyState(p);
        }
    }

    // --- EVENTS ---
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        e.setJoinMessage("§8[§a+§8] §e" + p.getName() + " §7a rejoint §6KubePlaza");
        quitJump(p, true);
        p.teleport(getSpawn());
        scheduleUnifiedLobbySetup(p);
        for (UUID uid : hiddenPlayers) {
            Player viewer = Bukkit.getPlayer(uid);
            if (viewer != null && viewer.isOnline()) viewer.hidePlayer(p);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        e.setQuitMessage("§8[§c-§8] §7" + e.getPlayer().getName());
        hiddenPlayers.remove(e.getPlayer().getUniqueId());
        jumpCheckpoint.remove(e.getPlayer().getUniqueId());
        jumpStartMs.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onWorldChange(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (isInLobby(p)) {
            quitJump(p, true);
            if (!(p.isOp() && p.getGameMode() == GameMode.CREATIVE)) {
                scheduleUnifiedLobbySetup(p);
            }
        } else {
            jumpCheckpoint.remove(p.getUniqueId());
            jumpStartMs.remove(p.getUniqueId());
            if (p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR) {
                p.setAllowFlight(false);
                p.setFlying(false);
            }
            p.removePotionEffect(PotionEffectType.SPEED);
            String wn = p.getWorld() != null ? p.getWorld().getName() : "";
            if (("bw_1v1".equalsIgnoreCase(wn) || "bw_4teams".equalsIgnoreCase(wn)) && p.isOp() && p.getGameMode() != GameMode.CREATIVE) {
                Bukkit.getScheduler().runTaskLater(this, () -> {
                    if (!p.isOnline() || p.getWorld() == null || !wn.equalsIgnoreCase(p.getWorld().getName())) return;
                    net.md_5.bungee.api.chat.TextComponent bar = new net.md_5.bungee.api.chat.TextComponent("§c§lBedWars §7» ");
                    net.md_5.bungee.api.chat.TextComponent startBtn = new net.md_5.bungee.api.chat.TextComponent("§a§l[▶ Lancer en solo (test)]");
                    startBtn.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND, "/bw start debug"));
                    startBtn.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT, new net.md_5.bungee.api.chat.ComponentBuilder("§aDémarrer BedWars même tout seul (test générateurs & boutiques)").create()));
                    net.md_5.bungee.api.chat.TextComponent sp = new net.md_5.bungee.api.chat.TextComponent(" ");
                    net.md_5.bungee.api.chat.TextComponent leaveBtn = new net.md_5.bungee.api.chat.TextComponent("§c§l[🚪 Quitter]");
                    leaveBtn.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND, "/lobby"));
                    leaveBtn.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT, new net.md_5.bungee.api.chat.ComponentBuilder("§cRetourner au Lobby").create()));
                    bar.addExtra(startBtn);
                    bar.addExtra(sp);
                    bar.addExtra(leaveBtn);
                    p.spigot().sendMessage(bar);
                }, 25L);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        if (e.getRespawnLocation() != null && e.getRespawnLocation().getWorld() != null
                && LOBBY_WORLD.equals(e.getRespawnLocation().getWorld().getName())) {
            e.setRespawnLocation(getSpawn());
            scheduleUnifiedLobbySetup(e.getPlayer());
        }
    }

    @EventHandler
    public void onDoubleJump(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        if (!isInLobby(p) || p.getGameMode() == GameMode.CREATIVE || jumpCheckpoint.containsKey(p.getUniqueId())) return;
        e.setCancelled(true);
        p.setAllowFlight(false);
        p.setFlying(false);
        p.setVelocity(p.getLocation().getDirection().multiply(1.15).setY(0.75));
        p.playSound(p.getLocation(), Sound.BAT_TAKEOFF, 0.7f, 1.3f);
        p.getWorld().playEffect(p.getLocation(), Effect.CLOUD, 0);
    }

    @EventHandler
    public void onGrapple(PlayerFishEvent e) {
        Player p = e.getPlayer();
        if (!isInLobby(p)) return;
        if (e.getState() == PlayerFishEvent.State.IN_GROUND || e.getState() == PlayerFishEvent.State.FAILED_ATTEMPT
                || e.getState() == PlayerFishEvent.State.CAUGHT_ENTITY) {
            if (!checkCooldown(p, 1500)) return;
            Location hook = e.getHook().getLocation();
            Vector dir = hook.toVector().subtract(p.getLocation().toVector());
            if (dir.lengthSquared() < 1.0) return;
            Vector vel = dir.normalize().multiply(1.85);
            vel.setY(Math.max(0.65, Math.min(1.25, vel.getY() + 0.45)));
            p.setVelocity(vel);
            p.playSound(p.getLocation(), Sound.ENDERDRAGON_WINGS, 0.8f, 1.4f);
            p.getWorld().playEffect(p.getLocation(), Effect.CLOUD, 0);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!isInLobby(p)) return;
        Location to = e.getTo();
        if (to == null) return;

        // Re-enable double-jump when touching ground (outside jump course)
        if (!jumpCheckpoint.containsKey(p.getUniqueId()) && p.getGameMode() == GameMode.ADVENTURE
                && !p.getAllowFlight() && p.isOnGround()) {
            p.setAllowFlight(true);
        }

        // Strict Hypixel-style Lobby boundary
        if (to.getY() < 4.0) {
            if (jumpCheckpoint.containsKey(p.getUniqueId())) tpToCheckpoint(p);
            else p.teleport(getSpawn());
            return;
        }
        if (Math.abs(to.getX()) > 92.0 || Math.abs(to.getZ()) > 92.0 || to.getY() > 110.0) {
            double cx = Math.max(-90.0, Math.min(90.0, to.getX()));
            double cz = Math.max(-90.0, Math.min(90.0, to.getZ()));
            double cy = Math.min(108.0, to.getY());
            e.setTo(new Location(to.getWorld(), cx, cy, cz, to.getYaw(), to.getPitch()));
            Vector back = new Vector(0.5 - to.getX(), 0.2, 0.5 - to.getZ()).normalize().multiply(0.5);
            p.setVelocity(back);
            long now = System.currentTimeMillis();
            if (now - boundWarnCooldown.getOrDefault(p.getUniqueId(), 0L) > 2500L) {
                boundWarnCooldown.put(p.getUniqueId(), now);
                p.sendMessage("§cTu as atteint la limite du Lobby !");
            }
            return;
        }

        // Jump parkour check
        Integer cp = jumpCheckpoint.get(p.getUniqueId());
        if (cp != null) {
            int cpY = JUMP_POINTS[cp][1];
            double fallLimit = (cp == 0) ? 15.5 : (cpY - 12.0);
            if (to.getY() < fallLimit) {
                tpToCheckpoint(p);
                return;
            }
            int bx = to.getBlockX(), by = to.getBlockY(), bz = to.getBlockZ();
            // Check next checkpoint or finish (generous 2-block radius around real Hub Jump points)
            for (int i = cp + 1; i < JUMP_POINTS.length; i++) {
                int[] pt = JUMP_POINTS[i];
                if (Math.abs(bx - pt[0]) <= 2 && Math.abs(bz - pt[2]) <= 2 && Math.abs(by - pt[1]) <= 2) {
                    if (i == JUMP_POINTS.length - 1) {
                        long elapsed = System.currentTimeMillis() - jumpStartMs.getOrDefault(p.getUniqueId(), System.currentTimeMillis());
                        double secs = elapsed / 1000.0;
                        long best = jumpBestMs.getOrDefault(p.getUniqueId(), Long.MAX_VALUE);
                        boolean record = elapsed < best;
                        if (record) jumpBestMs.put(p.getUniqueId(), elapsed);
                        p.sendMessage(String.format("§a§l★ JUMP TERMINÉ ! §fTemps : §e%.2fs %s", secs, record ? "§6(NOUVEAU RECORD !)" : ""));
                        p.playSound(p.getLocation(), Sound.LEVEL_UP, 1f, 1.2f);
                        launchFirework(p.getLocation());
                        quitJump(p, true);
                    } else {
                        jumpCheckpoint.put(p.getUniqueId(), i);
                        p.playSound(p.getLocation(), Sound.ORB_PICKUP, 1f, 1.4f);
                        p.sendMessage("§e§lCHECKPOINT " + i + "/" + (JUMP_POINTS.length - 2) + " §aatteint !");
                        updateScoreboard(p);
                    }
                    break;
                }
            }
        } else {
            // Check stepping on Jump Start plate or HiveMC Hub Jump Pads (Gold plates)
            Block feet = to.getBlock();
            if (feet.getType() == Material.GOLD_PLATE) {
                int[] st = JUMP_POINTS[0];
                if (Math.abs(feet.getX() - st[0]) <= 1 && Math.abs(feet.getZ() - st[2]) <= 1 && Math.abs(feet.getY() - (st[1] + 1)) <= 1) {
                    startJump(p, false);
                } else {
                    long now = System.currentTimeMillis();
                    if (now - jumpPadCooldown.getOrDefault(p.getUniqueId(), 0L) > 800L) {
                        jumpPadCooldown.put(p.getUniqueId(), now);
                        Vector v = p.getLocation().getDirection().setY(0).normalize().multiply(1.9).setY(0.85);
                        p.setVelocity(v);
                        p.playSound(p.getLocation(), Sound.BAT_TAKEOFF, 0.9f, 1.2f);
                        p.getWorld().playEffect(p.getLocation(), Effect.CLOUD, 0);
                    }
                }
            }
        }
    }

    private void launchFirework(Location loc) {
        Firework fw = (Firework) loc.getWorld().spawnEntity(loc, EntityType.FIREWORK);
        FireworkMeta fm = fw.getFireworkMeta();
        fm.addEffect(FireworkEffect.builder()
                .withColor(Color.AQUA, Color.YELLOW, Color.LIME)
                .withFade(Color.WHITE)
                .with(FireworkEffect.Type.BALL_LARGE)
                .trail(true).build());
        fm.setPower(1);
        fw.setFireworkMeta(fm);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!isInLobby(p) || (p.isOp() && p.getGameMode() == GameMode.CREATIVE)) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        if (it == null || it.getType() == Material.AIR) return;

        // Jump items
        if (jumpCheckpoint.containsKey(p.getUniqueId())) {
            e.setCancelled(true);
            if (it.getType() == Material.FEATHER) tpToCheckpoint(p);
            else if (it.getType() == Material.GOLD_PLATE) startJump(p, true);
            else if (it.getType() == Material.BARRIER) quitJump(p, false);
            return;
        }

        if (it.getType() == Material.COMPASS) {
            e.setCancelled(true);
            openCompass(p);
        } else if (it.getType() == Material.CHEST) {
            e.setCancelled(true);
            openGadgetsGui(p);
        } else if (it.getType() == Material.GOLD_BOOTS) {
            e.setCancelled(true);
            startJump(p, true);
        } else if (it.getType() == Material.INK_SACK) {
            e.setCancelled(true);
            if (hiddenPlayers.contains(p.getUniqueId())) {
                hiddenPlayers.remove(p.getUniqueId());
                for (Player other : Bukkit.getOnlinePlayers()) p.showPlayer(other);
                p.sendMessage("§aJoueurs affichés !");
            } else {
                hiddenPlayers.add(p.getUniqueId());
                for (Player other : Bukkit.getOnlinePlayers()) if (!other.equals(p)) p.hidePlayer(other);
                p.sendMessage("§7Joueurs cachés !");
            }
            giveLobbyItems(p);
        }
    }

    @EventHandler
    public void onInvClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player p = (Player) e.getWhoClicked();
        String title = e.getView().getTitle();
        if (COMPASS_TITLE.equals(title)) {
            e.setCancelled(true);
            int s = e.getRawSlot();
            if (s == 10) openBedWarsGui(p);
            else if (s == 12) { p.closeInventory(); p.performCommand("sw"); }
            else if (s == 14) { p.closeInventory(); p.performCommand("dropper"); }
            else if (s == 16) { p.closeInventory(); p.performCommand("bridge"); }
            else if (s == 20) { p.closeInventory(); p.performCommand("lg"); }
            else if (s == 22) { p.closeInventory(); p.performCommand("mineral"); }
            else if (s == 24) { p.closeInventory(); p.performCommand("dac"); }
            else if (s == 29) { p.closeInventory(); p.performCommand("duel"); }
            else if (s == 31) { p.closeInventory(); p.performCommand("pvp"); }
            else if (s == 33) { p.closeInventory(); startJump(p, true); }
        } else if (BW_TITLE.equals(title)) {
            e.setCancelled(true);
            int s = e.getRawSlot();
            if (s == 11) { p.closeInventory(); p.performCommand("bw join bw_1v1"); }
            else if (s == 15) { p.closeInventory(); p.performCommand("bw join bw_4teams"); }
            else if (s == 22) openCompass(p);
        } else if (GADGETS_TITLE.equals(title)) {
            e.setCancelled(true);
            int s = e.getRawSlot();
            if (s == 10) {
                p.closeInventory();
                if (!checkCooldown(p, 3000)) { p.sendMessage("§cAttends 3 secondes !"); return; }
                launchFirework(p.getLocation());
                p.setVelocity(new Vector(0, 1.5, 0));
                p.playSound(p.getLocation(), Sound.FIREWORK_LAUNCH, 1f, 1f);
            } else if (s == 12) {
                p.closeInventory();
                if (!checkCooldown(p, 3000)) { p.sendMessage("§cAttends 3 secondes !"); return; }
                EnderPearl ep = p.launchProjectile(EnderPearl.class);
                ep.setPassenger(p);
                p.playSound(p.getLocation(), Sound.ENDERMAN_TELEPORT, 1f, 1.2f);
            } else if (s == 14) {
                p.closeInventory();
                if (!checkCooldown(p, 3000)) { p.sendMessage("§cAttends 3 secondes !"); return; }
                Sheep sh = (Sheep) p.getWorld().spawnEntity(p.getEyeLocation(), EntityType.SHEEP);
                DyeColor[] cols = DyeColor.values();
                sh.setColor(cols[new Random().nextInt(cols.length)]);
                sh.setVelocity(p.getLocation().getDirection().multiply(1.6).add(new Vector(0, 0.3, 0)));
                p.playSound(p.getLocation(), Sound.SHEEP_IDLE, 1f, 1.3f);
                Bukkit.getScheduler().runTaskLater(this, () -> {
                    if (!sh.isDead()) {
                        launchFirework(sh.getLocation());
                        sh.remove();
                    }
                }, 30L);
            } else if (s == 16) {
                p.closeInventory();
                p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP, 300, 4, true, false));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 300, 1, true, false));
                p.setVelocity(new Vector(0, 1.2, 0));
                p.playSound(p.getLocation(), Sound.SLIME_WALK2, 1f, 1.2f);
                p.sendMessage("§a§lSUPER TRAMPOLINE §7activé pendant 15 secondes !");
            } else if (s == 22) {
                openSkinGui(p);
            }
        } else if (SKIN_TITLE.equals(title)) {
            e.setCancelled(true);
            ItemStack it = e.getCurrentItem();
            if (it != null && it.hasItemMeta() && it.getItemMeta().hasDisplayName()) {
                String sk = ChatColor.stripColor(it.getItemMeta().getDisplayName()).replace("Skin : ", "").trim();
                p.closeInventory();
                p.performCommand("skin " + sk);
            }
        } else if (isInLobby(p) && p.getGameMode() != GameMode.CREATIVE) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player && isInLobby((Player) e.getEntity())) e.setCancelled(true);
        else if (e.getEntity() != null && e.getEntity().getWorld() != null && LOBBY_WORLD.equals(e.getEntity().getWorld().getName())) e.setCancelled(true);
    }

    @EventHandler
    public void onHunger(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player && isInLobby((Player) e.getEntity())) {
            e.setCancelled(true);
            ((Player) e.getEntity()).setFoodLevel(20);
        }
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (isInLobby(e.getPlayer()) && e.getPlayer().getGameMode() != GameMode.CREATIVE) e.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (isInLobby(e.getPlayer()) && e.getPlayer().getGameMode() != GameMode.CREATIVE) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isInLobby(e.getPlayer()) && e.getPlayer().getGameMode() != GameMode.CREATIVE) e.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player)) return true;
        Player p = (Player) sender;
        if (cmd.getName().equalsIgnoreCase("lobby")) {
            quitJump(p, true);
            // 1. Leave any ShaiMinigames mode cleanly via reflection
            try {
                org.bukkit.plugin.Plugin mg = Bukkit.getPluginManager().getPlugin("ShaiMinigames");
                if (mg != null && mg.isEnabled()) {
                    mg.getClass().getMethod("leaveAll", Player.class).invoke(mg, p);
                }
            } catch (Throwable ignored) {}
            // 2. Leave BedWars1058 or DeACoudre if currently in their worlds
            String wn = p.getWorld() != null ? p.getWorld().getName().toLowerCase() : "";
            boolean externalLeave = false;
            if (wn.startsWith("bw_") && Bukkit.getPluginManager().isPluginEnabled("BedWars1058")) {
                p.performCommand("bw leave");
                externalLeave = true;
            } else if (wn.equals("deacoudre") && Bukkit.getPluginManager().isPluginEnabled("DeACoudre")) {
                p.performCommand("dac leave");
                externalLeave = true;
            }
            if (externalLeave) {
                Bukkit.getScheduler().runTaskLater(this, () -> {
                    if (p.isOnline()) {
                        p.teleport(getSpawn());
                        scheduleUnifiedLobbySetup(p);
                        p.sendMessage("§aPartie quittée — Bienvenue au Lobby !");
                    }
                }, 2L);
            } else {
                p.teleport(getSpawn());
                scheduleUnifiedLobbySetup(p);
                p.sendMessage("§aBienvenue au Lobby !");
            }
            return true;
        }
        if (cmd.getName().equalsIgnoreCase("jump")) {
            if (args.length > 0 && (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit"))) {
                quitJump(p, false);
            } else {
                startJump(p, true);
            }
            return true;
        }
        if (cmd.getName().equalsIgnoreCase("bw_gui")) {
            openBedWarsGui(p);
            return true;
        }
        return false;
    }
}
