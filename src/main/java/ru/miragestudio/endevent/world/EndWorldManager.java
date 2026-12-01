package ru.miragestudio.endevent.world;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.boss.DragonBattle;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import ru.miragestudio.endevent.MirageEndEvent;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Создание, выгрузка и перегенерация мира Энда. Тяжёлое (удаление папки) выполняется в IO-потоке,
 * предзагрузка чанков — через getChunkAtAsync. Создание/выгрузка World — только на главном потоке (требование Bukkit).
 */
public final class EndWorldManager {

    private final MirageEndEvent plugin;
    /** Версия раскладки мира (платформа спавна, мост, постройки). Меняется при изменении генерации — старые миры пересоздаются. */
    private static final int LAYOUT = 4;

    private volatile String override;
    private volatile boolean regenerating;
    private volatile boolean fresh;

    public EndWorldManager(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    /** Имя рабочего мира: запасное (если ванильный Энд не удалось заменить) или world.name из конфига. */
    public String worldName() {
        String o = override;
        return o != null ? o : plugin.configs().config().getString("world.name", "world_the_end");
    }

    public World world() {
        return Bukkit.getWorld(worldName());
    }

    public boolean isRegenerating() { return regenerating; }
    public boolean isFresh() { return fresh; }
    public void markUsed() { fresh = false; }

    public boolean isEndWorld(World w) {
        return w != null && w.getName().equals(worldName());
    }

    /** Любой Энд-мир (в т.ч. ванильный с другим именем) — для блокировки доступа. */
    public boolean isAnyEnd(World w) {
        return w != null && (isEndWorld(w) || w.getEnvironment() == World.Environment.THE_END);
    }

    /** Точка высадки (центр сейф-зоны). */
    public Location joinLocation() {
        FileConfiguration c = plugin.configs().config();
        return new Location(world(), c.getDouble("world.join-location.x", 0.5), c.getDouble("world.join-location.y", 70),
                c.getDouble("world.join-location.z", 0.5), (float) c.getDouble("world.join-location.yaw", 0),
                (float) c.getDouble("world.join-location.pitch", 0));
    }

    public Location spawnLocation() {
        World w = Bukkit.getWorld(plugin.configs().config().getString("world.spawn-world", "world"));
        if (w == null) w = Bukkit.getWorlds().get(0);
        return w.getSpawnLocation();
    }

    /** onEnable: создаёт мир, а ванильный Энд с тем же именем (без нашего генератора) заменяет кастомным. Главный поток. */
    public void ensureWorld() {
        try {
            World w = world();
            if (w == null) {
                createWorld(newSeed());
                fresh = true;
                plugin.getLogger().info("Мир " + worldName() + " создан с кастомным генератором.");
            } else if (!(w.getGenerator() instanceof CustomEndWorldGenerator)) {
                if (plugin.configs().config().getBoolean("world.replace-vanilla-end", true)) {
                    plugin.getLogger().warning("Мир " + worldName() + " загружен ванильным генератором — заменяю кастомным (структуры, платформа спавна, мост).");
                    regenerate().thenAccept(ok -> {
                        if (!ok) useFallbackWorld();
                    });
                } else {
                    plugin.getLogger().warning("Мир " + worldName() + " ванильный (world.replace-vanilla-end=false) — структур не будет.");
                }
            } else if (plugin.configs().wasMigrated() || readLayout() != LAYOUT) {
                plugin.getLogger().warning("Мир " + worldName() + " создан старой версией плагина (раскладка " + readLayout() + " ≠ " + LAYOUT
                        + ") — пересоздаю: платформа спавна, мост и постройки.");
                regenerate();
            } else {
                applyWorldRules(w);
                plugin.getLogger().info("Мир " + worldName() + " загружен (кастомный генератор, раскладка " + LAYOUT + ").");
            }
        } catch (Exception ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Ошибка создания мира Энда", ex);
        }
    }

    /**
     * Ванильный Энд не выгружается (или не заменился) — создаём отдельный мир «<имя>_event» с нашим генератором.
     * Ванильный Энд при этом остаётся закрытым для входа (блокировка действует на любой мир-Энд).
     */
    private void useFallbackWorld() {
        String cfgName = plugin.configs().config().getString("world.name", "world_the_end");
        override = cfgName + "_event";
        plugin.getLogger().warning("Ванильный Энд " + cfgName + " заменить не удалось — использую запасной мир " + override
                + ". (Чтобы использовать " + cfgName + ": allow-end=false в server.properties, удалить папку мира, перезапуск.)");
        try {
            World w = world();
            if (w == null) w = createWorld(newSeed());
            else applyWorldRules(w);
            fresh = true;
            plugin.safeZone().rebuild();
        } catch (Exception ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Не удалось создать запасной мир", ex);
        }
    }

    private java.io.File layoutFile() {
        return new java.io.File(plugin.getDataFolder(), "world.layout");
    }

    private int readLayout() {
        try {
            return Integer.parseInt(Files.readString(layoutFile().toPath()).trim());
        } catch (Exception ex) {
            return 0;
        }
    }

    private void writeLayout() {
        try {
            Files.writeString(layoutFile().toPath(), String.valueOf(LAYOUT));
        } catch (IOException ex) {
            plugin.getLogger().warning("Не удалось записать world.layout: " + ex.getMessage());
        }
    }

    private long newSeed() {
        long cfg = plugin.configs().config().getLong("world.seed", 0);
        return cfg != 0 ? cfg : ThreadLocalRandom.current().nextLong();
    }

    private World createWorld(long seed) {
        FileConfiguration c = plugin.configs().config();
        CustomEndWorldGenerator.Settings gs = new CustomEndWorldGenerator.Settings(
                c.getInt("world.generator.main-island-radius", 70),
                c.getInt("world.generator.main-island-top-y", 64),
                c.getInt("world.generator.outer-islands-start", 180),
                c.getDouble("world.generator.outer-islands-threshold", 0.25),
                c.getInt("world.generator.outer-islands-base-y", 60),
                c.getInt("world.generator.outer-islands-variation", 25),
                c.getInt("world.generator.outer-islands-max-thickness", 28),
                c.getDouble("world.join-location.x", 0.5), c.getDouble("world.join-location.z", -140.5),
                c.getInt("world.generator.spawn-platform-radius", 14));
        StructurePopulator populator = new StructurePopulator(plugin.structures(), plugin.lootPoolKey());
        World w = new WorldCreator(worldName())
                .environment(World.Environment.THE_END)
                .generator(new CustomEndWorldGenerator(gs, populator))
                .seed(seed)
                .generateStructures(false)
                .createWorld();
        if (w == null) throw new IllegalStateException("Не удалось создать мир " + worldName());
        applyWorldRules(w);
        CompletableFuture.runAsync(this::writeLayout, plugin.io());
        Location j = joinLocation();
        plugin.getLogger().info("Платформа спавна и сейф-зона: " + w.getName() + " " + j.getBlockX() + " " + j.getBlockY() + " " + j.getBlockZ());
        return w;
    }

    private void applyWorldRules(World w) {
        int border = plugin.configs().config().getInt("world.border-size", 0);
        if (border > 0) w.getWorldBorder().setSize(border);
        Location j = joinLocation();
        w.setSpawnLocation(j.getBlockX(), j.getBlockY(), j.getBlockZ());
        // Ванильное яйцо на портале отключено: «уже убивали дракона» → яйцо не создаётся.
        DragonBattle battle = w.getEnderDragonBattle();
        if (battle != null) battle.setPreviouslyKilled(true);
    }

    /** Выводит всех игроков из Энда на спавн. */
    public CompletableFuture<Void> evacuate() {
        World w = world();
        if (w == null) return CompletableFuture.completedFuture(null);
        Location spawn = spawnLocation();
        List<CompletableFuture<Boolean>> list = new ArrayList<>();
        for (Player p : w.getPlayers()) list.add(p.teleportAsync(spawn));
        return CompletableFuture.allOf(list.toArray(CompletableFuture[]::new));
    }

    /**
     * Полная перегенерация: эвакуация → выгрузка → удаление папки (IO-поток) → создание с новым сидом → предзагрузка.
     * Вызывать с главного потока.
     */
    public CompletableFuture<Boolean> regenerate() {
        if (regenerating) return CompletableFuture.completedFuture(false);
        regenerating = true;
        World old = world();
        return evacuate().thenComposeAsync(v -> {
            plugin.dragon().cleanup();
            if (old != null && !Bukkit.unloadWorld(old, false)) {
                throw new CompletionException(new IllegalStateException("Bukkit.unloadWorld вернул false"));
            }
            Path folder = new java.io.File(Bukkit.getWorldContainer(), worldName()).toPath();
            return CompletableFuture.runAsync(() -> deleteRecursively(folder), plugin.io());
        }, plugin.sync()).thenComposeAsync(v -> {
            World w = createWorld(newSeed());
            fresh = true;
            return pregenerate(w).thenApply(x -> true);
        }, plugin.sync()).exceptionally(ex -> {
            plugin.getLogger().log(Level.SEVERE, "Перегенерация мира Энда не удалась", ex);
            return false;
        }).whenComplete((r, t) -> regenerating = false);
    }

    /** Асинхронная предзагрузка чанков вокруг точки входа пачками по 16. */
    private CompletableFuture<Void> pregenerate(World w) {
        int r = plugin.configs().config().getInt("world.pregenerate-radius-chunks", 6);
        if (r <= 0) return CompletableFuture.completedFuture(null);
        Location j = joinLocation();
        int ccx = j.getBlockX() >> 4, ccz = j.getBlockZ() >> 4;
        List<int[]> coords = new ArrayList<>();
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) coords.add(new int[]{ccx + x, ccz + z});
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (int i = 0; i < coords.size(); i += 16) {
            List<int[]> batch = coords.subList(i, Math.min(coords.size(), i + 16));
            chain = chain.thenCompose(v -> CompletableFuture.allOf(batch.stream()
                    .map(c -> w.getChunkAtAsync(c[0], c[1], true)).toArray(CompletableFuture[]::new)));
        }
        return chain.exceptionally(ex -> null);
    }

    private static void deleteRecursively(Path root) {
        if (!Files.exists(root)) return;
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ex) {
            throw new CompletionException(ex);
        }
    }
}
