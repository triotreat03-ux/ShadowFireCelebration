package net.disastermc.sfc;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

/** Plays the Short with sound. Frames and audio live in a resource pack; each frame is four font characters. */
final class VideoModule implements Listener {
    private static final UUID PACK = UUID.nameUUIDFromBytes("sfc-video".getBytes());
    private static final String SOUND = "sfc:short";
    private static final Key FONT = Key.key("sfc", "video");
    private static final Key ART = Key.key("sfc", "art");

    private final ShadowFireCelebration plugin;
    private final Set<UUID> loaded = new HashSet<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private TextDisplay screen;
    private Chunk held;

    private final YamlConfiguration art, pack;

    VideoModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
        this.art = jarYaml("art.yml");
        this.pack = jarYaml("pack.yml");
        Bukkit.getOnlinePlayers().forEach(this::offer);
    }

    /** Read from the jar, so that an old config.yml can never point at an old pack. */
    private YamlConfiguration jarYaml(String name) {
        try (var in = plugin.getResource(name)) {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void offer(Player p) {
        p.addResourcePack(PACK, pack.getString("url"), HexFormat.of().parseHex(pack.getString("sha1")),
                "ShadowFire HD pack (38 MB): video with sound, sharp pictures and text", false);
    }

    /** True if the pack has a sharp copy of this picture. A replaced file has a different size. */
    boolean hasArt(String key, long bytes) {
        return art.contains(key) && art.getLong(key + ".bytes") == bytes;
    }

    /**
     * Adds a sharp picture for players with the pack and hides the fallback from them.
     * The caller positions and scales the returned display using artScale and artLift.
     */
    TextDisplay art(Location at, String key, Collection<? extends Entity> fallback) {
        Component text = Component.text(art.getString(key + ".text"), NamedTextColor.WHITE).font(ART);
        TextDisplay display = ShadowFireCelebration.spawn(at, TextDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.text(text);
            d.setLineWidth(100_000);
            d.setBillboard(Display.Billboard.VERTICAL);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setViewRange(8f);
        });
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!loaded.contains(p.getUniqueId())) continue;
            p.showEntity(plugin, display);
            fallback.forEach(e -> p.hideEntity(plugin, e));
        }
        return display;
    }

    float artScale(String key, double blocks) {
        return (float) (blocks * 40 / art.getInt(key + ".width"));
    }

    /** How far the picture reaches below the display's position, in blocks. */
    float artLift(String key, float scale) {
        return art.getInt(key + ".below") * scale / 40;
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        offer(e.getPlayer());
    }

    @EventHandler
    public void status(PlayerResourcePackStatusEvent e) {
        if (!PACK.equals(e.getID())) return;
        if (e.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
            loaded.add(e.getPlayer().getUniqueId());
            plugin.cake.remove(); // rebuilt within seconds, now with the sharp pictures
        } else loaded.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        loaded.remove(e.getPlayer().getUniqueId());
    }

    /** The picture and the sound for one frame: top two tiles, step back, bottom two tiles. */
    private static Component frame(int n) {
        int c = 0xE000 + n * 4;
        String text = "" + (char) c + '\uF801' + (char) (c + 1) + '\uF801' + '\uF802'
                + (char) (c + 2) + '\uF801' + (char) (c + 3) + '\uF801';
        return Component.text(text, NamedTextColor.WHITE).font(FONT);
    }

    /** Only players who loaded the pack can see the screen; others would see missing characters. */
    void play(Location base) {
        stop();
        float scale = (float) plugin.cfg.getDouble("video.scale", 1.25);
        int frames = plugin.cfg.getInt("video.frames", 452), fps = Math.max(1, plugin.cfg.getInt("video.fps", 15));
        Location at = base.clone().add(0, 256 * scale / 40 + 1, 0);
        at.setYaw(0);
        at.setPitch(0);
        held = at.getChunk();
        held.addPluginChunkTicket(plugin);
        screen = ShadowFireCelebration.spawn(at, TextDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.text(frame(0));
            d.setLineWidth(100_000);
            d.setBillboard(Display.Billboard.VERTICAL);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setViewRange(8f);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale, scale, scale), new AxisAngle4f()));
        });
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!loaded.contains(p.getUniqueId())) continue;
            p.showEntity(plugin, screen);
            p.playSound(p, SOUND, SoundCategory.MASTER, 1f, 1f);
        }
        long start = System.currentTimeMillis();
        int[] last = {0};
        TextDisplay current = screen;
        // The frame follows the clock, so the picture stays in step with the sound.
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.safely("video", () -> {
            int n = (int) ((System.currentTimeMillis() - start) * fps / 1000);
            if (n >= frames || !current.isValid()) stop();
            else if (n != last[0]) current.text(frame(last[0] = n));
        }), 1L, 1L));
    }

    void playLater(Location base, long ticks) {
        stop();
        tasks.add(Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.safely("video", () -> play(base)), ticks));
    }

    void stop() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        if (screen != null) {
            screen.remove();
            Bukkit.getOnlinePlayers().forEach(p -> p.stopSound(SOUND, SoundCategory.MASTER));
        }
        screen = null;
        if (held != null) held.removePluginChunkTicket(plugin);
        held = null;
    }
}
