package net.disastermc.sfc;

import java.io.File;
import java.time.Duration;
import java.util.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

/** A staircase of 11 blocks; standing on one shows that chapter's thumbnail, the last one plays the video. */
final class StoryModule implements Listener {
    private static final int STEPS = 11;
    private final ShadowFireCelebration plugin;
    private final ShowModule screen;
    private final List<Entity> labels = new ArrayList<>();
    private YamlConfiguration data;
    private int shown = -1;

    StoryModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
        this.screen = new ShowModule(plugin);
        for (int i : new int[]{1, 2, 3, 4, 5, 6, 10}) {
            String name = "media/story/" + i + ".png";
            if (!new File(plugin.getDataFolder(), name).exists()) plugin.saveResource(name, false);
        }
        data = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "story.yml"));
        Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.safely("story", this::labels), 40L, 100L);
    }

    void stop() {
        screen.stop();
        ShadowFireCelebration.removeAll(labels);
        shown = -1;
    }

    private String star() {
        return plugin.cfg.getString("story.star", "ShadowFireOG");
    }

    void build(CommandSender sender) {
        if (!data.getStringList("blocks").isEmpty()) {
            plugin.tell(sender, "story.exists");
            return;
        }
        Player p = Bukkit.getPlayerExact(star());
        if (p == null && sender instanceof Player self) p = self;
        if (p == null) {
            plugin.tell(sender, "players-only");
            return;
        }
        Location o = p.getLocation().getBlock().getLocation();
        int turn = Math.floorMod(Math.round(p.getLocation().getYaw() / 90f), 4);
        int fx = new int[]{0, -1, 0, 1}[turn], fz = new int[]{1, 0, -1, 0}[turn];
        World world = o.getWorld();
        if (o.getBlockY() + STEPS + 4 >= world.getMaxHeight()) {
            plugin.tell(sender, "arena.too-high");
            return;
        }
        List<Block> blocks = new ArrayList<>();
        for (int i = 0; i < STEPS; i++)
            for (int f = 0; f < 2; f++)
                for (int r = 0; r < 2; r++)
                    blocks.add(world.getBlockAt(o.getBlockX() + fx * (2 + i * 3 + f) - fz * r, o.getBlockY() + i,
                            o.getBlockZ() + fz * (2 + i * 3 + f) + fx * r));
        long blocked = blocks.stream().filter(b -> !b.isReplaceable()).count();
        if (blocked > 0) {
            plugin.tell(sender, "arena.blocked", "count", blocked);
            return;
        }
        List<String> record = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            int step = i / 4;
            Material m = step == 0 ? Material.LIME_CONCRETE : step == STEPS - 1 ? Material.GOLD_BLOCK
                    : step % 2 == 0 ? Material.SEA_LANTERN : Material.RED_CONCRETE;
            record.add(b.getX() + "," + b.getY() + "," + b.getZ() + "," + m.name());
            b.setType(m, false);
        }
        data.set("world", world.getName());
        data.set("yaw", turn * 90);
        data.set("blocks", record);
        plugin.save(data, "story.yml");
        labels();
        plugin.tell(sender, "story.built");
    }

    void remove(CommandSender sender) {
        World world = Bukkit.getWorld(data.getString("world", ""));
        if (world == null) {
            plugin.tell(sender, "arena.none");
            return;
        }
        for (String line : data.getStringList("blocks")) {
            String[] s = line.split(",");
            Block b = world.getBlockAt(Integer.parseInt(s[0]), Integer.parseInt(s[1]), Integer.parseInt(s[2]));
            if (b.getType().name().equals(s[3])) b.setType(Material.AIR, false);
        }
        stop();
        data = new YamlConfiguration();
        plugin.save(data, "story.yml");
        plugin.tell(sender, "arena.cleared");
    }

    /** Centre of the top of a step, or null if nothing is built. */
    private Location step(int i) {
        List<String> blocks = data.getStringList("blocks");
        World world = Bukkit.getWorld(data.getString("world", ""));
        if (world == null || blocks.size() < STEPS * 4) return null;
        double x = 0, z = 0;
        int y = 0;
        for (int n = i * 4; n < i * 4 + 4; n++) {
            String[] s = blocks.get(n).split(",");
            x += (Integer.parseInt(s[0]) + 0.5) / 4;
            y = Integer.parseInt(s[1]) + 1;
            z += (Integer.parseInt(s[2]) + 0.5) / 4;
        }
        return new Location(world, x, y, z, data.getInt("yaw"), 0);
    }

    private Component name(int i) {
        List<String> names = plugin.cfg.getStringList("story.names");
        return ShadowFireCelebration.color(i < names.size() ? names.get(i) : "&f" + (i + 1));
    }

    private String raw(int i) {
        List<String> names = plugin.cfg.getStringList("story.names");
        return i < names.size() ? names.get(i) : "&f" + (i + 1);
    }

    private void labels() {
        if (!labels.isEmpty() && labels.stream().allMatch(Entity::isValid)) return;
        ShadowFireCelebration.removeAll(labels);
        for (int i = 0; i < STEPS; i++) {
            Location at = step(i);
            if (at != null && ShadowFireCelebration.loaded(at))
                labels.add(ShadowFireCelebration.hologram(at.clone().add(0, 0.3, 0), name(i), 1f));
        }
    }

    private int stepUnder(Location l) {
        Block under = l.clone().subtract(0, 0.2, 0).getBlock();
        if (!under.getWorld().getName().equals(data.getString("world"))) return -1;
        String key = under.getX() + "," + under.getY() + "," + under.getZ() + ",";
        List<String> blocks = data.getStringList("blocks");
        for (int i = 0; i < blocks.size(); i++)
            if (blocks.get(i).startsWith(key)) return i / 4;
        return -1;
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedBlock() || data.getString("world") == null) return;
        int i = stepUnder(e.getTo());
        if (i < 0 || i == shown) return;
        // While the star is climbing, other players do not change the screen.
        Player star = Bukkit.getPlayerExact(star());
        if (star != null && !star.equals(e.getPlayer()) && stepUnder(star.getLocation()) >= 0) return;
        shown = i;
        plugin.safely("story", () -> reveal(i));
    }

    private void reveal(int i) {
        screen.stop();
        labels();
        Location at = step(i);
        double yaw = Math.toRadians(data.getInt("yaw"));
        Location where = at.clone().add(-Math.sin(yaw) * 10, 2, Math.cos(yaw) * 10);
        boolean last = i == STEPS - 1;
        File folder = new File(plugin.getDataFolder(), "media/story");
        File file = new File(folder, last ? "video.gif" : (i + 1) + ".png");
        String fallback = last ? "&6&lVIDEO COMING SOON" : raw(i);
        double width = plugin.cfg.getDouble("story.screen-blocks", 22);
        List<String> milestones = plugin.cfg.getStringList("story.milestones");
        if (i == plugin.cfg.getInt("story.milestone-step", 8) && !milestones.isEmpty()) {
            var card = MilestoneCard.render(plugin.cfg.getString("story.milestone-title", "THE GRIND"), milestones);
            screen.playImage(card, where, width);
        } else {
            screen.play(file, where, width, fallback);
        }
        String videoSound = plugin.cfg.getString("story.video-sound", "");
        if (last && !videoSound.isEmpty())
            Bukkit.getOnlinePlayers().forEach(p -> p.playSound(p.getLocation(), videoSound, 1f, 1f));
        Title title = Title.title(Component.empty(), name(i),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofMillis(500)));
        Bukkit.getOnlinePlayers().forEach(p -> p.showTitle(title));
        plugin.soundAll("start");
    }
}
