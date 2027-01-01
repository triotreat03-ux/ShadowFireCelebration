package net.disastermc.sfc;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.scheduler.BukkitTask;

/** Fireworks shows, the giant follower hologram and the main celebration. */
final class SkyModule implements Listener {
    private final ShadowFireCelebration plugin;
    private BukkitTask show;
    private final List<Entity> holograms = new ArrayList<>();
    private int step, secondsLeft;

    SkyModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
    }

    boolean running() {
        return show != null;
    }

    void start(int seconds) {
        stop();
        plugin.stopFinale();
        secondsLeft = seconds > 0 ? seconds : plugin.cfg.getInt("celebration.duration-seconds", 600);
        plugin.broadcast("celebration.started");
        plugin.titleAll("celebration.titles", "followers", plugin.legacy.followers());
        plugin.soundAll("start");
        Location stage = plugin.location("stage");
        if (stage != null && ShadowFireCelebration.loaded(stage)) {
            holograms.add(ShadowFireCelebration.hologram(
                    stage.clone().add(0, plugin.cfg.getDouble("celebration.hologram-height", 18), 0),
                    plugin.msg("celebration.giant", "followers", String.format("%,d", plugin.legacy.followers())),
                    (float) plugin.cfg.getDouble("celebration.hologram-scale", 10)));
        }
        show = Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.safely("sky", () -> {
            volley(step++);
            if (--secondsLeft <= 0) {
                stop();
                plugin.chaos.stop();
                plugin.broadcast("celebration.ended");
                plugin.finale();
            }
        }), 0L, 20L);
    }

    void stop() {
        if (show != null) show.cancel();
        show = null;
        ShadowFireCelebration.removeAll(holograms);
    }

    /** One step of the sequence: ring, fountain, then scattered bursts. */
    void volley(int n) {
        int every = Math.max(1, plugin.cfg.getInt("fireworks.seconds-between-volleys", 2));
        if (n % every != 0 || plugin.showModule.quiet()) return;
        Location center = plugin.location("stage");
        if (center == null) {
            var online = new ArrayList<>(Bukkit.getOnlinePlayers());
            if (online.isEmpty()) return;
            center = online.get(ThreadLocalRandom.current().nextInt(online.size())).getLocation();
        }
        if (!ShadowFireCelebration.loaded(center)) return;
        int count = Math.min(24, plugin.cfg.getInt("fireworks.per-volley", 8));
        double radius = plugin.cfg.getDouble("fireworks.radius", 12);
        int pattern = (n / every) % 3;
        for (int i = 0; i < count; i++) {
            double angle = 2 * Math.PI * i / count;
            double r = pattern == 0 ? radius : pattern == 1 ? 2 : ThreadLocalRandom.current().nextDouble(radius);
            Location at = center.clone().add(Math.cos(angle) * r, 1, Math.sin(angle) * r);
            if (ShadowFireCelebration.loaded(at)) launch(at, (i + n) % 3, pattern);
        }
    }

    void launch(Location at, int theme, int pattern) {
        List<String> themes = plugin.cfg.getStringList("fireworks.colors");
        Color color = Color.RED;
        if (!themes.isEmpty()) {
            try {
                color = Color.fromRGB(Integer.parseInt(themes.get(theme % themes.size()).replace("#", ""), 16));
            } catch (IllegalArgumentException e) {
                color = Color.RED;
            }
        }
        FireworkEffect.Type type = pattern == 0 ? FireworkEffect.Type.BALL_LARGE
                : pattern == 1 ? FireworkEffect.Type.STAR : FireworkEffect.Type.BURST;
        FireworkEffect effect = FireworkEffect.builder().with(type).withColor(color).withFade(Color.WHITE)
                .trail(true).flicker(pattern == 2).build();
        ShadowFireCelebration.spawn(at, Firework.class, f -> {
            FireworkMeta meta = f.getFireworkMeta();
            meta.addEffect(effect);
            meta.setPower(1 + pattern % 2);
            f.setFireworkMeta(meta);
        });
    }

    @EventHandler
    public void noFireworkDamage(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Firework f && f.getScoreboardTags().contains(ShadowFireCelebration.TEMP_TAG))
            e.setCancelled(true);
    }
}
