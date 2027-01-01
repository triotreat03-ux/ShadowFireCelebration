package net.disastermc.sfc;

import java.util.*;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.player.*;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

/** Parkour with ordered checkpoints. Teleporting, flying and gliding void the run. */
final class SpeedrunModule implements Listener {
    private static final class Run {
        final long started = System.currentTimeMillis();
        int next;
    }

    private final ShadowFireCelebration plugin;
    private final Map<UUID, Run> runs = new HashMap<>();
    private BukkitTask timer;

    SpeedrunModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
    }

    int checkpoints() {
        int n = 0;
        while (plugin.location("speedrun.checkpoints." + n) != null) n++;
        return n;
    }

    boolean running(Player p) {
        return runs.containsKey(p.getUniqueId());
    }

    void join(Player p) {
        Location start = plugin.location("speedrun.start"), finish = plugin.location("speedrun.finish");
        if (start == null || finish == null) {
            plugin.tell(p, "speedrun.not-setup");
            return;
        }
        runs.remove(p.getUniqueId());
        p.leaveVehicle();
        if (!p.teleport(start)) return;
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) p.setGameMode(GameMode.SURVIVAL);
        p.setFlying(false);
        p.setGliding(false);
        for (PotionEffectType type : List.of(PotionEffectType.SPEED, PotionEffectType.JUMP_BOOST,
                PotionEffectType.SLOW_FALLING, PotionEffectType.LEVITATION)) p.removePotionEffect(type);
        runs.put(p.getUniqueId(), new Run());
        plugin.tell(p, "speedrun.started", "limit", Logic.clock(limit()));
        if (timer == null) timer = Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.safely("speedrun", this::tick), 0L, 2L);
    }

    private int limit() {
        return plugin.cfg.getInt("speedrun.time-limit-seconds", 300);
    }

    private void tick() {
        for (UUID id : new ArrayList<>(runs.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                runs.remove(id);
                continue;
            }
            long elapsed = System.currentTimeMillis() - runs.get(id).started;
            if (elapsed > limit() * 1000L) fail(p, "speedrun.timeout");
            else p.sendActionBar(plugin.msg("speedrun.timer", "time", Logic.runTime(elapsed),
                    "done", runs.get(id).next, "total", checkpoints()));
        }
        if (runs.isEmpty() && timer != null) {
            timer.cancel();
            timer = null;
        }
    }

    void fail(Player p, String reason) {
        if (runs.remove(p.getUniqueId()) != null) plugin.tell(p, reason);
    }

    void stopAll() {
        runs.clear();
        if (timer != null) timer.cancel();
        timer = null;
    }

    @EventHandler(ignoreCancelled = true)
    public void move(PlayerMoveEvent e) {
        Run run = runs.get(e.getPlayer().getUniqueId());
        if (run == null || e instanceof PlayerTeleportEvent) return;
        Player p = e.getPlayer();
        if (p.isFlying() || p.isGliding() || p.isInsideVehicle()) {
            fail(p, "speedrun.cheat");
            return;
        }
        int total = checkpoints();
        double radius = plugin.cfg.getDouble("speedrun.checkpoint-radius", 1.5);
        Location target = plugin.location(run.next < total ? "speedrun.checkpoints." + run.next : "speedrun.finish");
        if (target == null || !target.getWorld().equals(e.getTo().getWorld()) || target.distanceSquared(e.getTo()) > radius * radius) return;
        if (run.next < total) {
            run.next++;
            plugin.tell(p, "speedrun.checkpoint", "done", run.next, "total", total);
            plugin.sound(p, "checkpoint");
            return;
        }
        finish(p, System.currentTimeMillis() - run.started);
    }

    private void finish(Player p, long time) {
        runs.remove(p.getUniqueId());
        var data = plugin.player(p.getUniqueId());
        long best = data.getLong("best", 0);
        boolean first = !data.getBoolean("champion");
        data.set("name", p.getName());
        data.set("champion", true);
        if (best == 0 || time < best) data.set("best", time);
        plugin.savePlayer(p.getUniqueId());
        plugin.broadcast("speedrun.finished", "player", p.getName(), "time", Logic.runTime(time));
        ShadowFireCelebration.title(p, plugin.msg("speedrun.champion.title"), plugin.msg("speedrun.champion.subtitle"));
        plugin.sound(p, "finish");
        plugin.gifts.run(p, plugin.rewards.getStringList(first ? "speedrun.first-completion-commands" : "speedrun.repeat-commands"));
    }

    List<String> top(int limit) {
        return plugin.allPlayers().values().stream()
                .filter(d -> d.getLong("best", 0) > 0)
                .sorted(Comparator.comparingLong(d -> d.getLong("best")))
                .limit(limit)
                .map(d -> d.getString("name", "?") + " &7- &f" + Logic.runTime(d.getLong("best")))
                .toList();
    }

    @EventHandler(ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
        fail(e.getPlayer(), "speedrun.cheat");
    }

    @EventHandler(ignoreCancelled = true)
    public void fly(PlayerToggleFlightEvent e) {
        if (e.isFlying()) fail(e.getPlayer(), "speedrun.cheat");
    }

    @EventHandler(ignoreCancelled = true)
    public void glide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity() instanceof Player p) fail(p, "speedrun.cheat");
    }

    @EventHandler(ignoreCancelled = true)
    public void gamemode(PlayerGameModeChangeEvent e) {
        fail(e.getPlayer(), "speedrun.cheat");
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        runs.remove(e.getPlayer().getUniqueId());
    }
}
