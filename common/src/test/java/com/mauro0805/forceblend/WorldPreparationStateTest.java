package com.mauro0805.forceblend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WorldPreparationStateTest {
    @Test
    void anEmptyMarkerIsNotCompletionAndIsReplacedByTheNextCompletedRun(@TempDir Path world) throws IOException {
        Path marker = Files.createFile(world.resolve(WorldPreparationState.MARKER_FILE));
        assertFalse(WorldPreparationState.isComplete(world));

        WorldPreparationState.markComplete(world);

        assertTrue(Files.readString(marker).contains("\"completed\": true"));
        assertTrue(WorldPreparationState.isComplete(world));
        try (var files = Files.list(world)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void aMarkerThatDoesNotRecordCompletionIsNotHonored(@TempDir Path world) throws IOException {
        Path marker = world.resolve(WorldPreparationState.MARKER_FILE);

        Files.writeString(marker, "{\n  \"schemaVersion\": 1,\n  \"completed\": false\n}\n");
        assertFalse(WorldPreparationState.isComplete(world));
        Files.writeString(marker, "{\n  \"schemaVersion\": 1,\n  \"comp");
        assertFalse(WorldPreparationState.isComplete(world));
        Files.writeString(marker, "{\"schemaVersion\":1,\"completed\":true}");
        assertTrue(WorldPreparationState.isComplete(world));
    }

    @Test
    void theLegacyMarkerOnlyHasToExist(@TempDir Path world) throws IOException {
        Files.createFile(world.resolve(WorldPreparationState.LEGACY_MARKER_FILE));
        assertTrue(WorldPreparationState.isComplete(world));
    }

    @Test
    void aCompleteMarkerIsNotRewritten(@TempDir Path world) throws IOException {
        Path marker = world.resolve(WorldPreparationState.MARKER_FILE);
        Files.writeString(marker, "{\"completed\": true, \"note\": \"kept\"}");

        WorldPreparationState.markComplete(world);

        assertEquals("{\"completed\": true, \"note\": \"kept\"}", Files.readString(marker));
    }
}
