package relicfall;

import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import java.util.*;
import java.util.function.Consumer;

final class Menus implements Listener {
    static final class Menu implements InventoryHolder {
        Inventory inv;
        final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
        @Override public Inventory getInventory() { return inv; }
        void put(int slot, ItemStack item) { inv.setItem(slot, item); }
        void button(int slot, ItemStack item, Consumer<ClickType> action) { inv.setItem(slot, item); actions.put(slot, action); }
    }

    private final Relicfall plugin;
    private int frame;

    Menus(Relicfall plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::shimmer, 4L, 4L);
    }

    /** A light that travels around the edge of every open menu. */
    private void shimmer() {
        frame++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m)) continue;
            int i = 0;
            for (int s : border(m.inv.getSize())) {
                if (!m.actions.containsKey(s))
                    m.put(s, icon((i + frame) % 8 < 2 ? Material.ORANGE_STAINED_GLASS_PANE : Material.BLACK_STAINED_GLASS_PANE, " ", List.of()));
                i++;
            }
        }
    }

    private List<Integer> border(int size) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < 9; i++) out.add(i);
        for (int r = 1; r < size / 9 - 1; r++) out.add(r * 9 + 8);
        for (int i = size - 1; i >= size - 9; i--) out.add(i);
        for (int r = size / 9 - 2; r > 0; r--) out.add(r * 9);
        return out;
    }

    static ItemStack icon(Material m, String name, List<String> lore) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        meta.setDisplayName(Relicfall.color(name));
        meta.setLore(lore.stream().map(Relicfall::color).toList());
        i.setItemMeta(meta);
        return i;
    }

    private Menu make(int size, String title) {
        Menu m = new Menu();
        m.inv = Bukkit.createInventory(m, size, Relicfall.color(title));
        for (int s : border(size)) m.put(s, icon(Material.BLACK_STAINED_GLASS_PANE, " ", List.of()));
        return m;
    }

    void armory(Player p) {
        Menu m = make(54, "&6&lThe Armory");
        int[] slots = {10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};
        List<String> ids = plugin.relics.ids();
        for (int i = 0; i < ids.size() && i < slots.length; i++) {
            String id = ids.get(i);
            m.button(slots[i], plugin.relics.create(id), c -> detail(p, id));
        }
        p.openInventory(m.inv);
    }

    void detail(Player p, String id) {
        Menu m = make(54, "&8Relic details");
        ConfigurationSection r = plugin.relics.section(id);
        m.put(13, plugin.relics.create(id));
        m.put(20, icon(Material.IRON_SWORD, "&cMelee", List.of("&7Damage: &f" + r.getDouble("attack-damage"), "&7Speed: &f" + r.getDouble("attack-speed"))));
        int slot = 22;
        for (String s : List.of("primary", "secondary")) {
            ConfigurationSection a = r.getConfigurationSection("abilities." + s);
            if (a == null) continue;
            m.put(slot, icon(s.equals("primary") ? Material.BLAZE_POWDER : Material.PRISMARINE_CRYSTALS, "&e" + a.getString("name"), List.of(
                "&7" + a.getString("description", ""), "",
                "&7Input: &f" + (s.equals("primary") ? "Right-click" : "Sneak + right-click"),
                "&7Damage: &f" + a.getDouble("damage"), "&7Radius: &f" + a.getDouble("radius"),
                "&7Range: &f" + a.getDouble("range"), "&7Cooldown: &f" + a.getDouble("cooldown") + "s")));
            if (p.hasPermission("relicfall.admin"))
                m.button(slot + 9, icon(Material.COMPARATOR, "&bEdit " + a.getString("name"), List.of()), c -> editor(p, id, s));
            slot += 2;
        }
        m.put(40, recipeIcon(p, id));
        m.button(45, icon(Material.ARROW, "&fBack", List.of()), c -> armory(p));
        if (p.hasPermission("relicfall.admin"))
            m.button(53, icon(Material.CHEST, "&aGive me this relic", List.of()), c -> p.getInventory().addItem(plugin.relics.create(id)));
        p.openInventory(m.inv);
    }

    ItemStack recipeIcon(Player p, String id) {
        List<String> lore = new ArrayList<>();
        ConfigurationSection rec = plugin.relics.section(id).getConfigurationSection("recipe");
        if (rec != null) for (String k : rec.getKeys(false)) {
            Material mat = Material.matchMaterial(k);
            if (mat == null) continue;
            boolean ok = p.getInventory().containsAtLeast(new ItemStack(mat), rec.getInt(k));
            lore.add((ok ? "&a✔ " : "&c✘ ") + rec.getInt(k) + "x " + k.toLowerCase().replace('_', ' '));
        }
        return icon(Material.BOOK, "&6Altar recipe", lore);
    }

    void altar(Player p, String id, Location at) {
        Menu m = make(27, "&5&lAltar");
        m.put(11, plugin.relics.create(id));
        m.put(13, recipeIcon(p, id));
        m.button(15, icon(Material.ANVIL, "&a&lFORGE", List.of("&7Consumes the ingredients")), c -> {
            p.closeInventory();
            plugin.altars.forge(p, id, at);
        });
        p.openInventory(m.inv);
    }

    private void editor(Player p, String id, String slot) {
        Menu m = make(36, "&8Ability editor");
        String path = "relics." + id + ".abilities." + slot + ".";
        String[] keys = {"damage", "cooldown", "radius", "range", "duration", "power"};
        double[] steps = {1, 1, 0.5, 1, 1, 0.25};
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            double step = steps[i];
            m.button(10 + i, icon(Material.PAPER, "&e" + key + ": &f" + plugin.getConfig().getDouble(path + key),
                List.of("&aLeft-click +" + step, "&cRight-click -" + step, "&7Shift = x5")), c -> {
                double d = step * (c.isShiftClick() ? 5 : 1) * (c.isRightClick() ? -1 : 1);
                plugin.getConfig().set(path + key, Math.max(0, plugin.getConfig().getDouble(path + key) + d));
                plugin.saveConfig();
                editor(p, id, slot);
            });
        }
        boolean on = plugin.getConfig().getBoolean(path + "enabled", true);
        m.button(16, icon(on ? Material.LIME_DYE : Material.GRAY_DYE, on ? "&aEnabled" : "&cDisabled", List.of("&7Click to toggle")), c -> {
            plugin.getConfig().set(path + "enabled", !on);
            plugin.saveConfig();
            editor(p, id, slot);
        });
        m.button(22, icon(Material.NETHER_STAR, "&dType: &f" + plugin.getConfig().getString(path + "type"), List.of("&7Click to cycle")), c -> {
            var types = Abilities.Type.values();
            int next = 0;
            for (var t : types) if (t.name().equalsIgnoreCase(plugin.getConfig().getString(path + "type"))) next = (t.ordinal() + 1) % types.length;
            plugin.getConfig().set(path + "type", types[next].name());
            plugin.saveConfig();
            editor(p, id, slot);
        });
        m.button(27, icon(Material.ARROW, "&fBack", List.of()), c -> detail(p, id));
        p.openInventory(m.inv);
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        Consumer<ClickType> action = e.getClickedInventory() == m.inv ? m.actions.get(e.getSlot()) : null;
        if (action != null) Bukkit.getScheduler().runTask(plugin, () -> action.accept(e.getClick()));
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
    }
}
