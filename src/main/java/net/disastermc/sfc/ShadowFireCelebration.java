package net.disastermc.sfc;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import java.util.logging.Level;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

public final class ShadowFireCelebration extends JavaPlugin {
    static final String TEMP_TAG = "sfc_temp";

    YamlConfiguration cfg, messages, rewards, events, locations, state, tree;
    private final Map<UUID, YamlConfiguration> players = new HashMap<>();
    /** Files that failed to load are never written over. */
    private final Set<File> broken = new HashSet<>();

    SkyModule sky;
    CountdownModule countdown;
    GiftModule gifts;
    SpeedrunModule speedrun;
    TreeModule treeModule;
    ChaosModule chaos;
    LegacyModule legacy;
    ShowModule showModule;
    ArenaModule arena;
    StoryModule story;
    FollowerModule follow;
    CakeModule cake;
    ShowModule finaleScreen;
    private org.bukkit.scheduler.BukkitTask finaleTask;

    @Override
    public void onEnable() {
        new File(getDataFolder(), "playerdata").mkdirs();
        new File(getDataFolder(), "backups").mkdirs();
        backup();
        loadAll();

        sky = new SkyModule(this);
        countdown = new CountdownModule(this);
        gifts = new GiftModule(this);
        speedrun = new SpeedrunModule(this);
        treeModule = new TreeModule(this);
        chaos = new ChaosModule(this);
        legacy = new LegacyModule(this);
        showModule = new ShowModule(this);
        arena = new ArenaModule(this);
        story = new StoryModule(this);
        follow = new FollowerModule(this);
        getServer().getPluginManager().registerEvents(story, this);
        finaleScreen = new ShowModule(this);
        cake = new CakeModule(this);
        getServer().getPluginManager().registerEvents(cake, this);
        PluginCommand cakeCommand = Objects.requireNonNull(getCommand("cake"));
        cakeCommand.setExecutor(cake);
        cakeCommand.setTabCompleter(cake);

        for (var listener : List.of(sky, countdown, gifts, speedrun, chaos))
            getServer().getPluginManager().registerEvents(listener, this);

        Commands commands = new Commands(this);
        PluginCommand command = Objects.requireNonNull(getCommand("sfcelebration"));
        command.setExecutor(commands);
        command.setTabCompleter(commands);

        // One upkeep task re-creates permanent displays after their chunks reload.
        getServer().getScheduler().runTaskTimer(this, () -> {
            safely("gifts", gifts::ensure);
            safely("tree", treeModule::ensure);
            safely("monument", legacy::ensure);
            safely("cake", cake::ensure);
        }, 40L, 100L);
    }

    @Override
    public void onDisable() {
        if (sky == null) return;
        safely("speedrun", speedrun::stopAll);
        safely("chaos", chaos::stop);
        safely("countdown", countdown::stop);
        safely("show", showModule::stop);
        safely("story", story::stop);
        safely("followers", follow::stop);
        safely("finale", this::stopFinale);
        safely("cake", cake::remove);
        safely("sky", sky::stop);
        safely("gifts", gifts::remove);
        safely("tree", treeModule::remove);
        safely("monument", legacy::remove);
        getServer().getScheduler().cancelTasks(this);
    }

    /** Ending of the celebration: a link to the Short, and the video screen if video.gif is there. */
    void finale() {
        stopFinale();
        String url = cfg.getString("finale.url", "");
        titleAll("finale.title");
        soundAll("start");
        if (url.startsWith("https://"))
            Bukkit.broadcast(msg("finale.link").clickEvent(net.kyori.adventure.text.event.ClickEvent.openUrl(url)));
        File video = new File(getDataFolder(), "media/story/video.gif");
        Location stage = location("stage");
        if (video.isFile() && stage != null) {
            stage.getWorld().getChunkAt(stage);
            finaleScreen.play(video, stage.clone().add(0, 2, 0), cfg.getDouble("finale.screen-blocks", 24), null);
            finaleTask = getServer().getScheduler().runTaskLater(this, this::stopFinale,
                    20L * cfg.getInt("finale.screen-seconds", 90));
        }
    }

    void stopFinale() {
        if (finaleTask != null) finaleTask.cancel();
        finaleTask = null;
        finaleScreen.stop();
    }

    /** Keeps one module's failure from breaking the others. */
    void safely(String module, Runnable action) {
        try {
            action.run();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Error in " + module, e);
        }
    }

    void loadAll() {
        broken.clear();
        cfg = resource("config.yml");
        messages = resource("messages.yml");
        rewards = resource("rewards.yml");
        events = resource("events.yml");
        locations = resource("locations.yml");
        state = read(new File(getDataFolder(), "playerdata/state.yml"));
        tree = read(new File(getDataFolder(), "playerdata/tree.yml"));
        players.clear();
        File[] files = new File(getDataFolder(), "playerdata").listFiles((d, n) -> n.length() == 40 && n.endsWith(".yml"));
        if (files != null) for (File f : files) {
            try {
                players.put(UUID.fromString(f.getName().substring(0, 36)), read(f));
            } catch (IllegalArgumentException ignored) {
                getLogger().warning("Ignoring unknown file " + f.getName());
            }
        }
    }

    /** Copies a default file only if missing. New keys are read from the jar, never written over yours. */
    private YamlConfiguration resource(String name) {
        File file = new File(getDataFolder(), name);
        if (!file.exists()) saveResource(name, false);
        YamlConfiguration yaml = read(file);
        try (InputStream in = getResource(name)) {
            if (in != null) yaml.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            getLogger().warning("Could not read defaults for " + name);
        }
        return yaml;
    }

    private YamlConfiguration read(File file) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (!file.exists()) return yaml;
        try {
            yaml.load(file);
        } catch (Exception e) {
            broken.add(file.getAbsoluteFile());
            getLogger().log(Level.SEVERE, "Cannot load " + file.getName() + "; it will not be overwritten. Fix it and reload.", e);
        }
        return yaml;
    }

    void save(YamlConfiguration yaml, String name) {
        File file = new File(getDataFolder(), name);
        if (broken.contains(file.getAbsoluteFile())) return;
        try {
            File tmp = new File(file.getPath() + ".tmp");
            yaml.save(tmp);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not save " + name, e);
        }
    }

    private void backup() {
        File root = new File(getDataFolder(), "backups");
        File target = new File(root, LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")));
        List<File> sources = new ArrayList<>();
        for (File dir : new File[]{getDataFolder(), new File(getDataFolder(), "playerdata")}) {
            File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
            if (files != null) sources.addAll(Arrays.asList(files));
        }
        if (sources.isEmpty()) return;
        target.mkdirs();
        for (File f : sources) {
            try {
                Files.copy(f.toPath(), new File(target, f.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                getLogger().warning("Backup failed for " + f.getName());
            }
        }
        File[] old = root.listFiles(File::isDirectory);
        if (old == null || old.length <= 10) return;
        Arrays.sort(old);
        for (int i = 0; i < old.length - 10; i++) {
            File[] inside = old[i].listFiles();
            if (inside != null) for (File f : inside) f.delete();
            old[i].delete();
        }
    }

    YamlConfiguration player(UUID id) {
        return players.computeIfAbsent(id, k -> new YamlConfiguration());
    }

    Map<UUID, YamlConfiguration> allPlayers() {
        return players;
    }

    void savePlayer(UUID id) {
        save(player(id), "playerdata/" + id + ".yml");
    }

    // ---- text ----

    static Component color(String s) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(s == null ? "" : s);
    }

    String raw(String key, Object... pairs) {
        String s = messages.getString(key, key);
        for (int i = 0; i + 1 < pairs.length; i += 2) s = s.replace("%" + pairs[i] + "%", String.valueOf(pairs[i + 1]));
        return s;
    }

    Component msg(String key, Object... pairs) {
        return color(raw(key, pairs));
    }

    void tell(org.bukkit.command.CommandSender to, String key, Object... pairs) {
        to.sendMessage(color(messages.getString("prefix", "") + raw(key, pairs)));
    }

    void broadcast(String key, Object... pairs) {
        Bukkit.broadcast(color(messages.getString("prefix", "") + raw(key, pairs)));
    }

    static void title(Player p, Component main, Component sub) {
        p.showTitle(Title.title(main, sub));
    }

    void titleAll(String key, Object... pairs) {
        for (Player p : Bukkit.getOnlinePlayers()) title(p, msg(key + ".title", pairs), msg(key + ".subtitle", pairs));
    }

    void sound(Player p, String key) {
        String name = cfg.getString("sounds." + key, "");
        if (!name.isEmpty()) p.playSound(p.getLocation(), name, 1f, 1f);
    }

    void soundAll(String key) {
        Bukkit.getOnlinePlayers().forEach(p -> sound(p, key));
    }

    // ---- locations ----

    Location location(String path) {
        ConfigurationSection s = locations.getConfigurationSection(path);
        if (s == null) return null;
        var world = Bukkit.getWorld(s.getString("world", ""));
        if (world == null) return null;
        return new Location(world, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    void setLocation(String path, Location l) {
        locations.set(path + ".world", l.getWorld().getName());
        locations.set(path + ".x", l.getX());
        locations.set(path + ".y", l.getY());
        locations.set(path + ".z", l.getZ());
        locations.set(path + ".yaw", l.getYaw());
        locations.set(path + ".pitch", l.getPitch());
        save(locations, "locations.yml");
    }

    static boolean loaded(Location l) {
        return l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4);
    }

    // ---- temporary entities (never saved to the world) ----

    static <T extends Entity> T spawn(Location at, Class<T> type, Consumer<T> setup) {
        return at.getWorld().spawn(at, type, e -> {
            e.setPersistent(false);
            e.addScoreboardTag(TEMP_TAG);
            setup.accept(e);
        });
    }

    static TextDisplay hologram(Location at, Component text, float scale) {
        return spawn(at, TextDisplay.class, d -> {
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setShadowed(true);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale, scale, scale), new AxisAngle4f()));
        });
    }

    /** A decorative block that never changes the world. */
    static BlockDisplay block(Location base, double dx, double dy, double dz, float sx, float sy, float sz, Material material) {
        Location at = new Location(base.getWorld(), base.getX() + dx, base.getY() + dy, base.getZ() + dz);
        return spawn(at, BlockDisplay.class, d -> {
            d.setBlock(material.createBlockData());
            d.setTransformation(new Transformation(new Vector3f(-sx / 2, 0, -sz / 2), new AxisAngle4f(), new Vector3f(sx, sy, sz), new AxisAngle4f()));
        });
    }

    static void removeAll(Collection<? extends Entity> entities) {
        entities.forEach(Entity::remove);
        entities.clear();
    }
}
