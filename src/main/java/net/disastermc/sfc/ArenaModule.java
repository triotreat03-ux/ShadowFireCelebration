package net.disastermc.sfc;

import java.io.File;
import java.util.*;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/** One command builds a 151-block stadium and sets every location in it. */
final class ArenaModule {
    private static final int RADIUS = 75, MID = 77, PER_TICK = 2500;
    private final ShadowFireCelebration plugin;
    private boolean busy;

    ArenaModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
    }

    /** Coordinates in the plan are {forward, right, up} from the block the admin stands on. */
    private static final class Plan {
        final Map<List<Integer>, Material> blocks = new LinkedHashMap<>();

        void put(int f, int r, int y, Material m) {
            blocks.put(List.of(f, r, y), m);
        }
    }

    private Plan design() {
        Plan plan = new Plan();
        for (int df = -RADIUS; df <= RADIUS; df++)
            for (int r = -RADIUS; r <= RADIUS; r++) {
                double d = Math.sqrt(df * df + r * r);
                if (d > RADIUS + 0.5) continue;
                int f = MID + df, side = Math.min(Math.abs(df), Math.abs(r));
                boolean path = side <= 4;
                boolean diagonal = Math.abs(Math.abs(df) - Math.abs(r)) <= 1;
                // A flame-like star around the stage
                double star = 30 + 9 * Math.cos(8 * Math.atan2(df, r));
                Material floor = d > RADIUS - 1 ? Material.SEA_LANTERN
                        : path ? (side == 4 ? Material.WHITE_CONCRETE : side == 0 && (int) d % 4 == 0 ? Material.SEA_LANTERN : Material.RED_CONCRETE)
                        : Math.abs(d - 22) < 0.7 || Math.abs(d - 44) < 0.7 || Math.abs(d - 60) < 0.7 ? Material.SEA_LANTERN
                        : d < star ? (d < star - 3 ? Material.RED_NETHER_BRICKS : Material.RED_CONCRETE)
                        : diagonal ? Material.CRYING_OBSIDIAN
                        : ((int) d / 4) % 2 == 0 ? Material.POLISHED_BLACKSTONE : Material.POLISHED_DEEPSLATE;
                plan.put(f, r, 0, floor);
                // Three-tier centre stage, each step can be jumped
                for (int tier = 1; tier <= 3; tier++)
                    if (d <= 20 - tier * 4)
                        plan.put(f, r, tier, d > 19 - tier * 4 ? Material.SEA_LANTERN
                                : tier == 3 && d < 3 ? Material.GOLD_BLOCK : path ? Material.RED_CONCRETE : Material.QUARTZ_BLOCK);
                // Spectator stands in the four quarters
                if (d >= 63 && d < 72 && side > 8) {
                    int row = 1 + (int) ((d - 63) / 3);
                    for (int y = 1; y <= row; y++)
                        plan.put(f, r, y, y < row ? Material.POLISHED_BLACKSTONE_BRICKS
                                : row == 1 ? Material.RED_CONCRETE : row == 2 ? Material.WHITE_CONCRETE : Material.BLACK_CONCRETE);
                }
                if (d > RADIUS - 1.5 && !path) {
                    for (int y = 1; y <= 4; y++) plan.put(f, r, y, y == 4 ? Material.RED_NETHER_BRICKS : Material.POLISHED_BLACKSTONE_BRICKS);
                    if (Math.floorMod(df + r, 5) == 0) plan.put(f, r, 5, Material.SEA_LANTERN);
                }
            }
        // 24 towers around the edge, then 8 obelisks inside
        for (int i = 0; i < 24; i++) {
            double a = Math.PI * i / 12 + Math.PI / 24;
            tower(plan, a, RADIUS - 2, i % 2 == 0 ? 22 : 16);
        }
        for (int i = 0; i < 8; i++) tower(plan, Math.PI * i / 4 + Math.PI / 8, 44, 10);
        // A gate where each path meets the edge
        for (int way = 0; way < 4; way++)
            for (int across = -7; across <= 7; across++)
                for (int y = 1; y <= 10; y++) {
                    if (Math.abs(across) < 5 && y < 9) continue;
                    int out = (way < 2 ? 1 : -1) * (RADIUS - 1);
                    int f = way % 2 == 0 ? MID + out : MID + across, r = way % 2 == 0 ? across : out;
                    plan.put(f, r, y, y == 10 ? Material.SEA_LANTERN : y == 9 ? Material.RED_CONCRETE : Material.POLISHED_BLACKSTONE_BRICKS);
                }
        // Parkour along the left side
        for (int i = 0; i <= 16; i++) {
            int[] c = pad(i);
            Material m = i == 0 ? Material.LIME_CONCRETE : i == 16 ? Material.GOLD_BLOCK
                    : i % 4 == 0 ? Material.SEA_LANTERN : i % 2 == 0 ? Material.RED_CONCRETE : Material.WHITE_CONCRETE;
            for (int df = 0; df < 2; df++)
                for (int dr = 0; dr < 2; dr++) plan.put(c[0] + df, c[1] + dr, c[2], m);
        }
        return plan;
    }

    private static int[] pad(int i) {
        return new int[]{MID - 33 + i * 4, -54 - (i % 2), 1 + i / 2};
    }

    private static void tower(Plan plan, double angle, int distance, int height) {
        int cf = MID + (int) Math.round(Math.cos(angle) * distance), cr = (int) Math.round(Math.sin(angle) * distance);
        for (int y = 1; y <= height; y++)
            for (int df = -1; df <= 1; df++)
                for (int dr = -1; dr <= 1; dr++) {
                    boolean corner = df != 0 && dr != 0, core = df == 0 && dr == 0;
                    if (y > 2 && y < height && !corner && !core) continue;
                    plan.put(cf + df, cr + dr, y, y == height || core ? Material.SEA_LANTERN
                            : y % 5 == 0 ? Material.RED_NETHER_BRICKS : Material.POLISHED_BLACKSTONE_BRICKS);
                }
    }

    private File file() {
        return new File(plugin.getDataFolder(), "arena.yml");
    }

    /** Only air and replaceable plants are built over, and every placed block is recorded. */
    void build(Player p, boolean sky) {
        if (busy || file().exists() || !plugin.locations.getStringList("built.blocks").isEmpty()) {
            plugin.tell(p, "arena.exists");
            return;
        }
        Location o = p.getLocation().getBlock().getLocation().add(0, sky ? 60 : 0, 0);
        if (o.getBlockY() + 25 >= o.getWorld().getMaxHeight()) {
            plugin.tell(p, "arena.too-high");
            return;
        }
        int turn = Math.floorMod(Math.round(p.getLocation().getYaw() / 90f), 4);
        int fx = new int[]{0, -1, 0, 1}[turn], fz = new int[]{1, 0, -1, 0}[turn];
        int rx = -fz, rz = fx;
        World world = o.getWorld();

        Map<Block, Material> plan = new LinkedHashMap<>();
        design().blocks.forEach((c, m) -> plan.put(world.getBlockAt(
                o.getBlockX() + fx * c.get(0) + rx * c.get(1), o.getBlockY() + c.get(2),
                o.getBlockZ() + fz * c.get(0) + rz * c.get(1)), m));
        long blocked = plan.keySet().stream().filter(b -> !b.isReplaceable()).count();
        if (blocked > 0) {
            plugin.tell(p, "arena.blocked", "count", blocked);
            return;
        }
        YamlConfiguration record = new YamlConfiguration();
        record.set("world", world.getName());
        record.set("blocks", plan.entrySet().stream()
                .map(e -> e.getKey().getX() + "," + e.getKey().getY() + "," + e.getKey().getZ() + "," + e.getValue().name()).toList());
        plugin.save(record, "arena.yml");
        if (!file().exists()) return;

        busy = true;
        plugin.tell(p, "arena.building", "count", plan.size());
        var left = plan.entrySet().iterator();
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.safely("arena", () -> {
            for (int i = 0; i < PER_TICK && left.hasNext(); i++) {
                var e = left.next();
                e.getKey().setType(e.getValue(), false);
            }
            if (left.hasNext()) return;
            task[0].cancel();
            busy = false;
            float yaw = turn * 90f;
            place(p, sky, c -> new Location(world, o.getX() + 0.5 + fx * c[0] + rx * c[1], o.getY() + c[2],
                    o.getZ() + 0.5 + fz * c[0] + rz * c[1], yaw, 0));
        }), 1L, 1L);
    }

    private void place(Player p, boolean sky, java.util.function.Function<double[], Location> at) {
        plugin.gifts.remove();
        plugin.treeModule.remove();
        plugin.legacy.remove();
        plugin.speedrun.stopAll();
        plugin.locations.set("speedrun", null);
        plugin.setLocation("stage", at.apply(new double[]{MID, 0, 4}));
        plugin.setLocation("arena.pos1", at.apply(new double[]{MID - 48, -48, 1}));
        plugin.setLocation("arena.pos2", at.apply(new double[]{MID + 48, 48, 1}));
        plugin.setLocation("giftboard", at.apply(new double[]{14, 10, 4}));
        plugin.setLocation("tree", at.apply(new double[]{MID - 30, 30, 1}));
        plugin.setLocation("monument", at.apply(new double[]{MID + 30, 30, 1}));
        int checkpoint = 0;
        for (int i = 0; i <= 16; i++) {
            int[] c = pad(i);
            Location stand = at.apply(new double[]{c[0] + 0.5, c[1] + 0.5, c[2] + 1});
            if (i == 0) plugin.setLocation("speedrun.start", stand);
            else if (i == 16) plugin.setLocation("speedrun.finish", stand);
            else if (i % 4 == 0) plugin.setLocation("speedrun.checkpoints." + checkpoint++, stand);
        }
        if (sky && p.isOnline()) p.teleport(at.apply(new double[]{10, 0, 1}));
        plugin.treeModule.ensure();
        plugin.legacy.ensure();
        plugin.gifts.generate(p);
        plugin.tell(p, "arena.built");
    }

    /** Removes only blocks that are still what the plugin placed. Also handles arenas from older versions. */
    void clear(CommandSender sender) {
        if (busy) {
            plugin.tell(sender, "arena.busy");
            return;
        }
        boolean old = !plugin.locations.getStringList("built.blocks").isEmpty();
        YamlConfiguration record = old ? null : YamlConfiguration.loadConfiguration(file());
        World world = Bukkit.getWorld(old ? plugin.locations.getString("built.world", "") : record.getString("world", ""));
        if (world == null) {
            plugin.tell(sender, "arena.none");
            return;
        }
        var left = (old ? plugin.locations.getStringList("built.blocks") : record.getStringList("blocks")).iterator();
        busy = true;
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.safely("arena", () -> {
            for (int i = 0; i < PER_TICK && left.hasNext(); i++) {
                String[] s = left.next().split(",");
                Block b = world.getBlockAt(Integer.parseInt(s[0]), Integer.parseInt(s[1]), Integer.parseInt(s[2]));
                if (b.getType().name().equals(s[3])) b.setType(Material.AIR, false);
            }
            if (left.hasNext()) return;
            task[0].cancel();
            busy = false;
            if (old) {
                plugin.locations.set("built", null);
                plugin.save(plugin.locations, "locations.yml");
            } else file().delete();
            plugin.tell(sender, "arena.cleared");
        }), 1L, 1L);
    }
}
