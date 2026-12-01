package ru.miragestudio.endevent.egg;

import org.bukkit.Location;

/** Последнее известное положение яйца (хранится в БД, поэтому доступно и при выгруженном чанке). */
public record EggLocation(Kind kind, String world, int x, int y, int z) {

    public enum Kind { CONTAINER, PLAYER, GROUND, CLAIM, UNKNOWN }

    public static EggLocation of(Kind kind, Location l) {
        String w = l.getWorld() == null ? "-" : l.getWorld().getName();
        return new EggLocation(kind, w, l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    public static EggLocation none(Kind kind) {
        return new EggLocation(kind, "-", 0, 0, 0);
    }
}
