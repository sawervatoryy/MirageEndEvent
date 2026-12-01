package ru.miragestudio.endevent.egg;

import org.bukkit.Bukkit;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.config.Messages;

import java.util.List;

/** Каждые N минут раскрывает в чате владельцев, цены и координаты всех Яиц дракона. */
public final class EggBroadcastTask implements Runnable {

    private final MirageEndEvent plugin;

    public EggBroadcastTask(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        DragonEggTracker tracker = plugin.tracker();
        List<EggState> list = tracker.sorted();
        if (list.isEmpty()) return;
        Messages m = plugin.messages();
        int max = plugin.configs().config().getInt("egg.broadcast-max-lines", 10);
        var server = Bukkit.getServer();
        server.sendMessage(m.get("egg.broadcast-header", "count", list.size()));
        for (int i = 0; i < Math.min(max, list.size()); i++) {
            EggState s = list.get(i);
            EggLocation l = tracker.liveLocation(s);
            server.sendMessage(m.get("egg.broadcast-line",
                    "owner", s.ownerName() == null ? m.raw("placeholders.none") : s.ownerName(),
                    "price", s.price(), "world", l.world(), "x", l.x(), "y", l.y(), "z", l.z(),
                    "kind", m.raw("egg.kind." + l.kind().name())));
        }
        server.sendMessage(m.get("egg.broadcast-footer"));
    }
}
