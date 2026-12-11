package ru.miragestudio.endevent.event;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import ru.miragestudio.endevent.MirageEndEvent;
import ru.miragestudio.endevent.config.Messages;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Жизненный цикл события: расписание, перегенерация, старт, BossBar-таймер, остановка.
 * Цикл: [закрыт] → старт по расписанию → [активен] → конец → мир закрывается и САМ перегенерируется → [закрыт].
 */
public final class EventManager {

    public enum State { CLOSED, PREPARING, ACTIVE }

    private record Slot(DayOfWeek day, LocalTime time) { }

    private final MirageEndEvent plugin;
    private volatile State state = State.CLOSED;
    private volatile ZonedDateTime nextStart;
    private volatile ZonedDateTime endsAt;
    private volatile ZoneId zone = ZoneId.of("Europe/Moscow");
    private volatile List<Slot> slots = List.of();
    private volatile boolean scheduleEnabled;
    private volatile long durationSec = 5400;
    private volatile int regenLeadMin = 10;
    private boolean regenQueued;
    private BossBar bar;
    private final Set<UUID> viewers = ConcurrentHashMap.newKeySet();
    private BukkitTask ticker;

    public EventManager(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    public void boot() {
        reload();
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void shutdown() {
        if (ticker != null) ticker.cancel();
        hideBar();
    }

    public void reload() {
        FileConfiguration c = plugin.configs().config();
        scheduleEnabled = c.getBoolean("schedule.enabled", true);
        try {
            zone = ZoneId.of(c.getString("schedule.timezone", "Europe/Moscow"));
        } catch (DateTimeException ex) {
            plugin.getLogger().warning("Неверный schedule.timezone — используется Europe/Moscow");
            zone = ZoneId.of("Europe/Moscow");
        }
        durationSec = Math.max(1, c.getLong("schedule.duration-minutes", 90)) * 60L;
        regenLeadMin = c.getInt("schedule.regen-lead-minutes", 10);
        List<Slot> list = new ArrayList<>();
        for (String s : c.getStringList("schedule.times")) {
            try {
                String[] p = s.trim().split("\\s+");
                list.add(new Slot(DayOfWeek.valueOf(p[0].toUpperCase(Locale.ROOT)), LocalTime.parse(p[1])));
            } catch (Exception ex) {
                plugin.getLogger().warning("Неверная запись расписания: " + s);
            }
        }
        slots = list;
        nextStart = computeNext(ZonedDateTime.now(zone));
        if (nextStart != null) plugin.getLogger().info("Следующий запуск события: " + nextStart);
    }

    private ZonedDateTime computeNext(ZonedDateTime now) {
        ZonedDateTime best = null;
        for (Slot s : slots) {
            ZonedDateTime c = now.with(TemporalAdjusters.nextOrSame(s.day())).with(s.time()).withSecond(0).withNano(0);
            if (!c.isAfter(now)) c = c.plusWeeks(1);
            if (best == null || c.isBefore(best)) best = c;
        }
        return best;
    }

    // ───────────── тик ─────────────

    private void tick() {
        ZonedDateTime now = ZonedDateTime.now(zone);
        if (state == State.ACTIVE) {
            if (!now.isBefore(endsAt)) {
                stop();
                return;
            }
            updateBar(now);
        } else if (state == State.CLOSED && scheduleEnabled && nextStart != null) {
            // Страховка: если мир не «свежий» (например, после рестарта посреди события) — перегенерируем заранее.
            if (!regenQueued && regenLeadMin > 0 && !plugin.worlds().isFresh()
                    && !now.plusMinutes(regenLeadMin).isBefore(nextStart)) {
                regenQueued = true;
                plugin.worlds().regenerate();
            }
            if (!now.isBefore(nextStart)) {
                if (isLocked()) { // намертво закрыто: пропускаем этот запуск
                    plugin.getLogger().warning("Плановый запуск пропущен: включена блокировка (lock.enabled).");
                    nextStart = computeNext(now);
                } else {
                    startEvent(true);
                }
            }
        }
    }

    // ───────────── боссбар ─────────────

    private Component barTitle(long left) {
        return plugin.messages().get("bossbar.title",
                "time", plugin.messages().duration(left),
                "dragon", plugin.dragon().statusText(),
                "players", playersInEnd(),
                "eggs", plugin.tracker().count());
    }

    private int playersInEnd() {
        World w = plugin.worlds().world();
        return w == null ? 0 : w.getPlayers().size();
    }

    private void updateBar(ZonedDateTime now) {
        if (bar == null) return;
        long left = Math.max(0, Duration.between(now, endsAt).getSeconds());
        bar.name(barTitle(left));
        bar.progress((float) Math.max(0f, Math.min(1f, left / (double) durationSec)));
        refreshViewers();
    }

    /** Показывает бар всем (bossbar.show-to: ALL) или только игрокам в Энде (END). */
    private void refreshViewers() {
        if (bar == null) return;
        boolean all = !"END".equalsIgnoreCase(plugin.configs().config().getString("bossbar.show-to", "ALL"));
        World end = plugin.worlds().world();
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean should = all || (end != null && p.getWorld().equals(end));
            boolean has = viewers.contains(p.getUniqueId());
            if (should && !has) {
                p.showBossBar(bar);
                viewers.add(p.getUniqueId());
            } else if (!should && has) {
                p.hideBossBar(bar);
                viewers.remove(p.getUniqueId());
            }
        }
    }

    private void hideBar() {
        if (bar != null) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
        viewers.clear();
        bar = null;
    }

    // ───────────── старт / стоп ─────────────

    /** Запуск события. allowRegen=true — при необходимости сначала перегенерировать мир. */
    public CompletableFuture<Boolean> startEvent(boolean allowRegen) {
        if (isLocked()) {
            Bukkit.getConsoleSender().sendMessage(plugin.messages().get("event.locked-start"));
            return CompletableFuture.completedFuture(false);
        }
        if (state != State.CLOSED) return CompletableFuture.completedFuture(false);
        state = State.PREPARING;
        boolean needRegen = allowRegen && plugin.configs().config().getBoolean("world.regen-before-start", true)
                && !plugin.worlds().isFresh();
        CompletableFuture<Boolean> prep = needRegen
                ? plugin.worlds().regenerate()
                : CompletableFuture.completedFuture(plugin.worlds().world() != null && !plugin.worlds().isRegenerating());
        return prep.thenApplyAsync(ok -> {
            if (!ok) {
                state = State.CLOSED;
                nextStart = computeNext(ZonedDateTime.now(zone));
                Bukkit.getConsoleSender().sendMessage(plugin.messages().get("event.prepare-failed"));
                return false;
            }
            open();
            return true;
        }, plugin.sync());
    }

    private void open() {
        Messages m = plugin.messages();
        endsAt = ZonedDateTime.now(zone).plusSeconds(durationSec);
        state = State.ACTIVE;
        regenQueued = false;
        plugin.worlds().markUsed();
        plugin.dragon().spawn();

        bar = BossBar.bossBar(barTitle(durationSec), 1f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
        refreshViewers();

        m.list("event.start-chat").forEach(Bukkit.getServer()::sendMessage);
        Bukkit.getServer().showTitle(Title.title(m.get("event.start-title"), m.get("event.start-subtitle")));
        play("sounds.start", "entity.ender_dragon.growl");
    }

    /** Остановка события; мир закрывается и (если schedule.regen-after-event) сам перегенерируется. */
    public boolean stop() {
        return stop(true);
    }

    public boolean stop(boolean regenerateAfter) {
        if (state != State.ACTIVE) return false;
        state = State.CLOSED;
        regenQueued = false;
        hideBar();
        plugin.dragon().cleanup();
        nextStart = computeNext(ZonedDateTime.now(zone));
        Bukkit.getServer().sendMessage(plugin.messages().get("event.stop-chat"));
        play("sounds.stop", "block.beacon.deactivate");
        CompletableFuture<Void> evacuated = plugin.worlds().evacuate();
        if (regenerateAfter && plugin.configs().config().getBoolean("schedule.regen-after-event", true)) {
            // Мир уже закрыт (state = CLOSED); после вывода игроков перегенерируем его к следующему событию.
            evacuated.thenRunAsync(() -> {
                plugin.getLogger().info("Событие завершено — перегенерирую мир Энда к следующему запуску…");
                plugin.worlds().regenerate().thenAccept(ok -> plugin.getLogger().info(ok
                        ? "Мир Энда перегенерирован и закрыт. До следующего запуска: " + untilText()
                        : "Перегенерация после события не удалась (см. ошибки выше); мир будет перегенерирован перед стартом."));
            }, plugin.sync());
        }
        return true;
    }

    /** Сокращает остаток времени (после смерти дракона). */
    public void shortenTo(long seconds) {
        if (state != State.ACTIVE) return;
        ZonedDateTime candidate = ZonedDateTime.now(zone).plusSeconds(seconds);
        if (candidate.isBefore(endsAt)) {
            endsAt = candidate;
            Bukkit.getServer().sendMessage(plugin.messages().get("event.dragon-shortened",
                    "time", plugin.messages().duration(seconds)));
        }
    }

    private void play(String path, String def) {
        try {
            Key key = Key.key(plugin.configs().config().getString(path, def));
            Bukkit.getServer().playSound(Sound.sound(key, Sound.Source.MASTER, 1f, 1f));
        } catch (Exception ex) {
            plugin.getLogger().warning("Неверный звук в " + path);
        }
    }

    /** Вызывается при заходе игрока: показывает BossBar-таймер. */
    public void onJoin(Player p) {
        refreshViewers();
    }

    // ───────────── блокировка «намертво» ─────────────

    public boolean isLocked() {
        return plugin.configs().config().getBoolean("lock.enabled", false);
    }

    public boolean lockAllowsBypass() {
        return plugin.configs().config().getBoolean("lock.allow-bypass", false);
    }

    /** Включает/выключает полную блокировку; при включении останавливает событие и выводит всех из Энда. */
    public void setLocked(boolean locked) {
        plugin.configs().config().set("lock.enabled", locked);
        plugin.configs().saveConfigAsync();
        if (locked) {
            stop(false);
            plugin.worlds().evacuate();
        }
    }

    /** Мир реально доступен игрокам: событие идёт, нет блокировки и перегенерации. */
    public boolean isOpen() {
        return state == State.ACTIVE && !isLocked() && !plugin.worlds().isRegenerating();
    }

    // ───────────── статус ─────────────

    public boolean isActive() { return state == State.ACTIVE; }
    public State state() { return state; }

    public long secondsLeft() {
        ZonedDateTime e = endsAt;
        return state == State.ACTIVE && e != null ? Math.max(0, Duration.between(ZonedDateTime.now(zone), e).getSeconds()) : 0;
    }

    /** Секунд до следующего запуска или -1, если расписание не задано. */
    public long secondsUntilStart() {
        ZonedDateTime n = nextStart;
        return n == null || !scheduleEnabled ? -1 : Math.max(0, Duration.between(ZonedDateTime.now(zone), n).getSeconds());
    }

    public String untilText() {
        long s = secondsUntilStart();
        return s < 0 ? plugin.messages().raw("placeholders.none") : plugin.messages().duration(s);
    }
}
