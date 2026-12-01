package ru.miragestudio.endevent.dragon;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.boss.DragonBattle;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.ComplexEntityPart;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.config.Messages;
import ru.miragestudio.endevent.egg.EggState;
import ru.miragestudio.endevent.world.StructureLibrary;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.DoubleAdder;

/**
 * Дракон события: спавн с настраиваемым здоровьем, кристаллы на колоннах, учёт урона по игрокам (потокобезопасно),
 * награда — Яйцо дракона топ-1 по урону, топ-3 в чат, лут дракона (общий дроп + личные награды участникам),
 * принудительное удаление ванильного яйца.
 */
public final class DragonBossManager implements Listener {

    private final MirageEndEvent plugin;
    private final Map<UUID, DoubleAdder> damage = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final List<UUID> crystals = new ArrayList<>();
    private volatile UUID dragonId;
    private volatile boolean killed;

    public DragonBossManager(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    // ───────────── спавн / очистка ─────────────

    public void spawn() {
        damage.clear();
        names.clear();
        killed = false;
        World w = plugin.worlds().world();
        if (w == null) return;
        FileConfiguration c = plugin.configs().config();
        Location loc = new Location(w, c.getDouble("dragon.spawn-location.x", 0.5),
                c.getDouble("dragon.spawn-location.y", 100), c.getDouble("dragon.spawn-location.z", 0.5));
        double hp = Math.max(1, c.getDouble("dragon.health", 1000));
        // Чанк нужно загрузить заранее. Дракон, созданный до ванильного боя, подхватывается им (боссбар, портал).
        w.getChunkAtAsync(loc).thenAcceptAsync(chunk -> {
            EnderDragon d = w.spawn(loc, EnderDragon.class, dragon -> {
                AttributeInstance max = dragon.getAttribute(Attribute.MAX_HEALTH);
                if (max != null) max.setBaseValue(hp);
                dragon.setHealth(hp);
                dragon.setPhase(EnderDragon.Phase.CIRCLING);
                dragon.setPersistent(true);
            });
            dragonId = d.getUniqueId();
        }, plugin.sync());
        if (c.getBoolean("dragon.crystals", true)) spawnCrystals(w);
    }

    /** Кристаллы Энда на вершинах колонн (fixed-структуры с crystal: true). Лечат дракона. */
    private void spawnCrystals(World w) {
        for (StructureLibrary.Fixed f : plugin.structures().settings().fixed()) {
            if (!f.crystal()) continue;
            w.getChunkAtAsync(f.x() >> 4, f.z() >> 4).thenAcceptAsync(chunk -> {
                int y = w.getHighestBlockYAt(f.x(), f.z());
                EnderCrystal cr = w.spawn(new Location(w, f.x() + 0.5, y + 1, f.z() + 0.5), EnderCrystal.class,
                        crystal -> crystal.setShowingBottom(true));
                synchronized (crystals) { crystals.add(cr.getUniqueId()); }
            }, plugin.sync());
        }
    }

    /** Текст состояния дракона для боссбара: «73%», «повержен» или «появляется…». */
    public String statusText() {
        Messages m = plugin.messages();
        if (killed) return m.raw("bossbar.dragon-dead");
        UUID id = dragonId;
        if (id != null && Bukkit.getEntity(id) instanceof EnderDragon d && d.isValid()) {
            AttributeInstance max = d.getAttribute(Attribute.MAX_HEALTH);
            double mx = max == null || max.getValue() <= 0 ? 1 : max.getValue();
            return m.raw("bossbar.dragon-alive", "hp", (int) Math.ceil(d.getHealth() / mx * 100));
        }
        return m.raw("bossbar.dragon-wait");
    }

    public void cleanup() {
        UUID id = dragonId;
        dragonId = null;
        if (id != null) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        synchronized (crystals) {
            for (UUID u : crystals) {
                Entity e = Bukkit.getEntity(u);
                if (e != null) e.remove();
            }
            crystals.clear();
        }
    }

    // ───────────── урон ─────────────

    private static Player attackerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player sp) return sp;
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDragonDamaged(EntityDamageByEntityEvent e) {
        Entity victim = e.getEntity();
        if (victim instanceof ComplexEntityPart part) victim = part.getParent();
        if (!(victim instanceof EnderDragon d) || !plugin.worlds().isEndWorld(d.getWorld())) return;
        Player p = attackerOf(e.getDamager());
        if (p == null) return;
        double dealt = Math.min(e.getFinalDamage(), d.getHealth());
        damage.computeIfAbsent(p.getUniqueId(), k -> new DoubleAdder()).add(dealt);
        names.put(p.getUniqueId(), p.getName());
    }

    /** Множитель урона дракона по игрокам. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDragonHit(EntityDamageByEntityEvent e) {
        double mult = plugin.configs().config().getDouble("dragon.damage-multiplier", 1.0);
        if (mult == 1.0 || !(e.getEntity() instanceof Player)) return;
        Entity damager = e.getDamager();
        if (damager instanceof ComplexEntityPart part) damager = part.getParent();
        if (damager instanceof EnderDragon) e.setDamage(e.getDamage() * mult);
    }

    // ───────────── смерть дракона ─────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) {
        if (!(e.getEntity() instanceof EnderDragon d) || !plugin.worlds().isEndWorld(d.getWorld())) return;
        Messages m = plugin.messages();
        World w = d.getWorld();
        dragonId = null;
        killed = true;

        // Ванильное яйцо: запрещаем на уровне боя и дополнительно вычищаем всё, что появится.
        DragonBattle battle = w.getEnderDragonBattle();
        if (battle != null) battle.setPreviouslyKilled(true);
        purgeVanillaEgg(w, 60);

        List<Map.Entry<UUID, DoubleAdder>> top = new ArrayList<>(damage.entrySet());
        top.sort(Comparator.comparingDouble((Map.Entry<UUID, DoubleAdder> en) -> en.getValue().sum()).reversed());

        if (top.isEmpty()) {
            Bukkit.getServer().sendMessage(m.get("dragon.killed-none"));
        } else {
            int lines = Math.min(top.size(), plugin.configs().config().getInt("dragon.top-lines", 3));
            Bukkit.getServer().sendMessage(m.get("dragon.killed-header"));
            for (int i = 0; i < lines; i++) {
                var en = top.get(i);
                Bukkit.getServer().sendMessage(m.get("dragon.killed-line", "rank", i + 1,
                        "player", names.getOrDefault(en.getKey(), "?"), "damage", Math.round(en.getValue().sum())));
            }
            reward(top.get(0).getKey(), names.getOrDefault(top.get(0).getKey(), "?"));
        }

        // Лут дракона выдаём, когда закончится анимация смерти (~10 секунд).
        List<Map.Entry<UUID, Double>> snapshot = new ArrayList<>();
        for (var en : top) snapshot.add(Map.entry(en.getKey(), en.getValue().sum()));
        Bukkit.getScheduler().runTaskLater(plugin, () -> giveLoot(w, snapshot), 200L);

        long shorten = plugin.configs().config().getLong("schedule.close-after-dragon-death-minutes", 0);
        if (shorten > 0) plugin.events().shortenTo(shorten * 60L);
    }

    /** Награда получает только игрок с максимальным уроном. */
    private void reward(UUID winner, String name) {
        var tracker = plugin.tracker();
        EggState egg = tracker.createEgg(tracker.startPrice(), winner, name);
        Bukkit.getServer().sendMessage(plugin.messages().get("dragon.killed-winner", "player", name));
        Player p = Bukkit.getPlayer(winner);
        if (p != null && p.isOnline()) {
            tracker.give(p, egg);
        } else {
            tracker.queueClaim(winner, egg); // оффлайн — заберёт через /egg claim
        }
    }

    // ───────────── лут дракона ─────────────

    private void giveLoot(World w, List<Map.Entry<UUID, Double>> participants) {
        FileConfiguration c = plugin.configs().config();
        Messages m = plugin.messages();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();

        // общий дроп на главном острове
        List<ItemStack> drops = plugin.loot().rollItems(c.getString("dragon.loot.drop-pool", "dragon_drop"),
                c.getInt("dragon.loot.drop-rolls", 2));
        Location at = new Location(w, 0.5, w.getHighestBlockYAt(0, 0) + 2, 0.5);
        for (ItemStack it : drops) {
            Item item = w.dropItem(at, it);
            item.setVelocity(new Vector(rnd.nextDouble(-0.2, 0.2), 0.35, rnd.nextDouble(-0.2, 0.2)));
        }
        if (!drops.isEmpty()) Bukkit.getServer().sendMessage(m.get("dragon.loot-dropped", "count", drops.size()));

        // личные награды участникам
        String pool = c.getString("dragon.loot.participant-pool", "dragon_participant");
        int rolls = c.getInt("dragon.loot.participant-rolls", 1);
        double min = c.getDouble("dragon.loot.participant-min-damage", 50.0);
        for (var en : participants) {
            if (en.getValue() < min) continue;
            Player p = Bukkit.getPlayer(en.getKey());
            if (p == null || !p.isOnline()) continue;
            List<ItemStack> items = plugin.loot().rollItems(pool, rolls);
            if (items.isEmpty()) continue;
            for (ItemStack it : items) {
                p.getInventory().addItem(it).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
            }
            m.send(p, "dragon.participant-reward", "count", items.size());
        }
    }

    // ───────────── удаление ванильного яйца ─────────────

    /** Раз в секунду в течение N секунд вычищает яйцо-блок, падающий блок и предмет-яйцо без метки плагина. */
    private void purgeVanillaEgg(World w, int seconds) {
        new BukkitRunnable() {
            int left = seconds;

            @Override
            public void run() {
                if (left-- <= 0) {
                    cancel();
                    return;
                }
                int top = w.getHighestBlockYAt(0, 0);
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        for (int y = top - 8; y <= top + 2; y++) {
                            var b = w.getBlockAt(dx, y, dz);
                            if (b.getType() == Material.DRAGON_EGG) b.setType(Material.AIR);
                        }
                    }
                }
                for (Entity en : w.getEntities()) {
                    if (en instanceof FallingBlock fb && fb.getBlockData().getMaterial() == Material.DRAGON_EGG) fb.remove();
                    else if (en instanceof Item it && it.getItemStack().getType() == Material.DRAGON_EGG
                            && !plugin.eggItems().isEgg(it.getItemStack())) it.remove();
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }
}
