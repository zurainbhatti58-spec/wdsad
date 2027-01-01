package relicfall;

import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.inventory.*;
import org.bukkit.scheduler.BukkitRunnable;
import java.io.*;
import java.util.*;

final class Altars implements Listener {
    private final Relicfall plugin;
    private final File file;
    private final YamlConfiguration data;
    private final Map<String, TextDisplay> labels = new HashMap<>();
    private final Set<String> busy = new HashSet<>();
    private final Set<Entity> floating = new HashSet<>();

    Altars(Relicfall plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "altars.yml");
        data = YamlConfiguration.loadConfiguration(file);
        Bukkit.getScheduler().runTaskTimer(plugin, this::ambient, 20L, 5L);
    }

    private String key(Location l) { return l.getWorld().getName() + "," + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ(); }
    boolean isAltar(Location l) { return data.contains("altars." + key(l)); }
    private void save() { try { data.save(file); } catch (IOException e) { plugin.getLogger().warning("Could not save altars: " + e.getMessage()); } }

    void create(Location l, String id) { drop(key(l)); data.set("altars." + key(l), id); save(); }
    boolean remove(Location l) {
        if (!isAltar(l)) return false;
        drop(key(l)); data.set("altars." + key(l), null); save(); return true;
    }
    void resetForged() { data.set("forged", null); save(); }
    private void drop(String k) { TextDisplay d = labels.remove(k); if (d != null) d.remove(); }
    void shutdown() { new ArrayList<>(labels.keySet()).forEach(this::drop); floating.forEach(Entity::remove); }

    private void ambient() {
        ConfigurationSection all = data.getConfigurationSection("altars");
        if (all == null) return;
        double phase = System.currentTimeMillis() / 500.0;
        for (String k : all.getKeys(false)) {
            String[] s = k.split(",");
            World w = Bukkit.getWorld(s[0]);
            String id = all.getString(k);
            if (w == null || !plugin.relics.exists(id)) continue;
            int x = Integer.parseInt(s[1]), y = Integer.parseInt(s[2]), z = Integer.parseInt(s[3]);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            TextDisplay d = labels.get(k);
            if (d == null || !d.isValid()) {
                d = w.spawn(new Location(w, x + 0.5, y + 1.8, z + 0.5), TextDisplay.class, t -> {
                    t.setPersistent(false);
                    t.setBillboard(Display.Billboard.CENTER);
                });
                labels.put(k, d);
            }
            d.setText(Relicfall.color(plugin.relics.section(id).getString("name") + "\n&7Altar - right-click"));
            for (int i = 0; i < 2; i++) {
                double a = phase + i * Math.PI;
                w.spawnParticle(Particle.END_ROD, x + 0.5 + Math.cos(a), y + 1.1, z + 0.5 + Math.sin(a), 1, 0, 0, 0, 0);
            }
        }
    }

    @EventHandler public void onClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Location l = e.getClickedBlock().getLocation();
        if (!isAltar(l)) return;
        e.setCancelled(true);
        String id = data.getString("altars." + key(l));
        if (plugin.relics.exists(id)) plugin.menus.altar(e.getPlayer(), id, l);
    }

    @EventHandler(ignoreCancelled = true) public void onBreak(BlockBreakEvent e) {
        if (isAltar(e.getBlock().getLocation())) e.setCancelled(true);
    }

    void forge(Player p, String id, Location altar) {
        String k = key(altar);
        int limit = plugin.getConfig().getInt("max-forges-per-relic", 1);
        int made = data.getInt("forged." + id);
        if (busy.contains(k)) { plugin.msg(p, "The altar is busy."); return; }
        if (limit > 0 && made >= limit) { plugin.msg(p, "&cThis relic has already been claimed."); return; }
        ConfigurationSection rec = plugin.relics.section(id).getConfigurationSection("recipe");
        Map<Material, Integer> cost = new HashMap<>();
        if (rec != null) for (String m : rec.getKeys(false)) {
            Material mat = Material.matchMaterial(m);
            if (mat == null) { plugin.msg(p, "&cBad recipe material: " + m); return; }
            cost.put(mat, rec.getInt(m));
        }
        for (var c : cost.entrySet())
            if (!p.getInventory().containsAtLeast(new ItemStack(c.getKey()), c.getValue())) { plugin.msg(p, "&cMissing ingredients."); return; }
        cost.forEach((m, n) -> p.getInventory().removeItem(new ItemStack(m, n)));
        data.set("forged." + id, made + 1);
        save();
        busy.add(k);

        Location base = altar.clone().add(0.5, 1.2, 0.5);
        World w = base.getWorld();
        ItemStack relic = plugin.relics.create(id);
        ItemDisplay show = w.spawn(base, ItemDisplay.class, d -> { d.setPersistent(false); d.setItemStack(relic); });
        floating.add(show);
        int total = Math.max(20, plugin.getConfig().getInt("forge-seconds", 6) * 20);
        new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                if (t >= total) {
                    w.spawnParticle(Particle.TOTEM_OF_UNDYING, base.clone().add(0, 1.5, 0), 150, 0.4, 0.4, 0.4, 0.5);
                    w.strikeLightningEffect(base);
                    w.dropItem(base, relic).setGlowing(true);
                    show.remove(); floating.remove(show); busy.remove(k);
                    Bukkit.broadcastMessage(Relicfall.color("&6" + p.getName() + " &7forged " + plugin.relics.section(id).getString("name")));
                    cancel();
                    return;
                }
                double progress = (double) t / total;
                Location pos = base.clone().add(0, progress * 1.5, 0);
                pos.setYaw((float) (t * (6 + progress * 24)));
                show.teleport(pos);
                for (int i = 0; i < 4; i++) {
                    double a = t * 0.25 + i * Math.PI / 2, r = 2 * (1 - progress);
                    w.spawnParticle(Particle.ENCHANT, pos.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), 3, 0, 0, 0, 0);
                    w.spawnParticle(Particle.END_ROD, pos.clone().add(Math.cos(a) * r, -progress, Math.sin(a) * r), 1, 0, 0, 0, 0);
                }
                if (t % 10 == 0) w.playSound(base, "minecraft:block.note_block.chime", 1f, (float) (0.5 + progress * 1.5));
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }
}
