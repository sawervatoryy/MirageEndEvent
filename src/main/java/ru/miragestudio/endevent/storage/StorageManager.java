package ru.miragestudio.endevent.storage;

import ru.miragestudio.endevent.MirageEndEvent;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * SQLite-хранилище. Все запросы выполняются в единственном IO-потоке плагина (последовательно,
 * поэтому одно соединение безопасно), результаты возвращаются через CompletableFuture.
 */
public final class StorageManager {

    /** Строка таблицы eggs. */
    public record EggRow(UUID id, int price, UUID owner, String ownerName,
                         String kind, String world, int x, int y, int z, long accrualMs) {}

    private final MirageEndEvent plugin;
    private Connection conn;

    public StorageManager(MirageEndEvent plugin) {
        this.plugin = plugin;
    }

    public CompletableFuture<Void> init() {
        return CompletableFuture.runAsync(() -> {
            try {
                Class.forName("org.sqlite.JDBC");
                plugin.getDataFolder().mkdirs();
                conn = DriverManager.getConnection("jdbc:sqlite:" + new File(plugin.getDataFolder(), "data.db").getAbsolutePath());
                try (Statement st = conn.createStatement()) {
                    st.execute("PRAGMA journal_mode=WAL");
                    st.execute("CREATE TABLE IF NOT EXISTS eggs(id TEXT PRIMARY KEY, price INTEGER NOT NULL, owner TEXT, "
                            + "owner_name TEXT, kind TEXT NOT NULL, world TEXT, x INTEGER, y INTEGER, z INTEGER, accrual INTEGER NOT NULL)");
                    st.execute("CREATE TABLE IF NOT EXISTS claims(egg TEXT PRIMARY KEY, player TEXT NOT NULL)");
                }
            } catch (Exception ex) {
                throw new CompletionException(ex);
            }
        }, plugin.io());
    }

    public CompletableFuture<List<EggRow>> loadEggs() {
        return CompletableFuture.supplyAsync(() -> {
            List<EggRow> out = new ArrayList<>();
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM eggs")) {
                while (rs.next()) {
                    String owner = rs.getString("owner");
                    out.add(new EggRow(UUID.fromString(rs.getString("id")), rs.getInt("price"),
                            owner == null ? null : UUID.fromString(owner), rs.getString("owner_name"),
                            rs.getString("kind"), rs.getString("world"), rs.getInt("x"), rs.getInt("y"), rs.getInt("z"),
                            rs.getLong("accrual")));
                }
            } catch (SQLException ex) {
                throw new CompletionException(ex);
            }
            return out;
        }, plugin.io());
    }

    public CompletableFuture<Void> upsert(Collection<EggRow> rows) {
        List<EggRow> copy = List.copyOf(rows);
        return CompletableFuture.runAsync(() -> {
            String sql = "INSERT INTO eggs(id,price,owner,owner_name,kind,world,x,y,z,accrual) VALUES(?,?,?,?,?,?,?,?,?,?) "
                    + "ON CONFLICT(id) DO UPDATE SET price=excluded.price, owner=excluded.owner, owner_name=excluded.owner_name, "
                    + "kind=excluded.kind, world=excluded.world, x=excluded.x, y=excluded.y, z=excluded.z, accrual=excluded.accrual";
            try {
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    for (EggRow r : copy) {
                        ps.setString(1, r.id().toString());
                        ps.setInt(2, r.price());
                        ps.setString(3, r.owner() == null ? null : r.owner().toString());
                        ps.setString(4, r.ownerName());
                        ps.setString(5, r.kind());
                        ps.setString(6, r.world());
                        ps.setInt(7, r.x());
                        ps.setInt(8, r.y());
                        ps.setInt(9, r.z());
                        ps.setLong(10, r.accrualMs());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                conn.commit();
                conn.setAutoCommit(true);
            } catch (SQLException ex) {
                try { conn.rollback(); conn.setAutoCommit(true); } catch (SQLException ignored) { }
                throw new CompletionException(ex);
            }
        }, plugin.io());
    }

    public CompletableFuture<Void> delete(UUID id) {
        return exec("DELETE FROM eggs WHERE id=?", id.toString());
    }

    public CompletableFuture<Void> addClaim(UUID egg, UUID player) {
        return exec("INSERT OR REPLACE INTO claims(egg,player) VALUES(?,?)", egg.toString(), player.toString());
    }

    public CompletableFuture<Void> removeClaim(UUID egg) {
        return exec("DELETE FROM claims WHERE egg=?", egg.toString());
    }

    public CompletableFuture<List<UUID>> claimsOf(UUID player) {
        return CompletableFuture.supplyAsync(() -> {
            List<UUID> out = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement("SELECT egg FROM claims WHERE player=?")) {
                ps.setString(1, player.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) out.add(UUID.fromString(rs.getString(1)));
                }
            } catch (SQLException ex) {
                throw new CompletionException(ex);
            }
            return out;
        }, plugin.io());
    }

    private CompletableFuture<Void> exec(String sql, String... args) {
        return CompletableFuture.runAsync(() -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (int i = 0; i < args.length; i++) ps.setString(i + 1, args[i]);
                ps.executeUpdate();
            } catch (SQLException ex) {
                throw new CompletionException(ex);
            }
        }, plugin.io());
    }

    /** Закрывает соединение в IO-потоке (вызывается из onDisable после финального сброса). */
    public void close() {
        try {
            plugin.io().submit(() -> {
                try { if (conn != null) conn.close(); } catch (SQLException ignored) { }
            }).get(10, TimeUnit.SECONDS);
        } catch (Exception ignored) { }
    }
}
