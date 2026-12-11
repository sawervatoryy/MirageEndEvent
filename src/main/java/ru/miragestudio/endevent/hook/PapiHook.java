package ru.miragestudio.endevent.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.config.Messages;
import ru.miragestudio.endevent.event.EventManager;

/** %mirageendevent_status%, _time_left, _active_eggs, _in_safezone. */
public final class PapiHook extends PlaceholderExpansion {

    private final MirageEndEvent plugin;

    public PapiHook(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    @Override public @NotNull String getIdentifier() { return "mirageendevent"; }
    @Override public @NotNull String getAuthor() { return "MirageStudio"; }
    @Override public @NotNull String getVersion() { return plugin.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer offline, @NotNull String params) {
        Messages m = plugin.messages();
        EventManager ev = plugin.events();
        return switch (params.toLowerCase()) {
            // При блокировке тоже показываем время до ближайшего запуска по расписанию.
            case "status" -> ev.isLocked()
                    ? m.raw("placeholders.status-locked", "time", ev.untilText())
                    : ev.isActive()
                    ? m.raw("placeholders.status-active", "time", m.duration(ev.secondsLeft()))
                    : m.raw("placeholders.status-closed", "time", ev.untilText());
            case "time_left" -> ev.isActive() ? m.duration(ev.secondsLeft()) : m.raw("placeholders.none");
            case "active_eggs" -> String.valueOf(plugin.tracker().count());
            case "in_safezone" -> {
                Player p = offline == null ? null : offline.getPlayer();
                yield m.raw(p != null && plugin.safeZone().isInside(p) ? "placeholders.yes" : "placeholders.no");
            }
            default -> null;
        };
    }
}
