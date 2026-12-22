package fr.shai.hub;

import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import net.minecraft.server.v1_8_R3.EntityPlayer;
import net.minecraft.server.v1_8_R3.PacketDataSerializer;
import net.minecraft.server.v1_8_R3.PacketPlayInCustomPayload;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Compatibilite clients moddes (NeoForge, Forge, Fabric, Quilt, CurseForge, Modrinth, Lunar, Badlion, Feather).
 * Empeche PandaSpigot/CraftBukkit 1.8.8 de kicker les joueurs avec "Invalid payload REGISTER!"
 * ("Too many channels registered") quand un modpack enregistre plus de 128 canaux custom.
 */
public class ModdedClientFilter implements Listener {

    private static final String HANDLER_NAME = "shai_mod_filter";
    private static final int MAX_SAFE_CHANNELS = 100; // Limite CraftPlayer 1.8.8 = 128
    private static final Field PAYLOAD_DATA_FIELD;

    static {
        Field f = null;
        try {
            f = PacketPlayInCustomPayload.class.getDeclaredField("b");
            f.setAccessible(true);
        } catch (Throwable ignored) {
        }
        PAYLOAD_DATA_FIELD = f;
    }

    private final JavaPlugin plugin;

    public ModdedClientFilter(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Player p : Bukkit.getOnlinePlayers()) {
            inject(p);
        }
        plugin.getLogger().info("[ModCompat] Filtre de canaux REGISTER actif (plafond securise " + MAX_SAFE_CHANNELS + "/128 pour clients NeoForge/Forge/Fabric/Modpacks).");
    }

    public void disable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            uninject(p);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerJoin(PlayerJoinEvent e) {
        inject(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent e) {
        uninject(e.getPlayer());
    }

    private static boolean isPriorityChannel(String ch) {
        String low = ch.toLowerCase(Locale.ROOT);
        return low.equals("mc|brand")
                || low.equals("minecraft:brand")
                || low.equals("bungeecord")
                || low.equals("bungeecord:main")
                || low.startsWith("wdl|")
                || low.startsWith("lunarclient:")
                || low.startsWith("badlion:")
                || low.startsWith("feather:")
                || low.startsWith("skinsrestorer:")
                || low.startsWith("sr:");
    }

    public void inject(Player player) {
        if (player == null || PAYLOAD_DATA_FIELD == null) return;
        try {
            EntityPlayer ep = ((CraftPlayer) player).getHandle();
            if (ep == null || ep.playerConnection == null || ep.playerConnection.networkManager == null) return;
            Channel channel = ep.playerConnection.networkManager.channel;
            if (channel == null || !channel.isOpen()) return;

            ChannelPipeline pipeline = channel.pipeline();
            if (pipeline.get("packet_handler") == null) return;
            if (pipeline.get(HANDLER_NAME) != null) {
                pipeline.remove(HANDLER_NAME);
            }

            final String playerName = player.getName();
            final Set<String> tracked = Collections.synchronizedSet(new LinkedHashSet<>(player.getListeningPluginChannels()));
            final AtomicBoolean loggedOverflow = new AtomicBoolean(false);

            pipeline.addBefore("packet_handler", HANDLER_NAME, new ChannelDuplexHandler() {
                @Override
                public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                    if (msg instanceof PacketPlayInCustomPayload) {
                        PacketPlayInCustomPayload pkt = (PacketPlayInCustomPayload) msg;
                        String tag = pkt.a();
                        PacketDataSerializer buf = pkt.b();

                        if ("REGISTER".equals(tag) && buf != null) {
                            String raw = buf.toString(StandardCharsets.UTF_8);
                            String[] parts = raw.split("\0");

                            List<String> priority = new ArrayList<>();
                            List<String> others = new ArrayList<>();
                            for (String part : parts) {
                                if (part == null) continue;
                                String trimmed = part.trim();
                                if (trimmed.isEmpty() || trimmed.length() > 128) continue;
                                if (isPriorityChannel(trimmed)) {
                                    priority.add(trimmed);
                                } else {
                                    others.add(trimmed);
                                }
                            }

                            List<String> ordered = new ArrayList<>(priority.size() + others.size());
                            ordered.addAll(priority);
                            ordered.addAll(others);

                            List<String> accepted = new ArrayList<>();
                            int dropped = 0;
                            synchronized (tracked) {
                                for (String ch : ordered) {
                                    if (tracked.contains(ch)) {
                                        continue;
                                    }
                                    if (tracked.size() < MAX_SAFE_CHANNELS) {
                                        tracked.add(ch);
                                        accepted.add(ch);
                                    } else {
                                        dropped++;
                                    }
                                }
                            }

                            if (dropped > 0) {
                                if (loggedOverflow.compareAndSet(false, true)) {
                                    plugin.getLogger().info("[ModCompat] Client modde " + playerName
                                            + " : " + dropped + " canaux REGISTER excedentaires filtres ("
                                            + tracked.size() + "/" + MAX_SAFE_CHANNELS + " conserves, kick 128 canaux evite).");
                                }
                                if (accepted.isEmpty()) {
                                    if (buf.refCnt() > 0) {
                                        buf.release();
                                    }
                                    return; // Drop silently, avoid empty REGISTER / overflow
                                }
                                byte[] bytes = String.join("\0", accepted).getBytes(StandardCharsets.UTF_8);
                                PacketDataSerializer replacement = new PacketDataSerializer(Unpooled.wrappedBuffer(bytes));
                                PAYLOAD_DATA_FIELD.set(pkt, replacement);
                                if (buf.refCnt() > 0) {
                                    buf.release();
                                }
                            }
                        } else if ("UNREGISTER".equals(tag) && buf != null) {
                            String raw = buf.toString(StandardCharsets.UTF_8);
                            synchronized (tracked) {
                                for (String part : raw.split("\0")) {
                                    if (part != null) tracked.remove(part.trim());
                                }
                            }
                        }
                    }
                    super.channelRead(ctx, msg);
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("[ModCompat] Injection ignoree pour " + player.getName() + ": " + t.getMessage());
        }
    }

    public void uninject(Player player) {
        if (player == null) return;
        try {
            EntityPlayer ep = ((CraftPlayer) player).getHandle();
            if (ep == null || ep.playerConnection == null || ep.playerConnection.networkManager == null) return;
            Channel channel = ep.playerConnection.networkManager.channel;
            if (channel == null) return;
            ChannelPipeline pipeline = channel.pipeline();
            if (pipeline.get(HANDLER_NAME) != null) {
                pipeline.remove(HANDLER_NAME);
            }
        } catch (Throwable ignored) {
        }
    }
}
