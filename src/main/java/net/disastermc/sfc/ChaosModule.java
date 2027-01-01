package net.disastermc.sfc;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

/** Timed mini-events. Only one runs at a time, and speedrunners are left alone. */
final class ChaosModule implements Listener {
    static final List<String> TYPES = List.of("lowgravity", "speed", "fireworkrain", "disco", "chickens", "snow");
    private final ShadowFireCelebration plugin;
    private final Map<String, Long> readyAt = new HashMap<>();
    private final List<Entity> mobs = new ArrayList<>();
    private final Map<UUID, Integer> scores = new HashMap<>();
    private final Map<UUID, List<PotionEffectType>> given = new HashMap<>();
    private BukkitTask task, auto;
    private String active;
    private int left;

    ChaosModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
        auto = newAutoTask();
    }

    private BukkitTask newAutoTask() {
        long every = 20L * Math.max(60, plugin.events.getInt("auto.every-seconds", 180));
        return Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (plugin.events.getBoolean("auto.enabled", true) && plugin.sky.running() && active == null)
                plugin.safely("chaos", () -> start(Bukkit.getConsoleSender(), "random"));
        }, every, every);
    }

    void reload() {
        stop();
        auto.cancel();
        auto = newAutoTask();
    }

    void start(CommandSender sender, String type) {
        long now = System.currentTimeMillis();
        if (type.equals("random")) {
            List<String> ready = TYPES.stream()
                    .filter(t -> plugin.events.getBoolean(t + ".enabled", true) && readyAt.getOrDefault(t, 0L) <= now).toList();
            if (ready.isEmpty()) {
                plugin.tell(sender, "chaos.cooldown");
                return;
            }
            type = ready.get(ThreadLocalRandom.current().nextInt(ready.size()));
        }
        if (!TYPES.contains(type) || !plugin.events.getBoolean(type + ".enabled", true)) {
            plugin.tell(sender, "chaos.unknown", "types", String.join(", ", TYPES));
            return;
        }
        if (active != null) {
            plugin.tell(sender, "chaos.busy");
            return;
        }
        if (readyAt.getOrDefault(type, 0L) > now) {
            plugin.tell(sender, "chaos.cooldown");
            return;
        }
        active = type;
        left = Math.min(600, Math.max(5, plugin.events.getInt(type + ".duration-seconds", 30)));
        readyAt.put(type, now + 1000L * (left + plugin.events.getInt(type + ".cooldown-seconds", 120)));
        plugin.broadcast("chaos.started." + type);
        plugin.soundAll("chaos");
        if (type.equals("chickens")) spawnChickens();
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.safely("chaos", this::tick), 0L, 20L);
    }

    private void spawnChickens() {
        Location center = plugin.location("stage");
        if (center == null || !ShadowFireCelebration.loaded(center)) return;
        int count = Math.min(30, plugin.events.getInt("chickens.count", 12));
        for (int i = 0; i < count; i++) {
            Location at = center.clone().add(ThreadLocalRandom.current().nextDouble(-6, 6), 0.5,
                    ThreadLocalRandom.current().nextDouble(-6, 6));
            if (ShadowFireCelebration.loaded(at))
                mobs.add(ShadowFireCelebration.spawn(at, Chicken.class, c -> {
                    c.setGlowing(true);
                    c.customName(plugin.msg("chaos.chicken-name"));
                }));
        }
    }

    private void tick() {
        if (left-- <= 0) {
            stop();
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.speedrun.running(p)) continue;
            var random = ThreadLocalRandom.current();
            Location above = p.getLocation().add(0, 2.2, 0);
            switch (active) {
                case "lowgravity" -> {
                    effect(p, PotionEffectType.JUMP_BOOST, 1);
                    effect(p, PotionEffectType.SLOW_FALLING, 0);
                }
                case "speed" -> effect(p, PotionEffectType.SPEED, 1);
                case "disco" -> {
                    Color[] colors = {Color.RED, Color.WHITE, Color.SILVER};
                    for (int i = 0; i < 12; i++)
                        p.spawnParticle(Particle.DUST, above.clone().add(random.nextDouble(-3, 3), random.nextDouble(-1, 1),
                                random.nextDouble(-3, 3)), 2, new Particle.DustOptions(colors[random.nextInt(3)], 2f));
                }
                case "snow" -> p.spawnParticle(Particle.SNOWFLAKE, above.add(0, 2, 0), 80, 5, 2, 5, 0.01);
                case "fireworkrain" -> {
                    if (random.nextInt(3) == 0)
                        plugin.sky.launch(p.getLocation().add(random.nextDouble(-5, 5), 8, random.nextDouble(-5, 5)), random.nextInt(3), 2);
                }
                default -> { }
            }
        }
    }

    /** Short effects refreshed each second, and only if the player has none of that type already. */
    private void effect(Player p, PotionEffectType type, int amplifier) {
        PotionEffect current = p.getPotionEffect(type);
        List<PotionEffectType> mine = given.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>());
        if (current != null && !mine.contains(type)) return;
        p.addPotionEffect(new PotionEffect(type, 60, amplifier, true, false));
        if (!mine.contains(type)) mine.add(type);
    }

    void stop() {
        if (task != null) task.cancel();
        task = null;
        given.clear(); // effects last 3 seconds at most and expire by themselves
        ShadowFireCelebration.removeAll(mobs);
        if ("chickens".equals(active) && !scores.isEmpty()) {
            var best = Collections.max(scores.entrySet(), Map.Entry.comparingByValue());
            String name = Bukkit.getOfflinePlayer(best.getKey()).getName();
            plugin.broadcast("chaos.winner", "player", name, "score", best.getValue());
        }
        if (active != null) plugin.broadcast("chaos.ended");
        active = null;
        scores.clear();
    }

    @EventHandler
    public void tag(EntityDamageByEntityEvent e) {
        if (!mobs.contains(e.getEntity())) return;
        e.setCancelled(true);
        if (e.getDamager() instanceof Player p) {
            mobs.remove(e.getEntity());
            e.getEntity().remove();
            scores.merge(p.getUniqueId(), 1, Integer::sum);
            p.sendActionBar(plugin.msg("chaos.score", "score", scores.get(p.getUniqueId())));
        }
    }

    @EventHandler
    public void protect(EntityDamageEvent e) {
        if (mobs.contains(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void noDrops(EntityDeathEvent e) {
        if (e.getEntity().getScoreboardTags().contains(ShadowFireCelebration.TEMP_TAG)) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }
}
