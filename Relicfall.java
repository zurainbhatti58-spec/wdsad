package relicfall;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

public final class Relicfall extends JavaPlugin {
    Relics relics;
    Abilities abilities;
    Menus menus;
    Altars altars;

    @Override public void onEnable() {
        saveDefaultConfig();
        relics = new Relics(this);
        abilities = new Abilities(this);
        menus = new Menus(this);
        altars = new Altars(this);
        for (var l : List.of(abilities, menus, altars)) getServer().getPluginManager().registerEvents(l, this);
    }

    @Override public void onDisable() {
        if (menus != null) menus.closeAll();
        if (altars != null) altars.shutdown();
    }

    static String color(String s) { return ChatColor.translateAlternateColorCodes('&', s == null ? "" : s); }
    void msg(CommandSender to, String s) { to.sendMessage(color("&8[&6Relicfall&8] &7" + s)); }

    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String sub = a.length == 0 ? "menu" : a[0].toLowerCase();
        if (sub.equals("menu")) {
            if (s instanceof Player p) menus.armory(p);
            return true;
        }
        if (!s.hasPermission("relicfall.admin")) { msg(s, "&cNo permission."); return true; }
        switch (sub) {
            case "reload" -> { reloadConfig(); msg(s, "Config reloaded."); }
            case "give" -> {
                if (a.length < 2 || !relics.exists(a[1])) { msg(s, "Usage: /relic give <relic> [player]"); return true; }
                Player t = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : (s instanceof Player p ? p : null);
                if (t == null) { msg(s, "&cPlayer not found."); return true; }
                for (ItemStack left : t.getInventory().addItem(relics.create(a[1])).values())
                    t.getWorld().dropItem(t.getLocation(), left);
                msg(s, "Gave " + a[1] + " to " + t.getName());
            }
            case "altar" -> {
                if (!(s instanceof Player p)) return true;
                var block = p.getTargetBlockExact(6);
                if (block == null) { msg(s, "&cLook at a block."); return true; }
                if (a.length > 2 && a[1].equalsIgnoreCase("create") && relics.exists(a[2])) {
                    altars.create(block.getLocation(), a[2]); msg(s, "Altar created.");
                } else if (a.length > 1 && a[1].equalsIgnoreCase("remove")) {
                    msg(s, altars.remove(block.getLocation()) ? "Altar removed." : "&cThat is not an altar.");
                } else msg(s, "Usage: /relic altar <create relic | remove>");
            }
            case "resetforge" -> { altars.resetForged(); msg(s, "Forge limits reset."); }
            default -> msg(s, "/relic [menu|give|altar|reload|resetforge]");
        }
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        ConfigurationSection w = getConfig().getConfigurationSection("relics");
        if (a.length == 1) out.addAll(List.of("menu", "give", "altar", "reload", "resetforge"));
        else if (a.length == 2 && a[0].equals("give")) out.addAll(w.getKeys(false));
        else if (a.length == 2 && a[0].equals("altar")) out.addAll(List.of("create", "remove"));
        else if (a.length == 3 && a[1].equals("create")) out.addAll(w.getKeys(false));
        else return null;
        out.removeIf(x -> !x.startsWith(a[a.length - 1].toLowerCase()));
        return out;
    }
}
