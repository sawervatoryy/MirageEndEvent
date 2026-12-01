package ru.miragestudio.endevent.egg;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.storage.StorageManager.EggRow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Учёт всех Яиц дракона: цена, владелец, координаты (в памяти + SQLite).
 * Рост цены считается по системному времени и НЕ зависит от загрузки чанка с сундуком.
 */
public final class DragonEggTracker {

    public enum Status { GROWING, MAXED, PAUSED_INVENTORY, PAUSED_WORLD, PAUSED_GROUND, PAUSED_CLAIM, UNKNOWN }

    public enum Verdict { OK_GROW, OK_PAUSE, DENY_TYPE, DENY_WORLD }

    private final MirageEndEvent plugin;
    private final Map<UUID, EggState> eggs = new ConcurrentHashMap<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private volatile boolean loaded;
    private volatile Set<String> allowedWorlds = Set.of();
    private volatile boolean blockDisallowed = true;
    private volatile long intervalMs = 180_000L;
    private volatile int step = 1, maxPrice = 1500, startPrice = 777;
    private long lastTick = System.currentTimeMillis();

    public DragonEggTracker(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    // ───────────── жизненный цикл ─────────────

    public void start() {
        reloadSettings();
        plugin.storage().loadEggs().whenCompleteAsync((rows, ex) -> {
            if (ex != null) {
                plugin.getLogger().log(Level.SEVERE, "Не удалось загрузить яйца из БД — защита от «призрачных» яиц отключена", ex);
                return;
            }
            for (EggRow r : rows) eggs.put(r.id(), EggState.fromRow(r));
            loaded = true;
            plugin.getLogger().info("Загружено яиц дракона: " + rows.size());
        }, plugin.sync());
        BukkitScheduler s = Bukkit.getScheduler();
        tasks.add(s.runTaskTimer(plugin, this::tickAccrual, 20L, 20L));
        tasks.add(s.runTaskTimer(plugin, this::flushNow, 600L, 600L));
        tasks.add(s.runTaskTimer(plugin, this::verify, 1200L, 1200L));
    }

    public void shutdown() {
        tasks.forEach(BukkitTask::cancel);
        try {
            flushNow().get(10, TimeUnit.SECONDS);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Не удалось сохранить яйца при выключении", ex);
        }
    }

    public void reloadSettings() {
        FileConfiguration c = plugin.configs().config();
        allowedWorlds = Set.copyOf(c.getStringList("egg-storage.allowed-worlds"));
        blockDisallowed = c.getBoolean("egg-storage.block-store-in-disallowed-worlds", true);
        intervalMs = Math.max(1, c.getLong("egg.growth-interval-seconds", 180)) * 1000L;
        step = c.getInt("egg.growth-amount", 1);
        maxPrice = c.getInt("egg.max-price", 1500);
        startPrice = c.getInt("egg.start-price", 777);
    }

    public CompletableFuture<Void> flushNow() {
        List<EggRow> rows = new ArrayList<>();
        for (EggState e : eggs.values()) if (e.consumeDirty()) rows.add(e.toRow());
        return rows.isEmpty() ? CompletableFuture.completedFuture(null) : plugin.storage().upsert(rows);
    }

    // ───────────── рост цены ─────────────

    private void tickAccrual() {
        long now = System.currentTimeMillis();
        long delta = Math.min(now - lastTick, 5000L);
        lastTick = now;
        for (EggState e : eggs.values()) {
            EggLocation l = e.location();
            if (l.kind() == EggLocation.Kind.CONTAINER && allowedWorlds.contains(l.world())) {
                e.grow(delta, intervalMs, step, maxPrice);
            }
        }
    }

    public Status status(EggState s) {
        if (s.price() >= maxPrice) return Status.MAXED;
        EggLocation l = s.location();
        return switch (l.kind()) {
            case CONTAINER -> allowedWorlds.contains(l.world()) ? Status.GROWING : Status.PAUSED_WORLD;
            case PLAYER -> Status.PAUSED_INVENTORY;
            case GROUND -> Status.PAUSED_GROUND;
            case CLAIM -> Status.PAUSED_CLAIM;
            case UNKNOWN -> Status.UNKNOWN;
        };
    }

    public long secondsToNext(EggState s) {
        return Math.max(0, (intervalMs - s.accrualMs()) / 1000L);
    }

    // ───────────── доступ ─────────────

    public EggState get(UUID id) { return eggs.get(id); }
    public int count() { return eggs.size(); }
    public boolean hasEggs() { return !eggs.isEmpty(); }
    public int step() { return step; }
    public int maxPrice() { return maxPrice; }
    public int startPrice() { return startPrice; }
    public Set<String> allowedWorlds() { return allowedWorlds; }

    public List<EggState> sorted() {
        List<EggState> list = new ArrayList<>(eggs.values());
        list.sort(Comparator.comparingInt(EggState::price).reversed());
        return list;
    }

    /** Создаёт запись яйца (предмет создаёт EggItems). Сразу сохраняется в БД — до появления предмета в мире. */
    public EggState createEgg(int price, UUID owner, String ownerName) {
        EggState s = new EggState(UUID.randomUUID(), Math.max(0, Math.min(price, maxPrice)), owner, ownerName,
                EggLocation.none(EggLocation.Kind.UNKNOWN), 0L);
        eggs.put(s.id(), s);
        plugin.storage().upsert(List.of(s.toRow()));
        return s;
    }

    public void restore(EggState s) {
        eggs.put(s.id(), s);
        s.markDirty();
    }

    public void remove(UUID id) {
        eggs.remove(id);
        plugin.storage().delete(id);
        plugin.storage().removeClaim(id);
    }

    /** Выдаёт яйцо игроку; при переполнении — по настройке DROP или /egg claim. */
    public void give(Player p, EggState s) {
        ItemStack item = plugin.eggItems().create(s.id());
        if (p.getInventory().addItem(item).isEmpty()) {
            markPlayer(s, p);
            return;
        }
        String mode = plugin.configs().config().getString("dragon.reward-full-inventory", "CLAIM");
        if (mode.equalsIgnoreCase("DROP")) {
            p.getWorld().dropItem(p.getLocation(), item); // ItemSpawnEvent пометит яйцо как лежащее на земле
        } else {
            queueClaim(p.getUniqueId(), s);
            plugin.messages().send(p, "dragon.reward-claim");
        }
    }

    public void queueClaim(UUID player, EggState s) {
        s.update(EggLocation.none(EggLocation.Kind.CLAIM), null, null);
        plugin.storage().addClaim(s.id(), player);
    }

    /** /egg claim */
    public void claim(Player p) {
        plugin.storage().claimsOf(p.getUniqueId()).thenAcceptAsync(ids -> {
            if (ids.isEmpty()) {
                plugin.messages().send(p, "egg.claim-empty");
                return;
            }
            for (UUID id : ids) {
                EggState s = eggs.get(id);
                if (s == null) {
                    plugin.storage().removeClaim(id);
                    continue;
                }
                if (p.getInventory().firstEmpty() == -1) {
                    plugin.messages().send(p, "egg.claim-full");
                    return;
                }
                p.getInventory().addItem(plugin.eggItems().create(id));
                markPlayer(s, p);
                plugin.storage().removeClaim(id);
                plugin.messages().send(p, "egg.claimed");
            }
        }, plugin.sync());
    }

    // ───────────── обновление положения ─────────────

    public void markPlayer(EggState s, Player p) {
        if (s != null) s.update(EggLocation.of(EggLocation.Kind.PLAYER, p.getLocation()), p.getUniqueId(), p.getName());
    }

    public void markContainer(EggState s, Location loc, Player by) {
        if (s != null) s.update(EggLocation.of(EggLocation.Kind.CONTAINER, loc), by.getUniqueId(), by.getName());
    }

    public void markGround(EggState s, Item item) {
        if (s == null) return;
        s.setItemEntity(item.getUniqueId());
        s.update(EggLocation.of(EggLocation.Kind.GROUND, item.getLocation()), null, null);
    }

    /** Актуальные координаты: онлайн-владелец или живая сущность-предмет, иначе — последние сохранённые. */
    public EggLocation liveLocation(EggState s) {
        EggLocation l = s.location();
        if (l.kind() == EggLocation.Kind.PLAYER && s.owner() != null) {
            Player p = Bukkit.getPlayer(s.owner());
            if (p != null && p.isOnline()) return EggLocation.of(EggLocation.Kind.PLAYER, p.getLocation());
        }
        if (l.kind() == EggLocation.Kind.GROUND && s.itemEntity() != null) {
            Entity e = Bukkit.getEntity(s.itemEntity());
            if (e instanceof Item && e.isValid()) return EggLocation.of(EggLocation.Kind.GROUND, e.getLocation());
        }
        return l;
    }

    // ───────────── контейнеры ─────────────

    public static boolean isAllowedContainerType(Material m) {
        return m == Material.CHEST || m == Material.TRAPPED_CHEST || m == Material.BARREL || Tag.SHULKER_BOXES.isTagged(m);
    }

    /** Блочная позиция контейнера (для двойного сундука — левая половина) или null. */
    public static Location containerLocation(Inventory inv) {
        InventoryHolder h = inv.getHolder();
        if (h instanceof DoubleChest dc) h = dc.getLeftSide();
        if (h instanceof BlockState bs) return bs.getLocation();
        return null;
    }

    public Verdict checkContainer(Inventory top) {
        Location loc = containerLocation(top);
        if (loc == null || loc.getWorld() == null || !isAllowedContainerType(loc.getBlock().getType())) {
            return Verdict.DENY_TYPE;
        }
        if (allowedWorlds.contains(loc.getWorld().getName())) return Verdict.OK_GROW;
        return blockDisallowed ? Verdict.DENY_WORLD : Verdict.OK_PAUSE;
    }

    // ───────────── синхронизация ─────────────

    public void scheduleRefresh(Player p, Inventory top) {
        if (!hasEggs()) return;
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) refresh(p, top); });
    }

    /**
     * Сканирует инвентарь игрока, курсор и открытый контейнер: обновляет положение яиц,
     * удаляет дубликаты (один UUID встретился дважды) и «призрачные» яйца без записи в БД.
     */
    public void refresh(Player p, Inventory top) {
        Set<UUID> seen = new HashSet<>();
        PlayerInventory pi = p.getInventory();
        ItemStack[] contents = pi.getContents();
        for (int i = 0; i < contents.length; i++) {
            UUID id = plugin.eggItems().idOf(contents[i]);
            if (id == null) continue;
            if (!accept(id, seen, p)) pi.setItem(i, null);
            else markPlayer(eggs.get(id), p);
        }
        UUID cur = plugin.eggItems().idOf(p.getItemOnCursor());
        if (cur != null) {
            if (!accept(cur, seen, p)) p.setItemOnCursor(null);
            else markPlayer(eggs.get(cur), p);
        }
        if (top == null) return;
        Location cl = containerLocation(top);
        if (cl == null || !isAllowedContainerType(cl.getBlock().getType())) return;
        ItemStack[] tc = top.getContents();
        for (int i = 0; i < tc.length; i++) {
            UUID id = plugin.eggItems().idOf(tc[i]);
            if (id == null) continue;
            if (!accept(id, seen, p)) top.setItem(i, null);
            else markContainer(eggs.get(id), cl, p);
        }
    }

    private boolean accept(UUID id, Set<UUID> seen, Player p) {
        if (!seen.add(id)) {
            plugin.getLogger().warning("Дубликат яйца " + id + " у " + p.getName() + " — удалён.");
            return false;
        }
        if (!eggs.containsKey(id) && loaded) {
            plugin.getLogger().warning("Яйцо " + id + " без записи в БД у " + p.getName() + " — удалено.");
            return false;
        }
        return true;
    }

    /** Раз в минуту: проверяет, что яйцо реально лежит в своём контейнере (если чанк загружен). */
    private void verify() {
        for (EggState s : eggs.values()) {
            EggLocation l = s.location();
            if (l.kind() == EggLocation.Kind.CONTAINER) {
                World w = Bukkit.getWorld(l.world());
                if (w == null || !w.isChunkLoaded(l.x() >> 4, l.z() >> 4)) continue;
                Block b = w.getBlockAt(l.x(), l.y(), l.z());
                boolean ok = false;
                if (isAllowedContainerType(b.getType()) && b.getState(false) instanceof Container c) {
                    for (ItemStack it : c.getInventory().getContents()) {
                        if (s.id().equals(plugin.eggItems().idOf(it))) { ok = true; break; }
                    }
                }
                if (!ok) {
                    s.update(new EggLocation(EggLocation.Kind.UNKNOWN, l.world(), l.x(), l.y(), l.z()), null, null);
                }
            } else if (l.kind() == EggLocation.Kind.GROUND && s.itemEntity() != null) {
                Entity e = Bukkit.getEntity(s.itemEntity());
                if (e instanceof Item && e.isValid()) markGround(s, (Item) e);
            }
        }
    }
}
