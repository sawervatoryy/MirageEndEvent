package ru.miragestudio.endevent.config;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;

import java.util.List;

/**
 * Сообщения из lang.yml / menus.yml. Основной цвет &f, акцент &#00ACFF.
 * Плейсхолдеры вида {key} подставляются парами аргументов: ("time", 5, "player", name).
 */
public final class Messages {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&').hexColors().build();

    private final ConfigManager cfg;

    public Messages(ConfigManager cfg) {
        this.cfg = cfg;
    }

    public Component parse(String legacy) {
        return LEGACY.deserialize(legacy).decoration(TextDecoration.ITALIC, false);
    }

    private String apply(String s, Object... kv) {
        s = s.replace("{prefix}", cfg.lang().getString("prefix", ""))
                .replace("{event}", cfg.lang().getString("event-name", "&#00ACFFEvent"));
        for (int i = 0; i + 1 < kv.length; i += 2) {
            s = s.replace("{" + kv[i] + "}", String.valueOf(kv[i + 1]));
        }
        return s;
    }

    public String raw(String key, Object... kv) {
        String s = cfg.lang().getString(key);
        return s == null ? "&c[lang:" + key + "]" : apply(s, kv);
    }

    public Component get(String key, Object... kv) {
        return parse(raw(key, kv));
    }

    public List<Component> list(String key, Object... kv) {
        return cfg.lang().getStringList(key).stream().map(l -> parse(apply(l, kv))).toList();
    }

    public void send(CommandSender to, String key, Object... kv) {
        to.sendMessage(get(key, kv));
    }

    public void sendList(CommandSender to, String key, Object... kv) {
        list(key, kv).forEach(to::sendMessage);
    }

    public Component menu(String path, Object... kv) {
        return parse(apply(cfg.menus().getString(path, "&c[menu:" + path + "]"), kv));
    }

    public List<Component> menuList(String path, Object... kv) {
        return cfg.menus().getStringList(path).stream().map(l -> parse(apply(l, kv))).toList();
    }

    /** «1д 2ч 3м 4с» — нулевые старшие единицы опускаются. */
    public String duration(long seconds) {
        if (seconds < 0) seconds = 0;
        long d = seconds / 86400, h = (seconds % 86400) / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append(cfg.lang().getString("time.d", "d")).append(' ');
        if (d > 0 || h > 0) sb.append(h).append(cfg.lang().getString("time.h", "h")).append(' ');
        if (d > 0 || h > 0 || m > 0) sb.append(m).append(cfg.lang().getString("time.m", "m")).append(' ');
        sb.append(s).append(cfg.lang().getString("time.s", "s"));
        return sb.toString();
    }
}
