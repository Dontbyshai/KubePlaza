package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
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
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

public class DuelsManager implements Listener {

    public static final String WORLD_NAME = "duels";
    private static final String GUI_TITLE = "§c§lDuels 1v1 / 2v2 §8— §7Kits";
    private static final int BASE_Y = 80;

    public enum Kit {
        CLASSIC("Classic", Material.IRON_SWORD),
        NODEBUFF("NoDebuff", Material.POTION),
        SUMO("Sumo", Material.SLIME_BALL),
        UHC("UHC", Material.GOLDEN_APPLE),
        SOUP("Soup", Material.MUSHROOM_SOUP);

        public final String label;
        public final Material icon;
        Kit(String label, Material icon) { this.label = label; this.icon = icon; }

        public static Kit parse(String s) {
            for (Kit k : values()) {
                if (k.name().equalsIgnoreCase(s) || k.label.equalsIgnoreCase(s)) return k;
            }
            return CLASSIC;
        }
    }

    private final ShaiMinigamesPlugin plugin;
    private World world;

    private final Map<Kit, List<UUID>> queue1v1 = new EnumMap<>(Kit.class);
    private final Map<Kit, List<UUID>> queue2v2 = new EnumMap<>(Kit.class);
    private final Map<UUID, UUID> pendingChallenge = new HashMap<>(); // target -> challenger
    private final Map<UUID, Kit> pendingKit = new HashMap<>();

    private boolean matchRunning = false;
    private Kit activeKit = Kit.CLASSIC;
    private final Set<UUID> teamA = new LinkedHashSet<>();
    private final Set<UUID> teamB = new LinkedHashSet<>();
    private final Set<UUID> aliveA = new LinkedHashSet<>();
    private final Set<UUID> aliveB = new LinkedHashSet<>();
    private final Set<UUID> warmupPlayers = new LinkedHashSet<>();
    private final Map<Location, WorldUtils.BlockSnapshot> modifiedBlocks = new LinkedHashMap<>();

    public DuelsManager(ShaiMinigamesPlugin plugin) {
        this.plugin = plugin;
        for (Kit k : Kit.values()) {
            queue1v1.put(k, new ArrayList<>());
            queue2v2.put(k, new ArrayList<>());
        }
        this.world = WorldUtils.getOrCreateVoidWorld(WORLD_NAME, () -> buildArenas(Bukkit.getWorld(WORLD_NAME)));
        if (world.getBlockAt(0, BASE_Y, 0).getType() == Material.AIR) {
            buildArenas(world);
            world.save();
        }
    }

    private void buildArenas(World w) {
        if (w == null) return;
        // 1. Main PvP Arena at (0, 80, 0), 31x31
        for (int x = -15; x <= 15; x++) {
            for (int z = -15; z <= 15; z++) {
                boolean border = Math.abs(x) == 15 || Math.abs(z) == 15;
                if (border) {
                    for (int y = 0; y <= 8; y++) {
                        Material mat = (y == 0 || y == 8) ? Material.QUARTZ_BLOCK : (y == 4 ? Material.SEA_LANTERN : Material.STAINED_GLASS);
                        int data = mat == Material.STAINED_GLASS ? 7 : 0;
                        WorldUtils.setBlock(w, x, BASE_Y + y, z, mat, data);
                    }
                } else {
                    Material floor = ((x + z) & 1) == 0 ? Material.SMOOTH_BRICK : Material.STONE;
                    int data = floor == Material.STONE ? 6 : 0; // polished andesite
                    if (Math.abs(x) <= 1 && Math.abs(z) <= 1) {
                        floor = Material.QUARTZ_BLOCK;
                        data = 0;
                    }
                    WorldUtils.setBlock(w, x, BASE_Y, z, floor, data);
                    WorldUtils.setBlock(w, x, BASE_Y - 1, z, Material.BEDROCK, 0);
                }
            }
        }
        // 2. Sumo Circular Platform at (100, 80, 0), radius 7
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d <= 7.2) {
                    Material mat = d >= 6.0 ? Material.STAINED_CLAY : (d <= 1.5 ? Material.QUARTZ_BLOCK : Material.SANDSTONE);
                    int data = mat == Material.STAINED_CLAY ? 14 : 0;
                    WorldUtils.setBlock(w, 100 + dx, BASE_Y, dz, mat, data);
                    WorldUtils.setBlock(w, 100 + dx, BASE_Y - 1, dz, Material.STONE, 0);
                }
            }
        }
    }

    public boolean isInGame(Player p) {
        UUID id = p.getUniqueId();
        return teamA.contains(id) || teamB.contains(id) || warmupPlayers.contains(id) || isInQueue(id);
    }

    private boolean isInQueue(UUID id) {
        for (List<UUID> q : queue1v1.values()) if (q.contains(id)) return true;
        for (List<UUID> q : queue2v2.values()) if (q.contains(id)) return true;
        return false;
    }

    public void openGui(Player p) {
        Inventory inv = Bukkit.createInventory(null, 36, GUI_TITLE);
        ItemStack glass = WorldUtils.item(Material.STAINED_GLASS_PANE, 1, (short) 7, " ");
        for (int i = 0; i < 36; i++) inv.setItem(i, glass);

        // Row 2: 1v1 kits
        inv.setItem(10, WorldUtils.item(Material.IRON_SWORD, "§c§lClassic §7(1v1)", "§7Épée fer, arc, canne, briquet", "§7File : §e" + queue1v1.get(Kit.CLASSIC).size(), "", "§e▸ Clic gauche : File 1v1", "§b▸ Clic droit : Échauffement solo"));
        inv.setItem(11, WorldUtils.item(Material.POTION, 1, (short) 16421, "§d§lNoDebuff §7(1v1)", "§7Diamant P1, Speed II, Potions soin", "§7File : §e" + queue1v1.get(Kit.NODEBUFF).size(), "", "§e▸ Clic gauche : File 1v1", "§b▸ Clic droit : Échauffement solo"));
        inv.setItem(12, WorldUtils.item(Material.SLIME_BALL, "§a§lSumo §7(1v1)", "§7Plateforme circulaire, pousse dans le vide", "§7File : §e" + queue1v1.get(Kit.SUMO).size(), "", "§e▸ Clic gauche : File 1v1", "§b▸ Clic droit : Échauffement solo"));
        inv.setItem(13, WorldUtils.item(Material.GOLDEN_APPLE, "§6§lUHC §7(1v1)", "§7Diamant, blocs, eau/lave, pommes d'or", "§7File : §e" + queue1v1.get(Kit.UHC).size(), "", "§e▸ Clic gauche : File 1v1", "§b▸ Clic droit : Échauffement solo"));
        inv.setItem(14, WorldUtils.item(Material.MUSHROOM_SOUP, "§e§lSoup §7(1v1)", "§7Soupes instantanées (+3.5 cœurs)", "§7File : §e" + queue1v1.get(Kit.SOUP).size(), "", "§e▸ Clic gauche : File 1v1", "§b▸ Clic droit : Échauffement solo"));

        // 2v2 / Team buttons
        inv.setItem(16, WorldUtils.item(Material.DIAMOND_SWORD, "§b§lDuels 2v2 / Équipe", "§7File 2v2 Classic (4 joueurs)", "§7File : §e" + queue2v2.get(Kit.CLASSIC).size() + "§7/4", "", "§e▸ Cliquer pour rejoindre"));
        inv.setItem(22, WorldUtils.item(Material.PAPER, "§e§lDéfier un ami", "§7Commande : §f/duel <pseudo> [kit]", "§7Accepter : §f/duel accept"));
        p.openInventory(inv);
    }

    public void joinQueue(Player p, Kit kit, boolean is2v2) {
        plugin.leaveAllExcept(p, "duels");
        removeFromQueues(p.getUniqueId());
        List<UUID> q = is2v2 ? queue2v2.get(kit) : queue1v1.get(kit);
        q.add(p.getUniqueId());
        int needed = is2v2 ? 4 : 2;
        p.sendMessage("§c[Duels] §aTu as rejoint la file §e" + kit.label + " " + (is2v2 ? "2v2" : "1v1") + " §7(§e" + q.size() + "§7/§e" + needed + "§7).");
        ChatButtons.sendBar(p, "§c§lDuels §7»",
                ChatButtons.btn("§e§l[⚔ Échauffement]", "/duel warmup " + kit.name().toLowerCase(), "§eTester l'arène en attendant"),
                ChatButtons.btn("§c§l[🚪 Quitter]", "/lobby", "§cRetourner au Lobby"));
        tryStartFromQueue(kit, is2v2);
    }

    private void tryStartFromQueue(Kit kit, boolean is2v2) {
        if (matchRunning) return;
        List<UUID> q = is2v2 ? queue2v2.get(kit) : queue1v1.get(kit);
        q.removeIf(id -> Bukkit.getPlayer(id) == null);
        int needed = is2v2 ? 4 : 2;
        if (q.size() >= needed) {
            List<Player> a = new ArrayList<>();
            List<Player> b = new ArrayList<>();
            for (int i = 0; i < needed; i++) {
                Player pl = Bukkit.getPlayer(q.remove(0));
                if (i % 2 == 0) a.add(pl);
                else b.add(pl);
            }
            startMatch(kit, a, b);
        }
    }

    public void challenge(Player challenger, Player target, Kit kit) {
        if (challenger.equals(target)) {
            challenger.sendMessage("§cTu ne peux pas te défier toi-même ! Utilise §e/duel warmup§c.");
            return;
        }
        pendingChallenge.put(target.getUniqueId(), challenger.getUniqueId());
        pendingKit.put(target.getUniqueId(), kit);
        challenger.sendMessage("§c[Duels] §aDéfi §e" + kit.label + " §aenvoyé à §f" + target.getName() + "§a !");
        target.sendMessage("§c[Duels] §e" + challenger.getName() + " §7te défie en §b" + kit.label + " §7! Tape §a/duel accept §7pour accepter.");
    }

    public void acceptChallenge(Player target) {
        UUID cid = pendingChallenge.remove(target.getUniqueId());
        Kit kit = pendingKit.remove(target.getUniqueId());
        if (cid == null || kit == null) {
            target.sendMessage("§cTu n'as aucun défi en attente.");
            return;
        }
        Player challenger = Bukkit.getPlayer(cid);
        if (challenger == null || !challenger.isOnline()) {
            target.sendMessage("§cLe joueur n'est plus connecté.");
            return;
        }
        if (matchRunning) {
            target.sendMessage("§cL'arène de duel est occupée, réessaie dans quelques instants !");
            return;
        }
        plugin.leaveAllExcept(challenger, "duels");
        plugin.leaveAllExcept(target, "duels");
        startMatch(kit, Collections.singletonList(challenger), Collections.singletonList(target));
    }

    public void startWarmup(Player p, Kit kit) {
        plugin.leaveAllExcept(p, "duels");
        removeFromQueues(p.getUniqueId());
        if (matchRunning) {
            p.sendMessage("§cUn duel est actuellement en cours dans l'arène.");
            return;
        }
        warmupPlayers.add(p.getUniqueId());
        giveKit(p, kit);
        p.setGameMode(GameMode.SURVIVAL);
        Location loc = kit == Kit.SUMO ? new Location(world, 100.5, BASE_Y + 1.2, 0.5) : new Location(world, 0.5, BASE_Y + 1.2, 0.5);
        p.teleport(loc);
        p.sendMessage("§c[Duels] §aMode échauffement §e" + kit.label + " §a! Tape §c/duel leave §aou §e/lobby §apour revenir.");
    }

    private void startMatch(Kit kit, List<Player> listA, List<Player> listB) {
        // Kick warmup players back to lobby cleanly
        for (UUID wid : new ArrayList<>(warmupPlayers)) {
            Player wp = Bukkit.getPlayer(wid);
            if (wp != null && wp.isOnline()) {
                WorldUtils.clearPlayer(wp);
                plugin.sendToLobby(wp);
            }
        }
        warmupPlayers.clear();

        matchRunning = true;
        activeKit = kit;
        teamA.clear(); teamB.clear();
        aliveA.clear(); aliveB.clear();

        Location spawnA = kit == Kit.SUMO ? new Location(world, 96.5, BASE_Y + 1.2, 0.5, -90f, 0f) : new Location(world, 0.5, BASE_Y + 1.2, -11.5, 0f, 0f);
        Location spawnB = kit == Kit.SUMO ? new Location(world, 104.5, BASE_Y + 1.2, 0.5, 90f, 0f) : new Location(world, 0.5, BASE_Y + 1.2, 11.5, 180f, 0f);

        for (Player p : listA) {
            teamA.add(p.getUniqueId()); aliveA.add(p.getUniqueId());
            giveKit(p, kit);
            p.setGameMode(GameMode.SURVIVAL);
            p.teleport(spawnA);
            p.sendMessage("§c§lDUEL " + kit.label.toUpperCase() + " §8» §aC'est parti !");
            p.playSound(p.getLocation(), Sound.NOTE_PLING, 1f, 1.5f);
        }
        for (Player p : listB) {
            teamB.add(p.getUniqueId()); aliveB.add(p.getUniqueId());
            giveKit(p, kit);
            p.setGameMode(GameMode.SURVIVAL);
            p.teleport(spawnB);
            p.sendMessage("§c§lDUEL " + kit.label.toUpperCase() + " §8» §aC'est parti !");
            p.playSound(p.getLocation(), Sound.NOTE_PLING, 1f, 1.5f);
        }
        updateScoreboards();
    }

    private void giveKit(Player p, Kit kit) {
        WorldUtils.clearPlayer(p);
        switch (kit) {
            case CLASSIC:
                p.getInventory().setArmorContents(new ItemStack[]{
                        new ItemStack(Material.IRON_BOOTS), new ItemStack(Material.IRON_LEGGINGS),
                        new ItemStack(Material.IRON_CHESTPLATE), new ItemStack(Material.IRON_HELMET)
                });
                p.getInventory().setItem(0, new ItemStack(Material.IRON_SWORD));
                p.getInventory().setItem(1, new ItemStack(Material.FISHING_ROD));
                p.getInventory().setItem(2, new ItemStack(Material.BOW));
                p.getInventory().setItem(3, new ItemStack(Material.FLINT_AND_STEEL));
                p.getInventory().setItem(8, new ItemStack(Material.ARROW, 12));
                break;
            case NODEBUFF:
                p.getInventory().setArmorContents(new ItemStack[]{
                        WorldUtils.enchant(new ItemStack(Material.DIAMOND_BOOTS), Enchantment.PROTECTION_ENVIRONMENTAL, 1),
                        WorldUtils.enchant(new ItemStack(Material.DIAMOND_LEGGINGS), Enchantment.PROTECTION_ENVIRONMENTAL, 1),
                        WorldUtils.enchant(new ItemStack(Material.DIAMOND_CHESTPLATE), Enchantment.PROTECTION_ENVIRONMENTAL, 1),
                        WorldUtils.enchant(new ItemStack(Material.DIAMOND_HELMET), Enchantment.PROTECTION_ENVIRONMENTAL, 1)
                });
                p.getInventory().setItem(0, WorldUtils.enchant(new ItemStack(Material.DIAMOND_SWORD), Enchantment.DAMAGE_ALL, 2));
                p.getInventory().setItem(1, new ItemStack(Material.ENDER_PEARL, 16));
                p.getInventory().setItem(2, new ItemStack(Material.COOKED_BEEF, 32));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 300, 1));
                ItemStack healPot = new ItemStack(Material.POTION, 1, (short) 16421);
                for (int i = 3; i < 36; i++) p.getInventory().setItem(i, healPot.clone());
                break;
            case SUMO:
                // Bare fists
                break;
            case UHC:
                p.getInventory().setArmorContents(new ItemStack[]{
                        new ItemStack(Material.DIAMOND_BOOTS), new ItemStack(Material.DIAMOND_LEGGINGS),
                        new ItemStack(Material.DIAMOND_CHESTPLATE), new ItemStack(Material.DIAMOND_HELMET)
                });
                p.getInventory().setItem(0, WorldUtils.enchant(new ItemStack(Material.DIAMOND_SWORD), Enchantment.DAMAGE_ALL, 1));
                p.getInventory().setItem(1, new ItemStack(Material.FISHING_ROD));
                p.getInventory().setItem(2, new ItemStack(Material.BOW));
                p.getInventory().setItem(3, new ItemStack(Material.GOLDEN_APPLE, 6));
                p.getInventory().setItem(4, new ItemStack(Material.WATER_BUCKET));
                p.getInventory().setItem(5, new ItemStack(Material.LAVA_BUCKET));
                p.getInventory().setItem(6, new ItemStack(Material.COBBLESTONE, 64));
                p.getInventory().setItem(7, new ItemStack(Material.DIAMOND_PICKAXE));
                p.getInventory().setItem(8, new ItemStack(Material.ARROW, 16));
                break;
            case SOUP:
                p.getInventory().setArmorContents(new ItemStack[]{
                        new ItemStack(Material.IRON_BOOTS), new ItemStack(Material.IRON_LEGGINGS),
                        new ItemStack(Material.IRON_CHESTPLATE), new ItemStack(Material.IRON_HELMET)
                });
                p.getInventory().setItem(0, new ItemStack(Material.DIAMOND_SWORD));
                for (int i = 1; i < 36; i++) p.getInventory().setItem(i, new ItemStack(Material.MUSHROOM_SOUP));
                break;
        }
    }

    private void eliminate(Player p) {
        UUID id = p.getUniqueId();
        aliveA.remove(id);
        aliveB.remove(id);
        WorldUtils.clearPlayer(p);
        p.setGameMode(GameMode.SPECTATOR);
        if (aliveA.isEmpty() || aliveB.isEmpty()) {
            boolean aWon = aliveB.isEmpty();
            String winnerNames = formatNames(aWon ? teamA : teamB);
            broadcastMatch("§6§l✦ VICTOIRE ! §e" + winnerNames + " §aremporte le duel §b" + activeKit.label + " §a!");
            Bukkit.getScheduler().runTaskLater(plugin, this::endMatch, 60L);
        }
        updateScoreboards();
    }

    private String formatNames(Set<UUID> ids) {
        List<String> names = new ArrayList<>();
        for (UUID id : ids) {
            Player pl = Bukkit.getPlayer(id);
            if (pl != null) names.add(pl.getName());
        }
        return String.join(", ", names);
    }

    @SuppressWarnings("deprecation")
    private void endMatch() {
        Set<UUID> all = new HashSet<>(teamA);
        all.addAll(teamB);
        teamA.clear(); teamB.clear();
        aliveA.clear(); aliveB.clear();
        matchRunning = false;

        for (UUID id : all) {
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
        for (Entity ent : world.getEntities()) {
            if (ent instanceof Item) ent.remove();
        }
        // Check if another queue is waiting
        for (Kit k : Kit.values()) {
            if (!matchRunning) tryStartFromQueue(k, false);
            if (!matchRunning) tryStartFromQueue(k, true);
        }
    }

    public void leave(Player p, boolean toLobby) {
        UUID id = p.getUniqueId();
        removeFromQueues(id);
        if (warmupPlayers.remove(id)) {
            WorldUtils.clearPlayer(p);
            p.setGameMode(GameMode.ADVENTURE);
            if (toLobby) plugin.sendToLobby(p);
            return;
        }
        if (teamA.contains(id) || teamB.contains(id)) {
            eliminate(p);
            if (p.isOnline() && toLobby) plugin.sendToLobby(p);
        }
    }

    private void removeFromQueues(UUID id) {
        for (List<UUID> q : queue1v1.values()) q.remove(id);
        for (List<UUID> q : queue2v2.values()) q.remove(id);
    }

    private void broadcastMatch(String msg) {
        Set<UUID> all = new HashSet<>(teamA);
        all.addAll(teamB);
        for (UUID id : all) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) p.sendMessage(msg);
        }
    }

    private void updateScoreboards() {
        Set<UUID> all = new HashSet<>(teamA);
        all.addAll(teamB);
        for (UUID id : all) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) continue;
            List<String> lines = Arrays.asList(
                    "§7§m----------------",
                    "§fKit : §e" + activeKit.label,
                    "§fÉquipe A : §a" + aliveA.size(),
                    "§fÉquipe B : §c" + aliveB.size(),
                    " ",
                    "§eKubePlaza"
            );
            WorldUtils.setScoreboard(p, "§c§lDUELS", lines);
        }
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        if (!GUI_TITLE.equals(e.getView().getTitle())) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        boolean right = e.isRightClick();
        Kit chosen = null;
        if (slot == 10) chosen = Kit.CLASSIC;
        else if (slot == 11) chosen = Kit.NODEBUFF;
        else if (slot == 12) chosen = Kit.SUMO;
        else if (slot == 13) chosen = Kit.UHC;
        else if (slot == 14) chosen = Kit.SOUP;
        if (chosen != null) {
            p.closeInventory();
            if (right) startWarmup(p, chosen);
            else joinQueue(p, chosen, false);
        } else if (slot == 16) {
            p.closeInventory();
            joinQueue(p, Kit.CLASSIC, true);
        }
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
    public void onPlace(BlockPlaceEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        if (!e.getPlayer().getWorld().getName().equals(WORLD_NAME)) return;
        modifiedBlocks.putIfAbsent(e.getBlock().getLocation(), new WorldUtils.BlockSnapshot(Material.AIR, (byte) 0));
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        if (!e.getPlayer().getWorld().getName().equals(WORLD_NAME)) return;
        if (!modifiedBlocks.containsKey(e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        Player p = (Player) e.getEntity();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        if (warmupPlayers.contains(p.getUniqueId())) { e.setCancelled(true); return; }
        if (activeKit == Kit.SUMO) {
            e.setDamage(0.0);
            return;
        }
        if (e instanceof EntityDamageByEntityEvent) {
            Entity damager = ((EntityDamageByEntityEvent) e).getDamager();
            if (damager instanceof Player) {
                UUID a = p.getUniqueId(), b = damager.getUniqueId();
                if ((teamA.contains(a) && teamA.contains(b)) || (teamB.contains(a) && teamB.contains(b))) {
                    e.setCancelled(true);
                    return;
                }
            }
        }
        if (p.getHealth() - e.getFinalDamage() <= 0) {
            e.setCancelled(true);
            eliminate(p);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD_NAME)) return;
        if (p.getLocation().getY() < BASE_Y - 5) {
            if (matchRunning && (aliveA.contains(p.getUniqueId()) || aliveB.contains(p.getUniqueId()))) {
                eliminate(p);
            } else {
                p.teleport(new Location(world, 100.5, BASE_Y + 1.2, 0.5));
            }
        }
    }

    @EventHandler
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity().getWorld().getName().equals(WORLD_NAME)) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (EditModeManager.isEditing(e.getPlayer()) && !isInGame(e.getPlayer())) return;
        if (e.getPlayer().getWorld().getName().equals(WORLD_NAME) && e.getItemDrop().getItemStack().getType() != Material.BOWL) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (isInGame(e.getPlayer())) leave(e.getPlayer(), false);
    }
}
