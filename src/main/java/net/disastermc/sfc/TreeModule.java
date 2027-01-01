package net.disastermc.sfc;

import java.util.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** Memory Tree: players submit messages, admins approve them. */
final class TreeModule {
    private final ShadowFireCelebration plugin;
    private final List<Entity> parts = new ArrayList<>();
    private int rotation, ticks;

    TreeModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
    }

    void submit(Player p, String text) {
        String clean = text.replaceAll("[&§]", "").replaceAll("\\p{Cntrl}", "").trim();
        int max = plugin.cfg.getInt("tree.max-length", 80);
        if (clean.isEmpty() || clean.length() > max) {
            plugin.tell(p, "tree.length", "max", max);
            return;
        }
        String id = p.getUniqueId().toString();
        long mine = ids(null).stream().filter(i -> id.equals(plugin.tree.getString("messages." + i + ".uuid"))).count();
        if (mine >= plugin.cfg.getInt("tree.max-per-player", 2)) {
            plugin.tell(p, "tree.limit");
            return;
        }
        int next = plugin.tree.getInt("next", 1);
        String path = "messages." + next;
        plugin.tree.set(path + ".uuid", id);
        plugin.tree.set(path + ".name", p.getName());
        plugin.tree.set(path + ".text", clean);
        plugin.tree.set(path + ".approved", false);
        plugin.tree.set("next", next + 1);
        plugin.save(plugin.tree, "playerdata/tree.yml");
        plugin.tell(p, "tree.submitted");
    }

    /** @param approved true, false, or null for all */
    private List<String> ids(Boolean approved) {
        ConfigurationSection s = plugin.tree.getConfigurationSection("messages");
        if (s == null) return List.of();
        return s.getKeys(false).stream()
                .filter(k -> approved == null || s.getBoolean(k + ".approved") == approved)
                .toList();
    }

    private Component line(String id) {
        String path = "messages." + id;
        // Player text is added as plain text, so it cannot carry formatting or click actions.
        return Component.text(plugin.tree.getString(path + ".name", "?") + ": ", NamedTextColor.DARK_RED)
                .append(Component.text(plugin.tree.getString(path + ".text", ""), NamedTextColor.WHITE));
    }

    void list(CommandSender to, boolean approved, int page) {
        List<String> all = ids(approved);
        if (all.isEmpty()) {
            plugin.tell(to, "tree.empty");
            return;
        }
        int pages = (all.size() + 7) / 8, n = Math.max(1, Math.min(page, pages));
        plugin.tell(to, "tree.page", "page", n, "pages", pages);
        for (String id : all.subList((n - 1) * 8, Math.min(all.size(), n * 8)))
            to.sendMessage(Component.text("#" + id + " ", NamedTextColor.GRAY).append(line(id)));
    }

    void moderate(CommandSender to, String action, String id) {
        if (!ids(null).contains(id)) {
            plugin.tell(to, "tree.unknown");
            return;
        }
        if (action.equals("approve")) plugin.tree.set("messages." + id + ".approved", true);
        else plugin.tree.set("messages." + id, null);
        plugin.save(plugin.tree, "playerdata/tree.yml");
        remove();
        ensure();
        plugin.tell(to, "tree.done");
    }

    /** Builds the tree from display blocks and rotates which messages hang on it. */
    void ensure() {
        Location base = plugin.location("tree");
        if (base == null || !ShadowFireCelebration.loaded(base)) return;
        if (!parts.isEmpty() && parts.stream().allMatch(Entity::isValid)) {
            if (++ticks % 3 != 0 || ids(true).size() <= 8) return;
            rotation += 8;
        }
        remove();
        parts.add(ShadowFireCelebration.block(base, 0, 0, 0, 1f, 3f, 1f, Material.DARK_OAK_LOG));
        float[] widths = {7f, 5.5f, 4f, 2.5f, 1.2f};
        for (int i = 0; i < widths.length; i++) {
            parts.add(ShadowFireCelebration.block(base, 0, 3 + i * 1.2, 0, widths[i], 1.2f, widths[i], Material.SPRUCE_LEAVES));
            double edge = widths[i] / 2;
            Material bauble = i % 2 == 0 ? Material.RED_CONCRETE : Material.WHITE_CONCRETE;
            for (double[] side : new double[][]{{edge, 0}, {-edge, 0}, {0, edge}, {0, -edge}})
                parts.add(ShadowFireCelebration.block(base, side[0], 3.3 + i * 1.2, side[1], 0.35f, 0.35f, 0.35f, bauble));
        }
        parts.add(ShadowFireCelebration.block(base, 0, 9.1, 0, 0.9f, 0.9f, 0.9f, Material.REDSTONE_BLOCK));
        parts.add(ShadowFireCelebration.hologram(base.clone().add(0, 10.6, 0), plugin.msg("tree.ornament"), 2f));
        List<String> approved = ids(true);
        for (int i = 0; i < Math.min(8, approved.size()); i++) {
            double angle = Math.PI * i / 4;
            Location at = base.clone().add(Math.cos(angle) * 5, 1.6 + (i % 2), Math.sin(angle) * 5);
            if (ShadowFireCelebration.loaded(at))
                parts.add(ShadowFireCelebration.hologram(at, line(approved.get((rotation + i) % approved.size())), 0.8f));
        }
    }

    void remove() {
        ShadowFireCelebration.removeAll(parts);
    }
}
