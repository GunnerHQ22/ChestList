package io.github.gunnerhq22.chestlistview.client;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

final class StorageSearchSession {
    private static final double HIGHLIGHT_DISTANCE = 32;

    private final Map<String, Map<BlockPos, IndexedStorage>> dimensions = new HashMap<>();
    private ClientLevel level;
    private Path indexFile;
    private boolean indexDirty;
    private String query;
    private boolean highlightsEnabled;
    private List<IndexedStorage> matches;

    void enterLevel(ClientLevel current, Path file, Path configDirectory) {
        if (current != null && !Objects.equals(indexFile, file)) {
            flushIndex();
            dimensions.clear();
            indexFile = file;
            indexDirty = false;
            matches = null;
            if (file != null) {
                loadIndex(file);
            }
        }
        if (level != current) {
            level = current;
            matches = null;
        }
        if (current != null && query == null) {
            var settings = ChestListSettings.load(configDirectory);
            configure(settings, settings.savedQuery());
        }
    }

    void disconnect() {
        flushIndex();
        level = null;
        indexFile = null;
        indexDirty = false;
        dimensions.clear();
        query = null;
        highlightsEnabled = false;
        matches = null;
    }

    void configure(ChestListSettings settings, String currentQuery) {
        highlightsEnabled = settings.keepSearch() && settings.highlightStorage();
        String remembered = settings.keepSearch() ? currentQuery : "";
        if (!remembered.equals(query)) {
            query = remembered;
            matches = null;
        }
    }

    String query(String savedQuery) {
        return query == null ? savedQuery : query;
    }

    void remember(StationaryStorage.Location location, Set<String> itemTexts) {
        if (level == null) {
            return;
        }
        var storage = dimensions.computeIfAbsent(dimension(), dimension -> new HashMap<>());
        if (itemTexts.isEmpty()) {
            if (storage.remove(location.pos()) == null) {
                return;
            }
        } else {
            IndexedStorage previous = storage.get(location.pos());
            if (previous != null && previous.location().equals(location) && previous.itemTexts().equals(itemTexts)) {
                return;
            }
            storage.put(location.pos(), indexedStorage(location, itemTexts));
        }
        matches = null;
        indexDirty = true;
    }

    void pruneMissingStorage() {
        var storage = dimensions.get(dimension());
        if (storage != null && storage.values().removeIf(entry -> {
            var location = entry.location();
            boolean posLoaded = StationaryStorage.isLoaded(level, location.pos());
            if (location.other() == null) {
                return posLoaded && !location.isPresent(level);
            }
            boolean otherLoaded = StationaryStorage.isLoaded(level, location.other());
            return (posLoaded && !StationaryStorage.keepPreference(level, location.pos(), location.type()))
                    || (otherLoaded && !StationaryStorage.keepPreference(level, location.other(), location.type()))
                    || (posLoaded && otherLoaded && !location.isPresent(level));
        })) {
            matches = null;
            indexDirty = true;
        }
    }

    private String dimension() {
        return level.dimension().location().toString();
    }

    private IndexedStorage indexedStorage(StationaryStorage.Location location, Set<String> itemTexts) {
        AABB bounds = new AABB(location.pos());
        if (location.other() != null) {
            bounds = bounds.minmax(new AABB(location.other()));
        }
        return new IndexedStorage(location, bounds.inflate(0.005), Set.copyOf(itemTexts));
    }

    private void loadIndex(Path file) {
        for (var entry : StorageSearchIndexFile.load(file)) {
            if (entry == null || entry.dimension() == null || entry.pos() == null || entry.type() == null
                    || entry.itemTexts() == null || entry.itemTexts().isEmpty()
                    || entry.itemTexts().stream().anyMatch(Objects::isNull)) {
                continue;
            }
            BlockPos pos = entry.pos().toBlockPos();
            BlockPos other = entry.other() == null ? null : entry.other().toBlockPos();
            var location = new StationaryStorage.Location(pos, entry.type(), other);
            dimensions.computeIfAbsent(entry.dimension(), dimension -> new HashMap<>())
                    .put(pos, indexedStorage(location, entry.itemTexts()));
        }
    }

    void flushIndex() {
        if (!indexDirty || indexFile == null) {
            return;
        }
        var entries = new ArrayList<StorageSearchIndexFile.Entry>();
        dimensions.forEach((dimension, storage) -> storage.values().forEach(entry -> {
            var location = entry.location();
            var pos = new StorageSearchIndexFile.Position(location.pos());
            var other = location.other() == null ? null : new StorageSearchIndexFile.Position(location.other());
            entries.add(new StorageSearchIndexFile.Entry(dimension, pos, location.type(), other, entry.itemTexts()));
        }));
        indexDirty = !StorageSearchIndexFile.save(indexFile, entries);
    }

    static boolean containsMatch(Set<String> itemTexts, String[] terms) {
        for (String text : itemTexts) {
            if (ChestSearch.matches(text, terms)) {
                return true;
            }
        }
        return false;
    }

    private List<IndexedStorage> matches() {
        if (matches == null) {
            String[] terms = ChestSearch.terms(query);
            matches = new ArrayList<>();
            if (terms.length > 0) {
                for (IndexedStorage entry : dimensions.getOrDefault(dimension(), Map.of()).values()) {
                    if (containsMatch(entry.itemTexts(), terms)) {
                        matches.add(entry);
                    }
                }
            }
        }
        return matches;
    }

    void renderHighlights(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        var minecraft = Minecraft.getInstance();
        if (!highlightsEnabled || query.isBlank() || level == null || level != minecraft.level
                || minecraft.screen != null || minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        var camera = event.getCamera().getPosition();
        var playerPosition = minecraft.player.position();
        var pose = event.getPoseStack();
        var buffers = minecraft.renderBuffers().bufferSource();
        var lineType = RenderType.lines();
        boolean drewOutline = false;
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        for (IndexedStorage entry : matches()) {
            if (entry.bounds().distanceToSqr(playerPosition) <= HIGHLIGHT_DISTANCE * HIGHLIGHT_DISTANCE
                    && event.getFrustum().isVisible(entry.bounds()) && entry.location().isPresent(level)) {
                LevelRenderer.renderLineBox(pose, buffers.getBuffer(lineType), entry.bounds(),
                        0.35F, 1.0F, 0.5F, 1.0F);
                drewOutline = true;
            }
        }
        pose.popPose();
        if (drewOutline) {
            buffers.endBatch(lineType);
        }
    }

    private record IndexedStorage(StationaryStorage.Location location, AABB bounds, Set<String> itemTexts) {}
}
