package ru.miragestudio.endevent.loot;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.config.Messages;

import java.util.ArrayList;
import java.util.List;

/**
 * GUI-редактор пула лута: /end loot <категория>.
 * Клик по предмету в СВОЁМ инвентаре — копия добавляется в пул (оригинал остаётся у админа).
 * Закрытие меню = автосохранение в loot.yml (запись на диск асинхронна).
 */
public final class LootEditorGUI implements Listener {

    private static final int ENTRY_SLOTS = 45;
    private static final int SAVE = 49, TOGGLE = 51, MIN_SLOTS = 46, MAX_SLOTS = 47, INFO = 45, CLOSE = 53;

    private static final class Session implements InventoryHolder {
        final String poolId;
        final List<LootEntry> entries;
        int minSlots, maxSlots;
        boolean removeMode, dirty;
        Inventory inv;

        Session(String poolId, List<LootEntry> entries, int minSlots, int maxSlots) {
            this.poolId = poolId;
            this.entries = entries;
            this.minSlots = minSlots;
            this.maxSlots = maxSlots;
        }

        @Override
        public Inventory getInventory() { return inv; }
    }

    private final MirageEndEvent plugin;

    public LootEditorGUI(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    public void open(Player p, String rawId) {
        String id = rawId.toLowerCase();
        LootPool pool = plugin.loot().pool(id);
        Session s = pool == null
                ? new Session(id, new ArrayList<>(), 3, 8)
                : new Session(id, new ArrayList<>(pool.entries()), pool.minSlots(), pool.maxSlots());
        Messages m = plugin.messages();
        s.inv = Bukkit.createInventory(s, 54, m.menu("loot-editor.title", "pool", id));
        render(s);
        p.openInventory(s.inv);
        m.send(p, "loot.editor-opened", "pool", id);
    }

    private ItemStack button(Material mat, Component name, List<Component> lore) {
        ItemStack it = new ItemStack(mat);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(name);
        if (lore != null) meta.lore(lore);
        it.setItemMeta(meta);
        return it;
    }

    private void render(Session s) {
        Messages m = plugin.messages();
        Inventory inv = s.inv;
        inv.clear();
        for (int i = 0; i < s.entries.size() && i < ENTRY_SLOTS; i++) {
            LootEntry e = s.entries.get(i);
            ItemStack it = e.item().clone();
            it.setAmount(1);
            ItemMeta meta = it.getItemMeta();
            List<Component> lore = meta.hasLore() && meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.addAll(m.menuList("loot-editor.entry-lore", "chance", e.chance(), "min", e.min(), "max", e.max(), "limit", e.limit()));
            meta.lore(lore);
            it.setItemMeta(meta);
            inv.setItem(i, it);
        }
        inv.setItem(INFO, button(Material.PAPER, m.menu("loot-editor.info-name"), m.menuList("loot-editor.info-lore")));
        inv.setItem(MIN_SLOTS, button(Material.HOPPER, m.menu("loot-editor.min-slots-name", "value", s.minSlots), m.menuList("loot-editor.slots-lore")));
        inv.setItem(MAX_SLOTS, button(Material.CHEST, m.menu("loot-editor.max-slots-name", "value", s.maxSlots), m.menuList("loot-editor.slots-lore")));
        inv.setItem(SAVE, button(Material.EMERALD, m.menu("loot-editor.save-name"), null));
        inv.setItem(TOGGLE, button(s.removeMode ? Material.TNT : Material.BARRIER,
                m.menu(s.removeMode ? "loot-editor.remove-name-on" : "loot-editor.remove-name-off"), null));
        inv.setItem(CLOSE, button(Material.ARROW, m.menu("loot-editor.close-name"), null));
    }

    private void save(Session s) {
        int max = Math.max(s.minSlots, s.maxSlots);
        plugin.loot().savePool(new LootPool(s.poolId, s.minSlots, max, List.copyOf(s.entries)));
        s.dirty = false;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Session s) || !(e.getWhoClicked() instanceof Player p)) return;
        e.setCancelled(true);

        // клик по своему инвентарю / курсору: добавить копию предмета
        boolean top = e.getClickedInventory() == e.getView().getTopInventory();
        ItemStack source = top ? e.getCursor() : e.getCurrentItem();
        if (!top || (e.getSlot() < ENTRY_SLOTS && e.getSlot() >= s.entries.size() && source != null && !source.getType().isAir())) {
            if (source == null || source.getType().isAir()) return;
            if (s.entries.size() >= ENTRY_SLOTS) {
                plugin.messages().send(p, "loot.full");
                return;
            }
            ItemStack copy = source.clone();
            int amount = Math.max(1, copy.getAmount());
            copy.setAmount(1);
            double def = plugin.configs().config().getDouble("loot.default-chance", 10.0);
            s.entries.add(new LootEntry("item_" + System.currentTimeMillis() % 100000 + "_" + s.entries.size(), copy, 1, amount, def, 0));
            s.dirty = true;
            render(s);
            return;
        }

        int slot = e.getSlot();
        if (slot < ENTRY_SLOTS) {
            if (slot >= s.entries.size()) return;
            if (s.removeMode) {
                s.entries.remove(slot);
            } else {
                LootEntry cur = s.entries.get(slot);
                LootEntry next = adjust(cur, e);
                if (next == cur) return;
                s.entries.set(slot, next);
            }
            s.dirty = true;
            render(s);
            return;
        }
        switch (slot) {
            case SAVE -> {
                save(s);
                plugin.messages().send(p, "loot.saved", "pool", s.poolId);
            }
            case TOGGLE -> {
                s.removeMode = !s.removeMode;
                render(s);
            }
            case MIN_SLOTS -> {
                s.minSlots = Math.max(0, s.minSlots + (e.isLeftClick() ? 1 : -1));
                s.maxSlots = Math.max(s.maxSlots, s.minSlots);
                s.dirty = true;
                render(s);
            }
            case MAX_SLOTS -> {
                s.maxSlots = Math.max(1, s.maxSlots + (e.isLeftClick() ? 1 : -1));
                s.minSlots = Math.min(s.minSlots, s.maxSlots);
                s.dirty = true;
                render(s);
            }
            case CLOSE -> p.closeInventory();
            default -> { }
        }
    }

    private LootEntry adjust(LootEntry cur, InventoryClickEvent e) {
        ClickType c = e.getClick();
        return switch (c) {
            case LEFT -> cur.withChance(cur.chance() + 1);
            case RIGHT -> cur.withChance(cur.chance() - 1);
            case SHIFT_LEFT -> cur.withChance(cur.chance() + 10);
            case SHIFT_RIGHT -> cur.withChance(cur.chance() - 10);
            case DROP -> cur.withChance(cur.chance() + 0.1);
            case CONTROL_DROP -> cur.withChance(cur.chance() - 0.1);
            case SWAP_OFFHAND -> cur.withLimit((cur.limit() + 1) % 4);
            case NUMBER_KEY -> cur.withMax(e.getHotbarButton() + 1);
            default -> cur;
        };
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Session) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Session s && s.dirty) save(s);
    }
}
