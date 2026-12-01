package ru.miragestudio.endevent.world;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.block.BlockState;
import org.bukkit.block.data.BlockData;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Чтение .schem через WorldEdit/FAWE. Класс загружается только если WorldEdit установлен. */
final class WorldEditLoader {

    private WorldEditLoader() { }

    static StructureLibrary.Template load(File file, StructureLibrary.Def def) throws IOException {
        ClipboardFormat format = ClipboardFormats.findByFile(file);
        if (format == null) throw new IOException("Неизвестный формат схематики: " + file.getName());
        try (ClipboardReader reader = format.getReader(new FileInputStream(file))) {
            Clipboard cb = reader.read();
            BlockVector3 min = cb.getMinimumPoint();
            BlockVector3 max = cb.getMaximumPoint();
            List<StructureLibrary.Block> blocks = new ArrayList<>();
            for (BlockVector3 p : cb.getRegion()) {
                BlockState bs = cb.getBlock(p);
                if (bs.getBlockType().getMaterial().isAir()) continue;
                BlockData data = BukkitAdapter.adapt(bs);
                blocks.add(new StructureLibrary.Block(p.x() - min.x(), p.y() - min.y(), p.z() - min.z(), data));
            }
            return new StructureLibrary.Template(def.id(), max.x() - min.x() + 1, max.y() - min.y() + 1,
                    max.z() - min.z() + 1, List.copyOf(blocks), def.pool(), def.weight(), def.yOffset());
        }
    }
}
