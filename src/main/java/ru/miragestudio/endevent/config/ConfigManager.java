package ru.miragestudio.endevent.config;

import org.bukkit.configuration.file.YamlConfiguration;
import ru.miragestudio.endevent.MirageEndEvent;

import org.bukkit.configuration.ConfigurationSection;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.StandardCopyOption;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/** Загрузка config.yml, lang.yml, menus.yml, loot.yml. Чтение при reload и запись — асинхронно (IO-поток). */
public final class ConfigManager {

    private static final String[] FILES = {"config.yml", "lang.yml", "menus.yml", "loot.yml"};

    private final MirageEndEvent plugin;
    /** Версии «ломающих» изменений: файл с меньшей версией заменяется новым (старый → *.bak). */
    private static final java.util.Map<String, Integer> VERSIONS = java.util.Map.of("config.yml", 4, "lang.yml", 3, "loot.yml", 2);

    private volatile YamlConfiguration config, lang, menus, loot;
    private volatile boolean migrated;

    public ConfigManager(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    /** Синхронная загрузка — только при старте плагина. */
    public void loadAll() {
        for (String f : FILES) {
            if (!new File(plugin.getDataFolder(), f).exists()) plugin.saveResource(f, false);
        }
        migrate();
        mergeLootPools();
        apply(readAll());
    }

    /** true, если при запуске был заменён устаревший config/lang (тогда мир Энда нужно пересоздать). */
    public boolean wasMigrated() { return migrated; }

    private void migrate() {
        for (var e : VERSIONS.entrySet()) {
            File file = new File(plugin.getDataFolder(), e.getKey());
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            String key = e.getKey().replace(".yml", "") + "-version";
            if (y.getInt(key, 0) >= e.getValue()) continue;
            try {
                Files.move(file.toPath(), new File(plugin.getDataFolder(), e.getKey() + ".bak").toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
                plugin.saveResource(e.getKey(), false);
                migrated = true;
                plugin.getLogger().warning(e.getKey() + " устарел — заменён новым (старый сохранён как " + e.getKey() + ".bak).");
            } catch (IOException ex) {
                plugin.getLogger().log(Level.SEVERE, "Не удалось обновить " + e.getKey(), ex);
            }
        }
    }

    /** loot.yml правит админ, поэтому его не перезаписываем: только добавляем недостающие пулы по умолчанию. */
    private void mergeLootPools() {
        File file = new File(plugin.getDataFolder(), "loot.yml");
        YamlConfiguration cur = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource("loot.yml")) {
            if (in == null) return;
            YamlConfiguration def = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            ConfigurationSection pools = def.getConfigurationSection("pools");
            if (pools == null) return;
            boolean changed = false;
            for (String id : pools.getKeys(false)) {
                if (cur.contains("pools." + id)) continue;
                ConfigurationSection sec = pools.getConfigurationSection(id);
                for (String k : sec.getKeys(true)) {
                    Object v = sec.get(k);
                    if (!(v instanceof ConfigurationSection)) cur.set("pools." + id + "." + k, v);
                }
                changed = true;
            }
            if (changed) {
                cur.save(file);
                plugin.getLogger().info("В loot.yml добавлены новые пулы лута по умолчанию.");
            }
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Не удалось дополнить loot.yml", ex);
        }
    }

    public CompletableFuture<Void> reloadAsync() {
        return CompletableFuture.supplyAsync(this::readAll, plugin.io())
                .thenAcceptAsync(this::apply, plugin.sync());
    }

    private YamlConfiguration[] readAll() {
        YamlConfiguration[] a = new YamlConfiguration[FILES.length];
        for (int i = 0; i < FILES.length; i++) {
            a[i] = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), FILES[i]));
        }
        return a;
    }

    private void apply(YamlConfiguration[] a) {
        config = a[0];
        lang = a[1];
        menus = a[2];
        loot = a[3];
    }

    public CompletableFuture<Void> saveConfigAsync() {
        return saveAsync("config.yml", config.saveToString());
    }

    public CompletableFuture<Void> saveLootAsync() {
        return saveAsync("loot.yml", loot.saveToString());
    }

    private CompletableFuture<Void> saveAsync(String name, String data) {
        return CompletableFuture.runAsync(() -> {
            try {
                Files.writeString(new File(plugin.getDataFolder(), name).toPath(), data, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                plugin.getLogger().log(Level.SEVERE, "Не удалось сохранить " + name, ex);
            }
        }, plugin.io());
    }

    public YamlConfiguration config() { return config; }
    public YamlConfiguration lang() { return lang; }
    public YamlConfiguration menus() { return menus; }
    public YamlConfiguration loot() { return loot; }
}
