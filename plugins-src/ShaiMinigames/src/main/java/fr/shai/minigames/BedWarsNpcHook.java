package fr.shai.minigames;

import com.andrei1058.bedwars.api.arena.GameState;
import com.andrei1058.bedwars.api.arena.IArena;
import com.andrei1058.bedwars.api.arena.team.ITeam;
import com.andrei1058.bedwars.api.events.gameplay.GameStateChangeEvent;
import com.andrei1058.bedwars.arena.Arena;
import com.andrei1058.bedwars.shop.ShopManager;
import com.andrei1058.bedwars.shop.quickbuy.PlayerQuickBuyCache;
import com.andrei1058.bedwars.upgrades.UpgradesManager;
import lol.pyr.znpcsplus.api.NpcApi;
import lol.pyr.znpcsplus.api.NpcApiProvider;
import lol.pyr.znpcsplus.api.entity.EntityProperty;
import lol.pyr.znpcsplus.api.event.NpcInteractEvent;
import lol.pyr.znpcsplus.api.hologram.Hologram;
import lol.pyr.znpcsplus.api.npc.Npc;
import lol.pyr.znpcsplus.api.npc.NpcEntry;
import lol.pyr.znpcsplus.api.npc.NpcRegistry;
import lol.pyr.znpcsplus.api.npc.NpcType;
import lol.pyr.znpcsplus.api.skin.SkinDescriptor;
import lol.pyr.znpcsplus.util.LookType;
import lol.pyr.znpcsplus.util.NpcLocation;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

/**
 * Remplace les villageois vanilla de BedWars1058 par de vrais NPC humains ZNPCsPlus
 * (type PLAYER avec skins) qui ouvrent directement la Boutique et les Ameliorations.
 */
public class BedWarsNpcHook implements Listener {

    private static final String PREFIX = "bw_";
    private final JavaPlugin plugin;

    public BedWarsNpcHook(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onGameStateChange(GameStateChangeEvent event) {
        IArena arena = event.getArena();
        if (arena == null) return;
        GameState next = event.getNewState();
        String arenaKey = sanitize(arena.getArenaName());

        if (next == GameState.playing) {
            // Apres que BedWars1058 a fini spawnNPCs(), on nettoie les villageois vanilla et on place nos NPC humains
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (arena.getStatus() != GameState.playing) return;
                removeVanillaShopEntities(arena);
                spawnHumanNpcsForArena(arena);
            }, 3L);
            // Second nettoyage leger au cas ou un chunk se charge plus tard
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (arena.getStatus() != GameState.playing) return;
                removeVanillaShopEntities(arena);
            }, 25L);
        } else if (next == GameState.restarting || next == GameState.waiting) {
            cleanupArena(arenaKey);
        }
    }

    private void removeVanillaShopEntities(IArena arena) {
        World world = arena.getWorld();
        if (world == null) return;

        List<Location> npcSpots = new ArrayList<>();
        for (ITeam team : arena.getTeams()) {
            if (team.getShop() != null) npcSpots.add(team.getShop());
            if (team.getTeamUpgrades() != null) npcSpots.add(team.getTeamUpgrades());
        }

        for (Entity e : world.getEntities()) {
            if (e instanceof Villager) {
                e.remove();
            } else if (e instanceof ArmorStand) {
                Location loc = e.getLocation();
                for (Location spot : npcSpots) {
                    if (spot.getWorld() != null && spot.getWorld().equals(loc.getWorld())
                            && spot.distanceSquared(loc) <= 6.25) { // rayon 2.5 blocs autour des boutiques uniquement
                        e.remove();
                        break;
                    }
                }
            }
        }
    }

    private void spawnHumanNpcsForArena(IArena arena) {
        NpcApi api = NpcApiProvider.get();
        if (api == null) return;
        World world = arena.getWorld();
        if (world == null) return;

        String arenaKey = sanitize(arena.getArenaName());
        cleanupArena(arenaKey);

        NpcRegistry registry = api.getNpcRegistry();
        NpcType playerType = api.getNpcTypeRegistry().getByName("player");
        if (playerType == null) return;

        for (ITeam team : arena.getTeams()) {
            String teamKey = sanitize(team.getName());
            Location shopLoc = team.getShop();
            if (shopLoc != null) {
                createHumanNpc(api, registry, playerType, world,
                        PREFIX + arenaKey + "_" + teamKey + "_shop",
                        shopLoc, "Notch",
                        "&b&lBOUTIQUE", "&e▶ Clic droit");
            }
            Location upgLoc = team.getTeamUpgrades();
            if (upgLoc != null) {
                createHumanNpc(api, registry, playerType, world,
                        PREFIX + arenaKey + "_" + teamKey + "_upgrade",
                        upgLoc, "jeb_",
                        "&a&lAMÉLIORATIONS", "&e▶ Clic droit");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void createHumanNpc(NpcApi api, NpcRegistry registry, NpcType playerType, World world,
                                String id, Location loc, String skinName, String line1, String line2) {
        if (registry.getById(id) != null) {
            registry.delete(id);
        }
        NpcLocation npcLoc = new NpcLocation(loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
        NpcEntry entry = registry.create(id, world, playerType, npcLoc);
        entry.setSave(false);
        entry.setProcessed(true);
        entry.setAllowCommandModification(false);

        Npc npc = entry.getNpc();
        try {
            EntityProperty<SkinDescriptor> skinProp = api.getPropertyRegistry().getByName("skin", SkinDescriptor.class);
            if (skinProp != null) {
                npc.setProperty(skinProp, api.getSkinDescriptorFactory().createRefreshingDescriptor(skinName));
            }
        } catch (Throwable ignored) {}

        try {
            EntityProperty<LookType> lookProp = api.getPropertyRegistry().getByName("look", LookType.class);
            if (lookProp != null) {
                npc.setProperty(lookProp, LookType.CLOSEST_PLAYER);
            }
        } catch (Throwable ignored) {}

        Hologram holo = npc.getHologram();
        if (holo != null) {
            holo.clearLines();
            holo.addLine(line1);
            holo.addLine(line2);
        }

        entry.enableEverything();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onNpcInteract(NpcInteractEvent event) {
        NpcEntry entry = event.getEntry();
        if (entry == null) return;
        String id = entry.getId();
        if (id == null || !id.startsWith(PREFIX)) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (player == null) return;

        // ZNPCsPlus declenche NpcInteractEvent sur le thread reseau Netty : on revient sur le main thread Bukkit
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            IArena arena = Arena.getArenaByPlayer(player);
            if (arena == null || arena.getStatus() != GameState.playing) return;
            if (arena.isSpectator(player)) return;

            if (id.endsWith("_shop")) {
                PlayerQuickBuyCache cache = PlayerQuickBuyCache.getQuickBuyCache(player.getUniqueId());
                if (ShopManager.shop != null) {
                    ShopManager.shop.open(player, cache, true);
                }
            } else if (id.endsWith("_upgrade")) {
                if (UpgradesManager.getMenuForArena(arena) != null) {
                    UpgradesManager.getMenuForArena(arena).open(player);
                }
            }
        });
    }

    public void cleanupArena(String arenaKey) {
        try {
            NpcApi api = NpcApiProvider.get();
            if (api == null) return;
            NpcRegistry registry = api.getNpcRegistry();
            String prefix = PREFIX + arenaKey + "_";
            List<String> toDelete = new ArrayList<>();
            for (String id : registry.getAllIds()) {
                if (id != null && id.startsWith(prefix)) {
                    toDelete.add(id);
                }
            }
            for (String id : toDelete) {
                registry.delete(id);
            }
        } catch (Throwable ignored) {}
    }

    public void cleanupAll() {
        try {
            NpcApi api = NpcApiProvider.get();
            if (api == null) return;
            NpcRegistry registry = api.getNpcRegistry();
            List<String> toDelete = new ArrayList<>();
            for (String id : registry.getAllIds()) {
                if (id != null && id.startsWith(PREFIX)) {
                    toDelete.add(id);
                }
            }
            for (String id : toDelete) {
                registry.delete(id);
            }
        } catch (Throwable ignored) {}
    }

    private String sanitize(String s) {
        return s == null ? "x" : s.toLowerCase().replaceAll("[^a-z0-9]", "");
    }
}
