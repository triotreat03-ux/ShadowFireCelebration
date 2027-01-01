package net.disastermc.sfc;

import java.util.ArrayList;
import java.util.List;

import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

/** Midnight Time Machine. Uses wall-clock time so server lag does not delay zero. */
final class CountdownModule implements Listener {
    private final ShadowFireCelebration plugin;
    private BukkitTask task, cleanup;
    private BossBar bar;
    private long endsAt, total, last;
    private final List<Entity> stageProps = new ArrayList<>();

    CountdownModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
    }

    void start(long seconds) {
        stop();
        total = Math.max(1, seconds);
        last = total + 1;
        endsAt = System.currentTimeMillis() + total * 1000;
        bar = BossBar.bossBar(plugin.msg("countdown.bar", "time", Logic.clock(total)), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
        Bukkit.getOnlinePlayers().forEach(p -> p.showBossBar(bar));
        plugin.broadcast("countdown.started", "time", Logic.clock(total));
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.safely("countdown", this::tick), 0L, 5L);
    }

    private void tick() {
        long left = (long) Math.ceil((endsAt - System.currentTimeMillis()) / 1000.0);
        if (left <= 0) {
            finish();
            return;
        }
        if (left == last) return;
        long previous = last;
        last = left;
        bar.name(plugin.msg("countdown.bar", "time", Logic.clock(left)));
        bar.progress(Math.max(0f, Math.min(1f, (float) left / total)));
        for (Player p : Bukkit.getOnlinePlayers()) p.sendActionBar(plugin.msg("countdown.actionbar", "time", Logic.clock(left)));
        for (int mark : plugin.cfg.getIntegerList("countdown.announce-at"))
            if (mark >= left && mark < previous && mark < total) plugin.broadcast("countdown.announce", "time", Logic.clock(mark));
        if (left <= 10) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                ShadowFireCelebration.title(p, plugin.msg("countdown.number", "n", left), plugin.msg("countdown.number-subtitle"));
                plugin.sound(p, "tick");
            }
        }
    }

    private void finish() {
        cancelTask();
        plugin.titleAll("countdown.zero");
        plugin.soundAll("zero");
        plugin.broadcast("countdown.finished");
        if (plugin.cfg.getBoolean("countdown.start-celebration", true)) plugin.sky.start(0);
        transform();
        if (plugin.cfg.getBoolean("show.after-countdown", true)) plugin.safely("show", plugin.showModule::start);
    }

    /** Raises a ring of red, black and white pillars around the stage, then removes them. */
    private void transform() {
        Location stage = plugin.location("stage");
        if (stage == null || !ShadowFireCelebration.loaded(stage)) return;
        Material[] colors = {Material.RED_CONCRETE, Material.BLACK_CONCRETE, Material.WHITE_CONCRETE, Material.SEA_LANTERN};
        double radius = plugin.cfg.getDouble("countdown.pillar-radius", 14);
        for (int i = 0; i < 16; i++) {
            double a = 2 * Math.PI * i / 16;
            stageProps.add(ShadowFireCelebration.block(stage, Math.cos(a) * radius, 0, Math.sin(a) * radius,
                    1f, 5f + (i % 2) * 2, 1f, colors[i % colors.length]));
        }
        cleanup = Bukkit.getScheduler().runTaskLater(plugin, () -> ShadowFireCelebration.removeAll(stageProps),
                20L * plugin.cfg.getInt("countdown.transformation-seconds", 300));
    }

    private void cancelTask() {
        if (task != null) task.cancel();
        task = null;
        if (bar != null) Bukkit.getOnlinePlayers().forEach(p -> p.hideBossBar(bar));
        bar = null;
    }

    void stop() {
        cancelTask();
        if (cleanup != null) cleanup.cancel();
        ShadowFireCelebration.removeAll(stageProps);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        if (bar != null) e.getPlayer().showBossBar(bar);
    }
}
