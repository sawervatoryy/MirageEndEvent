package ru.miragestudio.endevent.loot;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Block;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.TileState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import ru.miragestudio.endevent.MirageEndEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Пулы лута из loot.yml. Сундуки структур помечены PDC-тегом пула при генерации
 * и наполняются при первом открытии (метка снимается сразу — повторного наполнения не будет).
 */
public final class LootManager implements Listener {

    private final MirageEndEvent plugin;
    private volatile Map<String, LootPool> pools = Map.of();

    public LootManager(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    public Set<String> poolIds() { return pools.keySet(); }
    public LootPool pool(String id) { return pools.get(id.toLowerCase()); }

    // ───────────── загрузка / сохранение ─────────────

    public void reload() {
        Map<String, LootPool> map = new LinkedHashMap<>();
        ConfigurationSection root = plugin.configs().loot().getConfigurationSection("pools");
        if (root != null) {
            for (String id : root.getKeys(false)) {
                ConfigurationSection ps = root.getConfigurationSection(id);
                if (ps == null) continue;
                List<LootEntry> list = new ArrayList<>();
                ConfigurationSection items = ps.getConfigurationSection("items");
                if (items != null) {
                    for (String k : items.getKeys(false)) {
                        LootEntry e = parseEntry(k, items.getConfigurationSection(k));
                        if (e != null) list.add(e);
                    }
                }
                map.put(id.toLowerCase(), new LootPool(id.toLowerCase(), Math.max(0, ps.getInt("min-slots", 3)),
                        Math.max(1, ps.getInt("max-slots", 8)), List.copyOf(list)));
            }
        }
        pools = Collections.unmodifiableMap(map);
    }

    private LootEntry parseEntry(String id, ConfigurationSection s) {
        if (s == null) return null;
        ItemStack item = s.getItemStack("item"); // записан GUI-редактором
        if (item == null) {
            Material m = Material.matchMaterial(s.getString("material", "STONE"));
            if (m == null || m.isAir()) {
                plugin.getLogger().warning("loot.yml: неизвестный материал у " + id);
                return null;
            }
            item = new ItemStack(m);
            ItemMeta meta = item.getItemMeta();
            if (s.isString("name")) meta.displayName(plugin.messages().parse(s.getString("name")));
            if (s.isList("lore")) {
                List<Component> lore = new ArrayList<>();
                for (String l : s.getStringList("lore")) lore.add(plugin.messages().parse(l));
                meta.lore(lore);
            }
            for (String en : s.getStringList("enchantments")) { // формат "unbreaking:3"
                String[] p = en.split(":");
                Enchantment ench = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(p[0].toLowerCase()));
                if (ench == null) continue;
                int lvl = p.length > 1 ? Integer.parseInt(p[1]) : 1;
                if (meta instanceof EnchantmentStorageMeta book) book.addStoredEnchant(ench, lvl, true); // книги хранят чары отдельно
                else meta.addEnchant(ench, lvl, true);
            }
            int voucher = s.getInt("voucher-points", 0);
            if (voucher > 0) {
                meta.getPersistentDataContainer().set(plugin.voucherKey(), PersistentDataType.INTEGER, voucher);
                if (!s.isString("name")) meta.displayName(plugin.messages().get("voucher.name", "points", voucher));
                if (!s.isList("lore")) meta.lore(plugin.messages().list("voucher.lore"));
                meta.setEnchantmentGlintOverride(true);
            }
            item.setItemMeta(meta);
        }
        int min = 1, max = 1;
        String[] range = s.getString("amount", "1").split("-");
        try {
            min = Integer.parseInt(range[0].trim());
            max = range.length > 1 ? Integer.parseInt(range[1].trim()) : min;
        } catch (NumberFormatException ignored) { }
        double chance = Math.max(0.01, Math.min(100.0, s.getDouble("chance", 10)));
        return new LootEntry(id, item, Math.max(1, Math.min(min, max)), Math.max(1, Math.max(min, max)), chance, s.getInt("limit", 0));
    }

    /** Записывает пул в loot.yml (в памяти — сразу, на диск — асинхронно) и перечитывает снимок. */
    public void savePool(LootPool pool) {
        YamlConfiguration y = plugin.configs().loot();
        String base = "pools." + pool.id();
        y.set(base + ".min-slots", pool.minSlots());
        y.set(base + ".max-slots", pool.maxSlots());
        y.set(base + ".items", null);
        for (LootEntry e : pool.entries()) {
            String p = base + ".items." + e.id();
            y.set(p + ".item", e.item());
            y.set(p + ".amount", e.min() + "-" + e.max());
            y.set(p + ".chance", e.chance());
            if (e.limit() > 0) y.set(p + ".limit", e.limit());
        }
        plugin.configs().saveLootAsync();
        reload();
    }

    // ───────────── генерация ─────────────

    public List<ItemStack> roll(LootPool pool, Random rnd) {
        int hi = Math.max(pool.minSlots(), pool.maxSlots());
        int slots = rnd.nextInt(pool.minSlots(), hi + 1);
        Map<String, Integer> counts = new HashMap<>();
        List<LootEntry> entries = new ArrayList<>(pool.entries());
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < slots; i++) {
            Collections.shuffle(entries, rnd);
            for (LootEntry e : entries) {
                if (e.limit() > 0 && counts.getOrDefault(e.id(), 0) >= e.limit()) continue;
                if (rnd.nextDouble() * 100.0 < e.chance()) {
                    out.add(e.roll(rnd));
                    counts.merge(e.id(), 1, Integer::sum);
                    break;
                }
            }
        }
        return out;
    }

    /** Несколько бросков пула подряд (лут дракона). Пустой список, если пула нет. */
    public List<ItemStack> rollItems(String poolId, int rolls) {
        LootPool pool = poolId == null ? null : pool(poolId);
        List<ItemStack> out = new ArrayList<>();
        if (pool == null) return out;
        Random rnd = new Random();
        for (int i = 0; i < Math.max(1, rolls); i++) out.addAll(roll(pool, rnd));
        return out;
    }

    public void fill(Inventory inv, LootPool pool) {
        Random rnd = new Random();
        List<ItemStack> items = roll(pool, rnd);
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItem(i) == null) free.add(i);
        Collections.shuffle(free, rnd);
        for (int i = 0; i < items.size() && i < free.size(); i++) inv.setItem(free.get(i), items.get(i));
    }

    /** Первое открытие помеченного сундука структуры. */
    @EventHandler
    public void onOpen(InventoryOpenEvent e) {
        InventoryHolder holder = e.getInventory().getHolder();
        List<InventoryHolder> parts = new ArrayList<>();
        if (holder instanceof DoubleChest dc) {
            parts.add(dc.getLeftSide());
            parts.add(dc.getRightSide());
        } else {
            parts.add(holder);
        }
        String poolId = null;
        for (InventoryHolder h : parts) {
            if (!(h instanceof TileState ts)) continue;
            String v = ts.getPersistentDataContainer().get(plugin.lootPoolKey(), PersistentDataType.STRING);
            if (v == null) continue;
            if (poolId == null) poolId = v;
            // Сначала снимаем метку и сохраняем состояние, и только потом кладём предметы в живой инвентарь —
            // иначе update() снимка затёр бы наполнение.
            ts.getPersistentDataContainer().remove(plugin.lootPoolKey());
            ts.update(true, false);
        }
        if (poolId == null) return;
        LootPool pool = pool(poolId);
        if (pool != null) fill(e.getInventory(), pool);
    }
}
