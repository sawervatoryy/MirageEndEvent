package ru.miragestudio.endevent.loot;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import ru.miragestudio.endevent.MirageEndEvent;

/** ПКМ по чеку — зачисляет Мифики (PlayerPoints). Чек списывается сразу, начисление асинхронно; при ошибке чек возвращается. */
public final class VoucherListener implements Listener {

    private final MirageEndEvent plugin;

    public VoucherListener(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir() || !hand.hasItemMeta()) return;
        Integer pts = hand.getItemMeta().getPersistentDataContainer().get(plugin.voucherKey(), PersistentDataType.INTEGER);
        if (pts == null || pts <= 0) return;
        e.setCancelled(true);

        ItemStack one = hand.clone();
        one.setAmount(1);
        hand.setAmount(hand.getAmount() - 1);
        plugin.points().give(p.getUniqueId(), pts).thenAcceptAsync(ok -> {
            if (ok) {
                plugin.messages().send(p, "voucher.redeemed", "points", pts);
            } else {
                plugin.messages().send(p, "voucher.failed");
                p.getInventory().addItem(one).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
            }
        }, plugin.sync());
    }
}
