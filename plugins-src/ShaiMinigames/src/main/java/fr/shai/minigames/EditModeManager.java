package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Mode Edition OP (/edit ou /build) :
 * - Permet a un OP de modifier toutes les maps librement en Creatif sans aucun blocage.
 * - /edit          : active/desactive le mode edition sur place
 * - /edit list     : affiche les boutons cliquables de toutes les maps
 * - /edit <map>    : charge la map si besoin, active le mode edition et teleporte dessus
 * - /edit save     : sauvegarde le monde sur disque + synchronise les templates/backups (mineral, BedWars)
 */
public class EditModeManager implements Listener {

    private static final Set<UUID> EDIT_PLAYERS = new HashSet<>();

    private final ShaiMinigamesPlugin plugin;
    private final ArenaBounds bounds;

    private static class MapTarget {
        final String key;
        final String worldName;
        final String label;
        final boolean voidWorld;
        final double x, y, z;
        MapTarget(String key, String worldName, String label, boolean voidWorld, double x, double y, double z) {
            this.key = key; this.worldName = worldName; this.label = label;
            this.voidWorld = voidWorld; this.x = x; this.y = y; this.z = z;
        }
    }

    private final List<MapTarget> targets = Arrays.asList(
            new MapTarget("lobby",        "world",        "Lobby",          false, 0.5, 22.0, 0.5),
            new MapTarget("skywars",      "skywars",      "SkyWars Spire",  true,  0.5, 72.0, 0.5),
            new MapTarget("skywars_1v1",  "skywars_1v1",  "SkyWars 1v1",    true,  0.5, 72.0, 0.5),
            new MapTarget("bw_1v1",       "bw_1v1",       "BedWars 1v1",    true,  0.5, 82.0, 0.5),
            new MapTarget("bw_4teams",    "bw_4teams",    "BedWars 4 Eq.",  true,  0.5, 102.0, 0.5),
            new MapTarget("bridge",       "bridge",       "The Bridge",     true,  0.5, 95.0, 0.5),
            new MapTarget("dropper",      "dropper",      "The Dropper",    true,  0.5, 180.0, 0.5),
            new MapTarget("loupgarou",    "loupgarou",    "Loup-Garou",     true,  0.5, 67.0, 0.5),
            new MapTarget("mineral",      "mineral",      "Mineral Contest",false, 0.5, 90.0, 0.5),
            new MapTarget("deacoudre",    "deacoudre",    "De a coudre",    true,  0.5, 92.0, 16.5),
            new MapTarget("duels",        "duels",        "Duels",          true,  0.5, 72.0, 0.5),
            new MapTarget("pvp_ffa",      "pvp_ffa",      "PvP FFA",        true,  0.5, 72.0, 0.5),
            new MapTarget("treino_ponte", "treino_ponte", "Pont Practice",  true,  0.5, 72.0, 0.5)
    );

    public EditModeManager(ShaiMinigamesPlugin plugin, ArenaBounds bounds) {
        this.plugin = plugin;
        this.bounds = bounds;
    }

    /** Retourne true si le joueur est OP en Creatif ou en mode /edit explicite. */
    public static boolean isEditing(Player p) {
        if (p == null || !p.isOp()) return false;
        return EDIT_PLAYERS.contains(p.getUniqueId()) || p.getGameMode() == GameMode.CREATIVE;
    }

    public static boolean isExplicitEdit(Player p) {
        return p != null && EDIT_PLAYERS.contains(p.getUniqueId());
    }

    public void handleCommand(Player p, String[] args) {
        if (!p.isOp()) {
            p.sendMessage("§cCommande réservée aux administrateurs (OP).");
            return;
        }
        if (args.length == 0) {
            toggleEdit(p);
            return;
        }
        String sub = args[0].toLowerCase();
        if (sub.equals("list") || sub.equals("maps") || sub.equals("help")) {
            sendMapList(p);
            return;
        }
        if (sub.equals("save")) {
            saveCurrentWorld(p);
            return;
        }
        if (sub.equals("off") || sub.equals("exit") || sub.equals("leave")) {
            if (EDIT_PLAYERS.contains(p.getUniqueId()) || p.getGameMode() == GameMode.CREATIVE) {
                disableEdit(p);
            } else {
                p.sendMessage("§7Tu n'es pas en mode édition.");
            }
            return;
        }
        // /edit <map>
        MapTarget target = findTarget(sub);
        if (target == null) {
            p.sendMessage("§cMap inconnue : §e" + args[0]);
            sendMapList(p);
            return;
        }
        teleportToEditMap(p, target);
    }

    private MapTarget findTarget(String name) {
        for (MapTarget t : targets) {
            if (t.key.equalsIgnoreCase(name) || t.worldName.equalsIgnoreCase(name)) return t;
        }
        if (name.equalsIgnoreCase("dac")) return findTarget("deacoudre");
        if (name.equalsIgnoreCase("lg")) return findTarget("loupgarou");
        if (name.equalsIgnoreCase("sw")) return findTarget("skywars");
        if (name.equalsIgnoreCase("bw1")) return findTarget("bw_1v1");
        if (name.equalsIgnoreCase("bw4")) return findTarget("bw_4teams");
        return null;
    }

    private void toggleEdit(Player p) {
        if (EDIT_PLAYERS.contains(p.getUniqueId())) {
            disableEdit(p);
        } else {
            enableEdit(p);
        }
    }

    private void enableEdit(Player p) {
        plugin.leaveAll(p);
        EDIT_PLAYERS.add(p.getUniqueId());
        bounds.setBypass(p.getUniqueId(), true);
        bounds.clearPlayerBox(p.getUniqueId());
        p.setGameMode(GameMode.CREATIVE);
        p.setAllowFlight(true);
        p.setFlying(true);
        if ("world".equalsIgnoreCase(p.getWorld().getName())) {
            p.getInventory().clear();
        }
        p.sendMessage("§a§lMODE ÉDITION ACTIVÉ §7sur §e" + p.getWorld().getName() + " §7!");
        p.sendMessage("§7Tu peux casser, poser, voler et ouvrir ton inventaire Créatif librement.");
        ChatButtons.sendBar(p, "§6§lÉdition §7»",
                ChatButtons.btn("§b§l[📋 Liste maps]", "/edit list", "§bChoisir une map à éditer"),
                ChatButtons.btn("§a§l[💾 Sauvegarder]", "/edit save", "§aSauvegarder la map définitivement"),
                ChatButtons.btn("§c§l[🚪 Quitter /edit]", "/edit off", "§cSauvegarder et quitter le mode édition"));
    }

    private void disableEdit(Player p) {
        World w = p.getWorld();
        if (w != null) {
            saveWorldAndTemplates(p, w);
        }
        EDIT_PLAYERS.remove(p.getUniqueId());
        bounds.setBypass(p.getUniqueId(), false);
        p.sendMessage("§e§lMODE ÉDITION DÉSACTIVÉ §7(modifications sauvegardées).");
        if (w != null && "world".equalsIgnoreCase(w.getName())) {
            p.setGameMode(GameMode.ADVENTURE);
            p.performCommand("lobby");
        }
    }

    private void sendMapList(Player p) {
        p.sendMessage("§6§l════════ MAPS ÉDITABLES (/edit <map>) ════════");
        ChatButtons.sendBar(p, "§eHub & Combat §7»",
                ChatButtons.btn("§a[Lobby]", "/edit lobby", "§7Éditer le Lobby"),
                ChatButtons.btn("§c[BW 1v1]", "/edit bw_1v1", "§7Éditer BedWars Gardens"),
                ChatButtons.btn("§c[BW 4 Eq.]", "/edit bw_4teams", "§7Éditer BedWars Dreamgrove"),
                ChatButtons.btn("§b[SW Spire]", "/edit skywars", "§7Éditer SkyWars Spire"),
                ChatButtons.btn("§b[SW 1v1]", "/edit skywars_1v1", "§7Éditer SkyWars 1v1"));
        ChatButtons.sendBar(p, "§eArcade & Autres §7»",
                ChatButtons.btn("§9[Bridge]", "/edit bridge", "§7Éditer The Bridge"),
                ChatButtons.btn("§d[Dropper]", "/edit dropper", "§7Éditer The Dropper"),
                ChatButtons.btn("§4[Loup-Garou]", "/edit loupgarou", "§7Éditer Mineville"),
                ChatButtons.btn("§6[Mineral]", "/edit mineral", "§7Éditer Mineral Contest"),
                ChatButtons.btn("§3[Dé à coudre]", "/edit deacoudre", "§7Éditer Dé à coudre"));
        ChatButtons.sendBar(p, "§ePvP §7»",
                ChatButtons.btn("§c[Duels]", "/edit duels", "§7Éditer Duels"),
                ChatButtons.btn("§c[PvP FFA]", "/edit pvp_ffa", "§7Éditer PvP FFA"),
                ChatButtons.btn("§e[Pont]", "/edit treino_ponte", "§7Éditer Pont Practice"),
                ChatButtons.btn("§a§l[💾 Save]", "/edit save", "§aSauvegarder la map actuelle"));
    }

    private void teleportToEditMap(Player p, MapTarget t) {
        plugin.leaveAll(p);
        World w = Bukkit.getWorld(t.worldName);
        if (w == null) {
            File folder = new File(Bukkit.getWorldContainer(), t.worldName);
            if (!folder.exists()) {
                p.sendMessage("§cLe dossier du monde §e" + t.worldName + " §cn'existe pas sur le serveur.");
                return;
            }
            p.sendMessage("§7Chargement de la map §e" + t.label + "§7...");
            WorldCreator wc = new WorldCreator(t.worldName);
            if (t.voidWorld) {
                wc.generator(new VoidChunkGenerator());
                wc.generateStructures(false);
            }
            w = Bukkit.createWorld(wc);
        }
        if (w == null) {
            p.sendMessage("§cImpossible de charger le monde §e" + t.worldName + "§c.");
            return;
        }
        w.getWorldBorder().setCenter(0.0, 0.0);
        w.getWorldBorder().setSize(60000000.0);
        w.setAutoSave(true);

        EDIT_PLAYERS.add(p.getUniqueId());
        bounds.setBypass(p.getUniqueId(), true);
        bounds.clearPlayerBox(p.getUniqueId());
        p.setGameMode(GameMode.CREATIVE);
        p.setAllowFlight(true);
        p.setFlying(true);

        Location dest = new Location(w, t.x, t.y, t.z);
        p.teleport(dest);
        p.sendMessage("§a§lMODE ÉDITION §7» Téléporté sur §e" + t.label + " §8(" + t.worldName + ")§7.");
        p.sendMessage("§7Quand tu as fini tes modifs, clique sur §a[💾 Sauvegarder] §7(ou tape §e/edit save§7) !");
        ChatButtons.sendBar(p, "§6§lÉdition §7»",
                ChatButtons.btn("§a§l[💾 Sauvegarder]", "/edit save", "§aSauvegarder sur disque + backups"),
                ChatButtons.btn("§b§l[📋 Autres maps]", "/edit list", "§bChanger de map"),
                ChatButtons.btn("§c§l[🚪 Quitter /edit]", "/edit off", "§cSauvegarder et quitter"));
    }

    private void saveCurrentWorld(Player p) {
        World w = p.getWorld();
        if (w == null) return;
        saveWorldAndTemplates(p, w);
    }

    private void saveWorldAndTemplates(Player p, World w) {
        String name = w.getName();
        w.save();
        p.sendMessage("§a✔ Monde §e" + name + " §asauvegardé sur disque !");

        File root = Bukkit.getWorldContainer();
        File worldDir = new File(root, name);

        // 1. Mineral Contest template sync
        if ("mineral".equalsIgnoreCase(name)) {
            File tpl = new File(root, "maps_templates/mineral_chateau");
            if (tpl.exists() && worldDir.exists()) {
                try {
                    copyDir(new File(worldDir, "region").toPath(), new File(tpl, "region").toPath());
                    File lvl = new File(worldDir, "level.dat");
                    if (lvl.exists()) Files.copy(lvl.toPath(), new File(tpl, "level.dat").toPath(), StandardCopyOption.REPLACE_EXISTING);
                    p.sendMessage("§a✔ Template §emineral_chateau §amis à jour (tes modifs resteront après chaque partie) !");
                } catch (Exception ex) {
                    p.sendMessage("§cErreur sync template mineral : " + ex.getMessage());
                }
            }
        }

        // 2. BedWars1058 Cache zip sync
        if ("bw_1v1".equalsIgnoreCase(name) || "bw_4teams".equalsIgnoreCase(name)) {
            File cacheZip = new File(root, "plugins/BedWars1058/Cache/" + name + ".zip");
            if (cacheZip.getParentFile().exists() && worldDir.exists()) {
                try {
                    zipWorld(worldDir.toPath(), cacheZip.toPath());
                    p.sendMessage("§a✔ Backup BedWars1058 §e" + name + ".zip §amis à jour (tes modifs resteront après chaque partie) !");
                } catch (Exception ex) {
                    p.sendMessage("§cErreur sync backup BedWars : " + ex.getMessage());
                }
            }
        }
    }

    private static void copyDir(Path src, Path dst) throws IOException {
        if (!Files.exists(src)) return;
        Files.createDirectories(dst);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(src)) {
            for (Path entry : ds) {
                Path target = dst.resolve(entry.getFileName());
                if (Files.isDirectory(entry)) copyDir(entry, target);
                else Files.copy(entry, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void zipWorld(Path worldDir, Path zipPath) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipPath.toFile()))) {
            Files.walk(worldDir).forEach(path -> {
                if (Files.isDirectory(path)) return;
                String rel = worldDir.relativize(path).toString().replace('\\', '/');
                if (rel.equals("session.lock") || rel.equals("uid.dat")) return;
                try {
                    zos.putNextEntry(new ZipEntry(rel));
                    Files.copy(path, zos);
                    zos.closeEntry();
                } catch (IOException ignored) {}
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        EDIT_PLAYERS.remove(e.getPlayer().getUniqueId());
    }
}
