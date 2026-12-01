package ru.miragestudio.endevent.world;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.TileState;
import org.bukkit.entity.EntityType;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Размещает структуры при генерации чанка: (1) фиксированные постройки из structures.fixed (платформа спавна,
 * колонны с кристаллами), (2) случайные структуры по детерминированной сетке. Блоки ставятся прямо в LimitedRegion —
 * без вмешательства главного потока. Сундуки помечаются PDC-тегом пула лута и наполняются при первом открытии.
 */
public final class StructurePopulator extends BlockPopulator {

    private final StructureLibrary library;
    private final NamespacedKey lootKey;

    public StructurePopulator(StructureLibrary library, NamespacedKey lootKey) {
        this.library = library;
        this.lootKey = lootKey;
    }

    @Override
    public void populate(WorldInfo info, Random random, int cx, int cz, LimitedRegion region) {
        StructureLibrary.Settings s = library.settings();
        Map<String, StructureLibrary.Template> map = library.templates();
        if (!s.enabled() || map.isEmpty()) return;

        // 1) фиксированные постройки
        for (StructureLibrary.Fixed f : s.fixed()) {
            if (Math.floorDiv(f.x(), 16) != cx || Math.floorDiv(f.z(), 16) != cz) continue;
            StructureLibrary.Template t = map.get(f.template());
            if (t != null) place(region, t, f.x(), f.z(), f.y(), s, random);
        }

        // 2) случайные структуры
        int cellX = Math.floorDiv(cx, s.spacing());
        int cellZ = Math.floorDiv(cz, s.spacing());
        Random r = new Random(info.getSeed() ^ (cellX * 341873128712L) ^ (cellZ * 132897987541L) ^ 0x5DEECE66DL);
        int originX = cellX * s.spacing() + r.nextInt(s.spacing());
        int originZ = cellZ * s.spacing() + r.nextInt(s.spacing());
        if (originX != cx || originZ != cz) return;
        if (r.nextDouble() * 100.0 >= s.chance()) return;

        int bx = cx * 16 + 8, bz = cz * 16 + 8;
        if (Math.hypot(bx, bz) < s.minDistance()) return;
        if (Math.hypot(bx - s.avoidX(), bz - s.avoidZ()) < s.avoidRadius()) return; // не на платформе спавна и мосту

        StructureLibrary.Template t = pick(map.values().stream().filter(x -> x.weight() > 0).toList(), r);
        if (t == null) return;

        int groundY = ground(info, region, bx, bz);
        if (groundY == Integer.MIN_VALUE) return;
        // Структура не должна «висеть»: минимум 3 из 4 углов опираются на землю.
        int hx = t.sx() / 2, hz = t.sz() / 2, support = 0;
        for (int[] c : new int[][]{{-hx, -hz}, {hx, -hz}, {-hx, hz}, {hx, hz}}) {
            if (ground(info, region, bx + c[0], bz + c[1]) != Integer.MIN_VALUE) support++;
        }
        if (support < 3) return;

        int baseY = groundY + 1 + t.yOffset();
        if (t.yOffset() < 0) {
            // Подземная структура: под всеми углами и центром должна быть сплошная земля на уровне её пола.
            for (int[] c : new int[][]{{0, 0}, {-hx, -hz}, {hx, -hz}, {-hx, hz}, {hx, hz}}) {
                int px = bx + c[0], pz = bz + c[1];
                if (!region.isInRegion(px, baseY - 1, pz) || region.getType(px, baseY - 1, pz) != Material.END_STONE) return;
            }
        }
        place(region, t, bx, bz, baseY, s, r);
    }

    private void place(LimitedRegion region, StructureLibrary.Template t, int centerX, int centerZ, int baseY,
                       StructureLibrary.Settings s, Random r) {
        int baseX = centerX - t.sx() / 2, baseZ = centerZ - t.sz() / 2;
        for (StructureLibrary.Block b : t.blocks()) {
            int x = baseX + b.x(), y = baseY + b.y(), z = baseZ + b.z();
            if (!region.isInRegion(x, y, z)) continue;
            region.setBlockData(x, y, z, b.data());
            Material m = b.data().getMaterial();
            if (m == Material.CHEST || m == Material.TRAPPED_CHEST || m == Material.BARREL) {
                if (t.pool() != null) tag(region, x, y, z, t.pool());
            } else if (m == Material.SPAWNER) {
                BlockState st = region.getBlockState(x, y, z);
                if (st instanceof CreatureSpawner cs) {
                    List<EntityType> mobs = s.mobs();
                    cs.setSpawnedType(mobs.get(r.nextInt(mobs.size())));
                    cs.update(true, false);
                }
            }
        }
    }

    private void tag(LimitedRegion region, int x, int y, int z, String pool) {
        BlockState st = region.getBlockState(x, y, z);
        if (st instanceof TileState ts) {
            ts.getPersistentDataContainer().set(lootKey, PersistentDataType.STRING, pool);
            ts.update(true, false);
        }
    }

    /** Высота первой опоры из END_STONE сверху вниз либо Integer.MIN_VALUE (пустота). */
    private int ground(WorldInfo info, LimitedRegion region, int x, int z) {
        if (!region.isInRegion(x, info.getMinHeight() + 1, z)) return Integer.MIN_VALUE;
        for (int y = Math.min(info.getMaxHeight() - 1, 200); y > info.getMinHeight(); y--) {
            if (region.getType(x, y, z) == Material.END_STONE) return y;
        }
        return Integer.MIN_VALUE;
    }

    private StructureLibrary.Template pick(List<StructureLibrary.Template> list, Random r) {
        if (list.isEmpty()) return null;
        double total = 0;
        for (StructureLibrary.Template t : list) total += t.weight();
        double roll = r.nextDouble() * total;
        for (StructureLibrary.Template t : list) {
            roll -= t.weight();
            if (roll <= 0) return t;
        }
        return list.get(list.size() - 1);
    }
}
