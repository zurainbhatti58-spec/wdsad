package relicfall;

import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import java.util.*;
import java.util.function.Consumer;

final class Abilities implements Listener {
    enum Type { DASH, SLAM, BEAM, NOVA, PULL, BARRIER, BLINK, STORM, DRAIN, LEAP }

    private final Relicfall plugin;
    private final Map<String, Long> cooldowns = new HashMap<>();

    Abilities(Relicfall plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::hud, 5L, 5L);
    }

    private double left(Player p, String id, String slot) {
        return Math.max(0, (cooldowns.getOrDefault(p.getUniqueId() + id + slot, 0L) - System.currentTimeMillis()) / 1000.0);
    }

    private void hud() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String id = plugin.relics.idOf(p.getInventory().getItemInMainHand());
            if (id == null) continue;
            StringJoiner bar = new StringJoiner("  &8|  ");
            for (String slot : List.of("primary", "secondary")) {
                String name = plugin.relics.section(id).getString("abilities." + slot + ".name");
                if (name == null) continue;
                double t = left(p, id, slot);
                bar.add(t > 0 ? "&7" + name + " &c" + String.format("%.1fs", t) : "&f" + name + " &aREADY");
            }
            p.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(Relicfall.color(bar.toString())));
        }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        var block = e.getClickedBlock();
        if (block != null && (plugin.altars.isAltar(block.getLocation())
                || (!p.isSneaking() && block.getState() instanceof InventoryHolder))) return;
        String id = plugin.relics.idOf(e.getItem());
        if (id == null) return;
        String slot = p.isSneaking() ? "secondary" : "primary";
        ConfigurationSection a = plugin.relics.section(id).getConfigurationSection("abilities." + slot);
        if (a == null) return;
        e.setCancelled(true);
        if (!a.getBoolean("enabled", true) || left(p, id, slot) > 0) return;
        if (plugin.getConfig().getStringList("disabled-worlds").contains(p.getWorld().getName())) return;
        Type type;
        try { type = Type.valueOf(a.getString("type", "").toUpperCase()); }
        catch (IllegalArgumentException ex) { plugin.msg(p, "&cBad ability type in config."); return; }
        if (cast(p, type, a))
            cooldowns.put(p.getUniqueId() + id + slot, System.currentTimeMillis() + (long) (a.getDouble("cooldown", 10) * 1000));
    }

    private boolean cast(Player p, Type type, ConfigurationSection a) {
        double radius = a.getDouble("radius", 4), range = a.getDouble("range", 12), power = a.getDouble("power", 1.5);
        Location at = p.getLocation();
        Vector look = at.getDirection();
        switch (type) {
            case DASH -> {
                p.setVelocity(look.clone().multiply(power).setY(0.35));
                Set<UUID> hit = new HashSet<>();
                animate(10, t -> {
                    puff(p.getLocation().add(0, 1, 0), a, 12);
                    for (LivingEntity v : near(p, p.getLocation(), 2)) if (hit.add(v.getUniqueId())) strike(p, v, a);
                });
            }
            case LEAP -> {
                p.setVelocity(look.clone().multiply(power * 0.6).setY(power * 0.7));
                ring(at, 2, a);
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 60, 0));
            }
            case SLAM -> {
                p.setVelocity(new Vector(0, 0.7, 0));
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!p.isOnline() || p.isDead()) return;
                    Location c = p.getLocation();
                    animate(8, t -> ring(c, radius * (t + 1) / 8.0, a));
                    for (LivingEntity v : near(p, c, radius)) if (strike(p, v, a)) v.setVelocity(new Vector(0, power * 0.5, 0));
                }, 12L);
            }
            case NOVA -> {
                animate(12, t -> ring(at.clone().add(0, 0.5, 0), radius * (t + 1) / 12.0, a));
                near(p, at, radius).forEach(v -> strike(p, v, a));
            }
            case PULL -> {
                animate(12, t -> ring(at.clone().add(0, 1, 0), radius * (12 - t) / 12.0, a));
                for (LivingEntity v : near(p, at, radius))
                    if (strike(p, v, a)) v.setVelocity(at.toVector().subtract(v.getLocation().toVector()).normalize().multiply(power).setY(0.3));
            }
            case STORM -> {
                var targets = near(p, at, radius);
                if (targets.isEmpty()) { plugin.msg(p, "No targets nearby."); return false; }
                for (LivingEntity v : targets) { v.getWorld().strikeLightningEffect(v.getLocation()); strike(p, v, a); }
            }
            case BARRIER -> {
                int ticks = (int) (a.getDouble("duration", 6) * 20);
                p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, ticks, Math.max(0, (int) power - 1)));
                p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, ticks, 0));
                animate(Math.min(ticks, 100), t -> {
                    double ang = t * 0.4;
                    for (int i = 0; i < 3; i++) {
                        double x = ang + i * Math.PI * 2 / 3;
                        puff(p.getLocation().add(Math.cos(x), 0.4 + (t % 20) / 14.0, Math.sin(x)), a, 1);
                    }
                });
            }
            case BEAM, BLINK, DRAIN -> {
                var ray = p.getWorld().rayTrace(p.getEyeLocation(), look, range, FluidCollisionMode.NEVER, true, 0.6,
                    en -> en instanceof LivingEntity && !en.equals(p) && !(en instanceof ArmorStand));
                LivingEntity target = ray != null && ray.getHitEntity() instanceof LivingEntity l ? l : null;
                if (type != Type.BEAM && target == null) { plugin.msg(p, "No target in sight."); return false; }
                if (type == Type.BLINK) {
                    Location to = target.getLocation().subtract(target.getLocation().getDirection().setY(0).multiply(1.5));
                    if (!to.getBlock().isPassable() || !to.clone().add(0, 1, 0).getBlock().isPassable()) to = target.getLocation();
                    puff(at.add(0, 1, 0), a, 40);
                    p.teleport(to);
                    puff(to.clone().add(0, 1, 0), a, 40);
                    strike(p, target, a);
                } else {
                    Location start = p.getEyeLocation().subtract(0, 0.3, 0);
                    double len = ray == null ? range : ray.getHitPosition().distance(start.toVector());
                    for (double d = 1; d < len; d += 0.4) {
                        Location point = start.clone().add(look.clone().multiply(d));
                        puff(point, a, 2);
                    }
                    if (target != null && strike(p, target, a) && type == Type.DRAIN) {
                        var max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
                        p.setHealth(Math.min(max, p.getHealth() + a.getDouble("damage") * 0.5));
                    }
                }
            }
        }
        p.getWorld().playSound(p.getLocation(), a.getString("sound", "minecraft:entity.evoker.cast_spell"), 1f, 1f);
        return true;
    }

    private List<LivingEntity> near(Player p, Location c, double r) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity en : c.getWorld().getNearbyEntities(c, r, r, r))
            if (en instanceof LivingEntity l && !en.equals(p) && !(en instanceof ArmorStand)) out.add(l);
        return out;
    }

    /** Damage goes through normal events, so claim and PvP plugins can block it. */
    private boolean strike(Player p, LivingEntity v, ConfigurationSection a) {
        if (v instanceof Player o && (!v.getWorld().getPVP() || o.getGameMode() == GameMode.CREATIVE
                || o.getGameMode() == GameMode.SPECTATOR)) return false;
        double before = v.getHealth() + v.getAbsorptionAmount();
        double dmg = a.getDouble("damage", 4);
        if (dmg > 0) {
            v.damage(dmg, p);
            if (v.getHealth() + v.getAbsorptionAmount() >= before) return false;
        }
        String fx = a.getString("effect", "");
        if (!fx.isEmpty()) {
            PotionEffectType t = Registry.EFFECT.get(NamespacedKey.minecraft(fx.toLowerCase()));
            if (t != null) v.addPotionEffect(new PotionEffect(t, (int) (a.getDouble("duration", 4) * 20), a.getInt("amplifier", 0)));
        }
        return true;
    }

    private void animate(int ticks, Consumer<Integer> frame) {
        new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                if (t >= ticks) { cancel(); return; }
                frame.accept(t++);
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void ring(Location c, double r, ConfigurationSection a) {
        for (int i = 0; i < 32; i++) {
            double x = i * Math.PI / 16;
            puff(c.clone().add(Math.cos(x) * r, 0.15, Math.sin(x) * r), a, 1);
        }
    }

    private void puff(Location l, ConfigurationSection a, int n) {
        Color col = Color.fromRGB(Integer.parseInt(a.getString("color", "FFFFFF"), 16));
        l.getWorld().spawnParticle(Particle.DUST, l, n, 0.12, 0.12, 0.12, 0, new Particle.DustOptions(col, 1.3f));
        try {
            Particle extra = Particle.valueOf(a.getString("particle", "CRIT").toUpperCase());
            if (extra.getDataType() == Void.class) l.getWorld().spawnParticle(extra, l, 1, 0.1, 0.1, 0.1, 0.01);
        } catch (IllegalArgumentException ignored) { }
    }
}
