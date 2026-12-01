package ru.miragestudio.endevent.world;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;
import ru.miragestudio.endevent.MirageEndEvent;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Библиотека шаблонов структур. Файлы (.nbt встроенным парсером, .schem через WorldEdit/FAWE)
 * читаются асинхронно и превращаются в неизменяемые шаблоны, которыми пользуется StructurePopulator
 * из потоков генерации чанков (поэтому всё хранится в volatile-снимках).
 */
public final class StructureLibrary {

    public record Block(int x, int y, int z, BlockData data) { }

    public record Template(String id, int sx, int sy, int sz, List<Block> blocks, String pool, double weight, int yOffset) { }

    public record Def(String id, String file, double weight, String pool, int yOffset, boolean carve) { }

    /** Фиксированная постройка: центр (x,z), абсолютная высота нижнего слоя, опционально — кристалл на вершине. */
    public record Fixed(String template, int x, int z, int y, boolean crystal) { }

    public record Settings(boolean enabled, int spacing, double chance, double minDistance, List<EntityType> mobs,
                           List<Fixed> fixed, double avoidX, double avoidZ, double avoidRadius) { }

    private final MirageEndEvent plugin;
    private volatile Map<String, Template> templates = Map.of();
    private volatile Settings settings = new Settings(false, 10, 0, 0, List.of(EntityType.ENDERMAN), List.of(), 0, 0, 0);

    public StructureLibrary(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    public Map<String, Template> templates() { return templates; }
    public Settings settings() { return settings; }

    public CompletableFuture<Void> reload() {
        FileConfiguration c = plugin.configs().config();
        List<EntityType> mobs = new ArrayList<>();
        for (String s : c.getStringList("structures.spawner-mobs")) {
            try { mobs.add(EntityType.valueOf(s.toUpperCase())); } catch (IllegalArgumentException ignored) { }
        }
        if (mobs.isEmpty()) mobs.add(EntityType.ENDERMAN);
        Settings st = new Settings(c.getBoolean("structures.enabled", true), Math.max(2, c.getInt("structures.spacing-chunks", 10)),
                c.getDouble("structures.chance-percent", 60), c.getDouble("structures.min-distance-from-center", 45), List.copyOf(mobs), readFixed(c),
                c.getDouble("world.join-location.x", 0.5), c.getDouble("world.join-location.z", -140.5),
                c.getInt("world.generator.spawn-platform-radius", 14) + 30);

        List<Def> defs = new ArrayList<>();
        ConfigurationSection list = c.getConfigurationSection("structures.list");
        if (list != null) {
            for (String id : list.getKeys(false)) {
                ConfigurationSection s = list.getConfigurationSection(id);
                if (s == null) continue;
                defs.add(new Def(id, s.getString("file", id + ".nbt"), s.getDouble("weight", 10),
                        s.getString("loot-pool"), s.getInt("y-offset", 0), s.getBoolean("carve", false)));
            }
        }
        boolean builtin = c.getBoolean("structures.builtin-altar", true);
        File dir = new File(plugin.getDataFolder(), "structures");
        boolean worldEdit = Bukkit.getPluginManager().isPluginEnabled("WorldEdit")
                || Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit");

        return CompletableFuture.runAsync(() -> {
            dir.mkdirs();
            Map<String, Template> map = new LinkedHashMap<>();
            for (Def d : defs) {
                File f = new File(dir, d.file());
                if (!f.isFile()) {
                    // Встроенные структуры копируются из jar при первом запуске (дальше их можно править/заменять).
                    try (java.io.InputStream in = plugin.getResource("structures/" + d.file())) {
                        if (in != null) java.nio.file.Files.copy(in, f.toPath());
                    } catch (Exception ex) {
                        plugin.getLogger().warning("Не удалось скопировать " + d.file() + ": " + ex.getMessage());
                    }
                }
                if (!f.isFile()) continue; // файла нет — структура просто пропускается
                try {
                    Template t;
                    if (d.file().toLowerCase().endsWith(".nbt")) {
                        t = loadNbt(f, d);
                    } else if (worldEdit) {
                        t = WorldEditLoader.load(f, d);
                    } else {
                        plugin.getLogger().warning("Для " + d.file() + " нужен WorldEdit/FAWE");
                        continue;
                    }
                    if (t.sx() > 48 || t.sz() > 48) {
                        plugin.getLogger().warning("Структура " + d.id() + " больше 48×48 — пропущена");
                        continue;
                    }
                    map.put(d.id(), t);
                } catch (Exception ex) {
                    plugin.getLogger().warning("Не удалось загрузить структуру " + d.id() + ": " + ex.getMessage());
                }
            }
            if (builtin) map.put("builtin_altar", builtinAltar());
            this.settings = st;
            this.templates = Map.copyOf(map);
            plugin.getLogger().info("Структур загружено: " + map.size());
        }, plugin.io());
    }

    private static List<Fixed> readFixed(FileConfiguration c) {
        List<Fixed> out = new ArrayList<>();
        ConfigurationSection sec = c.getConfigurationSection("structures.fixed");
        if (sec == null) return out;
        for (String k : sec.getKeys(false)) {
            ConfigurationSection f = sec.getConfigurationSection(k);
            if (f == null || f.getString("template") == null) continue;
            out.add(new Fixed(f.getString("template"), f.getInt("x"), f.getInt("z"), f.getInt("y", 65), f.getBoolean("crystal", false)));
        }
        return List.copyOf(out);
    }

    @SuppressWarnings("unchecked")
    private Template loadNbt(File f, Def d) throws Exception {
        Map<String, Object> root;
        try (FileInputStream in = new FileInputStream(f)) {
            root = NbtReader.read(in);
        }
        List<Object> size = (List<Object>) root.get("size");
        List<Object> paletteTag = (List<Object>) root.get("palette");
        if (paletteTag == null) {
            List<Object> palettes = (List<Object>) root.get("palettes");
            paletteTag = (List<Object>) palettes.get(0);
        }
        List<BlockData> palette = new ArrayList<>();
        for (Object o : paletteTag) {
            Map<String, Object> e = (Map<String, Object>) o;
            String name = (String) e.get("Name");
            if (name.equals("minecraft:air") && d.carve()) { // carve: воздух вырезает породу (подземные данжи)
                palette.add(Material.AIR.createBlockData());
                continue;
            }
            if (name.equals("minecraft:air") || name.contains("structure_void") || name.contains("jigsaw") || name.contains("structure_block")) {
                palette.add(null);
                continue;
            }
            StringBuilder sb = new StringBuilder(name);
            Map<String, Object> props = (Map<String, Object>) e.get("Properties");
            if (props != null && !props.isEmpty()) {
                sb.append('[');
                boolean first = true;
                for (Map.Entry<String, Object> p : props.entrySet()) {
                    if (!first) sb.append(',');
                    sb.append(p.getKey()).append('=').append(p.getValue());
                    first = false;
                }
                sb.append(']');
            }
            try {
                palette.add(Bukkit.createBlockData(sb.toString()));
            } catch (IllegalArgumentException ex) {
                palette.add(null);
            }
        }
        List<Block> blocks = new ArrayList<>();
        for (Object o : (List<Object>) root.get("blocks")) {
            Map<String, Object> b = (Map<String, Object>) o;
            List<Object> pos = (List<Object>) b.get("pos");
            BlockData data = palette.get((Integer) b.get("state"));
            if (data == null) continue;
            blocks.add(new Block((Integer) pos.get(0), (Integer) pos.get(1), (Integer) pos.get(2), data));
        }
        return new Template(d.id(), (Integer) size.get(0), (Integer) size.get(1), (Integer) size.get(2),
                List.copyOf(blocks), d.pool(), d.weight(), d.yOffset());
    }

    /** Встроенный «алтарь сокровищ» 7×5×7: площадка из пурпура, 4 колонны, спавнер и сундук в центре. */
    private Template builtinAltar() {
        BlockData purpur = Material.PURPUR_BLOCK.createBlockData();
        BlockData pillar = Material.PURPUR_PILLAR.createBlockData();
        BlockData rod = Material.END_ROD.createBlockData();
        List<Block> blocks = new ArrayList<>();
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                boolean center = x == 3 && z == 3;
                blocks.add(new Block(x, 0, z, center ? Material.SPAWNER.createBlockData() : purpur));
                boolean corner = (x == 0 || x == 6) && (z == 0 || z == 6);
                if (corner) {
                    for (int y = 1; y <= 3; y++) blocks.add(new Block(x, y, z, pillar));
                    blocks.add(new Block(x, 4, z, rod));
                }
            }
        }
        blocks.add(new Block(3, 1, 3, Material.CHEST.createBlockData()));
        return new Template("builtin_altar", 7, 5, 7, List.copyOf(blocks), "treasure_altar", 20, 0);
    }
}
