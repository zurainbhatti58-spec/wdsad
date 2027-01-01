package relicfall;

import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import java.util.*;

final class Relics {
    private final Relicfall plugin;
    private final NamespacedKey key;
    Relics(Relicfall plugin) { this.plugin = plugin; key = new NamespacedKey(plugin, "relic"); }

    ConfigurationSection section(String id) { return plugin.getConfig().getConfigurationSection("relics." + id); }
    boolean exists(String id) { return section(id) != null; }
    List<String> ids() { return new ArrayList<>(plugin.getConfig().getConfigurationSection("relics").getKeys(false)); }

    String idOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return id != null && exists(id) ? id : null;
    }

    List<String> describe(String id) {
        ConfigurationSection r = section(id);
        List<String> lore = new ArrayList<>();
        lore.add("&8" + r.getString("rarity", "Relic"));
        lore.add("&7&o" + r.getString("lore", ""));
        for (String slot : List.of("primary", "secondary")) {
            ConfigurationSection a = r.getConfigurationSection("abilities." + slot);
            if (a == null) continue;
            lore.add("");
            lore.add((slot.equals("primary") ? "&eRight-click: " : "&bSneak + right-click: ") + "&f" + a.getString("name"));
            lore.add("&7" + a.getString("description", ""));
            lore.add(a.getBoolean("enabled", true)
                ? "&8Damage " + a.getDouble("damage") + " | Radius " + a.getDouble("radius") + " | Cooldown " + a.getDouble("cooldown") + "s"
                : "&cDisabled");
        }
        lore.replaceAll(Relicfall::color);
        return lore;
    }

    ItemStack create(String id) {
        ConfigurationSection r = section(id);
        Material m = Material.matchMaterial(r.getString("material", "IRON_SWORD"));
        ItemStack item = new ItemStack(m == null ? Material.IRON_SWORD : m);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Relicfall.color(r.getString("name", id)));
        meta.setLore(describe(id));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        meta.setItemModel(new NamespacedKey("relicfall", r.getString("model", id)));
        meta.setUnbreakable(true);
        meta.setEnchantmentGlintOverride(r.getBoolean("glint", false));
        meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(new NamespacedKey(plugin, "damage"),
            r.getDouble("attack-damage", 7) - 1, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(new NamespacedKey(plugin, "speed"),
            r.getDouble("attack-speed", 1.6) - 4, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        item.setItemMeta(meta);
        return item;
    }
}
