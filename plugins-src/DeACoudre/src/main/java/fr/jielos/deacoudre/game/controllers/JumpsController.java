package fr.jielos.deacoudre.game.controllers;

import fr.jielos.deacoudre.game.Game;
import fr.jielos.deacoudre.game.GameComponent;
import fr.jielos.deacoudre.game.data.GamePlayer;
import fr.jielos.deacoudre.game.references.Config;
import fr.jielos.deacoudre.game.references.Message;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

public class JumpsController extends GameComponent {

    int gameJumperIndex;
    Player gameJumper;

    public JumpsController(Game game) {
        super(game);
        this.gameJumperIndex = -1;
    }

    public void reset() {
        this.gameJumperIndex = -1;
        this.gameJumper = null;
    }

    public void nextJump() {
        int size = game.getGameData().getPlayers().size();
        if (size > 1 || (game.isSoloMode() && size == 1)) {
            if (size > (gameJumperIndex + 1)) {
                gameJumperIndex++;
            } else {
                gameJumperIndex = 0;
            }

            final Player jumper = game.getGameData().getPlayers().get(gameJumperIndex);
            if (game.getGameData().isGamePlayer(jumper)) {
                final GamePlayer gp = game.getGameData().getGamePlayer(jumper);
                setGameJumper(jumper);

                jumper.teleport(game.getConfigController().getAsLocation(Config.JUMP));
                jumper.setGameMode(GameMode.ADVENTURE);

                gp.scheduleJump();
                game.getScoreboardController().updateBoards();
                game.broadcast(String.format(Message.PLAYER_GO_JUMP.getValue(), jumper.getName()));
            }
        } else {
            game.checkEnd();
        }
    }

    public boolean checkIfNextJump(final Player player) {
        if (isGameJumper(player)) {
            decreaseGameJumperIndex();
            nextJump();
            return true;
        }
        return false;
    }

    public void decreaseGameJumperIndex() {
        if (gameJumperIndex > -1) {
            gameJumperIndex--;
        }
    }

    public boolean isGameJumper(final Player player) {
        return gameJumper != null && gameJumper.equals(player);
    }

    public Player getGameJumper() { return gameJumper; }
    public void setGameJumper(Player gameJumper) { this.gameJumper = gameJumper; }
}
