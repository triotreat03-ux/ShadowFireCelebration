package net.disastermc.sfc;

import java.util.*;

import javax.imageio.ImageIO;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** A 5 x 5 display cake with the logo. Anyone can eat it; the knife cuts slices to share. */
final class CakeModule implements TabExecutor, Listener {
    private final ShadowFireCelebration plugin;
    private final NamespacedKey part, knife;
    private final List<Entity> parts = new ArrayList<>();
    private final Map<UUID, Long> ready = new HashMap<>();

    CakeModule(ShadowFireCelebration plugin) {
        this.plugin = plugin;
        this.part = new NamespacedKey(plugin, "cake_part");
        this.knife = new NamespacedKey(plugin, "cake_knife");
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission("sfc.cake")) {
            plugin.tell(s, "no-permission");
        } else if (a.length > 0 && a[0].equalsIgnoreCase("remove")) {
            remove();
            plugin.locations.set("cake", null);
            plugin.save(plugin.locations, "locations.yml");
            plugin.tell(s, "cake.removed");
        } else if (s instanceof Player p) {
            remove();
            Location at = p.getLocation().getBlock().getLocation().add(0.5, 0, 0.5);
            plugin.setLocation("cake", at);
            ensure();
            plugin.tell(p, "cake.placed");
        } else {
            plugin.tell(s, "players-only");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        return a.length == 1 && s.hasPermission("sfc.cake") ? List.of("remove") : List.of();
    }

    void ensure() {
        Location base = plugin.location("cake");
        if (base == null || !ShadowFireCelebration.loaded(base)) return;
        if (!parts.isEmpty() && parts.stream().allMatch(Entity::isValid)) return;
        remove();
        // Three tiers with icing on each, then candles.
        tier(base, 0, 5f, 1f);
        tier(base, 1.15, 3.4f, 0.8f);
        tier(base, 2.1, 2f, 0.6f);
        for (double[] c : new double[][]{{0.7, 0.7}, {-0.7, 0.7}, {0.7, -0.7}, {-0.7, -0.7}}) {
            parts.add(ShadowFireCelebration.block(base, c[0], 2.85, c[1], 0.1f, 0.45f, 0.1f, Material.WHITE_CONCRETE));
            parts.add(ShadowFireCelebration.block(base, c[0], 3.3, c[1], 0.12f, 0.18f, 0.12f, Material.SHROOMLIGHT));
        }
        // Writing on all four sides.
        for (int side = 0; side < 4; side++) {
            double yaw = Math.toRadians(side * 90);
            Location face = base.clone().add(-Math.sin(yaw) * 2.52, 0, Math.cos(yaw) * 2.52);
            face.setYaw(side * 90);
            int before = parts.size();
            writing(face.clone().add(0, 0.52, 0), plugin.msg("cake.top"));
            writing(face.clone().add(0, 0.14, 0), plugin.msg("cake.bottom"));
            sharp(face.clone().add(0, 0.05, 0), "sign", 2.4, Display.Billboard.FIXED, List.copyOf(parts.subList(before, parts.size())));
        }
        logo(base.clone().add(0, 3.6, 0));

        parts.add(ShadowFireCelebration.spawn(base, Interaction.class, i -> {
            i.setInteractionWidth(5f);
            i.setInteractionHeight(2.8f);
            i.getPersistentDataContainer().set(part, PersistentDataType.STRING, "cake");
        }));
        Location stand = base.clone().add(3.4, 0.6, 0);
        parts.add(ShadowFireCelebration.spawn(stand, ItemDisplay.class, d -> d.setItemStack(new ItemStack(Material.IRON_SWORD))));
        parts.add(ShadowFireCelebration.hologram(stand.clone().add(0, 0.7, 0), plugin.msg("cake.knife"), 0.8f));
        parts.add(ShadowFireCelebration.spawn(stand.clone().add(0, -0.5, 0), Interaction.class, i -> {
            i.setInteractionWidth(0.9f);
            i.setInteractionHeight(1f);
            i.getPersistentDataContainer().set(part, PersistentDataType.STRING, "knife");
        }));
    }

    private void tier(Location base, double y, float width, float height) {
        parts.add(ShadowFireCelebration.block(base, 0, y, 0, width, height, width, Material.RED_CONCRETE));
        parts.add(ShadowFireCelebration.block(base, 0, y + height, 0, width + 0.02f, 0.15f, width + 0.02f, Material.WHITE_CONCRETE));
    }

    private void writing(Location at, Component text) {
        parts.add(ShadowFireCelebration.spawn(at, TextDisplay.class, d -> {
            d.text(text);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setShadowed(true);
            d.setRotation(at.getYaw(), 0);
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.AxisAngle4f(),
                    new org.joml.Vector3f(1.4f, 1.4f, 1.4f), new org.joml.AxisAngle4f()));
        }));
    }

    private void logo(Location at) {
        java.io.File file = new java.io.File(plugin.getDataFolder(), "media/logo.png");
        try (var in = file.isFile() ? new java.io.FileInputStream(file) : plugin.getResource("media/logo.png")) {
            var image = ImageIO.read(in);
            int cols = 80, rows = 64;
            Component pixels = plugin.showModule.text(image, cols, rows);
            float scale = (float) (3.0 * 40 / (cols * 8));
            TextDisplay blocks = ShadowFireCelebration.spawn(at, TextDisplay.class, d -> {
                d.text(pixels);
                d.setLineWidth(100_000);
                d.setBillboard(Display.Billboard.VERTICAL);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.AxisAngle4f(),
                        new org.joml.Vector3f(scale, scale, scale), new org.joml.AxisAngle4f()));
            });
            parts.add(blocks);
            if (plugin.video.hasArt("logo", file.length())) sharp(at, "logo", 3.0, Display.Billboard.VERTICAL, List.of(blocks));
        } catch (Exception e) {
            plugin.getLogger().warning("Could not draw the cake logo: " + e.getMessage());
        }
    }

    private void sharp(Location at, String key, double width, Display.Billboard billboard, List<Entity> fallback) {
        TextDisplay d = plugin.video.art(at, key, fallback);
        float s = plugin.video.artScale(key, width);
        d.setBillboard(billboard);
        d.setRotation(at.getYaw(), 0);
        d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(0, plugin.video.artLift(key, s), 0),
                new org.joml.AxisAngle4f(), new org.joml.Vector3f(s, s, s), new org.joml.AxisAngle4f()));
        parts.add(d);
    }

    void remove() {
        ShadowFireCelebration.removeAll(parts);
    }

    private ItemStack named(Material material, String key) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(plugin.msg(key));
        if (key.equals("cake.knife")) meta.getPersistentDataContainer().set(knife, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isKnife(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(knife, PersistentDataType.BYTE);
    }

    @EventHandler
    public void use(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        String type = e.getRightClicked().getPersistentDataContainer().get(part, PersistentDataType.STRING);
        if (type == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.SPECTATOR) return;
        if (type.equals("knife")) {
            // A wooden sword, so that taking knives gives no useful materials.
            if (Arrays.stream(p.getInventory().getContents()).noneMatch(this::isKnife))
                p.getInventory().addItem(named(Material.WOODEN_SWORD, "cake.knife"));
            return;
        }
        long now = System.currentTimeMillis();
        if (ready.getOrDefault(p.getUniqueId(), 0L) > now) return;
        if (isKnife(p.getInventory().getItemInMainHand())) {
            ready.put(p.getUniqueId(), now + 5000);
            p.getInventory().addItem(named(Material.PUMPKIN_PIE, "cake.slice"));
            p.sendActionBar(plugin.msg("cake.cut"));
        } else {
            ready.put(p.getUniqueId(), now + 1500);
            p.setFoodLevel(Math.min(20, p.getFoodLevel() + 4));
            p.setSaturation(Math.min(p.getFoodLevel(), p.getSaturation() + 4));
            p.sendActionBar(plugin.msg("cake.ate"));
        }
        p.playSound(p.getLocation(), "entity.generic.eat", 1f, 1f);
        p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 2, 0), 4, 0.3, 0.2, 0.3, 0);
    }

    @EventHandler(ignoreCancelled = true)
    public void harmless(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && isKnife(p.getInventory().getItemInMainHand())) e.setCancelled(true);
    }
}
