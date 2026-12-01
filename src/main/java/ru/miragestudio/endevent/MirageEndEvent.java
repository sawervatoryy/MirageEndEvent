package ru.miragestudio.endevent;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import ru.miragestudio.endevent.command.EggCommand;
import ru.miragestudio.endevent.command.EndCommand;
import ru.miragestudio.endevent.config.ConfigManager;
import ru.miragestudio.endevent.config.Messages;
import ru.miragestudio.endevent.dragon.DragonBossManager;
import ru.miragestudio.endevent.egg.DragonEggTracker;
import ru.miragestudio.endevent.egg.EggBroadcastTask;
import ru.miragestudio.endevent.egg.EggItems;
import ru.miragestudio.endevent.egg.EggListener;
import ru.miragestudio.endevent.event.EndAccessListener;
import ru.miragestudio.endevent.event.EventManager;
import ru.miragestudio.endevent.gui.TopGUI;
import ru.miragestudio.endevent.hook.PapiHook;
import ru.miragestudio.endevent.hook.PointsHook;
import ru.miragestudio.endevent.loot.LootEditorGUI;
import ru.miragestudio.endevent.loot.LootManager;
import ru.miragestudio.endevent.loot.VoucherListener;
import ru.miragestudio.endevent.storage.StorageManager;
import ru.miragestudio.endevent.world.EndWorldManager;
import ru.miragestudio.endevent.world.SafeZoneManager;
import ru.miragestudio.endevent.world.StructureLibrary;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/** Точка входа MirageEndEvent: «На абордаж!» (Paper 1.21.4+, Java 21). */
public final class MirageEndEvent extends JavaPlugin {

    private ExecutorService io;
    private Executor sync;
    private ConfigManager configs;
    private Messages messages;
    private StorageManager storage;
    private PointsHook points;
    private EggItems eggItems;
    private DragonEggTracker tracker;
    private StructureLibrary structures;
    private EndWorldManager worlds;
    private SafeZoneManager safeZone;
    private LootManager loot;
    private LootEditorGUI lootGui;
    private TopGUI topGui;
    private DragonBossManager dragon;
    private EventManager events;
    private BukkitTask broadcastTask;
    private NamespacedKey voucherKey;
    private NamespacedKey lootPoolKey;

    @Override
    public void onEnable() {
        io = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "MirageEndEvent-IO");
            t.setDaemon(true);
            return t;
        });
        sync = Bukkit.getScheduler().getMainThreadExecutor(this);
        configs = new ConfigManager(this);
        configs.loadAll();
        messages = new Messages(configs);
        voucherKey = new NamespacedKey(this, "voucher_points");
        lootPoolKey = new NamespacedKey(this, "loot_pool");

        points = new PointsHook(this);
        if (!points.hook()) {
            getLogger().severe("PlayerPoints не найден — плагин отключён.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        storage = new StorageManager(this);
        storage.init().exceptionally(ex -> {
            getLogger().log(Level.SEVERE, "Не удалось инициализировать SQLite", ex);
            return null;
        });

        eggItems = new EggItems(this);
        tracker = new DragonEggTracker(this);
        structures = new StructureLibrary(this);
        worlds = new EndWorldManager(this);
        safeZone = new SafeZoneManager(this);
        loot = new LootManager(this);
        lootGui = new LootEditorGUI(this);
        topGui = new TopGUI(this);
        dragon = new DragonBossManager(this);
        events = new EventManager(this);

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(new EndAccessListener(this), this);
        pm.registerEvents(safeZone, this);
        pm.registerEvents(new EggListener(this), this);
        pm.registerEvents(dragon, this);
        pm.registerEvents(loot, this);
        pm.registerEvents(lootGui, this);
        pm.registerEvents(topGui, this);
        pm.registerEvents(new VoucherListener(this), this);

        EndCommand end = new EndCommand(this);
        PluginCommand endCmd = getCommand("endevent");
        if (endCmd != null) {
            endCmd.setExecutor(end);
            endCmd.setTabCompleter(end);
        }
        EggCommand egg = new EggCommand(this);
        PluginCommand eggCmd = getCommand("egg");
        if (eggCmd != null) {
            eggCmd.setExecutor(egg);
            eggCmd.setTabCompleter(egg);
        }

        if (pm.isPluginEnabled("PlaceholderAPI")) {
            new PapiHook(this).register();
        }

        safeZone.rebuild();
        loot.reload();
        tracker.start();
        events.boot();
        restartBroadcast();

        // Сначала (асинхронно) читаем структуры, затем создаём/проверяем мир — чтобы генератор уже знал шаблоны.
        structures.reload().handleAsync((v, ex) -> {
            if (ex != null) getLogger().log(Level.SEVERE, "Ошибка загрузки структур (мир всё равно будет создан)", ex);
            worlds.ensureWorld();
            return null;
        }, sync);
    }

    @Override
    public void onDisable() {
        if (events != null) events.shutdown();
        if (tracker != null) tracker.shutdown();
        if (storage != null) storage.close();
        if (io != null) io.shutdown();
    }

    /** Асинхронная перезагрузка конфигов с применением на главном потоке. */
    public CompletableFuture<Void> reload() {
        return configs.reloadAsync().thenRunAsync(() -> {
            safeZone.rebuild();
            tracker.reloadSettings();
            events.reload();
            loot.reload();
            structures.reload();
            restartBroadcast();
        }, sync);
    }

    private void restartBroadcast() {
        if (broadcastTask != null) broadcastTask.cancel();
        long period = Math.max(1, configs.config().getInt("egg.broadcast-interval-minutes", 10)) * 1200L;
        broadcastTask = Bukkit.getScheduler().runTaskTimer(this, new EggBroadcastTask(this), period, period);
    }

    public ExecutorService io() { return io; }
    public Executor sync() { return sync; }
    public ConfigManager configs() { return configs; }
    public Messages messages() { return messages; }
    public StorageManager storage() { return storage; }
    public PointsHook points() { return points; }
    public EggItems eggItems() { return eggItems; }
    public DragonEggTracker tracker() { return tracker; }
    public StructureLibrary structures() { return structures; }
    public EndWorldManager worlds() { return worlds; }
    public SafeZoneManager safeZone() { return safeZone; }
    public LootManager loot() { return loot; }
    public LootEditorGUI lootGui() { return lootGui; }
    public TopGUI topGui() { return topGui; }
    public DragonBossManager dragon() { return dragon; }
    public EventManager events() { return events; }
    public NamespacedKey voucherKey() { return voucherKey; }
    public NamespacedKey lootPoolKey() { return lootPoolKey; }
}
