package io.github.gunnerhq22.chestlistview.client;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;

final class StorageSearchIndexFile {
    private static final Gson GSON = new Gson();

    private StorageSearchIndexFile() {}

    static Entry[] load(Path file) {
        try (var reader = Files.newBufferedReader(file)) {
            Entry[] entries = GSON.fromJson(reader, Entry[].class);
            return entries == null ? new Entry[0] : entries;
        } catch (NoSuchFileException ignored) {
            return new Entry[0];
        } catch (IOException | JsonParseException exception) {
            LogUtils.getLogger().warn("Could not read Chest List View storage index {}", file, exception);
            return new Entry[0];
        }
    }

    static boolean save(Path file, List<Entry> entries) {
        try {
            Files.createDirectories(file.getParent());
            Path temporary = Files.createTempFile(file.getParent(), "storage-index-", ".tmp");
            try {
                try (var writer = Files.newBufferedWriter(temporary)) {
                    GSON.toJson(entries, writer);
                }
                try {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
            return true;
        } catch (IOException | JsonParseException exception) {
            LogUtils.getLogger().warn("Could not save Chest List View storage index {}", file, exception);
            return false;
        }
    }

    record Position(int x, int y, int z) {
        Position(BlockPos pos) {
            this(pos.getX(), pos.getY(), pos.getZ());
        }

        BlockPos toBlockPos() {
            return new BlockPos(x, y, z);
        }
    }

    record Entry(String dimension, Position pos, String type, Position other, Set<String> itemTexts) {}
}
