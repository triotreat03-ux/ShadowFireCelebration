package net.disastermc.sfc;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.scheduler.BukkitTask;

/** Animated follower counter, and live counts from Instagram's official API. */
final class FollowerModule {
    private static final Pattern COUNT = Pattern.compile("\"followers_count\"\\s*:\\s*(\\d+)");
    private final ShadowFireCelebration plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private BukkitTask counter, live;

    FollowerModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
    }

    void stop() {
        if (counter != null) counter.cancel();
        if (live != null) live.cancel();
        counter = live = null;
    }

    /** Counts up from zero to the current number on everyone's screen. */
    void count() {
        if (counter != null) counter.cancel();
        int target = plugin.legacy.followers();
        int[] tick = {0};
        counter = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            double done = Math.min(1, ++tick[0] / 80.0);
            int now = (int) Math.round(target * (1 - Math.pow(1 - done, 3)));
            show(String.format("&4&l%,d", now), "&fFOLLOWERS", done < 1 ? 500 : 5000);
            if (done >= 1) {
                plugin.soundAll("milestone");
                counter.cancel();
            }
        }, 0L, 2L);
    }

    void live(CommandSender sender) {
        String token = plugin.cfg.getString("instagram.access-token", "").trim();
        if (token.isEmpty()) {
            plugin.tell(sender, "followers.no-token");
            return;
        }
        if (live != null) live.cancel();
        long seconds = Math.max(60, plugin.cfg.getInt("instagram.check-seconds", 120));
        live = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> fetch(token), 0L, seconds * 20);
        plugin.tell(sender, "followers.live");
    }

    private void fetch(String token) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://graph.instagram.com/v26.0/me?fields=followers_count&access_token="
                    + URLEncoder.encode(token, StandardCharsets.UTF_8))).timeout(Duration.ofSeconds(15)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            Matcher m = COUNT.matcher(response.body());
            if (response.statusCode() != 200 || !m.find()) {
                plugin.getLogger().warning("Instagram follower check failed, HTTP " + response.statusCode() + ". Check the access token.");
                return;
            }
            int count = Integer.parseInt(m.group(1));
            Bukkit.getScheduler().runTask(plugin, () -> {
                int old = plugin.legacy.followers();
                if (count == old || live == null) return;
                plugin.legacy.setFollowers(count);
                if (count > old) show(String.format("&a&l+%,d", count - old), String.format("&f%,d FOLLOWERS", count), 3000);
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // The message is left out because it can contain the token.
            plugin.getLogger().warning("Instagram follower check failed: " + e.getClass().getSimpleName());
        }
    }

    private void show(String main, String sub, int millis) {
        Component a = ShadowFireCelebration.color(main), b = ShadowFireCelebration.color(sub);
        Title title = Title.title(a, b, Title.Times.times(Duration.ZERO, Duration.ofMillis(millis), Duration.ofMillis(300)));
        Bukkit.getOnlinePlayers().forEach(p -> p.showTitle(title));
    }
}
