package fr.shai.minigames;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scoreboard.*;

import java.io.File;
import java.util.Arrays;
import java.util.List;

public class WorldUtils {

    public static class BlockSnapshot {
        public final Material type;
        public final byte data;
        public BlockSnapshot(Material type, byte data) {
            this.type = type;
            this.data = data;
        }
    }

    public static World getOrCreateVoidWorld(String name, Runnable builderIfNew) {
        World existing = Bukkit.getWorld(name);
        if (existing != null) {
            configureWorld(existing);
            return existing;
        }
        File folder = new File(Bukkit.getWorldContainer(), name);
        boolean isNew = !folder.exists();
        WorldCreator wc = new WorldCreator(name);
        wc.generator(new VoidChunkGenerator());
        wc.type(WorldType.FLAT);
        wc.generateStructures(false);
        World w = wc.createWorld();
        configureWorld(w);
        if (isNew && builderIfNew != null) {
            builderIfNew.run();
            w.save();
        }
        w.setAutoSave(false);
        w.setKeepSpawnInMemory(false);
        return w;
    }

    public static void configureWorld(World w) {
        w.setDifficulty(Difficulty.NORMAL);
        w.setTime(6000L);
        w.setStorm(false);
        w.setThundering(false);
        w.setGameRuleValue("doDaylightCycle", "false");
        w.setGameRuleValue("doMobSpawning", "false");
        w.setGameRuleValue("doWeatherCycle", "false");
        w.setGameRuleValue("doFireTick", "false");
        w.setGameRuleValue("keepInventory", "false");
    }

    public static void clearPlayer(Player p) {
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);
        p.setMaxHealth(20.0);
        p.setHealth(20.0);
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setFireTicks(0);
        p.setLevel(0);
        p.setExp(0f);
        p.setAllowFlight(false);
        p.setFlying(false);
        for (PotionEffect pe : p.getActivePotionEffects()) {
            p.removePotionEffect(pe.getType());
        }
    }

    public static ItemStack item(Material mat, int amount, short data, String name, String... lore) {
        ItemStack is = new ItemStack(mat, amount, data);
        ItemMeta meta = is.getItemMeta();
        if (meta != null) {
            if (name != null) meta.setDisplayName(name);
            if (lore != null && lore.length > 0) meta.setLore(Arrays.asList(lore));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            is.setItemMeta(meta);
        }
        return is;
    }

    public static ItemStack item(Material mat, String name, String... lore) {
        return item(mat, 1, (short) 0, name, lore);
    }

    public static ItemStack enchant(ItemStack is, Enchantment ench, int level) {
        is.addUnsafeEnchantment(ench, level);
        return is;
    }

    public static ItemStack leather(Material mat, Color color, String name) {
        ItemStack is = new ItemStack(mat, 1);
        LeatherArmorMeta meta = (LeatherArmorMeta) is.getItemMeta();
        meta.setColor(color);
        if (name != null) meta.setDisplayName(name);
        meta.spigot().setUnbreakable(true);
        is.setItemMeta(meta);
        return is;
    }

    public static void setScoreboard(Player p, String title, List<String> lines) {
        ScoreboardManager sm = Bukkit.getScoreboardManager();
        if (sm == null) return;
        Scoreboard sb = sm.getNewScoreboard();
        Objective obj = sb.registerNewObjective("shai", "dummy");
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.setDisplayName(title);
        int score = lines.size();
        for (String line : lines) {
            String entry = line.length() > 40 ? line.substring(0, 40) : line;
            obj.getScore(entry).setScore(score--);
        }
        p.setScoreboard(sb);
    }

    @SuppressWarnings("deprecation")
    public static void setBlock(World w, int x, int y, int z, Material mat, int data) {
        Block b = w.getBlockAt(x, y, z);
        b.setType(mat, false);
        if (data != 0) b.setData((byte) data, false);
    }

    public static org.bukkit.inventory.ItemStack item(org.bukkit.Material mat, String name, short data) {
        return item(mat, 1, data, name);
    }

    public static void resetPlayer(org.bukkit.entity.Player p) {
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);
        p.setHealth(p.getMaxHealth());
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setFireTicks(0);
        p.setFallDistance(0f);
        p.setExp(0f);
        p.setLevel(0);
        p.setAllowFlight(false);
        p.setFlying(false);
        for (org.bukkit.potion.PotionEffect pe : p.getActivePotionEffects()) {
            p.removePotionEffect(pe.getType());
        }
    }


    public static void sendToLobby(Player p) {
        if (p == null || !p.isOnline()) return;
        resetPlayer(p);
        World w = Bukkit.getWorld("world");
        if (w != null) p.teleport(new Location(w, 0.5, 22.0, 0.5, 180f, 0f));
    }
}
