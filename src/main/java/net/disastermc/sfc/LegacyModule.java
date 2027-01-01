package net.disastermc.sfc;

import java.util.ArrayList;
import java.util.List;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;

/** Permanent monument and follower milestones. */
final class LegacyModule {
    private final ShadowFireCelebration plugin;
    private final List<Entity> parts = new ArrayList<>();

    LegacyModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
    }

    int followers() {
        return plugin.state.getInt("followers", plugin.cfg.getInt("followers.current", 2000));
    }

    void setFollowers(int count) {
        plugin.state.set("followers", count);
        List<Integer> done = new ArrayList<>(plugin.state.getIntegerList("announced"));
        List<Integer> reached = Logic.newMilestones(plugin.cfg.getIntegerList("followers.milestones"), done, count);
        done.addAll(reached);
        plugin.state.set("announced", done);
        plugin.save(plugin.state, "playerdata/state.yml");
        remove();
        ensure();
        if (reached.isEmpty()) return;
        int milestone = reached.get(reached.size() - 1);
        int goal = plugin.cfg.getInt("followers.goal", 2000);
        plugin.broadcast("legacy.milestone", "milestone", String.format("%,d", milestone));
        plugin.titleAll("legacy.milestone-title", "milestone", String.format("%,d", milestone));
        plugin.soundAll("milestone");
        if (milestone >= goal) {
            plugin.broadcast("legacy.goal");
            plugin.titleAll("legacy.goal-title");
            plugin.sky.start(plugin.cfg.getInt("followers.goal-celebration-seconds", 300));
        }
    }

    void ensure() {
        Location base = plugin.location("monument");
        if (base == null || !ShadowFireCelebration.loaded(base)) return;
        if (!parts.isEmpty() && parts.stream().allMatch(Entity::isValid)) return;
        remove();
        parts.add(ShadowFireCelebration.block(base, 0, 0, 0, 3f, 0.5f, 3f, Material.POLISHED_BLACKSTONE));
        parts.add(ShadowFireCelebration.block(base, 0, 0.5, 0, 2f, 0.5f, 2f, Material.RED_NETHER_BRICKS));
        parts.add(ShadowFireCelebration.block(base, 0, 1, 0, 0.8f, 3f, 0.8f, Material.POLISHED_BLACKSTONE));
        parts.add(ShadowFireCelebration.block(base, 0, 4, 0, 1f, 1f, 1f, Material.IRON_BLOCK));
        int goal = plugin.cfg.getInt("followers.goal", 2000);
        Component text = plugin.msg("legacy.line1");
        for (String key : List.of("legacy.line2", "legacy.line3"))
            text = text.appendNewline().append(plugin.msg(key, "followers", String.format("%,d", followers()),
                    "remaining", Logic.remaining(followers(), goal), "goal", String.format("%,d", goal)));
        parts.add(ShadowFireCelebration.hologram(base.clone().add(0, 5.6, 0), text, 1.5f));
    }

    void remove() {
        ShadowFireCelebration.removeAll(parts);
    }
}
