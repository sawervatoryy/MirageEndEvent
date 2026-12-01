package ru.miragestudio.endevent.egg;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import ru.miragestudio.endevent.MirageEndEvent;

import java.util.UUID;

/** Создание и распознавание предмета «Яйцо дракона» (UUID хранится в PDC). */
public final class EggItems {

    private final MirageEndEvent plugin;
    private final NamespacedKey key;

    public EggItems(MirageEndEvent plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "egg_id");
    }

    public ItemStack create(UUID id) {
        ItemStack item = new ItemStack(Material.DRAGON_EGG);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(plugin.messages().get("egg.item-name"));
        meta.lore(plugin.messages().list("egg.item-lore"));
        meta.setMaxStackSize(1);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id.toString());
        item.setItemMeta(meta);
        return item;
    }

    /** UUID яйца или null, если предмет — не наше яйцо. */
    public UUID idOf(ItemStack stack) {
        if (stack == null || stack.getType() != Material.DRAGON_EGG || !stack.hasItemMeta()) return null;
        String v = stack.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (v == null) return null;
        try {
            return UUID.fromString(v);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public boolean isEgg(ItemStack stack) {
        return idOf(stack) != null;
    }
}
