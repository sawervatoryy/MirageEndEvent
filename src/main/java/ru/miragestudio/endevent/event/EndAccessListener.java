package ru.miragestudio.endevent.event;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import ru.miragestudio.endevent.MirageEndEvent;

/**
 * Блокировка world_the_end: вне времени события — закрыт; при включённом lock.enabled — закрыт НАМЁРТВО
 * (портал, любые телепорты, вход) с сообщением об ошибке; последняя линия обороны — PlayerChangedWorldEvent.
 */
public final class EndAccessListener implements Listener {

    private static final String BYPASS = "mirageendevent.bypass";

    private final MirageEndEvent plugin;

    public EndAccessListener(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    private boolean isEnd(World w) {
        return plugin.worlds().isAnyEnd(w);
    }

    /** Может ли игрок находиться в Энде прямо сейчас. */
    private boolean mayEnter(Player p) {
        EventManager ev = plugin.events();
        if (ev.isLocked()) return ev.lockAllowsBypass() && p.hasPermission(BYPASS);
        return p.hasPermission(BYPASS) || ev.isOpen();
    }

    private void deny(Player p) {
        if (plugin.events().isLocked()) plugin.messages().send(p, "access.locked");
        else plugin.messages().send(p, "access.closed", "time", plugin.events().untilText());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        Location to = e.getTo();
        if (to == null || !isEnd(to.getWorld())) return;
        Player p = e.getPlayer();
        if (!mayEnter(p)) {
            e.setCancelled(true);
            deny(p);
            return;
        }
        if (plugin.events().isOpen()) {
            if (plugin.safeZone().isTagged(p)) {
                e.setCancelled(true);
                plugin.messages().send(p, "access.combat-tag");
                return;
            }
            Location join = plugin.worlds().joinLocation();
            if (join.getWorld() == null) {
                e.setCancelled(true);
                plugin.messages().send(p, "access.not-ready");
                return;
            }
            e.setTo(join); // через портал — сразу на платформу спавна
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent e) {
        Location to = e.getTo();
        if (to == null || !isEnd(to.getWorld())) return;
        if (!plugin.events().isOpen() || e.getEntity() instanceof Item) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Location to = e.getTo();
        if (to == null || !isEnd(to.getWorld()) || isEnd(e.getFrom().getWorld())) return;
        Player p = e.getPlayer();
        if (mayEnter(p)) return;
        e.setCancelled(true);
        deny(p);
    }

    /** Если игрок всё же оказался в Энде (чужой плагин телепортировал в обход) — немедленно выводим. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (isEnd(p.getWorld()) && !mayEnter(p)) {
            p.teleportAsync(plugin.worlds().spawnLocation());
            deny(p);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (isEnd(p.getWorld()) && !mayEnter(p)) {
            p.teleportAsync(plugin.worlds().spawnLocation());
            plugin.messages().send(p, plugin.events().isLocked() ? "access.locked" : "access.kicked-out");
        }
        plugin.events().onJoin(p);
    }
}
