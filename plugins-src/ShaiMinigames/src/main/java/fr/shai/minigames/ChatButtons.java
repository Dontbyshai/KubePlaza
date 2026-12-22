package fr.shai.minigames;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.UUID;

/**
 * Helper for clickable chat buttons (T -> click with mouse -> runs command).
 */
public final class ChatButtons {
    private ChatButtons() {}

    public static TextComponent btn(String label, String command, String hover) {
        TextComponent tc = new TextComponent(label);
        tc.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
        if (hover != null && !hover.isEmpty()) {
            tc.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ComponentBuilder(hover).create()));
        }
        return tc;
    }

    public static void sendBar(Player p, String prefix, TextComponent... buttons) {
        if (p == null || !p.isOnline()) return;
        TextComponent root = new TextComponent(prefix != null ? prefix : "");
        for (int i = 0; i < buttons.length; i++) {
            if (i > 0 || (prefix != null && !prefix.isEmpty())) {
                root.addExtra(new TextComponent(" "));
            }
            root.addExtra(buttons[i]);
        }
        p.spigot().sendMessage(root);
    }

    public static void broadcastBar(Collection<UUID> uids, String prefix, TextComponent... buttons) {
        for (UUID u : uids) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline()) sendBar(p, prefix, buttons);
        }
    }
}
