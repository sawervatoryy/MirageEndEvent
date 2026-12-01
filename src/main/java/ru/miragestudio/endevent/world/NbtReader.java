package ru.miragestudio.endevent.world;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Минимальный читатель gzip-NBT (структуры Minecraft .nbt). Теги → Map / List / примитивы. */
final class NbtReader {

    private NbtReader() { }

    @SuppressWarnings("unchecked")
    static Map<String, Object> read(InputStream in) throws IOException {
        try (DataInputStream d = new DataInputStream(new BufferedInputStream(new GZIPInputStream(in)))) {
            byte type = d.readByte();
            if (type != 10) throw new IOException("Корневой тег должен быть compound");
            d.readUTF();
            return (Map<String, Object>) payload(d, type);
        }
    }

    private static Object payload(DataInputStream d, int type) throws IOException {
        switch (type) {
            case 1: return d.readByte();
            case 2: return d.readShort();
            case 3: return d.readInt();
            case 4: return d.readLong();
            case 5: return d.readFloat();
            case 6: return d.readDouble();
            case 7: {
                byte[] a = new byte[d.readInt()];
                d.readFully(a);
                return a;
            }
            case 8: return d.readUTF();
            case 9: {
                int t = d.readByte();
                int n = d.readInt();
                List<Object> list = new ArrayList<>(Math.max(0, n));
                for (int i = 0; i < n; i++) list.add(payload(d, t));
                return list;
            }
            case 10: {
                Map<String, Object> map = new LinkedHashMap<>();
                int t;
                while ((t = d.readByte()) != 0) {
                    String name = d.readUTF();
                    map.put(name, payload(d, t));
                }
                return map;
            }
            case 11: {
                int[] a = new int[d.readInt()];
                for (int i = 0; i < a.length; i++) a[i] = d.readInt();
                return a;
            }
            case 12: {
                long[] a = new long[d.readInt()];
                for (int i = 0; i < a.length; i++) a[i] = d.readLong();
                return a;
            }
            default: throw new IOException("Неизвестный NBT-тег " + type);
        }
    }
}
