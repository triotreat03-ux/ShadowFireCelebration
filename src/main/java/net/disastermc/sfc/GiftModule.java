package net.disastermc.sfc;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

/** 60 gift boxes. Every player can collect each one once. */
final class GiftModule implements Listener {
    static final int TOTAL = 60;
    private final ShadowFireCelebration plugin;
    private final NamespacedKey key;
    private final Map<Integer, List<Entity>> boxes = new HashMap<>();
    private TextDisplay board;

    GiftModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "gift");
    }

    /** Picks new positions inside the arena. Saves only if all 60 fit. */
    void generate(CommandSender sender) {
        Location a = plugin.location("arena.pos1"), b = plugin.location("arena.pos2");
        if (a == null || b == null || !a.getWorld().equals(b.getWorld())) {
            plugin.tell(sender, "gifts.need-arena");
            return;
        }
        int minX = Math.min(a.getBlockX(), b.getBlockX()), maxX = Math.max(a.getBlockX(), b.getBlockX());
        int minY = Math.min(a.getBlockY(), b.getBlockY()) - 1, maxY = Math.max(a.getBlockY(), b.getBlockY()) + 3;
        int minZ = Math.min(a.getBlockZ(), b.getBlockZ()), maxZ = Math.max(a.getBlockZ(), b.getBlockZ());
        if (maxX - minX > 200 || maxZ - minZ > 200) {
            plugin.tell(sender, "gifts.arena-too-big");
            return;
        }
        World world = a.getWorld();
        var random = ThreadLocalRandom.current();
        List<String> spots = new ArrayList<>();
        Set<Long> used = new HashSet<>();
        for (int tries = 0; tries < 3000 && spots.size() < TOTAL; tries++) {
            int x = random.nextInt(minX, maxX + 1), z = random.nextInt(minZ, maxZ + 1);
            long column = ((long) x << 32) ^ (z & 0xffffffffL);
            if (used.contains(column)) continue;
            for (int y = maxY; y >= minY; y--) {
                Block floor = world.getBlockAt(x, y, z);
                if (!floor.getType().isSolid()) continue;
                if (floor.getRelative(0, 1, 0).isEmpty() && floor.getRelative(0, 2, 0).isEmpty()) {
                    spots.add(x + "," + (y + 1) + "," + z);
                    used.add(column);
                    break;
                }
            }
        }
        if (spots.size() < TOTAL) {
            plugin.tell(sender, "gifts.not-enough-room", "found", spots.size());
            return;
        }
        remove();
        plugin.locations.set("gifts.world", world.getName());
        plugin.locations.set("gifts.spots", spots);
        plugin.save(plugin.locations, "locations.yml");
        ensure();
        plugin.tell(sender, "gifts.spawned");
    }

    void ensure() {
        World world = Bukkit.getWorld(plugin.locations.getString("gifts.world", ""));
        List<String> spots = plugin.locations.getStringList("gifts.spots");
        if (world != null) for (int i = 0; i < spots.size(); i++) {
            String[] p = spots.get(i).split(",");
            Location at;
            try {
                at = new Location(world, Integer.parseInt(p[0]) + 0.5, Integer.parseInt(p[1]), Integer.parseInt(p[2]) + 0.5);
            } catch (RuntimeException e) {
                continue;
            }
            List<Entity> parts = boxes.computeIfAbsent(i, k -> new ArrayList<>());
            if (!parts.isEmpty() && parts.stream().allMatch(Entity::isValid)) continue;
            ShadowFireCelebration.removeAll(parts);
            if (!ShadowFireCelebration.loaded(at)) continue;
            Material body = material("gifts.box-materials", i, Material.RED_CONCRETE);
            Material ribbon = material("gifts.ribbon-materials", i, Material.WHITE_CONCRETE);
            parts.add(ShadowFireCelebration.block(at, 0, 0, 0, 0.6f, 0.6f, 0.6f, body));
            parts.add(ShadowFireCelebration.block(at, 0, -0.005, 0, 0.64f, 0.62f, 0.14f, ribbon));
            parts.add(ShadowFireCelebration.block(at, 0, -0.005, 0, 0.14f, 0.625f, 0.64f, ribbon));
            int number = i;
            parts.add(ShadowFireCelebration.spawn(at, Interaction.class, click -> {
                click.setInteractionWidth(0.8f);
                click.setInteractionHeight(0.8f);
                click.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, number);
            }));
        }
        updateBoard();
    }

    private Material material(String path, int i, Material fallback) {
        List<String> names = plugin.cfg.getStringList(path);
        if (names.isEmpty()) return fallback;
        Material m = Material.matchMaterial(names.get(i % names.size()));
        return m != null && m.isBlock() ? m : fallback;
    }

    void remove() {
        boxes.values().forEach(ShadowFireCelebration::removeAll);
        boxes.clear();
        if (board != null) board.remove();
        board = null;
    }

    @EventHandler
    public void collect(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Integer number = e.getRightClicked().getPersistentDataContainer().get(key, PersistentDataType.INTEGER);
        if (number == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.hasPermission("sfc.use") || p.getGameMode() == GameMode.SPECTATOR) return;
        if (plugin.cfg.getBoolean("gifts.only-during-celebration", false) && !plugin.sky.running()) {
            plugin.tell(p, "gifts.not-yet");
            return;
        }
        var data = plugin.player(p.getUniqueId());
        List<Integer> found = new ArrayList<>(data.getIntegerList("gifts"));
        if (found.contains(number)) {
            plugin.tell(p, "gifts.already");
            return;
        }
        // Record and save first, so a reward can never be claimed twice.
        found.add(number);
        data.set("gifts", found);
        data.set("name", p.getName());
        boolean complete = found.size() >= TOTAL && !data.getBoolean("all-gifts");
        if (complete) data.set("all-gifts", true);
        plugin.savePlayer(p.getUniqueId());

        List<String> unique = plugin.rewards.getStringList("gifts.messages");
        if (!unique.isEmpty()) p.sendMessage(ShadowFireCelebration.color(unique.get(number % unique.size())));
        p.sendActionBar(plugin.msg("gifts.progress", "count", found.size(), "total", TOTAL));
        plugin.sound(p, "gift");
        p.getWorld().spawnParticle(Particle.END_ROD, e.getRightClicked().getLocation().add(0, 0.5, 0), 20, 0.3, 0.3, 0.3, 0.05);
        run(p, plugin.rewards.getStringList("gifts.each-commands"));
        run(p, plugin.rewards.getStringList("gifts.special." + (number + 1)));
        if (complete) {
            run(p, plugin.rewards.getStringList("gifts.complete-commands"));
            plugin.broadcast("gifts.complete", "player", p.getName());
            plugin.titleAll("gifts.complete-title", "player", p.getName());
            for (int i = 0; i < 12; i++) {
                double angle = Math.PI * i / 6;
                plugin.sky.launch(p.getLocation().add(Math.cos(angle) * 4, 1, Math.sin(angle) * 4), i % 3, i % 3);
            }
        }
        updateBoard();
    }

    void run(Player p, List<String> commands) {
        for (String c : commands)
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replace("%player%", p.getName()));
    }

    int count(UUID id) {
        return plugin.player(id).getIntegerList("gifts").size();
    }

    List<String> top(int limit) {
        return plugin.allPlayers().keySet().stream()
                .filter(id -> count(id) > 0)
                .sorted(Comparator.comparingInt((UUID id) -> count(id)).reversed())
                .limit(limit)
                .map(id -> plugin.player(id).getString("name", "?") + " &7- &f" + count(id) + "/" + TOTAL)
                .toList();
    }

    private void updateBoard() {
        Location at = plugin.location("giftboard");
        if (at == null || !ShadowFireCelebration.loaded(at)) return;
        Component text = plugin.msg("gifts.board");
        int rank = 1;
        for (String line : top(10)) text = text.appendNewline().append(ShadowFireCelebration.color("&4" + rank++ + ". &f" + line));
        if (board == null || !board.isValid() || !board.getLocation().equals(at)) {
            if (board != null) board.remove();
            board = ShadowFireCelebration.hologram(at, text, 1f);
        } else board.text(text);
    }

    void reset(CommandSender sender) {
        for (UUID id : plugin.allPlayers().keySet()) {
            plugin.player(id).set("gifts", null);
            plugin.player(id).set("all-gifts", null);
            plugin.savePlayer(id);
        }
        updateBoard();
        plugin.tell(sender, "gifts.reset");
    }
}
