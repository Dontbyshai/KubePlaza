package fr.jielos.deacoudre.game;

import fr.jielos.deacoudre.game.controllers.*;
import fr.jielos.deacoudre.game.data.GamePlayer;
import fr.jielos.deacoudre.game.data.GameData;
import fr.jielos.deacoudre.game.references.Config;
import fr.jielos.deacoudre.game.references.Message;
import fr.jielos.deacoudre.game.references.Status;
import fr.jielos.deacoudre.game.schedulers.EndScheduler;
import fr.jielos.deacoudre.game.schedulers.LaunchScheduler;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;

import java.util.*;

public class Game {

    final JavaPlugin instance;

    final GameController gameController;
    final ScoreboardController scoreboardController;
    final ConfigController configController;
    final TeamsController teamsController;
    final JumpsController jumpsController;

    final GameData gameData;
    final Scoreboard scoreboard;

    Status status;
    boolean soloMode;
    int maxPlayersOverride = -1;
    LaunchScheduler launchScheduler;

    public Game(final JavaPlugin instance) {
        this.instance = instance;
        this.scoreboard = instance.getServer().getScoreboardManager().getNewScoreboard();

        this.gameController = new GameController(this);
        this.scoreboardController = new ScoreboardController(this);
        this.configController = new ConfigController(this);
        this.teamsController = new TeamsController(this);
        this.jumpsController = new JumpsController(this);

        this.gameData = new GameData(this);
    }

    public void init() {
        setStatus(Status.WAIT_FOR_PLAYERS);
        this.soloMode = false;

        teamsController.initTeams();
        gameController.initPool();
        gameController.initWorlds();
    }

    public Set<Player> getParticipants() {
        Set<Player> all = new LinkedHashSet<>();
        all.addAll(gameData.getPlayers());
        all.addAll(gameData.getSpectators());
        return all;
    }

    public boolean isParticipant(Player player) {
        return gameData.getPlayers().contains(player) || gameData.getSpectators().contains(player);
    }

    public void broadcast(String message) {
        for (Player p : getParticipants()) {
            if (p != null && p.isOnline()) {
                p.sendMessage("§8[§bDé à Coudre§8] §r" + message);
            }
        }
    }

    public void joinPlayer(Player player) {
        if (isParticipant(player)) {
            player.sendMessage("§eTu es déjà dans la partie de Dé à Coudre ! Utilise §c/dac leave §epour quitter.");
            return;
        }
        if (status == Status.END) {
            player.sendMessage("§cLa partie vient de se terminer, réessaie dans quelques secondes !");
            return;
        }
        if ((status == Status.WAIT_FOR_PLAYERS || status == Status.STARTING) && isFull()) {
            player.sendMessage(Message.KICK_GAME_FULL.getValue());
            return;
        }

        gameController.clearContents(player);

        if (status == Status.WAIT_FOR_PLAYERS || status == Status.STARTING) {
            gameController.addPlayer(player);
            player.teleport(configController.getAsLocation(Config.WAITING_ROOM));
            broadcast(String.format(Message.PLAYER_JOIN.getValue(), player.getName(), gameData.getPlayers().size(), getMaxPlayers()));
            player.sendMessage("§7Tape §e/dac start §7pour lancer (même seul) ou §c/dac leave §7pour revenir au lobby.");
            scoreboardController.updateBoards();
            if (status == Status.WAIT_FOR_PLAYERS) {
                checkLaunch();
            }
        } else {
            gameController.addSpectator(player);
            player.teleport(configController.getAsLocation(Config.WAITING_ROOM));
            player.sendMessage("§7Partie déjà en cours — tu as rejoint en mode §espectateur§7. Tape §c/dac leave §7pour quitter.");
        }
    }

    public void leavePlayer(Player player, boolean teleportLobby) {
        if (!isParticipant(player)) {
            if (teleportLobby) {
                sendToLobby(player);
            }
            return;
        }

        boolean wasPlayer = gameData.getPlayers().contains(player);
        GamePlayer gp = gameData.getGamePlayer(player);
        if (gp != null) {
            gp.stopSchedulerJump();
        }

        scoreboardController.deleteBoard(player);
        gameData.getPlayers().remove(player);
        gameData.getSpectators().remove(player);
        gameData.getGamePlayers().remove(player);

        if (player.isOnline()) {
            player.setScoreboard(instance.getServer().getScoreboardManager().getMainScoreboard());
            gameController.clearContents(player);
            player.setGameMode(GameMode.ADVENTURE);
            if (teleportLobby) {
                sendToLobby(player);
            }
        }

        if (wasPlayer) {
            if (status == Status.WAIT_FOR_PLAYERS || status == Status.STARTING) {
                broadcast(String.format(Message.PLAYER_QUIT.getValue(), player.getName(), gameData.getPlayers().size(), getMaxPlayers()));
                if (status == Status.STARTING && !canLaunch() && isLaunching()) {
                    launchScheduler.stop();
                }
                scoreboardController.updateBoards();
            } else if (status == Status.IN_GAME) {
                broadcast(String.format(Message.PLAYER_LEAVE.getValue(), player.getName()));
                if (!jumpsController.checkIfNextJump(player)) {
                    checkEnd();
                }
            }
        }
    }

    public void sendToLobby(Player player) {
        if (player == null || !player.isOnline()) return;
        World lobby = Bukkit.getWorld("world");
        if (lobby == null && !Bukkit.getWorlds().isEmpty()) {
            lobby = Bukkit.getWorlds().get(0);
        }
        if (lobby != null) {
            Location spawn = lobby.getSpawnLocation();
            player.teleport(spawn);
        }
        // Let ShaiHub restore lobby compass if present
        Bukkit.getScheduler().runTaskLater(instance, () -> {
            if (player.isOnline() && player.getWorld().getName().equals("world")) {
                player.performCommand("lobby");
            }
        }, 2L);
    }

    public void launch() {
        setStatus(Status.STARTING);
        scoreboardController.updateBoards();

        this.launchScheduler = new LaunchScheduler(this);
        this.launchScheduler.runTaskTimer(instance, 0, 20);
    }

    public void start() {
        setStatus(Status.IN_GAME);
        this.soloMode = (gameData.getPlayers().size() == 1);

        if (launchScheduler != null) {
            launchScheduler.delete();
        }

        broadcast(Message.STARTING.getValue());
        if (soloMode) {
            broadcast("§7Mode entraînement solo activé ! Saute dans l'eau pour remplir la piscine.");
        }

        final List<DyeColor> dyeColors = teamsController.getDyeColors();
        final Random random = new Random();
        for (final Player player : new ArrayList<>(gameData.getPlayers())) {
            player.setGameMode(GameMode.SPECTATOR);
            player.teleport(configController.getAsLocation(Config.JUMP));
            gameController.clearContents(player);

            final DyeColor dyeColor = dyeColors.get(random.nextInt(dyeColors.size()));
            final GamePlayer gamePlayer = gameController.addGamePlayer(player, dyeColor);

            teamsController.updateTeam(player);

            player.getInventory().setHelmet(gamePlayer.getWool().toItemStack());
            player.updateInventory();

            dyeColors.remove(dyeColor);
        }

        jumpsController.nextJump();
        scoreboardController.updateBoards();
    }

    public void end(final Player gameWinner) {
        instance.getServer().getScheduler().cancelTasks(instance);
        this.launchScheduler = null;

        setStatus(Status.END);

        gameData.setGameWinner(gameWinner);
        if (gameWinner != null && gameData.isGamePlayer(gameWinner)) {
            final GamePlayer gamePlayer = gameData.getGamePlayer(gameWinner);
            broadcast(String.format(Message.PLAYER_WIN_GAME.getValue(), gameWinner.getName(), gamePlayer.getHealths(), gamePlayer.getSuccessJumps()));
        } else {
            broadcast("§eFin de la partie de Dé à Coudre ! Retour au lobby dans quelques secondes...");
        }

        for (final Player player : getParticipants()) {
            if (player != null && player.isOnline()) {
                player.teleport(configController.getAsLocation(Config.END));
                player.setGameMode(gameData.getPlayers().contains(player) ? GameMode.ADVENTURE : GameMode.SPECTATOR);
                gameController.clearContents(player);
                scoreboardController.updateBoard(player);
            }
        }

        new EndScheduler(this).runTaskLater(instance, configController.getAsInteger(Config.TIMER_END) * 20L);
    }

    public void reset() {
        instance.getServer().getScheduler().cancelTasks(instance);
        this.launchScheduler = null;

        for (final Player player : new ArrayList<>(getParticipants())) {
            scoreboardController.deleteBoard(player);
            if (player != null && player.isOnline()) {
                player.setScoreboard(instance.getServer().getScoreboardManager().getMainScoreboard());
                gameController.clearContents(player);
                player.setGameMode(GameMode.ADVENTURE);
                sendToLobby(player);
            }
        }

        gameData.getPlayers().clear();
        gameData.getSpectators().clear();
        gameData.getGamePlayers().clear();
        gameData.setGameWinner(null);

        jumpsController.reset();
        gameController.initPool();
        teamsController.initTeams();

        this.soloMode = false;
        setStatus(Status.WAIT_FOR_PLAYERS);
    }

    public void checkLaunch() {
        if (canLaunch() && !isLaunching()) {
            launch();
        }
    }

    public void checkEnd() {
        if (status != Status.IN_GAME) return;
        if (soloMode) {
            if (gameData.getPlayers().isEmpty()) {
                end(null);
            }
        } else {
            if (gameData.getPlayers().size() <= 1) {
                Player winner = gameData.getPlayers().isEmpty() ? null : gameData.getPlayers().get(0);
                end(winner);
            }
        }
    }

    public boolean canLaunch() {
        return gameData.getPlayers().size() >= configController.getAsInteger(Config.MIN_PLAYERS);
    }

    public boolean isLaunching() {
        return launchScheduler != null;
    }

    public int getMaxPlayers() {
        return maxPlayersOverride > 0 ? maxPlayersOverride : configController.getAsInteger(Config.MAX_PLAYERS);
    }

    public void setMaxPlayers(int max) {
        this.maxPlayersOverride = Math.max(2, Math.min(14, max));
        scoreboardController.updateBoards();
    }

    public boolean isFull() {
        return gameData.getPlayers().size() >= getMaxPlayers();
    }

    public boolean isSoloMode() {
        return soloMode;
    }

    public JavaPlugin getInstance() { return instance; }
    public GameController getGameController() { return gameController; }
    public ScoreboardController getScoreboardController() { return scoreboardController; }
    public ConfigController getConfigController() { return configController; }
    public TeamsController getTeamsController() { return teamsController; }
    public JumpsController getJumpsController() { return jumpsController; }
    public GameData getGameData() { return gameData; }
    public Scoreboard getScoreboard() { return scoreboard; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public LaunchScheduler getLaunchScheduler() { return launchScheduler; }
    public void setLaunchScheduler(LaunchScheduler launchScheduler) { this.launchScheduler = launchScheduler; }
}
