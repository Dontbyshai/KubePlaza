package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

/**
 * Loup-Garou de Thiercelieux — Refonte fidèle au Loup-Garou de Shytoos / Leomelki (Squeezie).
 * Map officielle Cosii (lg_village / squeezie3) convertie en 1.8.8 + Resource Pack officiel v2.
 */
public class LoupGarouManager implements Listener {

    public static final String WORLD_NAME = "loupgarou";
    public static final String PACK_URL = "https://github.com/Dontbyshai/KubePlaza/releases/download/v1.0.0/loupgarou-cheetos-v2.zip";
    public static final String EMPTY_PACK_URL = "https://github.com/Dontbyshai/KubePlaza/releases/download/v1.0.0/empty-pack.zip";
    private static final String PREFIX = "§4§l[Loup-Garou] §r";

    // Centre exact de la place du village (lampe centrale sur lg_village / squeezie3)
    private static final double CENTER_X = -175.5;
    private static final double CENTER_Y = 23.0;
    private static final double CENTER_Z = -145.5;

    // Les 12 dalles exactes en cercle de Cosii + 4 places intérieures (max 16 joueurs)
    private static final int[][] SEAT_COORDS = {
            {-175, 23, -152}, {-172, 23, -151}, {-169, 23, -148}, {-168, 23, -145},
            {-169, 23, -142}, {-172, 23, -139}, {-175, 23, -138}, {-178, 23, -139},
            {-181, 23, -142}, {-182, 23, -145}, {-181, 23, -148}, {-178, 23, -151},
            // Places 13..16 (cercle intérieur)
            {-175, 23, -150}, {-170, 23, -145}, {-175, 23, -140}, {-180, 23, -145}
    };

    private static final String GUI_ROLES = "§4§lLoup-Garou §8- §cConfiguration";
    private static final String GUI_ACTION = "§4§lLoup-Garou §8- §eAction";
    private static final String GUI_SORCIERE = "§5§lSorcière §8- §dPotions";
    private static final String GUI_VOLEUR = "§6§lVoleur §8- §eChoisis ta carte";

    public enum Camp {
        VILLAGE("§aVillage"),
        LOUPS("§cLoups-Garous"),
        SOLO("§6Solitaire");
        public final String display;
        Camp(String display) { this.display = display; }
    }

    public enum Role {
        LOUP_GAROU("Loup-Garou", "§c", Camp.LOUPS, Material.RECORD_11,
                "Chaque nuit, dévore un villageois avec ta meute."),
        LOUP_BLANC("Loup-Garou Blanc", "§4", Camp.SOLO, Material.RECORD_12,
                "Chasse avec les loups, mais une nuit sur deux tu peux tuer un loup ! Gagne seul."),
        VILLAGEOIS("Simple Villageois", "§a", Camp.VILLAGE, Material.RECORD_3,
                "Aucun pouvoir nocturne : débats le jour et démasque les loups."),
        VOYANTE("Voyante", "§d", Camp.VILLAGE, Material.RECORD_4,
                "Chaque nuit, espionne un joueur pour découvrir son vrai rôle."),
        SORCIERE("Sorcière", "§5", Camp.VILLAGE, Material.RECORD_5,
                "1 Potion de Vie pour sauver la victime des loups + 1 Potion de Mort."),
        CHASSEUR("Chasseur", "§6", Camp.VILLAGE, Material.RECORD_6,
                "À ta mort, tu as 15s pour abattre le joueur de ton choix."),
        CUPIDON("Cupidon", "§d", Camp.VILLAGE, Material.RECORD_7,
                "Nuit 1 : lie 2 joueurs amoureux. Si l'un meurt, l'autre meurt de chagrin."),
        SALVATEUR("Salvateur", "§b", Camp.VILLAGE, Material.RECORD_8,
                "Chaque nuit, protège un joueur des loups (pas le même 2 nuits de suite)."),
        PETITE_FILLE("Petite Fille", "§e", Camp.VILLAGE, Material.RECORD_9,
                "Espionne les Loups-Garous pendant leur tour et reçois des indices secrets."),
        VOLEUR("Voleur", "§7", Camp.VILLAGE, Material.RECORD_10,
                "Nuit 1 : choisis ton vrai rôle parmi 2 cartes supplémentaires."),
        ANGE("Ange", "§f", Camp.SOLO, Material.GOLD_RECORD,
                "Fais-toi éliminer au 1er vote du village pour gagner immédiatement !");

        public final String name;
        public final String color;
        public final Camp camp;
        public final Material cardMat;
        public final String desc;

        Role(String name, String color, Camp camp, Material cardMat, String desc) {
            this.name = name;
            this.color = color;
            this.camp = camp;
            this.cardMat = cardMat;
            this.desc = desc;
        }

        public String colored() { return color + "§l" + name; }
        public boolean isWolf() { return this == LOUP_GAROU || this == LOUP_BLANC; }
    }

    public enum Phase {
        WAITING,
        STARTING,
        NIGHT_CUPIDON,
        NIGHT_VOLEUR,
        NIGHT_SALVATEUR,
        NIGHT_VOYANTE,
        NIGHT_LOUPS,
        NIGHT_LOUP_BLANC,
        NIGHT_SORCIERE,
        DAWN,
        HUNTER_SHOT,
        MAYOR_VOTE,
        DAY_DEBATE,
        DAY_VOTE,
        ENDING
    }

    private final ShaiMinigamesPlugin plugin;
    private final ArenaBounds arenaBounds;
    private World world;

    private Phase phase = Phase.WAITING;
    private boolean soloTest = false;
    private int dayNumber = 0;
    private int phaseTimer = 0;
    private BukkitTask mainTask;

    private final List<UUID> participants = new ArrayList<>();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final Map<UUID, Role> roles = new HashMap<>();
    private final Map<UUID, Location> playerSeats = new HashMap<>();
    private final EnumMap<Role, Integer> roleConfig = new EnumMap<>(Role.class);

    // États spéciaux de partie
    private UUID mayorId = null;
    private UUID lover1 = null;
    private UUID lover2 = null;
    private UUID lastSalvateurTarget = null;
    private UUID currentProtected = null;
    private boolean witchHasHeal = true;
    private boolean witchHasPoison = true;
    private UUID wolfVictim = null;
    private UUID whiteWolfVictim = null;
    private UUID witchPoisonVictim = null;
    private boolean witchSavedVictim = false;
    private UUID pendingHunter = null;
    private Phase afterHunterPhase = null;
    private final List<Role> thiefCards = new ArrayList<>();
    private boolean phaseActed = false;

    // Votes (utilisés pour Loups, Maire, Village)
    private final Map<UUID, UUID> votes = new HashMap<>();
    // Temporaire Cupidon (1er amoureux choisi)
    private UUID cupidonFirst = null;
    private final Set<UUID> wolfKillNotified = new HashSet<>();

    public LoupGarouManager(ShaiMinigamesPlugin plugin, ArenaBounds arenaBounds) {
        this.plugin = plugin;
        this.arenaBounds = arenaBounds;
        // Limites strictes autour du vrai village de Cosii (-175, 23, -145)
        arenaBounds.registerWorld(WORLD_NAME, new ArenaBounds.Box(-310, -40, 10, 95, -280, -10));
        applyPresetClassic();
    }

    private World ensureWorld() {
        if (world != null && Bukkit.getWorld(WORLD_NAME) != null) return world;
        World existing = Bukkit.getWorld(WORLD_NAME);
        if (existing != null) {
            world = existing;
        } else {
            WorldCreator wc = new WorldCreator(WORLD_NAME);
            wc.generator(new VoidChunkGenerator());
            wc.type(WorldType.FLAT);
            wc.generateStructures(false);
            world = wc.createWorld();
        }
        WorldUtils.configureWorld(world);
        world.setGameRuleValue("doDaylightCycle", "false");
        world.setGameRuleValue("doMobSpawning", "false");
        world.setGameRuleValue("doFireTick", "false");
        world.setGameRuleValue("keepInventory", "true");
        world.setAutoSave(false);
        arenaBounds.applyWorldBorder(world);
        return world;
    }

    // ==================== PRESETS DE RÔLES ====================

    private void clearRoleConfig() {
        for (Role r : Role.values()) roleConfig.put(r, 0);
    }

    private void applyPresetClassic() {
        clearRoleConfig();
        roleConfig.put(Role.LOUP_GAROU, 1);
        roleConfig.put(Role.VOYANTE, 1);
        roleConfig.put(Role.SORCIERE, 1);
        roleConfig.put(Role.CHASSEUR, 1);
        roleConfig.put(Role.VILLAGEOIS, 2);
    }

    private void applyPresetSqueezie() {
        clearRoleConfig();
        roleConfig.put(Role.LOUP_GAROU, 2);
        roleConfig.put(Role.LOUP_BLANC, 1);
        roleConfig.put(Role.VOYANTE, 1);
        roleConfig.put(Role.SORCIERE, 1);
        roleConfig.put(Role.CHASSEUR, 1);
        roleConfig.put(Role.CUPIDON, 1);
        roleConfig.put(Role.SALVATEUR, 1);
        roleConfig.put(Role.PETITE_FILLE, 1);
        roleConfig.put(Role.VILLAGEOIS, 2);
    }

    private void applyPresetChaos() {
        clearRoleConfig();
        roleConfig.put(Role.LOUP_GAROU, 2);
        roleConfig.put(Role.LOUP_BLANC, 1);
        roleConfig.put(Role.VOYANTE, 1);
        roleConfig.put(Role.SORCIERE, 1);
        roleConfig.put(Role.CHASSEUR, 1);
        roleConfig.put(Role.CUPIDON, 1);
        roleConfig.put(Role.SALVATEUR, 1);
        roleConfig.put(Role.PETITE_FILLE, 1);
        roleConfig.put(Role.VOLEUR, 1);
        roleConfig.put(Role.ANGE, 1);
    }

    private int totalConfiguredRoles() {
        int s = 0;
        for (int v : roleConfig.values()) s += v;
        return s;
    }

    private void autoAdjustRolesToPlayers() {
        int n = Math.max(1, participants.size());
        int nonVillager = totalConfiguredRoles() - roleConfig.getOrDefault(Role.VILLAGEOIS, 0);
        if (nonVillager <= n) {
            roleConfig.put(Role.VILLAGEOIS, n - nonVillager);
        } else {
            // Réduire proprement
            clearRoleConfig();
            if (n == 1) {
                roleConfig.put(Role.VOYANTE, 1);
            } else if (n <= 3) {
                roleConfig.put(Role.LOUP_GAROU, 1);
                roleConfig.put(Role.VOYANTE, 1);
                if (n == 3) roleConfig.put(Role.SORCIERE, 1);
            } else {
                roleConfig.put(Role.LOUP_GAROU, n >= 7 ? 2 : 1);
                roleConfig.put(Role.VOYANTE, 1);
                roleConfig.put(Role.SORCIERE, 1);
                if (n >= 5) roleConfig.put(Role.CHASSEUR, 1);
                if (n >= 6) roleConfig.put(Role.SALVATEUR, 1);
                if (n >= 8) roleConfig.put(Role.CUPIDON, 1);
                if (n >= 9) roleConfig.put(Role.PETITE_FILLE, 1);
                int rem = n - totalConfiguredRoles();
                if (rem > 0) roleConfig.put(Role.VILLAGEOIS, rem);
            }
        }
    }

    // ==================== API PUBLIQUE ====================

    public boolean isInGame(Player p) {
        return p != null && participants.contains(p.getUniqueId());
    }

    public void sendResourcePack(Player p) {
        if (p == null || !p.isOnline()) return;
        try {
            p.setResourcePack(PACK_URL);
            p.sendMessage(PREFIX + "§7Chargement du Resource Pack officiel §cLoup-Garou (Shytoos/Leomelki)§7...");
        } catch (Throwable ignored) {}
    }

    private void resetResourcePack(Player p) {
        if (p == null || !p.isOnline()) return;
        try {
            p.setResourcePack(EMPTY_PACK_URL);
        } catch (Throwable ignored) {}
    }

    private Location getWaitingLocation() {
        World w = ensureWorld();
        return new Location(w, CENTER_X, CENTER_Y + 0.5, CENTER_Z, 0f, 0f);
    }

    private Location getSeatLocation(int idx) {
        World w = ensureWorld();
        int[] c = SEAT_COORDS[idx % SEAT_COORDS.length];
        double sx = c[0] + 0.5;
        double sy = c[1] + 0.5;
        double sz = c[2] + 0.5;
        double dx = CENTER_X - sx;
        double dz = CENTER_Z - sz;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        return new Location(w, sx, sy, sz, yaw, 6f);
    }

    public void join(Player p) {
        if (isInGame(p)) {
            p.sendMessage(PREFIX + "§eTu es déjà dans la partie de Loup-Garou !");
            return;
        }
        if (phase != Phase.WAITING) {
            p.sendMessage(PREFIX + "§cUne partie est déjà en cours ! Patiente jusqu'à la fin.");
            return;
        }
        if (participants.size() >= SEAT_COORDS.length) {
            p.sendMessage(PREFIX + "§cLa partie est complète (16 joueurs max) !");
            return;
        }
        plugin.leaveAllExcept(p, "loupgarou");
        World w = ensureWorld();
        w.setTime(6000L);
        WorldUtils.clearPlayer(p);
        p.setGameMode(GameMode.ADVENTURE);
        p.teleport(getWaitingLocation());

        participants.add(p.getUniqueId());
        giveWaitingHotbar(p);
        sendResourcePack(p);

        broadcast(PREFIX + "§e" + p.getName() + " §7a rejoint le village ! §8(" + participants.size() + "/" + SEAT_COORDS.length + ")");
        ChatButtons.sendBar(p, PREFIX + "§7Actions :",
                ChatButtons.btn("§d§l[Rôles]", "/lg roles", "Configurer les rôles de la partie"),
                ChatButtons.btn("§a§l[Lancer]", "/lg start", "Lancer la partie (solo test inclus)"),
                ChatButtons.btn("§e§l[Pack]", "/lg pack", "Recharger le texture pack Loup-Garou"),
                ChatButtons.btn("§c§l[Quitter]", "/lg leave", "Retourner au lobby"));
        updateAllScoreboards();
    }

    public void leave(Player p, boolean toLobby) {
        if (p == null) return;
        UUID uid = p.getUniqueId();
        boolean wasIn = participants.remove(uid);
        alive.remove(uid);
        roles.remove(uid);
        playerSeats.remove(uid);
        votes.remove(uid);

        // Rendre visible à nouveau pour tout le monde
        for (Player other : Bukkit.getOnlinePlayers()) {
            other.showPlayer(p);
            p.showPlayer(other);
        }

        if (wasIn) {
            resetResourcePack(p);
            if (p.isOnline()) {
                p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            }
            if (toLobby) {
                plugin.sendToLobby(p);
            }
            broadcast(PREFIX + "§7" + p.getName() + " a quitté le village.");
            if (phase != Phase.WAITING && phase != Phase.ENDING) {
                if (participants.isEmpty()) {
                    resetToWaiting();
                } else if (!soloTest) {
                    checkVictory();
                }
            }
            updateAllScoreboards();
        } else if (toLobby) {
            plugin.sendToLobby(p);
        }
    }

    private void giveWaitingHotbar(Player p) {
        p.getInventory().clear();
        p.getInventory().setItem(0, WorldUtils.item(Material.BOOK, "§d§lConfigurer les rôles",
                "§7Choisis les rôles de la partie", "§eClic droit pour ouvrir"));
        p.getInventory().setItem(2, WorldUtils.item(Material.PAPER, "§b§lRègles & Composition",
                "§7Voir la composition active", "§7et le fonctionnement des rôles"));
        p.getInventory().setItem(4, WorldUtils.item(Material.EMERALD, "§a§lLancer la partie",
                "§7Démarre le Loup-Garou", "§8(Test solo 1 joueur inclus)"));
        p.getInventory().setItem(6, WorldUtils.item(Material.NETHER_STAR, "§e§lRecharger le Pack",
                "§7Télécharge le Resource Pack officiel", "§7Loup-Garou (Shytoos / Leomelki)"));
        p.getInventory().setItem(8, WorldUtils.item(Material.BED, "§c§lQuitter", "§7Retour au Lobby"));
        p.updateInventory();
    }

    // ==================== GUI CONFIGURATION DES RÔLES ====================

    public void openRolesGui(Player p) {
        if (!isInGame(p)) {
            join(p);
        }
        Inventory inv = Bukkit.createInventory(null, 54, GUI_ROLES);

        // Bordure verre foncé
        ItemStack glass = WorldUtils.item(Material.STAINED_GLASS_PANE, 1, (short) 15, " ");
        for (int i = 0; i < 9; i++) inv.setItem(i, glass);
        for (int i = 45; i < 54; i++) inv.setItem(i, glass);

        // Info en haut
        int total = totalConfiguredRoles();
        int nbPlayers = participants.size();
        inv.setItem(4, WorldUtils.item(Material.NETHER_STAR,
                "§6§lComposition : §e" + total + " §7rôle(s) pour §a" + nbPlayers + " §7joueur(s)",
                "§7Clic gauche sur une carte : §a+1",
                "§7Clic droit sur une carte : §c-1",
                total == nbPlayers ? "§a✓ Parfait ! Prêt à lancer." : "§e(Ajusté automatiquement au lancement si différent)"));

        // Les 11 rôles avec leurs VRAIES textures de cartes du pack Shytoos/Leomelki
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 23};
        Role[] allRoles = Role.values();
        for (int i = 0; i < allRoles.length && i < slots.length; i++) {
            Role r = allRoles[i];
            int count = roleConfig.getOrDefault(r, 0);
            ItemStack card = WorldUtils.item(r.cardMat, Math.max(1, count), (short) 0,
                    r.colored() + " §8(§f" + count + "§8)",
                    "§7Camp : " + r.camp.display,
                    "§7" + r.desc,
                    "",
                    "§aClic gauche : +1 §8| §cClic droit : -1");
            inv.setItem(slots[i], card);
        }

        // Presets rapides (ligne 4)
        inv.setItem(37, WorldUtils.item(Material.WOOD_DOOR, "§a§lPreset Classique (4-6j)",
                "§71 Loup-Garou, Voyante, Sorcière,", "§7Chasseur + Villageois"));
        inv.setItem(39, WorldUtils.item(Material.GOLD_HELMET, "§6§lPreset Squeezie (8-12j)",
                "§72 Loups, Loup Blanc, Voyante, Sorcière,", "§7Chasseur, Cupidon, Salvateur, Petite Fille"));
        inv.setItem(41, WorldUtils.item(Material.TNT, "§c§lPreset Chaos (Tous rôles)",
                "§7Tous les rôles spéciaux activés !"));
        inv.setItem(43, WorldUtils.item(Material.ANVIL, "§b§lAuto-ajuster (" + nbPlayers + "j)",
                "§7Adapte automatiquement les rôles", "§7au nombre actuel de joueurs"));

        // Lancer depuis le GUI
        inv.setItem(49, WorldUtils.item(Material.EMERALD, "§a§l▶ LANCER LA PARTIE",
                "§7Démarre immédiatement le Loup-Garou"));

        p.openInventory(inv);
    }

    private void showCompositionChat(Player p) {
        p.sendMessage("§8§m----------------------------------------");
        p.sendMessage(PREFIX + "§e§lComposition active §7(" + totalConfiguredRoles() + " rôles) :");
        for (Role r : Role.values()) {
            int c = roleConfig.getOrDefault(r, 0);
            if (c > 0) {
                p.sendMessage("  §8• " + r.colored() + " §7x" + c + " §8— §f" + r.desc);
            }
        }
        p.sendMessage("§7Commandes : §e/lg roles §8| §e/lg start §8| §e/lg action §8| §e/lg vote <nom> §8| §e/lg pack");
        p.sendMessage("§8§m----------------------------------------");
    }

    // ==================== DÉMARRAGE DE LA PARTIE ====================

    public void startGame(Player starter) {
        if (!isInGame(starter)) {
            join(starter);
        }
        if (phase != Phase.WAITING) {
            // Si on est en débat, un OP peut passer directement au vote
            if (phase == Phase.DAY_DEBATE && (starter.isOp() || soloTest)) {
                phaseTimer = 1;
                broadcast(PREFIX + "§e" + starter.getName() + " §7a avancé la fin du débat !");
                return;
            }
            starter.sendMessage(PREFIX + "§cLa partie est déjà lancée !");
            return;
        }
        if (participants.isEmpty()) return;
        if (participants.size() < 4 && !starter.isOp() && participants.size() > 1) {
            starter.sendMessage(PREFIX + "§cIl faut au moins 4 joueurs (ou être OP / seul en mode test) !");
            return;
        }

        soloTest = (participants.size() == 1);
        phase = Phase.STARTING;
        dayNumber = 0;
        mayorId = null;
        lover1 = null;
        lover2 = null;
        lastSalvateurTarget = null;
        currentProtected = null;
        witchHasHeal = true;
        witchHasPoison = true;
        wolfVictim = null;
        whiteWolfVictim = null;
        witchPoisonVictim = null;
        witchSavedVictim = false;
        pendingHunter = null;
        thiefCards.clear();
        votes.clear();
        alive.clear();
        roles.clear();
        playerSeats.clear();

        // Préparer la pioche de rôles
        List<Role> deck = new ArrayList<>();
        for (Role r : Role.values()) {
            int c = roleConfig.getOrDefault(r, 0);
            for (int i = 0; i < c; i++) deck.add(r);
        }
        int n = participants.size();
        if (soloTest) {
            // En solo test, donner le premier rôle spécial configuré (ou Voyante par défaut)
            Role chosen = Role.VOYANTE;
            for (Role r : deck) {
                if (r != Role.VILLAGEOIS) { chosen = r; break; }
            }
            deck.clear();
            deck.add(chosen);
        } else {
            if (deck.size() != n) {
                autoAdjustRolesToPlayers();
                deck.clear();
                for (Role r : Role.values()) {
                    int c = roleConfig.getOrDefault(r, 0);
                    for (int i = 0; i < c; i++) deck.add(r);
                }
            }
            // Si le Voleur est présent, ajouter 2 cartes supplémentaires pour sa pioche
            if (deck.contains(Role.VOLEUR)) {
                thiefCards.add(Role.LOUP_GAROU);
                thiefCards.add(Role.VOYANTE);
                Collections.shuffle(thiefCards);
            }
            Collections.shuffle(deck);
        }

        // Placer chaque joueur sur sa dalle officielle autour du centre
        List<UUID> shuffledPlayers = new ArrayList<>(participants);
        Collections.shuffle(shuffledPlayers);
        for (int i = 0; i < shuffledPlayers.size(); i++) {
            UUID uid = shuffledPlayers.get(i);
            Role r = deck.get(i % deck.size());
            alive.add(uid);
            roles.put(uid, r);
            Location seat = getSeatLocation(i);
            playerSeats.put(uid, seat);

            Player p = Bukkit.getPlayer(uid);
            if (p != null && p.isOnline()) {
                WorldUtils.clearPlayer(p);
                p.setGameMode(GameMode.ADVENTURE);
                p.teleport(seat);
                giveInGameHotbar(p, r);
                sendRoleReveal(p, r);
                playSoundSafe(p, Sound.AMBIENCE_THUNDER, 0.8f, 1.0f);
            }
        }

        // Informer les Loups-Garous entre eux
        List<String> wolfNames = new ArrayList<>();
        for (UUID u : alive) {
            if (roles.get(u).isWolf()) {
                Player wp = Bukkit.getPlayer(u);
                if (wp != null) wolfNames.add(wp.getName());
            }
        }
        if (wolfNames.size() > 1) {
            for (UUID u : alive) {
                if (roles.get(u).isWolf()) {
                    Player wp = Bukkit.getPlayer(u);
                    if (wp != null) {
                        wp.sendMessage(PREFIX + "§cTa meute : §f" + String.join("§7, §f", wolfNames));
                    }
                }
            }
        }

        broadcast("§8§m========================================");
        broadcast(PREFIX + "§6§lLa partie commence ! §7(" + alive.size() + " joueurs" + (soloTest ? " — §eMode Test Solo§7" : "") + ")");
        broadcast(PREFIX + "§7Regarde ta §ecarte de rôle §7dans ta hotbar. La 1ère nuit va tomber...");
        broadcast("§8§m========================================");

        startLoop();
        phaseTimer = 6;
        updateAllScoreboards();
    }

    private void giveInGameHotbar(Player p, Role r) {
        p.getInventory().clear();
        // Slot 0 : Carte de rôle avec la VRAIE texture Shytoos/Leomelki
        p.getInventory().setItem(0, WorldUtils.item(r.cardMat,
                "§6§lCarte : " + r.colored(),
                "§7Camp : " + r.camp.display,
                "§f" + r.desc));
        // Slot 4 : Action / Pouvoir / Vote
        p.getInventory().setItem(4, WorldUtils.item(Material.SUGAR,
                "§e§lAction / Vote",
                "§7Clic droit pour ouvrir ton menu",
                "§7pendant ton tour ou pendant un vote."));
        // Slot 8 : Quitter
        p.getInventory().setItem(8, WorldUtils.item(Material.BED, "§c§lQuitter la partie"));
        p.updateInventory();
    }

    private void sendRoleReveal(Player p, Role r) {
        sendTitle(p, r.colored(), "§7" + r.camp.display, 10, 70, 20);
        p.sendMessage("§8§m----------------------------------------");
        p.sendMessage(PREFIX + "§7Tu es " + r.colored() + " §8(" + r.camp.display + "§8)");
        p.sendMessage("§f" + r.desc);
        p.sendMessage("§8§m----------------------------------------");
    }

    // ==================== BOUCLE PRINCIPALE JOUR / NUIT ====================

    private void startLoop() {
        if (mainTask != null) mainTask.cancel();
        mainTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (participants.isEmpty()) {
                    resetToWaiting();
                    return;
                }
                tick();
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    private void tick() {
        phaseTimer--;
        updateAllScoreboards();

        if (phaseTimer > 0) {
            // Petit décompte sonore sur les 3 dernières secondes
            if (phaseTimer <= 3 && (phase == Phase.DAY_VOTE || phase == Phase.MAYOR_VOTE || phase == Phase.HUNTER_SHOT)) {
                broadcastSound(Sound.NOTE_STICKS, 0.7f, 1.2f);
            }
            return;
        }

        switch (phase) {
            case STARTING:
                beginNight();
                break;
            case NIGHT_CUPIDON:
                finishCupidon();
                nextNightStep(Phase.NIGHT_CUPIDON);
                break;
            case NIGHT_VOLEUR:
                finishVoleur();
                nextNightStep(Phase.NIGHT_VOLEUR);
                break;
            case NIGHT_SALVATEUR:
                nextNightStep(Phase.NIGHT_SALVATEUR);
                break;
            case NIGHT_VOYANTE:
                nextNightStep(Phase.NIGHT_VOYANTE);
                break;
            case NIGHT_LOUPS:
                finishLoups();
                nextNightStep(Phase.NIGHT_LOUPS);
                break;
            case NIGHT_LOUP_BLANC:
                nextNightStep(Phase.NIGHT_LOUP_BLANC);
                break;
            case NIGHT_SORCIERE:
                beginDawn();
                break;
            case DAWN:
                if (dayNumber == 1 && mayorId == null && !soloTest) {
                    beginMayorVote();
                } else {
                    beginDebate();
                }
                break;
            case HUNTER_SHOT:
                finishHunterTimeout();
                break;
            case MAYOR_VOTE:
                finishMayorVote();
                break;
            case DAY_DEBATE:
                beginDayVote();
                break;
            case DAY_VOTE:
                finishDayVote();
                break;
            case ENDING:
                resetToWaiting();
                break;
            default:
                break;
        }
    }

    // ==================== PHASES DE NUIT ====================

    private void beginNight() {
        dayNumber++;
        wolfVictim = null;
        whiteWolfVictim = null;
        witchPoisonVictim = null;
        witchSavedVictim = false;
        currentProtected = null;
        votes.clear();
        wolfKillNotified.clear();

        World w = ensureWorld();
        w.setTime(18000L);
        broadcast("§8§m========================================");
        broadcast(PREFIX + "§9§l☾ La Nuit " + dayNumber + " tombe sur le village...");
        broadcast("§7Tout le monde s'endort sur sa place.");
        broadcast("§8§m========================================");
        broadcastSound(Sound.AMBIENCE_CAVE, 0.9f, 0.8f);

        // Ramener tous les vivants sur leur dalle + aveuglement du sommeil
        for (UUID uid : alive) {
            Player p = Bukkit.getPlayer(uid);
            if (p != null && p.isOnline()) {
                Location seat = playerSeats.get(uid);
                if (seat != null) p.teleport(seat);
                setSleeping(p, true);
                sendTitle(p, "§9§l☾ NUIT " + dayNumber, "§7Le village s'endort...", 10, 40, 10);
            }
        }

        nextNightStep(null);
    }

    private void nextNightStep(Phase justFinished) {
        // Endormir tout le monde entre deux tours
        for (UUID uid : alive) {
            Player p = Bukkit.getPlayer(uid);
            if (p != null && p.isOnline()) {
                setSleeping(p, true);
                p.closeInventory();
            }
        }
        phaseActed = false;
        votes.clear();

        Phase[] order = {
                Phase.NIGHT_CUPIDON,
                Phase.NIGHT_VOLEUR,
                Phase.NIGHT_SALVATEUR,
                Phase.NIGHT_VOYANTE,
                Phase.NIGHT_LOUPS,
                Phase.NIGHT_LOUP_BLANC,
                Phase.NIGHT_SORCIERE
        };

        int startIdx = 0;
        if (justFinished != null) {
            for (int i = 0; i < order.length; i++) {
                if (order[i] == justFinished) { startIdx = i + 1; break; }
            }
        }

        for (int i = startIdx; i < order.length; i++) {
            Phase candidate = order[i];
            if (shouldRunNightPhase(candidate)) {
                startNightPhase(candidate);
                return;
            }
        }
        beginDawn();
    }

    private boolean shouldRunNightPhase(Phase p) {
        switch (p) {
            case NIGHT_CUPIDON:
                return dayNumber == 1 && hasAliveRole(Role.CUPIDON) && (alive.size() >= 2 || soloTest);
            case NIGHT_VOLEUR:
                return dayNumber == 1 && hasAliveRole(Role.VOLEUR) && !thiefCards.isEmpty();
            case NIGHT_SALVATEUR:
                return hasAliveRole(Role.SALVATEUR);
            case NIGHT_VOYANTE:
                return hasAliveRole(Role.VOYANTE);
            case NIGHT_LOUPS:
                return hasAliveWolf();
            case NIGHT_LOUP_BLANC:
                return dayNumber % 2 == 0 && hasAliveRole(Role.LOUP_BLANC) && (countAliveWolves() >= 2 || soloTest);
            case NIGHT_SORCIERE:
                return hasAliveRole(Role.SORCIERE) && (witchHasHeal || witchHasPoison);
            default:
                return false;
        }
    }

    private void startNightPhase(Phase target) {
        phase = target;
        phaseActed = false;
        cupidonFirst = null;
        votes.clear();

        switch (target) {
            case NIGHT_CUPIDON:
                phaseTimer = 22;
                broadcast(PREFIX + "§dCupidon §7se réveille et choisit deux amoureux...");
                wakeRole(Role.CUPIDON, "§d§lCupidon", "§7Choisis 2 joueurs à lier par l'amour");
                break;
            case NIGHT_VOLEUR:
                phaseTimer = 18;
                broadcast(PREFIX + "§7Le §fVoleur §7se réveille et regarde les 2 cartes secrètes...");
                wakeRole(Role.VOLEUR, "§f§lVoleur", "§7Choisis ta carte parmi les 2 disponibles");
                break;
            case NIGHT_SALVATEUR:
                phaseTimer = 18;
                broadcast(PREFIX + "§bLe Salvateur §7se réveille pour protéger un villageois...");
                wakeRole(Role.SALVATEUR, "§b§lSalvateur", "§7Protège un joueur contre les loups");
                break;
            case NIGHT_VOYANTE:
                phaseTimer = 18;
                broadcast(PREFIX + "§dLa Voyante §7se réveille pour sonder un joueur...");
                wakeRole(Role.VOYANTE, "§d§lVoyante", "§7Découvre le vrai rôle d'un joueur");
                break;
            case NIGHT_LOUPS:
                phaseTimer = 25;
                broadcast(PREFIX + "§cLes Loups-Garous §7se réveillent et choisissent leur proie...");
                broadcastSound(Sound.WOLF_HOWL, 0.9f, 0.85f);
                for (UUID u : alive) {
                    if (roles.get(u).isWolf()) {
                        Player wp = Bukkit.getPlayer(u);
                        if (wp != null && wp.isOnline()) {
                            setSleeping(wp, false);
                            sendTitle(wp, "§c§lLoups-Garous", "§7Votez pour votre victime (chat privé actif)", 5, 45, 10);
                            openActionGui(wp);
                        }
                    } else if (roles.get(u) == Role.PETITE_FILLE) {
                        Player pf = Bukkit.getPlayer(u);
                        if (pf != null && pf.isOnline()) {
                            sendPetiteFilleClue(pf);
                        }
                    }
                }
                break;
            case NIGHT_LOUP_BLANC:
                phaseTimer = 18;
                broadcast(PREFIX + "§4Le Loup-Garou Blanc §7rôde dans l'ombre...");
                wakeRole(Role.LOUP_BLANC, "§4§lLoup-Garou Blanc", "§7Tu peux éliminer un autre Loup-Garou cette nuit");
                break;
            case NIGHT_SORCIERE:
                phaseTimer = 22;
                broadcast(PREFIX + "§5La Sorcière §7se réveille devant ses potions...");
                wakeRole(Role.SORCIERE, "§5§lSorcière", "§7Utilise ta potion de Vie ou de Mort");
                break;
            default:
                break;
        }
    }

    private void wakeRole(Role role, String title, String subtitle) {
        for (UUID u : alive) {
            if (roles.get(u) == role) {
                Player p = Bukkit.getPlayer(u);
                if (p != null && p.isOnline()) {
                    setSleeping(p, false);
                    sendTitle(p, title, subtitle, 5, 45, 10);
                    playSoundSafe(p, Sound.ORB_PICKUP, 0.9f, 1.1f);
                    openActionGui(p);
                }
            }
        }
    }

    private void sendPetiteFilleClue(Player pf) {
        List<String> wolfNames = new ArrayList<>();
        for (UUID u : alive) {
            if (roles.get(u).isWolf()) {
                Player wp = Bukkit.getPlayer(u);
                if (wp != null) wolfNames.add(wp.getName());
            }
        }
        if (wolfNames.isEmpty()) return;
        String chosen = wolfNames.get(new Random().nextInt(wolfNames.size()));
        char hint = chosen.charAt(new Random().nextInt(chosen.length()));
        pf.sendMessage("§e§l[Petite Fille] §7Tu entrouvres les yeux... Tu entends un grognement : un Loup a la lettre §e« "
                + Character.toUpperCase(hint) + " » §7dans son pseudo !");
        playSoundSafe(pf, Sound.WOLF_GROWL, 0.6f, 1.0f);
    }

    private void finishCupidon() {
        if (lover1 == null && alive.size() >= 2) {
            List<UUID> list = new ArrayList<>(alive);
            Collections.shuffle(list);
            linkLovers(list.get(0), list.get(1));
        }
    }

    private void linkLovers(UUID u1, UUID u2) {
        lover1 = u1;
        lover2 = u2;
        Player p1 = Bukkit.getPlayer(u1);
        Player p2 = Bukkit.getPlayer(u2);
        String n1 = p1 != null ? p1.getName() : "?";
        String n2 = p2 != null ? p2.getName() : "?";
        if (p1 != null) {
            p1.sendMessage("§d§l❤ Amoureux ! §7Tu es tombé amoureux de §d" + n2 + "§7 ! Vous devez survivre ensemble.");
            playSoundSafe(p1, Sound.LEVEL_UP, 0.9f, 1.3f);
        }
        if (p2 != null) {
            p2.sendMessage("§d§l❤ Amoureux ! §7Tu es tombé amoureux de §d" + n1 + "§7 ! Vous devez survivre ensemble.");
            playSoundSafe(p2, Sound.LEVEL_UP, 0.9f, 1.3f);
        }
    }

    private void finishVoleur() {
        // Si le Voleur n'a pas choisi, garde Simple Villageois
        if (!phaseActed) {
            for (UUID u : alive) {
                if (roles.get(u) == Role.VOLEUR) {
                    roles.put(u, Role.VILLAGEOIS);
                    Player p = Bukkit.getPlayer(u);
                    if (p != null) {
                        giveInGameHotbar(p, Role.VILLAGEOIS);
                        p.sendMessage(PREFIX + "§7Temps écoulé ! Tu deviens " + Role.VILLAGEOIS.colored() + "§7.");
                    }
                }
            }
        }
    }

    private void finishLoups() {
        UUID target = resolveMajority(votes, false);
        if (target != null) {
            if (target.equals(currentProtected)) {
                wolfVictim = null; // Protégé par le Salvateur !
            } else {
                wolfVictim = target;
            }
        }
    }

    // ==================== LEVER DU JOUR & MORTS ====================

    private void beginDawn() {
        phase = Phase.DAWN;
        phaseTimer = 6;
        World w = ensureWorld();
        w.setTime(1000L);

        for (UUID uid : alive) {
            Player p = Bukkit.getPlayer(uid);
            if (p != null && p.isOnline()) {
                setSleeping(p, false);
                p.closeInventory();
                sendTitle(p, "§6§l☀ LE JOUR SE LÈVE", "§7Jour " + dayNumber + " sur le village", 10, 50, 15);
            }
        }

        List<UUID> nightDeaths = new ArrayList<>();
        if (wolfVictim != null && !witchSavedVictim && alive.contains(wolfVictim)) {
            nightDeaths.add(wolfVictim);
        }
        if (whiteWolfVictim != null && alive.contains(whiteWolfVictim) && !nightDeaths.contains(whiteWolfVictim)) {
            nightDeaths.add(whiteWolfVictim);
        }
        if (witchPoisonVictim != null && alive.contains(witchPoisonVictim) && !nightDeaths.contains(witchPoisonVictim)) {
            nightDeaths.add(witchPoisonVictim);
        }

        broadcast("§8§m========================================");
        broadcast(PREFIX + "§6§l☀ Le Soleil se lève sur le village (Jour " + dayNumber + ") !");
        if (nightDeaths.isEmpty()) {
            broadcast(PREFIX + "§aMiracle ! Personne n'est mort cette nuit !");
            broadcastSound(Sound.LEVEL_UP, 0.7f, 1.1f);
        } else {
            broadcastSound(Sound.BLAZE_DEATH, 1.0f, 0.9f); // Son personnalisé du pack officiel !
            for (UUID dead : nightDeaths) {
                eliminatePlayer(dead, "dévoré/tué pendant la nuit", Phase.DAWN);
            }
        }
        broadcast("§8§m========================================");

        if (pendingHunter != null) return; // Le Chasseur doit tirer d'abord !
        if (!soloTest && checkVictory()) return;
    }

    private void eliminatePlayer(UUID uid, String reason, Phase resumePhase) {
        if (!alive.remove(uid)) return;
        Role r = roles.getOrDefault(uid, Role.VILLAGEOIS);
        Player p = Bukkit.getPlayer(uid);
        String name = p != null ? p.getName() : "Joueur";

        broadcast(PREFIX + "§c☠ §f§l" + name + " §7est mort (" + reason + ") ! Il était " + r.colored() + "§7.");

        if (p != null && p.isOnline()) {
            makeSpectator(p);
            sendTitle(p, "§4§l☠ TU ES MORT", "§7Tu passes en mode spectateur", 10, 60, 15);
            playSoundSafe(p, Sound.SKELETON_DEATH, 1.0f, 0.9f);
        }

        // Transmission du titre de Maire
        if (uid.equals(mayorId)) {
            mayorId = null;
            if (!alive.isEmpty()) {
                mayorId = alive.iterator().next();
                Player nm = Bukkit.getPlayer(mayorId);
                broadcast(PREFIX + "§6♛ §e" + (nm != null ? nm.getName() : "?") + " §7hérite du titre de §6§lMaire§7 !");
            }
        }

        // Chagrin d'amour (Cupidon)
        UUID otherLover = null;
        if (uid.equals(lover1) && lover2 != null && alive.contains(lover2)) otherLover = lover2;
        else if (uid.equals(lover2) && lover1 != null && alive.contains(lover1)) otherLover = lover1;
        if (otherLover != null) {
            broadcast(PREFIX + "§d❤ §7Par chagrin d'amour, son amoureux ne survit pas...");
            eliminatePlayer(otherLover, "mort de chagrin d'amour", resumePhase);
        }

        // Pouvoir du Chasseur !
        if (r == Role.CHASSEUR && !alive.isEmpty()) {
            pendingHunter = uid;
            afterHunterPhase = resumePhase;
            phase = Phase.HUNTER_SHOT;
            phaseTimer = 15;
            broadcast(PREFIX + "§6§lLe Chasseur " + name + " §7a §e15 secondes §7pour tirer sa dernière balle !");
            if (p != null && p.isOnline()) {
                sendTitle(p, "§6§lDERNIER TIR !", "§7Choisis un joueur à abattre (15s)", 5, 60, 10);
                openActionGui(p);
            }
        }
    }

    private void makeSpectator(Player p) {
        setSleeping(p, false);
        p.getInventory().clear();
        p.getInventory().setItem(8, WorldUtils.item(Material.BED, "§c§lQuitter"));
        p.setAllowFlight(true);
        p.setFlying(true);
        for (UUID u : participants) {
            if (!u.equals(p.getUniqueId())) {
                Player other = Bukkit.getPlayer(u);
                if (other != null && other.isOnline()) {
                    if (alive.contains(u)) other.hidePlayer(p);
                    else other.showPlayer(p);
                }
            }
        }
    }

    private void finishHunterTimeout() {
        pendingHunter = null;
        broadcast(PREFIX + "§7Le Chasseur n'a pas tiré à temps.");
        if (!soloTest && checkVictory()) return;
        resumeAfterHunter();
    }

    private void resumeAfterHunter() {
        Phase next = afterHunterPhase;
        afterHunterPhase = null;
        if (next == Phase.DAY_VOTE) {
            beginNight();
        } else if (dayNumber == 1 && mayorId == null && !soloTest) {
            beginMayorVote();
        } else {
            beginDebate();
        }
    }

    // ==================== JOUR : MAIRE, DÉBAT, VOTE ====================

    private void beginMayorVote() {
        phase = Phase.MAYOR_VOTE;
        phaseTimer = 20;
        votes.clear();
        broadcast("§8§m========================================");
        broadcast(PREFIX + "§6§l♛ ÉLECTION DU MAIRE §7(20s)");
        broadcast("§7Votez pour le Capitaine (son vote compte §edouble§7 et tranche les égalités) !");
        broadcast("§8§m========================================");
        for (UUID u : alive) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline()) {
                openActionGui(p);
            }
        }
    }

    private void finishMayorVote() {
        UUID elected = resolveMajority(votes, false);
        if (elected == null && !alive.isEmpty()) {
            elected = alive.iterator().next();
        }
        mayorId = elected;
        Player mp = elected != null ? Bukkit.getPlayer(elected) : null;
        broadcast(PREFIX + "§6§l♛ " + (mp != null ? mp.getName() : "?") + " §7est élu §6§lMaire du Village§7 !");
        broadcastSound(Sound.LEVEL_UP, 0.9f, 1.2f);
        beginDebate();
    }

    private void beginDebate() {
        phase = Phase.DAY_DEBATE;
        phaseTimer = soloTest ? 15 : 45;
        broadcast(PREFIX + "§e§lDébat du Village §7(" + phaseTimer + "s) — Discutez et observez le village !");
        if (soloTest) {
            broadcast(PREFIX + "§7(Mode Test Solo : tape §e/lg start §7pour passer directement au vote)");
        }
    }

    private void beginDayVote() {
        phase = Phase.DAY_VOTE;
        phaseTimer = 30;
        votes.clear();
        // Ramener tout le monde en cercle pour le conseil
        for (UUID u : alive) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline()) {
                Location seat = playerSeats.get(u);
                if (seat != null) p.teleport(seat);
                sendTitle(p, "§c§lVOTE DU VILLAGE", "§7Choisis qui éliminer (30s)", 5, 45, 10);
                openActionGui(p);
            }
        }
        broadcast("§8§m========================================");
        broadcast(PREFIX + "§c§l⚖ VOTE DU VILLAGE §7(30s)");
        broadcast("§7Clique sur un joueur dans le menu, fais clic droit sur lui ou §e/lg vote <pseudo>§7 !");
        broadcast("§8§m========================================");
    }

    private void finishDayVote() {
        for (UUID u : alive) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) p.closeInventory();
        }
        UUID victim = resolveMajority(votes, true);
        if (victim == null) {
            broadcast(PREFIX + "§7Le village n'a pas réussi à se mettre d'accord. §ePersonne n'est éliminé !");
            beginNight();
            return;
        }

        // Victoire immédiate de l'Ange au Jour 1 !
        if (dayNumber == 1 && roles.get(victim) == Role.ANGE) {
            Player ap = Bukkit.getPlayer(victim);
            broadcast("§8§m========================================");
            broadcast(PREFIX + "§f§l✦ VICTOIRE DE L'ANGE (" + (ap != null ? ap.getName() : "?") + ") ! ✦");
            broadcast("§7Le village a éliminé l'Ange dès le 1er jour !");
            broadcast("§8§m========================================");
            endGame("§f§lL'ANGE GAGNE !");
            return;
        }

        eliminatePlayer(victim, "exécuté par le vote du village", Phase.DAY_VOTE);
        if (pendingHunter != null) return;
        if (!soloTest && checkVictory()) return;
        beginNight();
    }

    private UUID resolveMajority(Map<UUID, UUID> ballot, boolean useMayorWeight) {
        if (ballot.isEmpty()) return null;
        Map<UUID, Integer> counts = new HashMap<>();
        for (Map.Entry<UUID, UUID> e : ballot.entrySet()) {
            UUID voter = e.getKey();
            UUID target = e.getValue();
            if (target == null || !alive.contains(target)) continue;
            int w = (useMayorWeight && voter.equals(mayorId)) ? 2 : 1;
            counts.put(target, counts.getOrDefault(target, 0) + w);
        }
        if (counts.isEmpty()) return null;
        int max = 0;
        List<UUID> best = new ArrayList<>();
        for (Map.Entry<UUID, Integer> e : counts.entrySet()) {
            if (e.getValue() > max) {
                max = e.getValue();
                best.clear();
                best.add(e.getKey());
            } else if (e.getValue() == max) {
                best.add(e.getKey());
            }
        }
        if (best.size() == 1) return best.get(0);
        // Égalité : le Maire tranche s'il a voté pour l'un des ex-aequo
        if (useMayorWeight && mayorId != null) {
            UUID mv = ballot.get(mayorId);
            if (mv != null && best.contains(mv)) return mv;
        }
        return null;
    }

    // ==================== VÉRIFICATION DE VICTOIRE ====================

    private boolean checkVictory() {
        if (alive.isEmpty()) {
            endGame("§7ÉGALITÉ — TOUT LE MONDE EST MORT");
            return true;
        }
        // Victoire du Couple (si amoureux de camps opposés et derniers survivants)
        if (lover1 != null && lover2 != null && alive.size() == 2 && alive.contains(lover1) && alive.contains(lover2)) {
            Role r1 = roles.get(lover1);
            Role r2 = roles.get(lover2);
            if (r1.camp != r2.camp) {
                endGame("§d§l❤ VICTOIRE DES AMOUREUX !");
                return true;
            }
        }
        int wolves = 0;
        int nonWolves = 0;
        boolean whiteWolfOnly = (alive.size() == 1 && roles.get(alive.iterator().next()) == Role.LOUP_BLANC);
        if (whiteWolfOnly) {
            endGame("§4§lVICTOIRE DU LOUP-GAROU BLANC !");
            return true;
        }
        for (UUID u : alive) {
            if (roles.get(u).isWolf()) wolves++;
            else nonWolves++;
        }
        if (wolves == 0) {
            endGame("§a§lVICTOIRE DU VILLAGE !");
            return true;
        }
        if (nonWolves == 0) {
            endGame("§c§lVICTOIRE DES LOUPS-GAROUS !");
            return true;
        }
        return false;
    }

    private void endGame(String banner) {
        phase = Phase.ENDING;
        phaseTimer = 10;
        World w = ensureWorld();
        w.setTime(6000L);
        broadcast("§8§m========================================");
        broadcast(PREFIX + banner);
        broadcast("§7Révélation de tous les rôles :");
        for (UUID u : participants) {
            Player p = Bukkit.getPlayer(u);
            Role r = roles.get(u);
            String st = alive.contains(u) ? "§a(Vivant)" : "§c(Mort)";
            broadcast("  §8• §f" + (p != null ? p.getName() : "?") + " §7→ " + (r != null ? r.colored() : "?") + " " + st);
            if (p != null && p.isOnline()) {
                setSleeping(p, false);
                sendTitle(p, banner, "§7Retour au village dans 10s...", 10, 80, 20);
                playSoundSafe(p, Sound.LEVEL_UP, 1.0f, 1.0f);
            }
        }
        broadcast("§8§m========================================");
    }

    private void resetToWaiting() {
        if (mainTask != null) {
            mainTask.cancel();
            mainTask = null;
        }
        phase = Phase.WAITING;
        soloTest = false;
        dayNumber = 0;
        mayorId = null;
        lover1 = null;
        lover2 = null;
        pendingHunter = null;
        alive.clear();
        roles.clear();
        votes.clear();
        playerSeats.clear();

        World w = ensureWorld();
        w.setTime(6000L);
        Location waitLoc = getWaitingLocation();
        for (UUID u : new ArrayList<>(participants)) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline()) {
                WorldUtils.clearPlayer(p);
                p.setGameMode(GameMode.ADVENTURE);
                for (Player other : Bukkit.getOnlinePlayers()) {
                    other.showPlayer(p);
                    p.showPlayer(other);
                }
                p.teleport(waitLoc);
                giveWaitingHotbar(p);
            }
        }
        updateAllScoreboards();
    }

    // ==================== GUIs D'ACTION & VOTES ====================

    public void openActionGui(Player p) {
        if (!isInGame(p)) return;
        UUID uid = p.getUniqueId();
        Role r = roles.get(uid);

        if (phase == Phase.WAITING) {
            openRolesGui(p);
            return;
        }

        // Chasseur (même mort, il doit tirer !)
        if (phase == Phase.HUNTER_SHOT && uid.equals(pendingHunter)) {
            openTargetGui(p, GUI_ACTION, "§6Abattre ce joueur", false, false);
            return;
        }

        if (!alive.contains(uid)) {
            p.sendMessage(PREFIX + "§7Tu es spectateur.");
            return;
        }

        if (phase == Phase.NIGHT_CUPIDON && r == Role.CUPIDON) {
            openTargetGui(p, GUI_ACTION, cupidonFirst == null ? "§dChoisir 1er amoureux" : "§dChoisir 2e amoureux", true, false);
        } else if (phase == Phase.NIGHT_VOLEUR && r == Role.VOLEUR) {
            openThiefGui(p);
        } else if (phase == Phase.NIGHT_SALVATEUR && r == Role.SALVATEUR) {
            openTargetGui(p, GUI_ACTION, "§bProtéger cette nuit", true, false);
        } else if (phase == Phase.NIGHT_VOYANTE && r == Role.VOYANTE) {
            openTargetGui(p, GUI_ACTION, "§dSonder le rôle", false, false);
        } else if (phase == Phase.NIGHT_LOUPS && r != null && r.isWolf()) {
            openTargetGui(p, GUI_ACTION, "§cDévorer cette nuit", false, !soloTest);
        } else if (phase == Phase.NIGHT_LOUP_BLANC && r == Role.LOUP_BLANC) {
            openWhiteWolfGui(p);
        } else if (phase == Phase.NIGHT_SORCIERE && r == Role.SORCIERE) {
            openWitchGui(p);
        } else if (phase == Phase.MAYOR_VOTE) {
            openTargetGui(p, GUI_ACTION, "§6Voter pour le Maire", true, false);
        } else if (phase == Phase.DAY_VOTE) {
            openTargetGui(p, GUI_ACTION, "§cVoter pour éliminer", soloTest, false);
        } else {
            p.sendMessage(PREFIX + "§7Aucune action disponible pour le moment.");
        }
    }

    private void openTargetGui(Player viewer, String title, String loreLine, boolean includeSelf, boolean excludeWolves) {
        Inventory inv = Bukkit.createInventory(null, 27, title);
        int slot = 0;
        for (UUID u : alive) {
            if (!includeSelf && u.equals(viewer.getUniqueId())) continue;
            if (excludeWolves && roles.get(u) != null && roles.get(u).isWolf()) continue;
            if (phase == Phase.NIGHT_SALVATEUR && u.equals(lastSalvateurTarget) && alive.size() > 1) continue;
            Player tp = Bukkit.getPlayer(u);
            if (tp == null) continue;
            ItemStack skull = new ItemStack(Material.SKULL_ITEM, 1, (short) 3);
            SkullMeta sm = (SkullMeta) skull.getItemMeta();
            sm.setOwner(tp.getName());
            sm.setDisplayName("§f§l" + tp.getName());
            sm.setLore(Arrays.asList(loreLine, "§7Clic pour confirmer"));
            skull.setItemMeta(sm);
            inv.setItem(slot++, skull);
            if (slot >= 26) break;
        }
        inv.setItem(26, WorldUtils.item(Material.GOLD_NUGGET, "§7Passer / Ne rien faire"));
        viewer.openInventory(inv);
    }

    private void openThiefGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_VOLEUR);
        for (int i = 0; i < thiefCards.size() && i < 2; i++) {
            Role r = thiefCards.get(i);
            inv.setItem(11 + i * 4, WorldUtils.item(r.cardMat, r.colored(),
                    "§7Camp : " + r.camp.display, "§f" + r.desc, "", "§aClic pour choisir cette carte"));
        }
        inv.setItem(22, WorldUtils.item(Material.GOLD_NUGGET, "§7Garder Simple Villageois"));
        p.openInventory(inv);
    }

    private void openWhiteWolfGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_ACTION);
        int slot = 0;
        for (UUID u : alive) {
            if (u.equals(p.getUniqueId())) continue;
            if (roles.get(u) != Role.LOUP_GAROU) continue;
            Player tp = Bukkit.getPlayer(u);
            if (tp == null) continue;
            ItemStack skull = new ItemStack(Material.SKULL_ITEM, 1, (short) 3);
            SkullMeta sm = (SkullMeta) skull.getItemMeta();
            sm.setOwner(tp.getName());
            sm.setDisplayName("§c§l" + tp.getName());
            sm.setLore(Arrays.asList("§4Éliminer ce Loup-Garou", "§7Clic pour dévorer"));
            skull.setItemMeta(sm);
            inv.setItem(slot++, skull);
        }
        inv.setItem(26, WorldUtils.item(Material.GOLD_NUGGET, "§7Épargner la meute cette nuit"));
        p.openInventory(inv);
    }

    private void openWitchGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_SORCIERE);
        String victimName = "Personne";
        if (wolfVictim != null) {
            Player vp = Bukkit.getPlayer(wolfVictim);
            if (vp != null) victimName = vp.getName();
        }
        inv.setItem(11, WorldUtils.item(Material.PRISMARINE_CRYSTALS,
                witchHasHeal ? "§b§lPotion de Vie" : "§8§mPotion de Vie (utilisée)",
                "§7Victime des loups : §c" + victimName,
                witchHasHeal && wolfVictim != null ? "§aClic pour sauver " + victimName : "§7Indisponible cette nuit"));
        inv.setItem(15, WorldUtils.item(Material.PRISMARINE_SHARD,
                witchHasPoison ? "§5§lPotion de Mort" : "§8§mPotion de Mort (utilisée)",
                witchHasPoison ? "§dClic pour choisir une victime" : "§7Déjà utilisée"));
        inv.setItem(22, WorldUtils.item(Material.GOLD_NUGGET, "§7Ne rien faire / Passer"));
        p.openInventory(inv);
    }

    public void handleVote(Player p, String targetName) {
        if (!isInGame(p) || !alive.contains(p.getUniqueId())) return;
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null || !alive.contains(target.getUniqueId())) {
            p.sendMessage(PREFIX + "§cJoueur introuvable ou déjà éliminé.");
            return;
        }
        applyTargetSelection(p, target);
    }

    private void applyTargetSelection(Player actor, Player target) {
        UUID uid = actor.getUniqueId();
        UUID tid = target.getUniqueId();
        Role r = roles.get(uid);

        switch (phase) {
            case NIGHT_CUPIDON:
                if (r != Role.CUPIDON) return;
                if (cupidonFirst == null) {
                    cupidonFirst = tid;
                    actor.sendMessage(PREFIX + "§d1er amoureux : §f" + target.getName() + "§d. Choisis le 2e !");
                    openActionGui(actor);
                } else if (!cupidonFirst.equals(tid)) {
                    linkLovers(cupidonFirst, tid);
                    actor.closeInventory();
                    actor.sendMessage(PREFIX + "§dCouple formé ! Fin de ton tour.");
                    phaseActed = true;
                    phaseTimer = 1;
                }
                break;

            case NIGHT_SALVATEUR:
                if (r != Role.SALVATEUR) return;
                currentProtected = tid;
                lastSalvateurTarget = tid;
                actor.closeInventory();
                actor.sendMessage(PREFIX + "§bTu protèges §f" + target.getName() + " §bcette nuit !");
                phaseActed = true;
                phaseTimer = 1;
                break;

            case NIGHT_VOYANTE:
                if (r != Role.VOYANTE) return;
                Role revealed = roles.getOrDefault(tid, Role.VILLAGEOIS);
                actor.closeInventory();
                actor.sendMessage(PREFIX + "§d✦ Vision : §f§l" + target.getName() + " §7est " + revealed.colored() + " §8(" + revealed.camp.display + "§8) !");
                playSoundSafe(actor, Sound.LEVEL_UP, 0.9f, 1.4f);
                phaseActed = true;
                phaseTimer = 1;
                break;

            case NIGHT_LOUPS:
                if (r == null || !r.isWolf()) return;
                votes.put(uid, tid);
                actor.closeInventory();
                broadcastWolves("§4[Loups] §c" + actor.getName() + " §7vote pour dévorer §f" + target.getName());
                if (votes.size() >= countAliveWolves()) {
                    phaseTimer = 1;
                }
                break;

            case NIGHT_LOUP_BLANC:
                if (r != Role.LOUP_BLANC) return;
                whiteWolfVictim = tid;
                actor.closeInventory();
                actor.sendMessage(PREFIX + "§4Tu dévoreras §f" + target.getName() + " §4cette nuit !");
                phaseActed = true;
                phaseTimer = 1;
                break;

            case NIGHT_SORCIERE:
                if (r != Role.SORCIERE || !witchHasPoison) return;
                witchHasPoison = false;
                witchPoisonVictim = tid;
                actor.closeInventory();
                actor.sendMessage(PREFIX + "§5Tu as empoisonné §f" + target.getName() + "§5 !");
                phaseActed = true;
                phaseTimer = 1;
                break;

            case HUNTER_SHOT:
                if (!uid.equals(pendingHunter)) return;
                actor.closeInventory();
                pendingHunter = null;
                broadcastSound(Sound.EXPLODE, 1.0f, 1.0f);
                broadcast(PREFIX + "§6§lBOOM ! §eLe Chasseur abat §f§l" + target.getName() + " §eavant de mourir !");
                eliminatePlayer(tid, "abattu par le Chasseur", afterHunterPhase);
                if (pendingHunter == null) {
                    if (!soloTest && checkVictory()) return;
                    resumeAfterHunter();
                }
                break;

            case MAYOR_VOTE:
                votes.put(uid, tid);
                actor.closeInventory();
                broadcast(PREFIX + "§6" + actor.getName() + " §7vote pour élire §e" + target.getName() + " §7Maire.");
                if (votes.size() >= alive.size()) phaseTimer = 1;
                break;

            case DAY_VOTE:
                votes.put(uid, tid);
                actor.closeInventory();
                String mult = uid.equals(mayorId) ? " §6(x2 Maire)" : "";
                broadcast(PREFIX + "§e" + actor.getName() + " §7vote contre §c" + target.getName() + mult + "§7.");
                if (votes.size() >= alive.size()) phaseTimer = 1;
                break;

            default:
                break;
        }
    }

    // ==================== LISTENERS ====================

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player p = (Player) e.getWhoClicked();
        if (!isInGame(p)) return;

        String title = e.getView().getTitle();
        if (title == null) return;

        if (title.equals(GUI_ROLES)) {
            e.setCancelled(true);
            ItemStack clicked = e.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR || !clicked.hasItemMeta()) return;
            Material mat = clicked.getType();

            if (mat == Material.EMERALD) {
                p.closeInventory();
                startGame(p);
                return;
            }
            if (mat == Material.WOOD_DOOR) { applyPresetClassic(); openRolesGui(p); return; }
            if (mat == Material.GOLD_HELMET) { applyPresetSqueezie(); openRolesGui(p); return; }
            if (mat == Material.TNT) { applyPresetChaos(); openRolesGui(p); return; }
            if (mat == Material.ANVIL) { autoAdjustRolesToPlayers(); openRolesGui(p); return; }

            // Vérifier si c'est une carte de rôle
            for (Role r : Role.values()) {
                if (r.cardMat == mat) {
                    int cur = roleConfig.getOrDefault(r, 0);
                    if (e.getClick() == ClickType.RIGHT || e.getClick() == ClickType.SHIFT_RIGHT) {
                        roleConfig.put(r, Math.max(0, cur - 1));
                    } else {
                        roleConfig.put(r, Math.min(8, cur + 1));
                    }
                    playSoundSafe(p, Sound.CLICK, 0.8f, 1.2f);
                    openRolesGui(p);
                    return;
                }
            }
            return;
        }

        if (title.equals(GUI_VOLEUR)) {
            e.setCancelled(true);
            ItemStack clicked = e.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;
            if (clicked.getType() == Material.GOLD_NUGGET) {
                roles.put(p.getUniqueId(), Role.VILLAGEOIS);
                giveInGameHotbar(p, Role.VILLAGEOIS);
                p.closeInventory();
                p.sendMessage(PREFIX + "§7Tu restes " + Role.VILLAGEOIS.colored() + "§7.");
                phaseActed = true;
                phaseTimer = 1;
                return;
            }
            for (Role r : thiefCards) {
                if (r.cardMat == clicked.getType()) {
                    roles.put(p.getUniqueId(), r);
                    giveInGameHotbar(p, r);
                    p.closeInventory();
                    sendRoleReveal(p, r);
                    phaseActed = true;
                    phaseTimer = 1;
                    return;
                }
            }
            return;
        }

        if (title.equals(GUI_SORCIERE)) {
            e.setCancelled(true);
            ItemStack clicked = e.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;
            if (clicked.getType() == Material.PRISMARINE_CRYSTALS && witchHasHeal && wolfVictim != null) {
                witchHasHeal = false;
                witchSavedVictim = true;
                p.closeInventory();
                Player vp = Bukkit.getPlayer(wolfVictim);
                p.sendMessage(PREFIX + "§bTu as sauvé §f" + (vp != null ? vp.getName() : "la victime") + " §bavec ta Potion de Vie !");
                playSoundSafe(p, Sound.DRINK, 0.9f, 1.2f);
                phaseActed = true;
                phaseTimer = 1;
            } else if (clicked.getType() == Material.PRISMARINE_SHARD && witchHasPoison) {
                openTargetGui(p, GUI_ACTION, "§5Empoisonner ce joueur", false, false);
            } else if (clicked.getType() == Material.GOLD_NUGGET) {
                p.closeInventory();
                phaseActed = true;
                phaseTimer = 1;
            }
            return;
        }

        if (title.equals(GUI_ACTION)) {
            e.setCancelled(true);
            ItemStack clicked = e.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR || !clicked.hasItemMeta()) return;
            if (clicked.getType() == Material.GOLD_NUGGET) {
                p.closeInventory();
                if (phase == Phase.NIGHT_LOUP_BLANC || phase == Phase.NIGHT_SORCIERE || phase == Phase.NIGHT_SALVATEUR || phase == Phase.NIGHT_VOYANTE) {
                    phaseActed = true;
                    phaseTimer = 1;
                }
                return;
            }
            if (clicked.getType() == Material.SKULL_ITEM && clicked.getItemMeta() instanceof SkullMeta) {
                String owner = ((SkullMeta) clicked.getItemMeta()).getOwner();
                if (owner != null) {
                    Player target = Bukkit.getPlayerExact(owner);
                    if (target != null && alive.contains(target.getUniqueId())) {
                        applyTargetSelection(p, target);
                    }
                }
            }
            return;
        }

        // Empêcher de déplacer les items de la hotbar dans l'inventaire joueur
        if (p.getGameMode() != GameMode.CREATIVE) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!isInGame(p)) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        if (it == null || it.getType() == Material.AIR) return;

        Material m = it.getType();
        if (m == Material.BED) {
            e.setCancelled(true);
            leave(p, true);
        } else if (phase == Phase.WAITING) {
            if (m == Material.BOOK) { e.setCancelled(true); openRolesGui(p); }
            else if (m == Material.PAPER) { e.setCancelled(true); showCompositionChat(p); }
            else if (m == Material.EMERALD) { e.setCancelled(true); startGame(p); }
            else if (m == Material.NETHER_STAR) { e.setCancelled(true); sendResourcePack(p); }
        } else if (m == Material.SUGAR) {
            e.setCancelled(true);
            openActionGui(p);
        }
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        if (!isInGame(p)) return;
        Entity ent = e.getRightClicked();
        if (!(ent instanceof Player)) return;
        Player target = (Player) ent;
        if (!isInGame(target) || !alive.contains(target.getUniqueId())) return;
        if (phase == Phase.DAY_VOTE || phase == Phase.MAYOR_VOTE) {
            e.setCancelled(true);
            applyTargetSelection(p, target);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!isInGame(p) || p.getGameMode() == GameMode.CREATIVE) return;
        if (!alive.contains(p.getUniqueId())) return;

        // Pendant la nuit et le vote, les joueurs vivants restent sur leur dalle (façon Shytoos / Squeezie)
        boolean seatLocked = (phase == Phase.STARTING
                || phase == Phase.NIGHT_CUPIDON
                || phase == Phase.NIGHT_VOLEUR
                || phase == Phase.NIGHT_SALVATEUR
                || phase == Phase.NIGHT_VOYANTE
                || phase == Phase.NIGHT_LOUPS
                || phase == Phase.NIGHT_LOUP_BLANC
                || phase == Phase.NIGHT_SORCIERE
                || phase == Phase.DAY_VOTE
                || phase == Phase.MAYOR_VOTE);

        if (seatLocked) {
            Location seat = playerSeats.get(p.getUniqueId());
            if (seat != null && e.getTo() != null) {
                if (Math.abs(e.getTo().getX() - seat.getX()) > 0.65 || Math.abs(e.getTo().getZ() - seat.getZ()) > 0.65) {
                    Location back = seat.clone();
                    back.setYaw(e.getTo().getYaw());
                    back.setPitch(e.getTo().getPitch());
                    e.setTo(back);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        if (!isInGame(p)) return;
        if (phase == Phase.WAITING || phase == Phase.ENDING) return;

        UUID uid = p.getUniqueId();
        // Spectateurs ne peuvent parler qu'entre spectateurs
        if (!alive.contains(uid)) {
            e.setCancelled(true);
            String msg = "§8[Spectateur] §7" + p.getName() + " : " + e.getMessage();
            for (UUID u : participants) {
                if (!alive.contains(u)) {
                    Player sp = Bukkit.getPlayer(u);
                    if (sp != null) sp.sendMessage(msg);
                }
            }
            return;
        }

        // Chat privé des Loups-Garous pendant leur tour la nuit
        if (phase == Phase.NIGHT_LOUPS) {
            Role r = roles.get(uid);
            e.setCancelled(true);
            if (r != null && r.isWolf()) {
                broadcastWolves("§4[Loups] §c" + p.getName() + " §7: §f" + e.getMessage());
            } else {
                p.sendMessage(PREFIX + "§7Chut ! Le village dort...");
            }
        }
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (e.getPlayer().getWorld().getName().equalsIgnoreCase(WORLD_NAME) && e.getPlayer().getGameMode() != GameMode.CREATIVE) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (e.getPlayer().getWorld().getName().equalsIgnoreCase(WORLD_NAME) && e.getPlayer().getGameMode() != GameMode.CREATIVE) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player && e.getEntity().getWorld().getName().equalsIgnoreCase(WORLD_NAME)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player && e.getEntity().getWorld().getName().equalsIgnoreCase(WORLD_NAME)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isInGame(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (isInGame(e.getPlayer())) leave(e.getPlayer(), false);
    }

    // ==================== UTILITAIRES ====================

    private void setSleeping(Player p, boolean sleep) {
        if (sleep) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 20 * 600, 1, false, false), true);
            p.removePotionEffect(PotionEffectType.NIGHT_VISION);
        } else {
            p.removePotionEffect(PotionEffectType.BLINDNESS);
            if (isNightPhase()) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 20 * 600, 0, false, false), true);
            } else {
                p.removePotionEffect(PotionEffectType.NIGHT_VISION);
            }
        }
    }

    private boolean isNightPhase() {
        return phase == Phase.NIGHT_CUPIDON || phase == Phase.NIGHT_VOLEUR || phase == Phase.NIGHT_SALVATEUR
                || phase == Phase.NIGHT_VOYANTE || phase == Phase.NIGHT_LOUPS
                || phase == Phase.NIGHT_LOUP_BLANC || phase == Phase.NIGHT_SORCIERE;
    }

    private boolean hasAliveRole(Role role) {
        for (UUID u : alive) if (roles.get(u) == role) return true;
        return false;
    }

    private boolean hasAliveWolf() {
        for (UUID u : alive) if (roles.get(u) != null && roles.get(u).isWolf()) return true;
        return false;
    }

    private int countAliveWolves() {
        int c = 0;
        for (UUID u : alive) if (roles.get(u) != null && roles.get(u).isWolf()) c++;
        return c;
    }

    private void broadcast(String msg) {
        for (UUID u : participants) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline()) p.sendMessage(msg);
        }
    }

    private void broadcastWolves(String msg) {
        for (UUID u : alive) {
            if (roles.get(u) != null && roles.get(u).isWolf()) {
                Player p = Bukkit.getPlayer(u);
                if (p != null && p.isOnline()) p.sendMessage(msg);
            }
        }
    }

    private void broadcastSound(Sound s, float vol, float pitch) {
        for (UUID u : participants) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline()) playSoundSafe(p, s, vol, pitch);
        }
    }

    private void playSoundSafe(Player p, Sound s, float vol, float pitch) {
        try { p.playSound(p.getLocation(), s, vol, pitch); } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private void sendTitle(Player p, String title, String subtitle, int in, int stay, int out) {
        try {
            p.sendTitle(title, subtitle);
        } catch (Throwable ignored) {
            p.sendMessage(title + " §8— " + subtitle);
        }
    }

    private String phaseLabel() {
        switch (phase) {
            case WAITING: return "§eEn attente";
            case STARTING: return "§6Démarrage";
            case NIGHT_CUPIDON: return "§d☾ Cupidon";
            case NIGHT_VOLEUR: return "§f☾ Voleur";
            case NIGHT_SALVATEUR: return "§b☾ Salvateur";
            case NIGHT_VOYANTE: return "§d☾ Voyante";
            case NIGHT_LOUPS: return "§c☾ Loups-Garous";
            case NIGHT_LOUP_BLANC: return "§4☾ Loup Blanc";
            case NIGHT_SORCIERE: return "§5☾ Sorcière";
            case DAWN: return "§6☀ Lever du jour";
            case HUNTER_SHOT: return "§6Tir du Chasseur";
            case MAYOR_VOTE: return "§6♛ Vote Maire";
            case DAY_DEBATE: return "§e☀ Débat";
            case DAY_VOTE: return "§c⚖ Vote Village";
            case ENDING: return "§aFin de partie";
            default: return "§7...";
        }
    }

    private void updateAllScoreboards() {
        String mayorName = "Aucun";
        if (mayorId != null) {
            Player mp = Bukkit.getPlayer(mayorId);
            if (mp != null) mayorName = mp.getName();
        }
        for (UUID u : participants) {
            Player p = Bukkit.getPlayer(u);
            if (p == null || !p.isOnline()) continue;
            List<String> lines = new ArrayList<>();
            lines.add("§8§m------------------");
            if (phase == Phase.WAITING) {
                lines.add("§7Joueurs : §a" + participants.size() + "§7/" + SEAT_COORDS.length);
                lines.add("§7Rôles config : §e" + totalConfiguredRoles());
                lines.add(" ");
                lines.add("§d/lg roles §7pour config");
                lines.add("§a/lg start §7pour lancer");
            } else {
                Role r = roles.get(u);
                lines.add("§7Phase : " + phaseLabel());
                lines.add("§7Temps : §e" + Math.max(0, phaseTimer) + "s");
                lines.add("§7Jour : §f" + dayNumber);
                lines.add("§7Vivants : §a" + alive.size() + "§7/" + participants.size());
                lines.add("§7Maire : §6" + mayorName);
                lines.add(" ");
                lines.add("§7Rôle : " + (r != null ? r.colored() : "§7?"));
            }
            lines.add("§8§m------------------ ");
            lines.add("§eKubePlaza");
            WorldUtils.setScoreboard(p, "§4§lLOUP-GAROU", lines);
        }
    }
}
