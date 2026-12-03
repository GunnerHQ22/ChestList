package io.github.gunnerhq22.chestlistview.client;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class ChestListConfig {
    private ChestListConfig() {}

    static Path migrate(Path minecraftConfig) {
        Path config = minecraftConfig.resolve("chestlistview");
        moveLegacy(minecraftConfig.resolve("chestlistview-layout.properties"), config.resolve("layout.properties"), config);
        moveLegacy(minecraftConfig.resolve("chestlistview-chests.properties"), config.resolve("chests.properties"), config);
        moveLegacy(minecraftConfig.resolve("chestlistview-view.txt"), config.resolve("legacy/view.txt"), config);
        importStorage(minecraftConfig.resolve("chestlistview-storage"), config);
        return config;
    }

    private static void importStorage(Path source, Path config) {
        if (Files.notExists(source)) {
            return;
        }
        Path storage = config.resolve("storage");
        if (!Files.isDirectory(source) || Files.notExists(storage)) {
            moveLegacy(source, storage, config);
            return;
        }
        try {
            try (var files = Files.newDirectoryStream(source)) {
                for (Path file : files) {
                    moveLegacy(file, storage.resolve(file.getFileName()), config);
                }
            }
            Files.delete(source);
        } catch (IOException exception) {
            LogUtils.getLogger().warn("Could not migrate Chest List View index folder {}", source, exception);
        }
    }

    private static void moveLegacy(Path source, Path target, Path config) {
        if (Files.notExists(source)) {
            return;
        }
        try {
            if (Files.exists(target)) {
                // Keep the new copy active and preserve the original if an upgrade partly ran before.
                Path legacy = Files.createDirectories(config.resolve("legacy"));
                target = Files.createTempDirectory(legacy, "migration-").resolve(source.getFileName());
            }
            Files.createDirectories(target.getParent());
            Files.move(source, target);
        } catch (IOException exception) {
            LogUtils.getLogger().warn("Could not migrate Chest List View data from {} to {}", source, target, exception);
        }
    }
}
