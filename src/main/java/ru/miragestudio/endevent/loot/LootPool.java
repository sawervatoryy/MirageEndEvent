package ru.miragestudio.endevent.loot;

import java.util.List;

/** Пул лута для одного типа структур (common_dungeon, end_ship, treasure_altar…). */
public record LootPool(String id, int minSlots, int maxSlots, List<LootEntry> entries) { }
