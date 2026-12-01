package ru.miragestudio.endevent.world;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.util.noise.SimplexOctaveGenerator;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Генератор Энда: платформа спавна, обсидиановый мост, главный остров и внешние острова на симплекс-шуме.
 * Потокобезопасен: настройки неизменяемы, шум кэшируется по сиду в ConcurrentHashMap.
 */
public final class CustomEndWorldGenerator extends ChunkGenerator {

    public record Settings(int mainRadius, int mainTopY, int outerStart, double threshold,
                           int outerBaseY, int outerVariation, int maxThickness,
                           double spawnX, double spawnZ, int platformRadius) { }

    private final Settings s;
    private final StructurePopulator populator;
    private final Map<Long, SimplexOctaveGenerator[]> noises = new ConcurrentHashMap<>();

    public CustomEndWorldGenerator(Settings settings, StructurePopulator populator) {
        this.s = settings;
        this.populator = populator;
    }

    private static SimplexOctaveGenerator[] createNoise(long seed) {
        SimplexOctaveGenerator shape = new SimplexOctaveGenerator(seed, 4);
        shape.setScale(0.005);
        SimplexOctaveGenerator detail = new SimplexOctaveGenerator(seed + 1, 3);
        detail.setScale(0.04);
        SimplexOctaveGenerator height = new SimplexOctaveGenerator(seed + 2, 3);
        height.setScale(0.01);
        return new SimplexOctaveGenerator[]{shape, detail, height};
    }

    @Override
    public void generateNoise(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {
        SimplexOctaveGenerator[] n = noises.computeIfAbsent(info.getSeed(), CustomEndWorldGenerator::createNoise);
        int minY = info.getMinHeight(), maxY = info.getMaxHeight();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int wx = (chunkX << 4) + lx, wz = (chunkZ << 4) + lz;

                // 1) платформа спавна
                double pd = Math.hypot(wx - s.spawnX(), wz - s.spawnZ());
                if (s.platformRadius() > 0 && pd <= s.platformRadius()) {
                    platform(data, lx, lz, pd, minY, maxY);
                    continue;
                }

                // 2) главный и внешние острова
                double dist = Math.sqrt((double) wx * wx + (double) wz * wz);
                int top = 0, bottom = 0;
                boolean solid = false;
                if (dist < s.mainRadius()) {
                    double edge = 1.0 - dist / s.mainRadius(); // 1 в центре → 0 у края
                    double bump = n[1].noise(wx, wz, 0.5, 0.5, true) * 2.5;
                    top = s.mainTopY() + (int) Math.round(bump * edge);
                    double wobble = 0.75 + 0.25 * n[0].noise(wx, wz, 0.5, 0.5, true);
                    bottom = top - (6 + (int) (edge * 38 * wobble));
                    solid = true;
                } else if (dist > s.outerStart()) {
                    double presence = n[0].noise(wx, wz, 0.5, 0.5, true);
                    if (presence >= s.threshold()) {
                        double k = (presence - s.threshold()) / (1.0 - s.threshold());
                        int base = s.outerBaseY() + (int) (n[2].noise(wx, wz, 0.5, 0.5, true) * s.outerVariation());
                        top = base + (int) (k * 3);
                        bottom = top - 3 - (int) (k * s.maxThickness());
                        solid = true;
                    }
                }
                if (solid) {
                    bottom = Math.max(bottom, minY);
                    top = Math.min(top, maxY - 1);
                    if (top > bottom) data.setRegion(lx, bottom, lz, lx + 1, top + 1, lz + 1, Material.END_STONE);
                }

                // 3) обсидиановый мост платформа → главный остров
                bridge(data, lx, lz, wx, wz, pd, dist, maxY);
            }
        }
    }

    private void platform(ChunkData data, int lx, int lz, double pd, int minY, int maxY) {
        int top = Math.min(s.mainTopY(), maxY - 1);
        double edge = 1.0 - pd / s.platformRadius();
        int bottom = Math.max(minY, top - (4 + (int) (edge * 14)));
        data.setRegion(lx, bottom, lz, lx + 1, top, lz + 1, Material.END_STONE);
        Material m;
        if (pd <= 3.5) m = Material.PURPUR_BLOCK;
        else if (pd <= 4.5) m = Material.OBSIDIAN;
        else if (pd >= s.platformRadius() - 1.5) m = Material.OBSIDIAN;
        else if (pd >= 8.0 && pd <= 9.0) m = Material.PURPUR_BLOCK;
        else m = Material.END_STONE_BRICKS;
        data.setBlock(lx, top, lz, m);
    }

    /** Мост шириной 5 вдоль прямой от платформы к центру мира; через каждые 8 блоков — столбики с фонарями. */
    private void bridge(ChunkData data, int lx, int lz, int wx, int wz, double pd, double dist, int maxY) {
        if (s.platformRadius() <= 0 || pd <= s.platformRadius() || dist < s.mainRadius()) return;
        double dx = -s.spawnX(), dz = -s.spawnZ();
        double len2 = dx * dx + dz * dz;
        if (len2 < 1) return;
        double t = ((wx - s.spawnX()) * dx + (wz - s.spawnZ()) * dz) / len2;
        if (t < 0 || t > 1) return;
        double px = s.spawnX() + t * dx, pz = s.spawnZ() + t * dz;
        double off = Math.hypot(wx - px, wz - pz);
        if (off > 2.6) return;
        int top = Math.min(s.mainTopY(), maxY - 4);
        double along = t * Math.sqrt(len2);
        data.setRegion(lx, top - 1, lz, lx + 1, top + 1, lz + 1, Material.OBSIDIAN);
        if (off < 0.5 && ((int) along) % 4 == 0) data.setBlock(lx, top, lz, Material.PURPUR_BLOCK);
        if (off > 2.1 && ((int) along) % 8 == 0) {
            data.setBlock(lx, top + 1, lz, Material.CRYING_OBSIDIAN);
            data.setBlock(lx, top + 2, lz, Material.END_ROD);
        }
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        return new Location(world, s.spawnX(), s.mainTopY() + 2, s.spawnZ());
    }

    @Override
    public List<BlockPopulator> getDefaultPopulators(World world) {
        return List.of(populator);
    }
}
