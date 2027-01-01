package net.disastermc.sfc;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

import org.bukkit.command.*;
import org.bukkit.entity.Player;

final class Commands implements TabExecutor {
    private static final List<String> ALL = List.of("help", "video", "finale", "start", "end", "countdown", "gifts", "speedrun",
            "chaos", "tree", "stats", "reload", "setup", "show", "story", "followers");
    private static final Set<String> ADMIN = Set.of("video", "finale", "start", "end", "countdown", "chaos", "reload", "setup", "show", "story", "followers");
    private static final List<String> SETUP = List.of("stage", "arena1", "arena2", "gifts", "giftboard", "tree",
            "monument", "run", "followers", "auto", "clear");
    private final ShadowFireCelebration plugin;

    Commands(ShadowFireCelebration plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        if (!ALL.contains(sub)) sub = "help";
        if (!s.hasPermission("sfc.use") || (ADMIN.contains(sub) && !s.hasPermission("sfc.admin"))) {
            plugin.tell(s, "no-permission");
            return true;
        }
        String arg = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        switch (sub) {
            case "video" -> {
                if (arg.equals("stop")) plugin.video.stop();
                else if (plugin.location("stage") != null) plugin.video.play(plugin.location("stage"));
                else if (s instanceof Player p)
                    plugin.video.play(p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(14)));
                else plugin.tell(s, "players-only");
            }
            case "finale" -> plugin.finale();
            case "start" -> plugin.sky.start(number(arg, 0));
            case "end" -> {
                plugin.countdown.stop();
                plugin.chaos.stop();
                plugin.speedrun.stopAll();
                plugin.sky.stop();
                plugin.showModule.stop();
                plugin.broadcast("celebration.ended");
                plugin.finale();
            }
            case "countdown" -> countdown(s, arg);
            case "story" -> {
                if (arg.equals("remove")) plugin.story.remove(s);
                else plugin.story.build(s);
            }
            case "followers" -> {
                if (arg.equals("live")) plugin.follow.live(s);
                else if (arg.equals("stop")) plugin.follow.stop();
                else plugin.follow.count();
            }
            case "show" -> {
                if (arg.equals("stop")) plugin.showModule.stop();
                else if (plugin.location("stage") == null) plugin.tell(s, "show.no-stage");
                else {
                    plugin.tell(s, "show.starting");
                    plugin.showModule.start();
                }
            }
            case "gifts" -> gifts(s, arg, a);
            case "speedrun" -> speedrun(s, arg);
            case "chaos" -> {
                if (arg.equals("stop")) plugin.chaos.stop();
                else plugin.chaos.start(s, arg.isEmpty() ? "random" : arg);
            }
            case "tree" -> tree(s, arg, a);
            case "stats" -> stats(s);
            case "reload" -> reload(s);
            case "setup" -> setup(s, arg, a);
            default -> help(s);
        }
        return true;
    }

    private void help(CommandSender s) {
        for (String line : plugin.messages.getStringList("help.player")) s.sendMessage(ShadowFireCelebration.color(line));
        if (s.hasPermission("sfc.admin"))
            for (String line : plugin.messages.getStringList("help.admin")) s.sendMessage(ShadowFireCelebration.color(line));
    }

    private void countdown(CommandSender s, String arg) {
        if (arg.equals("stop")) {
            plugin.countdown.stop();
            return;
        }
        if (arg.equals("midnight")) {
            ZoneId zone;
            try {
                String name = plugin.cfg.getString("countdown.timezone", "system");
                zone = name.equalsIgnoreCase("system") ? ZoneId.systemDefault() : ZoneId.of(name);
            } catch (Exception e) {
                plugin.tell(s, "countdown.bad-zone");
                return;
            }
            plugin.countdown.start(Logic.secondsToMidnight(ZonedDateTime.now(zone)));
            return;
        }
        int seconds = number(arg, plugin.cfg.getInt("countdown.default-seconds", 60));
        plugin.countdown.start(Math.min(seconds, 172800));
    }

    private void gifts(CommandSender s, String arg, String[] a) {
        if (s.hasPermission("sfc.admin") && arg.equals("reset")) {
            if (a.length > 2 && a[2].equalsIgnoreCase("confirm")) plugin.gifts.reset(s);
            else plugin.tell(s, "gifts.confirm-reset");
            return;
        }
        plugin.tell(s, "gifts.leaderboard");
        list(s, plugin.gifts.top(10));
    }

    private void speedrun(CommandSender s, String arg) {
        if (arg.equals("top")) {
            list(s, plugin.speedrun.top(10));
        } else if (!(s instanceof Player p)) {
            plugin.tell(s, "players-only");
        } else if (arg.equals("leave")) {
            plugin.speedrun.fail(p, "speedrun.left");
        } else {
            plugin.speedrun.join(p);
        }
    }

    private void list(CommandSender s, List<String> lines) {
        if (lines.isEmpty()) plugin.tell(s, "nobody-yet");
        int rank = 1;
        for (String line : lines) s.sendMessage(ShadowFireCelebration.color("&4" + rank++ + ". &f" + line));
    }

    private void tree(CommandSender s, String arg, String[] a) {
        boolean admin = s.hasPermission("sfc.admin");
        switch (arg) {
            case "submit" -> {
                if (!(s instanceof Player p)) plugin.tell(s, "players-only");
                else plugin.treeModule.submit(p, String.join(" ", Arrays.copyOfRange(a, 2, a.length)));
            }
            case "pending" -> {
                if (admin) plugin.treeModule.list(s, false, a.length > 2 ? number(a[2], 1) : 1);
                else plugin.tell(s, "no-permission");
            }
            case "approve", "deny", "remove" -> {
                if (admin && a.length > 2) plugin.treeModule.moderate(s, arg, a[2]);
                else plugin.tell(s, admin ? "tree.unknown" : "no-permission");
            }
            default -> plugin.treeModule.list(s, true, a.length > 2 ? number(a[2], 1) : 1);
        }
    }

    private void stats(CommandSender s) {
        if (!(s instanceof Player p)) {
            plugin.tell(s, "players-only");
            return;
        }
        var data = plugin.player(p.getUniqueId());
        long best = data.getLong("best", 0);
        plugin.tell(s, "stats", "gifts", plugin.gifts.count(p.getUniqueId()),
                "best", best == 0 ? "-" : Logic.runTime(best),
                "champion", data.getBoolean("champion") ? "yes" : "no", "followers", plugin.legacy.followers());
    }

    private void reload(CommandSender s) {
        plugin.countdown.stop();
        plugin.sky.stop();
        plugin.showModule.stop();
        plugin.story.stop();
        plugin.follow.stop();
        plugin.speedrun.stopAll();
        plugin.gifts.remove();
        plugin.treeModule.remove();
        plugin.legacy.remove();
        plugin.stopFinale();
        plugin.cake.remove();
        plugin.loadAll();
        plugin.chaos.reload();
        plugin.gifts.ensure();
        plugin.treeModule.ensure();
        plugin.legacy.ensure();
        plugin.tell(s, "reloaded");
    }

    private void setup(CommandSender s, String arg, String[] a) {
        if (arg.equals("followers")) {
            int count = a.length > 2 ? number(a[2], -1) : -1;
            if (count < 0) plugin.tell(s, "setup.usage");
            else {
                plugin.legacy.setFollowers(count);
                plugin.tell(s, "setup.saved");
            }
            return;
        }
        if (arg.equals("gifts")) {
            plugin.gifts.generate(s);
            return;
        }
        if (arg.equals("clear")) {
            plugin.arena.clear(s);
            return;
        }
        if (arg.equals("auto")) {
            if (s instanceof Player p) plugin.arena.build(p, a.length > 2 && a[2].equalsIgnoreCase("sky"));
            else plugin.tell(s, "players-only");
            return;
        }
        if (!(s instanceof Player p) || !SETUP.contains(arg)) {
            plugin.tell(s, "setup.usage");
            return;
        }
        var here = p.getLocation();
        switch (arg) {
            case "stage" -> plugin.setLocation("stage", here);
            case "arena1" -> plugin.setLocation("arena.pos1", here);
            case "arena2" -> plugin.setLocation("arena.pos2", here);
            case "giftboard" -> plugin.setLocation("giftboard", here.add(0, 2, 0));
            case "tree" -> {
                plugin.treeModule.remove();
                plugin.setLocation("tree", here);
                plugin.treeModule.ensure();
            }
            case "monument" -> {
                plugin.legacy.remove();
                plugin.setLocation("monument", here);
                plugin.legacy.ensure();
            }
            default -> {
                String part = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
                plugin.speedrun.stopAll();
                if (part.equals("start") || part.equals("finish")) plugin.setLocation("speedrun." + part, here);
                else if (part.equals("checkpoint")) plugin.setLocation("speedrun.checkpoints." + plugin.speedrun.checkpoints(), here);
                else if (part.equals("clear")) {
                    plugin.locations.set("speedrun", null);
                    plugin.save(plugin.locations, "locations.yml");
                } else {
                    plugin.tell(s, "setup.usage");
                    return;
                }
            }
        }
        plugin.tell(s, "setup.saved");
    }

    private static int number(String s, int fallback) {
        try {
            int n = Integer.parseInt(s);
            return n >= 0 ? n : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        boolean admin = s.hasPermission("sfc.admin");
        List<String> options = new ArrayList<>();
        if (a.length == 1) ALL.stream().filter(x -> admin || !ADMIN.contains(x)).forEach(options::add);
        else if (a.length == 2) {
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "speedrun" -> options.addAll(List.of("join", "leave", "top"));
                case "tree" -> {
                    options.addAll(List.of("submit", "read"));
                    if (admin) options.addAll(List.of("pending", "approve", "deny", "remove"));
                }
                case "setup" -> { if (admin) options.addAll(SETUP); }
                case "chaos" -> {
                    if (admin) {
                        options.addAll(ChaosModule.TYPES);
                        options.addAll(List.of("random", "stop"));
                    }
                }
                case "countdown" -> { if (admin) options.addAll(List.of("60", "midnight", "stop")); }
                case "gifts" -> { if (admin) options.add("reset"); }
                default -> { }
            }
        } else if (a.length == 3 && admin && a[0].equalsIgnoreCase("setup") && a[1].equalsIgnoreCase("run")) {
            options.addAll(List.of("start", "checkpoint", "finish", "clear"));
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(typed)).toList();
    }
}
