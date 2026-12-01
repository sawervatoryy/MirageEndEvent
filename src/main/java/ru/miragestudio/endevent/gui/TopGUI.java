package ru.miragestudio.endevent.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.config.Messages;
import ru.miragestudio.endevent.egg.DragonEggTracker;
import ru.miragestudio.endevent.egg.EggLocation;
import ru.miragestudio.endevent.egg.EggState;

import java.util.List;

/** /end top — топ активных яиц (GUI или текст, настраивается top.use-gui). */
public final class TopGUI implements Listener {

    private static final class Holder implements InventoryHolder {
        Inventory inv;

        @Override
        public Inventory getInventory() { return inv; }
    }

    private final MirageEndEvent plugin;

    public TopGUI(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    public void show(Player p) {
        Messages m = plugin.messages();
        DragonEggTracker tracker = plugin.tracker();
        List<EggState> list = tracker.sorted();
        if (list.isEmpty()) {
            m.send(p, "egg.top-empty");
            return;
        }
        if (plugin.configs().config().getBoolean("top.use-gui", true)) openGui(p, list);
        else sendText(p, list);
    }

    private String owner(EggState s) {
        return s.ownerName() == null ? plugin.messages().raw("placeholders.none") : s.ownerName();
    }

    private void sendText(Player p, List<EggState> list) {
        Messages m = plugin.messages();
        m.send(p, "egg.top-header");
        for (int i = 0; i < list.size(); i++) {
            EggState s = list.get(i);
            EggLocation l = plugin.tracker().liveLocation(s);
            p.sendMessage(m.get("egg.top-line", "rank", i + 1, "owner", owner(s), "price", s.price(),
                    "world", l.world(), "x", l.x(), "y", l.y(), "z", l.z()));
        }
    }

    private void openGui(Player p, List<EggState> list) {
        Messages m = plugin.messages();
        Holder h = new Holder();
        h.inv = Bukkit.createInventory(h, 54, m.menu("top.title"));
        for (int i = 0; i < Math.min(45, list.size()); i++) {
            EggState s = list.get(i);
            EggLocation l = plugin.tracker().liveLocation(s);
            ItemStack it = new ItemStack(Material.DRAGON_EGG);
            ItemMeta meta = it.getItemMeta();
            meta.displayName(m.menu("top.entry-name", "rank", i + 1, "owner", owner(s)));
            meta.lore(m.menuList("top.entry-lore", "price", s.price(), "max", plugin.tracker().maxPrice(),
                    "kind", m.raw("egg.kind." + l.kind().name()), "world", l.world(), "x", l.x(), "y", l.y(), "z", l.z(),
                    "status", m.raw("egg.reason." + plugin.tracker().status(s).name())));
            it.setItemMeta(meta);
            h.inv.setItem(i, it);
        }
        ItemStack info = new ItemStack(Material.PAPER);
        ItemMeta im = info.getItemMeta();
        im.displayName(m.menu("top.info-name", "count", list.size()));
        info.setItemMeta(im);
        h.inv.setItem(49, info);
        ItemStack close = new ItemStack(Material.ARROW);
        ItemMeta cm = close.getItemMeta();
        cm.displayName(m.menu("top.close-name"));
        close.setItemMeta(cm);
        h.inv.setItem(53, close);
        p.openInventory(h.inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder)) return;
        e.setCancelled(true);
        if (e.getRawSlot() == 53) e.getWhoClicked().closeInventory();
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
