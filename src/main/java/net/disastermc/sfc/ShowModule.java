package net.disastermc.sfc;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.*;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/** Logos, banners and a GIF "video" from plugins/ShadowFireCelebration/media rise out of the ground. */
final class ShowModule {
    private record Media(String name, List<Component> frames, int cols, int rows, long bytes) {}

    private final ShadowFireCelebration plugin;
    private final List<Entity> screens = new ArrayList<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private final List<org.bukkit.Chunk> held = new ArrayList<>();
    private int generation;
    private long quietUntil;

    boolean quiet() {
        return System.currentTimeMillis() < quietUntil;
    }

    ShowModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
        File folder = new File(plugin.getDataFolder(), "media");
        folder.mkdirs();
        String[] present = folder.list((d, n) -> n.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|gif)"));
        if (present != null && present.length == 0) {
            plugin.saveResource("media/logo.png", false);
            plugin.saveResource("media/banner.png", false);
        }
    }

    /** Reads the files off the main thread, then builds the screens on it. */
    void start() {
        stop();
        if (plugin.location("stage") == null) {
            plugin.getLogger().warning("Show skipped: run /sfc setup auto or /sfc setup stage first.");
            return;
        }
        int mine = generation;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<Media> media = load(new File(plugin.getDataFolder(), "media").listFiles(File::isFile));
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (mine == generation) plugin.safely("show", () -> raise(media));
            });
        });
    }

    void stop() {
        generation++;
        quietUntil = 0;
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        ShadowFireCelebration.removeAll(screens);
        held.forEach(c -> c.removePluginChunkTicket(plugin));
        held.clear();
    }

    private List<Media> load(File[] files) {
        List<Media> out = new ArrayList<>();
        if (files == null) return out;
        Arrays.sort(files);
        for (File f : files) {
            String name = f.getName().toLowerCase(Locale.ROOT);
            boolean gif = name.endsWith(".gif");
            if (!gif && !name.endsWith(".png") && !name.endsWith(".jpg") && !name.endsWith(".jpeg")) continue;
            try {
                int cols = Math.max(8, Math.min(128, plugin.cfg.getInt(gif ? "show.video-columns" : "show.logo-pixels", gif ? 64 : 112)));
                List<BufferedImage> raw = gif ? gifFrames(f, Math.max(1, plugin.cfg.getInt("show.max-frames", 120))) : List.of();
                if (!gif) {
                    BufferedImage image = ImageIO.read(f);
                    if (image != null) raw = List.of(image);
                }
                if (raw.isEmpty()) continue;
                // Wide banners need more columns to stay readable.
                if (!gif && wide(raw.get(0).getWidth(), raw.get(0).getHeight()))
                    cols = Math.max(8, Math.min(160, plugin.cfg.getInt("show.banner-pixels", 144)));
                int columns = cols;
                double ratio = plugin.cfg.getDouble("show.pixel-ratio", 0.8);
                int w = raw.get(0).getWidth(), h = raw.get(0).getHeight();
                int rows = Math.max(1, Math.min(96, (int) Math.round(columns * ratio * h / w)));
                out.add(new Media(name, raw.stream().map(i -> text(i, columns, rows)).toList(), columns, rows, f.length()));
            } catch (Exception e) {
                plugin.getLogger().warning("Could not read media file " + f.getName() + ": " + e.getMessage());
            }
        }
        // The video goes first so that it takes the centre.
        out.sort(Comparator.comparing((Media m) -> !m.name().endsWith(".gif")));
        return out;
    }

    private static boolean wide(int width, int height) {
        return width > height * 2.5;
    }

    /** One picture or GIF at one place, used by the story staircase. */
    void play(File file, Location at, double width, String fallback) {
        stop();
        int mine = generation;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<Media> media = load(file.isFile() ? new File[]{file} : null);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (mine != generation || !ShadowFireCelebration.loaded(at)) return;
                if (!media.isEmpty()) screen(media.get(0), at, width, 0, 1);
                else if (fallback != null) screens.add(ShadowFireCelebration.hologram(at, ShadowFireCelebration.color(fallback), 6f));
            });
        });
    }

    /** A picture made in memory (such as the milestone card), shown at the same place and size as play(). */
    void playImage(java.awt.image.BufferedImage image, Location at, double width) {
        stop();
        if (!ShadowFireCelebration.loaded(at)) return;
        int cols = Math.max(8, Math.min(160, plugin.cfg.getInt("show.banner-pixels", 144)));
        int rows = Math.max(1, Math.min(96, (int) Math.round(cols * plugin.cfg.getDouble("show.pixel-ratio", 0.8) * image.getHeight() / image.getWidth())));
        screen(new Media("card", List.of(text(image, cols, rows)), cols, rows, -1), at, width, 0, 1);
    }

    /** Evenly sampled, fully composited GIF frames. */
    private List<BufferedImage> gifFrames(File file, int max) throws IOException {
        List<BufferedImage> out = new ArrayList<>();
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(in);
                int count = reader.getNumImages(true);
                int step = Math.max(1, (count + max - 1) / max);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                Node screen = child(reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0"), "LogicalScreenDescriptor");
                if (screen != null) {
                    width = number(screen, "logicalScreenWidth");
                    height = number(screen, "logicalScreenHeight");
                }
                if ((long) width * height > 4_000_000) throw new IOException("GIF is too large, resize it to about 480 px wide");
                BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                for (int i = 0; i < count; i++) {
                    Node meta = reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                    Node pos = child(meta, "ImageDescriptor"), control = child(meta, "GraphicControlExtension");
                    BufferedImage part = reader.read(i);
                    int x = number(pos, "imageLeftPosition"), y = number(pos, "imageTopPosition");
                    Graphics2D g = canvas.createGraphics();
                    g.drawImage(part, x, y, null);
                    g.dispose();
                    if (i % step == 0) {
                        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                        Graphics2D c = copy.createGraphics();
                        c.drawImage(canvas, 0, 0, null);
                        c.dispose();
                        out.add(copy);
                    }
                    if (control != null && control.getAttributes().getNamedItem("disposalMethod")
                            .getNodeValue().equals("restoreToBackgroundColor")) {
                        Graphics2D clear = canvas.createGraphics();
                        clear.setBackground(new java.awt.Color(0, 0, 0, 0));
                        clear.clearRect(x, y, part.getWidth(), part.getHeight());
                        clear.dispose();
                    }
                }
            } finally {
                reader.dispose();
            }
        }
        return out;
    }

    private static Node child(Node parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (n.getNodeName().equals(name)) return n;
        return null;
    }

    private static int number(Node node, String attribute) {
        NamedNodeMap map = node.getAttributes();
        return Integer.parseInt(map.getNamedItem(attribute).getNodeValue());
    }

    /** One coloured character per pixel. Transparent areas become black. */
    Component text(BufferedImage source, int cols, int rows) {
        BufferedImage small = new BufferedImage(cols, rows, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = small.createGraphics();
        // Area averaging keeps edges and lettering clearer than plain resizing.
        g.drawImage(source.getScaledInstance(cols, rows, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g.dispose();
        String pixel = plugin.cfg.getString("show.pixel-char", "\u2588");
        TextComponent.Builder out = Component.text();
        for (int y = 0; y < rows; y++) {
            StringBuilder run = new StringBuilder();
            int colour = small.getRGB(0, y) & 0xFCFCFC;
            for (int x = 0; x < cols; x++) {
                int next = small.getRGB(x, y) & 0xFCFCFC; // 6-bit colour: clearer than 5-bit, still fewer packets than full colour
                if (next != colour) {
                    out.append(Component.text(run.toString(), TextColor.color(colour)));
                    run.setLength(0);
                    colour = next;
                }
                run.append(pixel);
            }
            out.append(Component.text(run.toString(), TextColor.color(colour)));
            if (y < rows - 1) out.append(Component.newline());
        }
        return out.build();
    }

    private void raise(List<Media> media) {
        Location stage = plugin.location("stage");
        if (stage == null) return;
        stage.getWorld().getChunkAt(stage); // loads the stage chunk so the show cannot silently skip
        double distance = plugin.cfg.getDouble("show.screen-distance", 90);
        double main = plugin.cfg.getDouble("show.logo-blocks", 46);
        int seconds = Math.max(2, plugin.cfg.getInt("show.rise-seconds", 6));
        // One full set of screens on each of the four sides, all facing the stage.
        for (int side = 0; side < 4; side++) {
            double yaw = Math.toRadians(stage.getYaw() + side * 90);
            double fx = -Math.sin(yaw), fz = Math.cos(yaw);
            Location centre = stage.clone().add(fx * distance, 0, fz * distance);
            raiseSide(media, centre, -fz, fx, main, seconds);
            dust(centre, main, seconds);
        }
        quietUntil = System.currentTimeMillis() + 1000L * plugin.cfg.getInt("show.quiet-fireworks-seconds", 25);
        plugin.soundAll("zero");
        tasks.add(Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.safely("quote", this::quote),
                20L * plugin.cfg.getInt("show.quote-after-seconds", 15)));
    }

    private void quote() {
        var times = net.kyori.adventure.title.Title.Times.times(java.time.Duration.ofSeconds(1),
                java.time.Duration.ofSeconds(6), java.time.Duration.ofSeconds(2));
        var title = net.kyori.adventure.title.Title.title(plugin.msg("show.quote-top"), plugin.msg("show.quote-bottom"), times);
        Bukkit.getOnlinePlayers().forEach(p -> p.showTitle(title));
        plugin.soundAll("start");
    }

    private void raiseSide(List<Media> media, Location centre, double rx, double rz, double main, int seconds) {
        double side = main * 0.6;
        if (media.isEmpty()) {
            hold(centre);
            TextDisplay title = ShadowFireCelebration.hologram(centre, plugin.msg("show.fallback"), 14f);
            screens.add(title);
            rise(title, 14f, 10f, 0, seconds);
        }
        // Banners (very wide pictures) hang above the centre screen; everything else stands side by side.
        List<Media> banners = media.stream().filter(m -> m.rows() * 10 * 2.5 < m.cols() * 8).toList();
        List<Media> others = media.stream().filter(m -> !banners.contains(m)).toList();
        float top = 0;
        for (int i = 0; i < Math.min(3, others.size()); i++) {
            double offset = i == 0 ? 0 : (i == 1 ? 1 : -1) * (main / 2 + side / 2 + 1);
            Location at = centre.clone().add(rx * offset, 0, rz * offset);
            float height = screen(others.get(i), at, i == 0 ? main : side, 0, seconds);
            if (i == 0) top = height + 1;
        }
        for (Media banner : banners)
            top += screen(banner, centre, plugin.cfg.getDouble("show.banner-blocks", 76), top, seconds) + 1;
    }

    /** Keeps the screen's chunk loaded while the show is up. */
    private void hold(Location at) {
        int x = at.getBlockX() >> 4, z = at.getBlockZ() >> 4;
        if (at.getWorld().addPluginChunkTicket(x, z, plugin)) held.add(at.getWorld().getChunkAt(x, z));
    }

    /** Creates one rising screen and returns its height in blocks. */
    private float screen(Media m, Location at, double width, float lift, int seconds) {
        // A text pixel is 1/40 block; the character is taken to be 8 wide and lines 10 high.
        float scale = (float) (width * 40 / (m.cols() * 8));
        float height = m.rows() * 10 * scale / 40;
        hold(at);
        // A second copy, shifted a little and placed behind, fills the gaps between the characters.
        int layers = m.frames().size() > 1 ? 1 : 1 + Math.max(0, Math.min(3, plugin.cfg.getInt("show.gap-layers", 2)));
        float shift = 2f * scale / 40;
        List<Entity> blocks = new ArrayList<>();
        for (int layer = 0; layer < layers; layer++) {
            TextDisplay screen = ShadowFireCelebration.spawn(at, TextDisplay.class, d -> {
                d.text(m.frames().get(0));
                d.setLineWidth(100_000);
                d.setBillboard(Display.Billboard.VERTICAL);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                d.setViewRange(8f);
                d.setDisplayWidth((float) width + 2);
                d.setDisplayHeight(lift + height + 2);
            });
            screens.add(screen);
            blocks.add(screen);
            float dx = layer == 1 || layer == 2 ? shift : 0, dy = layer == 1 || layer == 3 ? shift : 0;
            rise(screen, scale, height, lift, seconds, dx, dy, -0.04f * layer);
            if (m.frames().size() > 1) animate(screen, m.frames(), seconds);
        }
        String key = m.name().replaceFirst("\\.[a-z]+$", "");
        if (plugin.video.hasArt(key, m.bytes())) {
            TextDisplay sharp = plugin.video.art(at, key, blocks);
            screens.add(sharp);
            float s = plugin.video.artScale(key, width), below = plugin.video.artLift(key, s);
            rise(sharp, s, height, lift + below, seconds);
        }
        return height;
    }

    /** Starts fully below ground, where the terrain hides it, and glides up. */
    private void rise(TextDisplay d, float scale, float height, float lift, int seconds) {
        rise(d, scale, height, lift, seconds, 0, 0, 0);
    }

    private void rise(TextDisplay d, float scale, float height, float lift, int seconds, float dx, float dy, float dz) {
        Vector3f size = new Vector3f(scale, scale, scale);
        d.setTransformation(new Transformation(new Vector3f(dx, -height - 7, dz), new AxisAngle4f(), size, new AxisAngle4f()));
        tasks.add(Bukkit.getScheduler().runTaskLater(plugin, () -> {
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(seconds * 20);
            d.setTransformation(new Transformation(new Vector3f(dx, lift + 0.5f + dy, dz), new AxisAngle4f(), size, new AxisAngle4f()));
        }, 5L));
    }

    private void animate(TextDisplay d, List<Component> frames, int delaySeconds) {
        long every = Math.max(2, plugin.cfg.getInt("show.ticks-per-frame", 4));
        int[] next = {0};
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (d.isValid()) d.text(frames.get(next[0]++ % frames.size()));
        }, delaySeconds * 20L, every));
    }

    private void dust(Location centre, double width, int seconds) {
        int[] left = {seconds * 4};
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (left[0]-- <= 0) task[0].cancel();
            else centre.getWorld().spawnParticle(Particle.LARGE_SMOKE, centre.clone().add(0, 0.5, 0), 60, width / 3, 0.2, width / 3, 0.02);
        }, 0L, 5L);
        tasks.add(task[0]);
    }
}
