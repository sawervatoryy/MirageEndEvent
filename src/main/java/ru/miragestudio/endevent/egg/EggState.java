package ru.miragestudio.endevent.egg;

import ru.miragestudio.endevent.storage.StorageManager.EggRow;

import java.util.UUID;

/** Потокобезопасное состояние одного Яйца дракона. */
public final class EggState {

    private final UUID id;
    private volatile int price;
    private volatile UUID owner;
    private volatile String ownerName;
    private volatile EggLocation location;
    private volatile UUID itemEntity;
    private volatile boolean dirty;
    private long accrualMs; // guarded by this

    public EggState(UUID id, int price, UUID owner, String ownerName, EggLocation location, long accrualMs) {
        this.id = id;
        this.price = price;
        this.owner = owner;
        this.ownerName = ownerName;
        this.location = location;
        this.accrualMs = accrualMs;
    }

    public static EggState fromRow(EggRow r) {
        EggLocation.Kind kind;
        try {
            kind = EggLocation.Kind.valueOf(r.kind());
        } catch (IllegalArgumentException ex) {
            kind = EggLocation.Kind.UNKNOWN;
        }
        return new EggState(r.id(), r.price(), r.owner(), r.ownerName(),
                new EggLocation(kind, r.world() == null ? "-" : r.world(), r.x(), r.y(), r.z()), r.accrualMs());
    }

    public synchronized EggRow toRow() {
        EggLocation l = location;
        return new EggRow(id, price, owner, ownerName, l.kind().name(), l.world(), l.x(), l.y(), l.z(), accrualMs);
    }

    /** Накопление времени; возвращает true, если цена изменилась. */
    public synchronized boolean grow(long deltaMs, long intervalMs, int step, int max) {
        if (price >= max) {
            accrualMs = 0;
            return false;
        }
        accrualMs += deltaMs;
        if (accrualMs < intervalMs) return false;
        long n = accrualMs / intervalMs;
        accrualMs %= intervalMs;
        price = (int) Math.min(max, price + n * step);
        dirty = true;
        return true;
    }

    public synchronized long accrualMs() { return accrualMs; }

    public void update(EggLocation loc, UUID newOwner, String newOwnerName) {
        this.location = loc;
        if (newOwner != null) {
            this.owner = newOwner;
            this.ownerName = newOwnerName;
        }
        this.dirty = true;
    }

    public void setPrice(int p) { this.price = p; this.dirty = true; }
    public void setItemEntity(UUID e) { this.itemEntity = e; }
    public void markDirty() { this.dirty = true; }

    public boolean consumeDirty() {
        boolean d = dirty;
        dirty = false;
        return d;
    }

    public UUID id() { return id; }
    public int price() { return price; }
    public UUID owner() { return owner; }
    public String ownerName() { return ownerName; }
    public EggLocation location() { return location; }
    public UUID itemEntity() { return itemEntity; }
}
