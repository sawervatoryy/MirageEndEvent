package ru.miragestudio.endevent.world;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;
import ru.miragestudio.endevent.MirageEndEvent;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сейф-зона в Энде: без PvP/урона по игрокам, без строительства, без взрывов, CombatTag на входе.
 * Форма зоны — неизменяемый снимок (volatile), поэтому contains() безопасен из любого потока.
 */
public final class SafeZoneManager implements Listener {

    private static final String BYPASS = "mirageendevent.bypass";

    private sealed interface Shape permits Radius, Box {
        boolean contains(Location l);
    }

    private record Radius(String world, double cx, double cy, double cz, double r, double vr) implements Shape {
        @Override
        public boolean contains(Location l) {
            if (l == null || l.getWorld() == null || !l.getWorld().getName().equals(world)) return false;
            double dx = l.getX() - cx, dz = l.getZ() - cz;
            return dx * dx + dz * dz <= r * r && Math.abs(l.getY() - cy) <= vr;
        }
    }

    private record Box(String world, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) implements Shape {
        @Override
        public boolean contains(Location l) {
            if (l == null || l.getWorld() == null || !l.getWorld().getName().equals(world)) return false;
            return l.getX() >= minX && l.getX() < maxX + 1 && l.getY() >= minY && l.getY() < maxY + 1
                    && l.getZ() >= minZ && l.getZ() < maxZ + 1;
        }
    }

    private final MirageEndEvent plugin;
    private volatile Shape shape;
    private final Map<UUID, Boolean> inside = new ConcurrentHashMap<>();
    private final Map<UUID, Long> combatTags = new ConcurrentHashMap<>();

    public SafeZoneManager(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    // ───────────── форма ─────────────

    public void rebuild() {
        FileConfiguration c = plugin.configs().config();
        String world = plugin.worlds().worldName();
        if (c.getString("safezone.mode", "RADIUS").equalsIgnoreCase("CUBOID")
                && c.isConfigurationSection("safezone.pos1") && c.isConfigurationSection("safezone.pos2")) {
            double x1 = c.getDouble("safezone.pos1.x"), y1 = c.getDouble("safezone.pos1.y"), z1 = c.getDouble("safezone.pos1.z");
            double x2 = c.getDouble("safezone.pos2.x"), y2 = c.getDouble("safezone.pos2.y"), z2 = c.getDouble("safezone.pos2.z");
            shape = new Box(world, Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                    Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
        } else {
            shape = new Radius(world, c.getDouble("world.join-location.x", 0.5), c.getDouble("world.join-location.y", 70),
                    c.getDouble("world.join-location.z", 0.5), c.getDouble("safezone.radius", 25),
                    c.getDouble("safezone.vertical-range", 40));
        }
    }

    public boolean contains(Location l) {
        Shape s = shape;
        return s != null && s.contains(l);
    }

    public String describe() {
        Shape sh = shape;
        if (sh instanceof Radius r) return "RADIUS мир=" + r.world() + " центр=" + r.cx() + "," + r.cy() + "," + r.cz() + " r=" + r.r();
        if (sh instanceof Box b) return "CUBOID мир=" + b.world() + " " + b.minX() + "," + b.minY() + "," + b.minZ() + " → " + b.maxX() + "," + b.maxY() + "," + b.maxZ();
        return "не задана";
    }

    public boolean isInside(Player p) {
        return inside.getOrDefault(p.getUniqueId(), false);
    }

    /** /end safezone setpos1|setpos2 — сохраняет точку и переключает зону в режим CUBOID. */
    public void setPos(int n, Location loc) {
        FileConfiguration c = plugin.configs().config();
        c.set("safezone.pos" + n + ".x", loc.getBlockX());
        c.set("safezone.pos" + n + ".y", loc.getBlockY());
        c.set("safezone.pos" + n + ".z", loc.getBlockZ());
        c.set("safezone.mode", "CUBOID");
        plugin.configs().saveConfigAsync();
        rebuild();
    }

    public void setRadius(double r) {
        FileConfiguration c = plugin.configs().config();
        c.set("safezone.radius", r);
        c.set("safezone.mode", "RADIUS");
        plugin.configs().saveConfigAsync();
        rebuild();
    }

    // ───────────── CombatTag ─────────────

    public void tag(Player p) {
        long ms = plugin.configs().config().getLong("safezone.combat-tag-seconds", 15) * 1000L;
        if (ms > 0) combatTags.put(p.getUniqueId(), System.currentTimeMillis() + ms);
    }

    public boolean isTagged(Player p) {
        Long until = combatTags.get(p.getUniqueId());
        if (until == null) return false;
        if (until < System.currentTimeMillis()) {
            combatTags.remove(p.getUniqueId());
            return false;
        }
        return true;
    }

    private static Player attackerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player sp) return sp;
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombat(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !plugin.worlds().isEndWorld(victim.getWorld())) return;
        Player attacker = attackerOf(e.getDamager());
        if (attacker == null || attacker.equals(victim)) return;
        tag(victim);
        tag(attacker);
    }

    // ───────────── вход / выход ─────────────

    private void notifyChange(Player p, boolean entered) {
        Component msg = plugin.messages().get(entered ? "safezone.enter" : "safezone.leave");
        if (plugin.configs().config().getString("safezone.notify", "ACTIONBAR").equalsIgnoreCase("TITLE")) {
            p.showTitle(Title.title(Component.empty(), msg,
                    Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1200), Duration.ofMillis(300))));
        } else {
            p.sendActionBar(msg);
        }
    }

    private void update(Player p, Location to) {
        boolean now = contains(to);
        Boolean was = inside.put(p.getUniqueId(), now);
        if (was == null) was = false;
        if (now != was) notifyChange(p, now);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedBlock()) return;
        Player p = e.getPlayer();
        Location to = e.getTo();
        boolean now = contains(to);
        boolean was = inside.getOrDefault(p.getUniqueId(), false);
        if (now && !was && isTagged(p) && !p.hasPermission(BYPASS)) {
            Vector push = e.getFrom().toVector().subtract(to.toVector());
            e.setTo(e.getFrom());
            if (push.lengthSquared() > 0) p.setVelocity(push.normalize().multiply(0.5).setY(0.2));
            p.sendActionBar(plugin.messages().get("safezone.combat-push"));
            return;
        }
        update(p, to);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleportCheck(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        if (contains(e.getTo()) && !contains(e.getFrom()) && isTagged(p) && !p.hasPermission(BYPASS)) {
            e.setCancelled(true);
            p.sendActionBar(plugin.messages().get("safezone.combat-push"));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        update(e.getPlayer(), e.getTo());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        inside.remove(e.getPlayer().getUniqueId());
    }

    // ───────────── урон ─────────────

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !contains(p.getLocation())) return;
        switch (e.getCause()) {
            case VOID, KILL, SUICIDE -> { }
            default -> e.setCancelled(true); // PvP, снаряды, зелья, взрывы кристаллов/якорей — всё
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPotion(PotionSplashEvent e) {
        for (var le : e.getAffectedEntities()) {
            if (le instanceof Player p && contains(p.getLocation())) e.setIntensity(le, 0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent e) {
        e.getAffectedEntities().removeIf(le -> le instanceof Player p && contains(p.getLocation()));
    }

    // ───────────── взрывы ─────────────

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (contains(e.getLocation())) {
            e.setCancelled(true);
            return;
        }
        e.blockList().removeIf(b -> contains(b.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (contains(e.getBlock().getLocation())) {
            e.setCancelled(true);
            return;
        }
        e.blockList().removeIf(b -> contains(b.getLocation()));
    }

    // ───────────── строительство ─────────────

    private boolean blocked(Player p, Location l) {
        if (!contains(l) || p.hasPermission(BYPASS)) return false;
        p.sendActionBar(plugin.messages().get("safezone.no-build"));
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (blocked(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (blocked(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (blocked(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (blocked(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) {
        Player p = e.getPlayer();
        if (p != null && blocked(p, e.getEntity().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        if (e.getPlayer() != null && blocked(e.getPlayer(), e.getEntity().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        if (e.getRemover() instanceof Player p && blocked(p, e.getEntity().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (contains(e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        if (e.getClickedBlock().getType() == Material.RESPAWN_ANCHOR && blocked(e.getPlayer(), e.getClickedBlock().getLocation())) {
            e.setCancelled(true);
        }
    }
}
