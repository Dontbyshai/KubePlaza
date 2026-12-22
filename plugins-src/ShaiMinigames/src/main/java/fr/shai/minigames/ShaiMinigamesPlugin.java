package fr.shai.minigames;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public class ShaiMinigamesPlugin extends JavaPlugin {

    private ArenaBounds arenaBounds;
    private EditModeManager editMode;
    private SkyWarsManager skyWars;
    private DropperManager dropper;
    private LoupGarouManager loupGarou;
    private MineralContestManager mineral;
    private DuelsManager duels;
    private BridgeManager bridge;
    private PvpFfaManager pvpFfa;
    private BridgePracticeManager treino;
    private BedWarsNpcHook bedWarsNpcHook;

    @Override
    public void onEnable() {
        this.arenaBounds = new ArenaBounds();
        this.editMode = new EditModeManager(this, arenaBounds);
        this.skyWars = new SkyWarsManager(this, arenaBounds);
        this.dropper = new DropperManager(this, arenaBounds);
        this.loupGarou = new LoupGarouManager(this, arenaBounds);
        this.mineral = new MineralContestManager(this, arenaBounds);
        this.duels = new DuelsManager(this);
        this.bridge = new BridgeManager(this);
        this.pvpFfa = new PvpFfaManager(this);
        this.treino = new BridgePracticeManager(this);

        getServer().getPluginManager().registerEvents(arenaBounds, this);
        getServer().getPluginManager().registerEvents(editMode, this);
        for (org.bukkit.World w : org.bukkit.Bukkit.getWorlds()) {
            w.getWorldBorder().setCenter(0.0, 0.0);
            w.getWorldBorder().setSize(60000000.0);
        }
        getServer().getPluginManager().registerEvents(skyWars, this);
        getServer().getPluginManager().registerEvents(dropper, this);
        getServer().getPluginManager().registerEvents(loupGarou, this);
        getServer().getPluginManager().registerEvents(mineral, this);
        getServer().getPluginManager().registerEvents(duels, this);
        getServer().getPluginManager().registerEvents(bridge, this);
        getServer().getPluginManager().registerEvents(pvpFfa, this);
        getServer().getPluginManager().registerEvents(treino, this);

        if (getServer().getPluginManager().getPlugin("BedWars1058") != null
                && getServer().getPluginManager().getPlugin("ZNPCsPlus") != null) {
            try {
                this.bedWarsNpcHook = new BedWarsNpcHook(this);
                getServer().getPluginManager().registerEvents(bedWarsNpcHook, this);
                getLogger().info("BedWarsNpcHook active : NPC humains ZNPCsPlus pour BedWars1058 !");
            } catch (Throwable t) {
                getLogger().warning("Impossible d'activer BedWarsNpcHook : " + t.getMessage());
            }
        }

        getLogger().info("ShaiMinigames v3.3.0 charge : SkyWars 1v1/Spire, Dropper (9 maps), Loup-Garou (solo+roles), Mineral Contest (Chateau 1000x1000), Bridge, Duels, PvP FFA, Limites Hypixel !");
    }

    public void sendToLobby(Player p) {
        WorldUtils.sendToLobby(p);
    }

    public void leaveAll(Player p) {
        leaveAllExcept(p, null);
    }

    public void leaveAllExcept(Player p, String keep) {
        if (!"dropper".equals(keep)) dropper.exitEdit(p);
        arenaBounds.clearPlayerBox(p.getUniqueId());
        arenaBounds.setBypass(p.getUniqueId(), false);
        if (!"skywars".equals(keep) && skyWars.isInGame(p)) skyWars.leave(p, false);
        if (!"dropper".equals(keep) && dropper.isInGame(p)) dropper.leave(p, false);
        if (!"loupgarou".equals(keep) && loupGarou.isInGame(p)) loupGarou.leave(p, false);
        if (!"mineral".equals(keep) && mineral.isInGame(p)) mineral.leave(p, false);
        if (!"duels".equals(keep) && duels.isInGame(p)) duels.leave(p, false);
        if (!"bridge".equals(keep) && bridge.isInGame(p)) bridge.leave(p, false);
        if (!"pvp".equals(keep) && pvpFfa.isInGame(p)) pvpFfa.leave(p, false);
        if (!"treino".equals(keep) && treino.isInGame(p)) treino.leave(p, false);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player)) return true;
        Player p = (Player) sender;
        String cname = cmd.getName().toLowerCase();
        if (cname.equals("edit")) {
            editMode.handleCommand(p, args);
            return true;
        }
        switch (cname) {
            case "sw":
                if (args.length == 0 || args[0].equalsIgnoreCase("gui")) skyWars.openGui(p);
                else if (args[0].equalsIgnoreCase("join")) skyWars.join(p);
                else if (args[0].equalsIgnoreCase("start")) skyWars.forceStart(p);
                else if (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit")) skyWars.leave(p, true);
                else if (args[0].equalsIgnoreCase("max") && args.length >= 2) {
                    try { skyWars.setMaxPlayers(p, Integer.parseInt(args[1])); } catch (NumberFormatException ignored) {}
                } else skyWars.openGui(p);
                return true;

            case "dropper":
                if (args.length == 0 || args[0].equalsIgnoreCase("gui")) dropper.openGui(p);
                else if (args[0].equalsIgnoreCase("join")) { leaveAllExcept(p, "dropper"); dropper.join(p, 5); }
                else if (args[0].equalsIgnoreCase("start")) dropper.forceStart(p);
                else if (args[0].equalsIgnoreCase("skip")) dropper.skipStage(p);
                else if (args[0].equalsIgnoreCase("edit")) {
                    int lvl = 1;
                    if (args.length >= 2) { try { lvl = Integer.parseInt(args[1]); } catch (NumberFormatException ignored) {} }
                    dropper.editLevel(p, lvl);
                } else if (args[0].equalsIgnoreCase("save")) dropper.saveWorld(p);
                else if (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit")) dropper.leave(p, true);
                else dropper.openGui(p);
                return true;

            case "lg":
                if (args.length == 0 || args[0].equalsIgnoreCase("join")) loupGarou.join(p);
                else if (args[0].equalsIgnoreCase("pack")) loupGarou.sendResourcePack(p);
                else if (args[0].equalsIgnoreCase("roles") || args[0].equalsIgnoreCase("role")) loupGarou.openRolesGui(p);
                else if (args[0].equalsIgnoreCase("start")) loupGarou.startGame(p);
                else if (args[0].equalsIgnoreCase("action") || args[0].equalsIgnoreCase("gui")) loupGarou.openActionGui(p);
                else if (args[0].equalsIgnoreCase("vote") && args.length >= 2) loupGarou.handleVote(p, args[1]);
                else if (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit")) loupGarou.leave(p, true);
                else p.sendMessage("§4§lLoup-Garou §7: /lg [join|roles|start|action|vote <nom>|leave]");
                return true;

            case "mineral":
                if (args.length == 0 || args[0].equalsIgnoreCase("gui")) mineral.openGui(p);
                else if (args[0].equalsIgnoreCase("join")) mineral.join(p);
                else if (args[0].equalsIgnoreCase("start")) mineral.startGame(p);
                else if (args[0].equalsIgnoreCase("team") || args[0].equalsIgnoreCase("equipe")) {
                    if (args.length >= 2) mineral.selectTeamByName(p, args[1]);
                    else mineral.openTeamGui(p);
                }
                else if (args[0].equalsIgnoreCase("depose") || args[0].equalsIgnoreCase("deposit")) mineral.deposit(p);
                else if (args[0].equalsIgnoreCase("base") || args[0].equalsIgnoreCase("tp")) mineral.tpBase(p);
                else if (args[0].equalsIgnoreCase("time") && args.length >= 2) {
                    try { mineral.setTime(p, Integer.parseInt(args[1])); } catch (NumberFormatException ignored) {}
                } else if (args[0].equalsIgnoreCase("size") && args.length >= 2) {
                    try { mineral.setSize(p, Integer.parseInt(args[1])); } catch (NumberFormatException ignored) {}
                } else if (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit")) mineral.leave(p, true);
                else p.sendMessage("§6§lMineral Contest §7: /mc [gui|join|team <bleu|rouge|vert|jaune|random>|start|depose|base|time <15-60>|leave]");
                return true;

            case "base":
                mineral.tpBase(p);
                return true;

            case "duel":
                if (args.length == 0 || args[0].equalsIgnoreCase("gui")) duels.openGui(p);
                else if (args[0].equalsIgnoreCase("accept")) duels.acceptChallenge(p);
                else if (args[0].equalsIgnoreCase("queue")) duels.joinQueue(p, args.length >= 2 ? DuelsManager.Kit.parse(args[1]) : DuelsManager.Kit.CLASSIC, false);
                else if (args[0].equalsIgnoreCase("2v2")) duels.joinQueue(p, args.length >= 2 ? DuelsManager.Kit.parse(args[1]) : DuelsManager.Kit.CLASSIC, true);
                else if (args[0].equalsIgnoreCase("warmup")) duels.startWarmup(p, DuelsManager.Kit.CLASSIC);
                else if (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit")) duels.leave(p, true);
                else {
                    Player target = Bukkit.getPlayerExact(args[0]);
                    if (target != null) duels.challenge(p, target, args.length >= 2 ? DuelsManager.Kit.parse(args[1]) : DuelsManager.Kit.CLASSIC);
                    else p.sendMessage("§cJoueur introuvable. Utilisation : §e/duel [gui|<pseudo>|accept|queue|2v2|warmup|leave]");
                }
                return true;

            case "bridge":
                if (args.length == 0 || args[0].equalsIgnoreCase("gui")) bridge.openGui(p);
                else if (args[0].equalsIgnoreCase("join")) bridge.join(p);
                else if (args[0].equalsIgnoreCase("start")) bridge.forceStart(p);
                else if (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit")) bridge.leave(p, true);
                else if (args[0].equalsIgnoreCase("mode") && args.length >= 2) bridge.setMode(p, args[1]);
                else p.sendMessage("§9§lThe Bridge §7: /bridge [gui|join|start|mode <1v1|2v2|3v3|4v4|libre>|leave]");
                return true;

            case "pvp":
                if (args.length == 0 || args[0].equalsIgnoreCase("join")) pvpFfa.join(p, null);
                else if (args[0].equalsIgnoreCase("gui")) pvpFfa.openGui(p);
                else if (args[0].equalsIgnoreCase("kit") && args.length >= 2) pvpFfa.join(p, args[1]);
                else if (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit")) pvpFfa.leave(p, true);
                else p.sendMessage("§4§lPvP FFA §7: /pvp [join|gui|kit <fer|diamant|arc|soupe>|leave]");
                return true;

            case "treino":
                if (args.length > 0 && (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("quit"))) treino.leave(p, true);
                else treino.join(p);
                return true;
        }
        return false;
    }

    @Override
    public void onDisable() {
        if (mineral != null) mineral.shutdown();
        if (bedWarsNpcHook != null) {
            bedWarsNpcHook.cleanupAll();
        }
    }
}
