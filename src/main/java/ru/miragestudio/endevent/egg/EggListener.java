package ru.miragestudio.endevent.egg;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.ShulkerBox;
import org.bukkit.entity.Allay;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import ru.miragestudio.endevent.MirageEndEvent;

import java.util.Collection;
import java.util.UUID;

/**
 * Защита от дюпов и потери Яйца дракона: запрет ставить/прятать где попало,
 * неуязвимость предмета, возврат в мир при уничтожении, синхронизация координат.
 */
public final class EggListener implements Listener {

    private final MirageEndEvent plugin;
    private final DragonEggTracker tracker;
    private final EggItems items;

    public EggListener(MirageEndEvent plugin) {
        this.plugin = plugin;
        this.tracker = plugin.tracker();
        this.items = plugin.eggItems();
    }

    private static boolean isBundle(ItemStack s) {
        return s != null && s.getType().name().endsWith("BUNDLE");
    }

    /** true — класть нельзя (игроку уже отправлено сообщение). */
    private boolean deny(Player p, Inventory top) {
        switch (tracker.checkContainer(top)) {
            case DENY_TYPE -> {
                plugin.messages().send(p, "egg.cant-container");
                return true;
            }
            case DENY_WORLD -> {
                plugin.messages().send(p, "egg.cant-world", "worlds", String.join(", ", tracker.allowedWorlds()));
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    // ───────────── инвентари ─────────────

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        ItemStack cursor = e.getCursor();
        ItemStack current = e.getCurrentItem();
        ItemStack hotbar = null;
        if (e.getClick() == ClickType.SWAP_OFFHAND) hotbar = p.getInventory().getItemInOffHand();
        else if (e.getClick() == ClickType.NUMBER_KEY && e.getHotbarButton() >= 0) hotbar = p.getInventory().getItem(e.getHotbarButton());

        boolean involved = items.isEgg(cursor) || items.isEgg(current) || items.isEgg(hotbar);
        if (!involved) return;

        // Мешки (bundle) спрятали бы яйцо от трекинга.
        if ((items.isEgg(cursor) && isBundle(current)) || (items.isEgg(current) && isBundle(cursor))) {
            e.setCancelled(true);
            plugin.messages().send(p, "egg.cant-interact");
            return;
        }

        Inventory top = e.getView().getTopInventory();
        Inventory clicked = e.getClickedInventory();
        boolean clickedTop = clicked != null && clicked == top;
        boolean into = false;
        switch (e.getAction()) {
            case PLACE_ALL, PLACE_ONE, PLACE_SOME, SWAP_WITH_CURSOR -> into = clickedTop && items.isEgg(cursor);
            case MOVE_TO_OTHER_INVENTORY ->
                    into = clicked != null && !clickedTop && items.isEgg(current) && top.getType() != InventoryType.CRAFTING;
            case HOTBAR_SWAP, HOTBAR_MOVE_AND_READD -> into = clickedTop && items.isEgg(hotbar);
            default -> { }
        }
        if (into && deny(p, top)) {
            e.setCancelled(true);
            return;
        }
        tracker.scheduleRefresh(p, top);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !items.isEgg(e.getOldCursor())) return;
        Inventory top = e.getView().getTopInventory();
        boolean intoTop = e.getRawSlots().stream().anyMatch(s -> s < top.getSize());
        if (intoTop && deny(p, top)) {
            e.setCancelled(true);
            return;
        }
        tracker.scheduleRefresh(p, top);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCreative(InventoryCreativeEvent e) {
        if (items.isEgg(e.getCursor()) || items.isEgg(e.getCurrentItem())) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p) tracker.scheduleRefresh(p, e.getInventory());
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent e) {
        if (items.isEgg(e.getItem())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent e) {
        if (items.isEgg(e.getItem().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        if (items.isEgg(e.getItem())) e.setCancelled(true);
    }

    // ───────────── постановка / взаимодействие ─────────────

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (items.isEgg(e.getItemInHand())) {
            e.setCancelled(true);
            plugin.messages().send(e.getPlayer(), "egg.cant-place");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        var clicked = e.getRightClicked();
        if (!(clicked instanceof ItemFrame || clicked instanceof ArmorStand || clicked instanceof Allay)) return;
        if (items.isEgg(e.getPlayer().getInventory().getItem(e.getHand()))) {
            e.setCancelled(true);
            plugin.messages().send(e.getPlayer(), "egg.cant-interact");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (items.isEgg(e.getPlayerItem())) e.setCancelled(true);
    }

    // ───────────── предмет в мире ─────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent e) {
        Item item = e.getEntity();
        UUID id = items.idOf(item.getItemStack());
        if (id == null) return;
        item.setInvulnerable(true);
        item.setUnlimitedLifetime(true);
        tracker.markGround(tracker.get(id), item);
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemDespawn(ItemDespawnEvent e) {
        if (items.isEgg(e.getEntity().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Item item) || !items.isEgg(item.getItemStack())) return;
        e.setCancelled(true); // лава, огонь, кактус, взрывы
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID) {
            item.setVelocity(new Vector());
            item.teleport(safeSpot(item.getLocation()));
        }
    }

    /** Если предмет всё-таки удалён (чистильщики мусора, баги) — возвращаем яйцо в мир на те же координаты. */
    @EventHandler
    public void onItemRemove(EntityRemoveEvent e) {
        if (!(e.getEntity() instanceof Item item)) return;
        UUID id = items.idOf(item.getItemStack());
        if (id == null || tracker.get(id) == null) return;
        EntityRemoveEvent.Cause c = e.getCause();
        if (c != EntityRemoveEvent.Cause.DEATH && c != EntityRemoveEvent.Cause.DESPAWN) return;
        Location where = item.getLocation().clone();
        ItemStack stack = item.getItemStack().clone();
        Bukkit.getScheduler().runTask(plugin, () -> {
            Location safe = safeSpot(where);
            safe.getWorld().dropItem(safe, stack);
            Bukkit.getServer().sendMessage(plugin.messages().get("egg.returned", "world", safe.getWorld().getName(),
                    "x", safe.getBlockX(), "y", safe.getBlockY(), "z", safe.getBlockZ()));
        });
    }

    private Location safeSpot(Location l) {
        World w = l.getWorld();
        if (l.getY() > w.getMinHeight() + 2) return l;
        int y = w.getHighestBlockYAt(l);
        if (y <= w.getMinHeight()) return plugin.worlds().joinLocation().clone();
        return new Location(w, l.getX(), y + 1.5, l.getZ());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!items.isEgg(e.getItem().getItemStack())) return;
        if (e.getEntity() instanceof Player p) {
            Bukkit.getScheduler().runTask(plugin, () -> tracker.refresh(p, null));
        } else {
            e.setCancelled(true);
        }
    }

    // ───────────── шалкеры: яйцо нельзя «унести» внутри предмета ─────────────

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        releaseFromShulker(e.getBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().forEach(this::releaseFromShulker);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().forEach(this::releaseFromShulker);
    }

    private void releaseFromShulker(Block b) {
        if (!b.getType().name().endsWith("SHULKER_BOX") || !(b.getState(false) instanceof ShulkerBox box)) return;
        Inventory inv = box.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack it = inv.getItem(i);
            if (items.isEgg(it)) {
                inv.setItem(i, null);
                b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), it);
            }
        }
    }

    // ───────────── вход / выход ─────────────

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> tracker.refresh(p, null));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (tracker.hasEggs()) tracker.refresh(e.getPlayer(), null);
    }
}
