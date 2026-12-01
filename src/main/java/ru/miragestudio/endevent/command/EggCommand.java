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

import java.util.List;
import java.util.UUID;

/** /egg price | swap | claim. */
public final class EggCommand implements CommandExecutor, TabCompleter {

    private final MirageEndEvent plugin;

    public EggCommand(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        Messages m = plugin.messages();
        if (!(sender instanceof Player p)) { m.send(sender, "player-only"); return true; }
        if (!p.hasPermission("mirageendevent.egg")) { m.send(p, "no-permission"); return true; }
        if (args.length == 0) { m.send(p, "egg.help"); return true; }
        switch (args[0].toLowerCase()) {
            case "price" -> price(p);
            case "swap" -> swap(p);
            case "claim" -> plugin.tracker().claim(p);
            default -> m.send(p, "egg.help");
        }
        return true;
    }

    private EggState held(Player p) {
        UUID id = plugin.eggItems().idOf(p.getInventory().getItemInMainHand());
        return id == null ? null : plugin.tracker().get(id);
    }

    private void price(Player p) {
        Messages m = plugin.messages();
        EggState s = held(p);
        if (s == null) { m.send(p, "egg.none-in-hand"); return; }
        DragonEggTracker t = plugin.tracker();
        DragonEggTracker.Status st = t.status(s);
        String status = switch (st) {
            case GROWING -> m.raw("egg.status-growing", "next", m.duration(t.secondsToNext(s)), "step", t.step());
            case MAXED -> m.raw("egg.status-maxed");
            default -> m.raw("egg.status-paused", "reason", m.raw("egg.reason." + st.name()));
        };
        m.send(p, "egg.price", "price", s.price(), "max", t.maxPrice(), "status", status);
    }

    /** Яйцо удаляется из руки ДО начисления (нет окна для дюпа); при сбое начисления — возвращается. */
    private void swap(Player p) {
        Messages m = plugin.messages();
        EggState s = held(p);
        if (s == null) { m.send(p, "egg.none-in-hand"); return; }
        ItemStack hand = p.getInventory().getItemInMainHand();
        int points = s.price();
        p.getInventory().setItemInMainHand(null);
        plugin.tracker().remove(s.id());
        plugin.points().give(p.getUniqueId(), points).whenCompleteAsync((ok, ex) -> {
            if (ex == null && Boolean.TRUE.equals(ok)) {
                m.send(p, "egg.swapped", "points", points);
                Bukkit.getServer().sendMessage(m.get("egg.swap-broadcast", "player", p.getName(), "points", points));
                return;
            }
            plugin.tracker().restore(s);
            if (p.isOnline() && p.getInventory().firstEmpty() != -1) {
                p.getInventory().addItem(hand);
                plugin.tracker().markPlayer(s, p);
                m.send(p, "egg.swap-failed");
            } else {
                plugin.tracker().queueClaim(p.getUniqueId(), s);
            }
        }, plugin.sync());
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String a, String[] args) {
        return args.length == 1 ? List.of("price", "swap", "claim").stream()
                .filter(x -> x.startsWith(args[0].toLowerCase())).toList() : List.of();
    }
}
