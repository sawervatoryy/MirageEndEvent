package ru.miragestudio.endevent.hook;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import ru.miragestudio.endevent.MirageEndEvent;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Обёртка над PlayerPoints («Мифики»): PlayerPoints#getAPI() и PlayerPointsAPI#give(UUID, int).
 * Вызовы идут через рефлексию, поэтому для сборки jar PlayerPoints не нужен. Начисление — вне главного потока.
 */
public final class PointsHook {

    private final MirageEndEvent plugin;
    private Object api;
    private Method give;

    public PointsHook(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    public boolean hook() {
        Plugin p = Bukkit.getPluginManager().getPlugin("PlayerPoints");
        if (p == null) return false;
        try {
            api = p.getClass().getMethod("getAPI").invoke(p);
            give = api.getClass().getMethod("give", UUID.class, int.class);
            return true;
        } catch (ReflectiveOperationException ex) {
            plugin.getLogger().severe("Несовместимая версия PlayerPoints: " + ex);
            return false;
        }
    }

    public CompletableFuture<Boolean> give(UUID id, int amount) {
        if (amount <= 0) return CompletableFuture.completedFuture(true);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return (Boolean) give.invoke(api, id, amount);
            } catch (ReflectiveOperationException ex) {
                throw new CompletionException(ex);
            }
        }, plugin.io());
    }
}
