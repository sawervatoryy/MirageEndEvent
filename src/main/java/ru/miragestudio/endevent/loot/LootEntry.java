package ru.miragestudio.endevent.loot;

import org.bukkit.inventory.ItemStack;

import java.util.Random;

/** Один предмет пула: шанс в процентах (0.01–100), диапазон количества, лимит на сундук (0 = без лимита). */
public record LootEntry(String id, ItemStack item, int min, int max, double chance, int limit) {

    public ItemStack roll(Random r) {
        ItemStack it = item.clone();
        int amount = min >= max ? min : r.nextInt(min, max + 1);
        it.setAmount(Math.max(1, Math.min(amount, it.getMaxStackSize())));
        return it;
    }

    public LootEntry withChance(double c) {
        double v = Math.round(Math.max(0.01, Math.min(100.0, c)) * 100.0) / 100.0;
        return new LootEntry(id, item, min, max, v, limit);
    }

    public LootEntry withMax(int newMax) {
        int m = Math.max(1, newMax);
        return new LootEntry(id, item, Math.min(min, m), m, chance, limit);
    }

    public LootEntry withLimit(int l) {
        return new LootEntry(id, item, min, max, chance, l);
    }
}
