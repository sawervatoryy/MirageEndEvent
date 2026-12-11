package ru.miragestudio.endevent.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.config.Messages;
import ru.miragestudio.endevent.egg.DragonEggTracker;
import ru.miragestudio.endevent.egg.EggState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;

/** /egg <price|swap|claim>. */
public final class EggCommand implements CommandExecutor, TabCompleter {

    private static final String PERM = "mirageendevent.egg";
    private static final List<String> SUBS = List.of("price", "swap", "claim");

    private final MirageEndEvent plugin;

    public EggCommand(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        Messages m = plugin.messages();
        if (!sender.hasPermission(PERM)) {
            m.send(sender, "no-permission");
            return true;
        }
        if (!(sender instanceof Player p)) {
            m.send(sender, "player-only");
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "price" -> price(p);
            case "swap" -> swap(p);
            case "claim" -> plugin.tracker().claim(p);
            default -> m.send(p, "egg.help");
        }
        return true;
    }

    private void price(Player p) {
        Messages m = plugin.messages();
        EggState s = held(p);
        if (s == null) {
            m.send(p, "egg.none-in-hand");
            return;
        }
        DragonEggTracker tracker = plugin.tracker();
        DragonEggTracker.Status st = tracker.status(s);
        String status = switch (st) {
            case GROWING -> m.raw("egg.status-growing", "step", tracker.step(), "next", m.duration(tracker.secondsToNext(s)));
            case MAXED -> m.raw("egg.status-maxed");
            default -> m.raw("egg.status-paused", "reason", m.raw("egg.reason." + st.name()));
        };
        m.send(p, "egg.price", "price", s.price(), "max", tracker.maxPrice(), "status", status);
    }

    /** Забирает яйцо из руки, начисляет Мифики и только потом удаляет запись. При ошибке предмет возвращается. */
    private void swap(Player p) {
        Messages m = plugin.messages();
        ItemStack hand = p.getInventory().getItemInMainHand();
        UUID id = plugin.eggItems().idOf(hand);
        EggState s = id == null ? null : plugin.tracker().get(id);
        if (s == null) {
            m.send(p, "egg.none-in-hand");
            return;
        }
        int points = s.price();
        String name = p.getName();
        p.getInventory().setItemInMainHand(null);
        plugin.points().give(p.getUniqueId(), points).whenCompleteAsync((ok, ex) -> {
            if (ex != null || !Boolean.TRUE.equals(ok)) {
                if (ex != null) plugin.getLogger().log(Level.WARNING, "Не удалось начислить Мифики за яйцо " + id, ex);
                if (p.isOnline()) plugin.tracker().give(p, s);
                else plugin.tracker().queueClaim(p.getUniqueId(), s);
                if (p.isOnline()) m.send(p, "egg.swap-failed");
                return;
            }
            plugin.tracker().remove(id);
            if (p.isOnline()) m.send(p, "egg.swapped", "points", points);
            Bukkit.getServer().sendMessage(m.get("egg.swap-broadcast", "player", name, "points", points));
        }, plugin.sync());
    }

    private EggState held(Player p) {
        UUID id = plugin.eggItems().idOf(p.getInventory().getItemInMainHand());
        return id == null ? null : plugin.tracker().get(id);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!sender.hasPermission(PERM) || args.length != 1) return out;
        String prefix = args[0].toLowerCase(Locale.ROOT);
        for (String sub : SUBS) {
            if (sub.startsWith(prefix)) out.add(sub);
        }
        return out;
    }
}
