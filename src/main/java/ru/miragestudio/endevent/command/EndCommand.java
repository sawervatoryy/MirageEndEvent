package ru.miragestudio.endevent.command;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.config.Messages;
import ru.miragestudio.endevent.egg.EggState;
import ru.miragestudio.endevent.event.EventManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** /endevent (/end, /abordage). */
public final class EndCommand implements CommandExecutor, TabCompleter {

    private static final String ADMIN = "mirageendevent.admin";
    private static final List<String> PUBLIC_SUBS = List.of("status", "join", "leave", "top", "help");
    private static final List<String> SUBS = List.of("status", "join", "leave", "top", "help",
            "start", "stop", "regen", "reload", "loot", "giveegg", "safezone", "lock", "debug");

    private final MirageEndEvent plugin;

    public EndCommand(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        Messages m = plugin.messages();
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "status" -> status(sender);
            case "help" -> m.sendList(sender, "help");
            case "join" -> join(sender);
            case "leave" -> leave(sender);
            case "top" -> {
                if (!(sender instanceof Player p)) { m.send(sender, "player-only"); return true; }
                plugin.topGui().show(p);
            }
            default -> {
                if (!sender.hasPermission(ADMIN)) { m.send(sender, "no-permission"); return true; }
                admin(sender, sub, args);
            }
        }
        return true;
    }

    /** Статус показывается всегда — и при включённой блокировке (тогда плюс ближайший запуск по расписанию). */
    private void status(CommandSender s) {
        Messages m = plugin.messages();
        EventManager ev = plugin.events();
        if (ev.isLocked()) m.send(s, "status.locked");
        if (ev.isActive()) m.send(s, "status.active", "time", m.duration(ev.secondsLeft()));
        else if (ev.secondsUntilStart() < 0) m.send(s, "status.unknown");
        else m.send(s, ev.isLocked() ? "status.next-locked" : "status.closed", "time", ev.untilText());
    }

    private void join(CommandSender s) {
        Messages m = plugin.messages();
        if (!(s instanceof Player p)) { m.send(s, "player-only"); return; }
        if (plugin.events().isLocked()) {
            if (!(plugin.events().lockAllowsBypass() && p.hasPermission("mirageendevent.bypass"))) {
                m.send(p, "access.locked");
                return;
            }
        } else if (!p.hasPermission("mirageendevent.bypass") && !plugin.events().isOpen()) {
            m.send(p, "access.closed", "time", plugin.events().untilText());
            return;
        }
        if (plugin.worlds().world() == null) { m.send(p, "access.not-ready"); return; }
        if (plugin.safeZone().isTagged(p)) { m.send(p, "access.combat-tag"); return; }
        p.teleportAsync(plugin.worlds().joinLocation()).thenAccept(ok -> {
            if (ok) m.send(p, "access.joined");
        });
    }

    private void leave(CommandSender s) {
        Messages m = plugin.messages();
        if (!(s instanceof Player p)) { m.send(s, "player-only"); return; }
        if (!plugin.worlds().isEndWorld(p.getWorld())) return;
        if (plugin.safeZone().isTagged(p)) { m.send(p, "access.combat-tag"); return; }
        p.teleportAsync(plugin.worlds().spawnLocation()).thenAccept(ok -> {
            if (ok) m.send(p, "access.left");
        });
    }

    private void admin(CommandSender s, String sub, String[] args) {
        Messages m = plugin.messages();
        switch (sub) {
            case "start" -> {
                boolean noRegen = args.length > 1 && args[1].equalsIgnoreCase("noregen");
                if (plugin.events().state() != EventManager.State.CLOSED) {
                    m.send(s, "event.already");
                    return;
                }
                plugin.events().startEvent(!noRegen);
            }
            case "stop" -> {
                if (!plugin.events().stop()) m.send(s, "event.not-active");
            }
            case "regen" -> {
                if (plugin.events().state() != EventManager.State.CLOSED) {
                    m.send(s, "event.regen-busy");
                    return;
                }
                m.send(s, "event.regen-started");
                plugin.worlds().regenerate().thenAccept(ok -> m.send(s, ok ? "event.regen-done" : "event.regen-failed"));
            }
            case "reload" -> plugin.reload().thenRun(() -> m.send(s, "reloaded"));
            case "loot" -> {
                if (args.length < 2) {
                    m.send(s, "loot.pools", "list", String.join(", ", plugin.loot().poolIds()));
                } else if (s instanceof Player p) {
                    plugin.lootGui().open(p, args[1]);
                } else {
                    m.send(s, "player-only");
                }
            }
            case "giveegg" -> giveEgg(s, args);
            case "debug" -> debug(s);
            case "lock" -> {
                if (args.length < 2) {
                    m.send(s, plugin.events().isLocked() ? "lock.status-on" : "lock.status-off");
                    return;
                }
                boolean on = args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("true");
                if (!on && !args[1].equalsIgnoreCase("off") && !args[1].equalsIgnoreCase("false")) {
                    m.send(s, "lock.usage");
                    return;
                }
                plugin.events().setLocked(on);
                m.send(s, on ? "lock.enabled" : "lock.disabled");
            }
            case "safezone" -> safezone(s, args);
            default -> m.send(s, "unknown-sub");
        }
    }

    /** Диагностика: что реально происходит с миром, зоной и структурами. */
    private void debug(CommandSender s) {
        var w = plugin.worlds().world();
        var lib = plugin.structures();
        var cfg = plugin.configs().config();
        Consumer<String> out = line -> s.sendMessage(Component.text(line));
        out.accept("— MirageEndEvent debug —");
        out.accept("мир: " + plugin.worlds().worldName() + " | загружен: " + (w != null)
                + (w == null ? "" : " | env=" + w.getEnvironment() + " | генератор="
                + (w.getGenerator() == null ? "ВАНИЛЬНЫЙ" : w.getGenerator().getClass().getSimpleName())));
        out.accept("join-location (конфиг): " + cfg.getDouble("world.join-location.x") + ", "
                + cfg.getDouble("world.join-location.y") + ", " + cfg.getDouble("world.join-location.z"));
        out.accept("сейф-зона: " + plugin.safeZone().describe());
        out.accept("структур загружено: " + lib.templates().size() + " " + lib.templates().keySet()
                + " | включены: " + lib.settings().enabled() + " | fixed: " + lib.settings().fixed().size());
        out.accept("блокировка: " + plugin.events().isLocked() + " | состояние: " + plugin.events().state()
                + " | до запуска: " + plugin.events().untilText());
        if (w != null) {
            int jx = (int) Math.floor(cfg.getDouble("world.join-location.x"));
            int jz = (int) Math.floor(cfg.getDouble("world.join-location.z"));
            int top = w.getHighestBlockYAt(jx, jz);
            out.accept("платформа спавна: самый высокий блок в точке входа y=" + top + " (" + w.getBlockAt(jx, top, jz).getType() + ")");
            for (var f : lib.settings().fixed()) {
                out.accept("fixed " + f.template() + " @" + f.x() + "," + f.z() + ": " + w.getBlockAt(f.x(), f.y() + 1, f.z()).getType());
                break;
            }
        }
        if (s instanceof Player p) {
            out.accept("вы: " + p.getWorld().getName() + " " + p.getLocation().getBlockX() + "," + p.getLocation().getBlockY()
                    + "," + p.getLocation().getBlockZ() + " | в сейф-зоне: " + plugin.safeZone().contains(p.getLocation()));
        }
    }

    private void giveEgg(CommandSender s, String[] args) {
        Messages m = plugin.messages();
        if (args.length < 2) { m.send(s, "unknown-sub"); return; }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) { m.send(s, "unknown-sub"); return; }
        int price = plugin.tracker().startPrice();
        if (args.length > 2) {
            try { price = Integer.parseInt(args[2]); } catch (NumberFormatException ex) { m.send(s, "unknown-sub"); return; }
        }
        EggState egg = plugin.tracker().createEgg(price, target.getUniqueId(), target.getName());
        plugin.tracker().give(target, egg);
        m.send(s, "egg.given", "price", egg.price(), "player", target.getName());
    }

    private void safezone(CommandSender s, String[] args) {
        Messages m = plugin.messages();
        if (args.length < 2) { m.send(s, "safezone.usage"); return; }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "setpos1", "setpos2" -> {
                if (!(s instanceof Player p)) { m.send(s, "player-only"); return; }
                int n = args[1].endsWith("1") ? 1 : 2;
                plugin.safeZone().setPos(n, p.getLocation());
                m.send(s, "safezone.pos-set", "n", n, "x", p.getLocation().getBlockX(),
                        "y", p.getLocation().getBlockY(), "z", p.getLocation().getBlockZ());
            }
            case "radius" -> {
                try {
                    double r = Double.parseDouble(args[2]);
                    plugin.safeZone().setRadius(Math.max(1, r));
                    m.send(s, "safezone.radius-set", "r", r);
                } catch (RuntimeException ex) {
                    m.send(s, "safezone.usage");
                }
            }
            default -> m.send(s, "safezone.usage");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String sub : SUBS) {
                boolean adminSub = !PUBLIC_SUBS.contains(sub);
                if ((!adminSub || s.hasPermission(ADMIN)) && sub.startsWith(args[0].toLowerCase())) out.add(sub);
            }
        } else if (s.hasPermission(ADMIN) && args.length == 2) {
            switch (args[0].toLowerCase()) {
                case "loot" -> out.addAll(plugin.loot().poolIds());
                case "giveegg" -> Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
                case "safezone" -> out.addAll(List.of("setpos1", "setpos2", "radius"));
                case "start" -> out.add("noregen");
                case "lock" -> out.addAll(List.of("on", "off"));
                default -> { }
            }
        }
        String last = args[args.length - 1].toLowerCase();
        out.removeIf(x -> !x.toLowerCase().startsWith(last));
        return out;
    }
}
