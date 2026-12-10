package com.mauro0805.forceblend;

import com.mauro0805.forceblend.config.ForceBlendConfig;
import com.mauro0805.forceblend.processing.ProcessingProgressListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

final class LinkedTerrainDirectoryTest {
    private static final Path MODERN_OVERWORLD = Path.of("dimensions", "minecraft", "overworld");

    private static void link(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException | SecurityException exception) {
            assumeTrue(false, "Symbolic links are unavailable in this test environment");
        }
    }

    @Test
    void findsTheModernAndTheLegacyRegionFolder(@TempDir Path directory) throws IOException {
        Path legacy = Files.createDirectories(directory.resolve("legacy"));
        Files.createDirectories(legacy.resolve("region"));
        Path modern = Files.createDirectories(directory.resolve("modern"));
        Files.createDirectories(modern.resolve(MODERN_OVERWORLD).resolve("region"));
        Path created = directory.resolve("not-created-yet");

        assertEquals(legacy, WorldPreparer.overworldDirectory(legacy));
        assertEquals(modern.resolve(MODERN_OVERWORLD), WorldPreparer.overworldDirectory(modern));
        assertEquals(created, WorldPreparer.overworldDirectory(created));
    }

    @Test
    void aWorldFolderReachedThroughALinkIsStillAccepted(@TempDir Path directory) throws IOException {
        Path world = Files.createDirectories(directory.resolve("storage").resolve("world"));
        Files.createDirectories(world.resolve(MODERN_OVERWORLD).resolve("region"));
        Path saves = directory.resolve("saves");
        link(saves, directory.resolve("storage"));

        Path linkedWorld = saves.resolve("world");
        assertEquals(linkedWorld.resolve(MODERN_OVERWORLD), WorldPreparer.overworldDirectory(linkedWorld));
    }

    @Test
    void doesNotFollowALinkedDimensionsFolderIntoAnotherWorld(@TempDir Path directory) throws IOException {
        Path other = Files.createDirectories(directory.resolve("other"));
        Files.createDirectories(other.resolve(MODERN_OVERWORLD).resolve("region"));
        Path world = Files.createDirectories(directory.resolve("world"));
        link(world.resolve("dimensions"), other.resolve("dimensions"));

        assertThrows(IOException.class, () -> WorldPreparer.overworldDirectory(world));
        assertThrows(IOException.class, () -> WorldPreparer.analyze(
            "world",
            world,
            "26.3",
            ForceBlendConfig.DEFAULTS,
            ProcessingProgressListener.NO_OP
        ));
    }

    @Test
    void doesNotFollowALinkedRegionFolder(@TempDir Path directory) throws IOException {
        Path other = Files.createDirectories(directory.resolve("other").resolve("region"));
        Path legacy = Files.createDirectories(directory.resolve("legacy"));
        link(legacy.resolve("region"), other);
        Path modern = Files.createDirectories(directory.resolve("modern"));
        Files.createDirectories(modern.resolve(MODERN_OVERWORLD));
        link(modern.resolve(MODERN_OVERWORLD).resolve("region"), other);

        assertThrows(IOException.class, () -> WorldPreparer.overworldDirectory(legacy));
        assertThrows(IOException.class, () -> WorldPreparer.overworldDirectory(modern));
    }
}
