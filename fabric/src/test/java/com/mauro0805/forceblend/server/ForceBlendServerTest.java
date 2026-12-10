package com.mauro0805.forceblend.server;

import com.mauro0805.forceblend.SessionLockProcess;
import com.mauro0805.forceblend.WorldInUseException;
import com.mauro0805.forceblend.WorldPreparationState;
import com.mauro0805.forceblend.WorldSessionLock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ForceBlendServerTest {
    @Test
    void doesNotTouchAWorldThatAnotherServerHasOpen(@TempDir Path game) throws IOException {
        Path world = Files.createDirectories(game.resolve("world"));
        Files.writeString(world.resolve(WorldSessionLock.FILE_NAME), "☃");
        Path region = Files.createDirectories(world.resolve("region")).resolve("r.0.0.mca");
        // The content does not matter: the lock is checked before any region file is read.
        byte[] original = {1, 2, 3};
        Files.write(region, original);

        try (SessionLockProcess running = SessionLockProcess.start(world)) {
            assertEquals("LOCKED", running.result());
            assertThrows(
                WorldInUseException.class,
                () -> ForceBlendServer.prepareUnopenedWorld(world, game, "26.3")
            );
        }

        assertArrayEquals(original, Files.readAllBytes(region));
        assertFalse(Files.exists(game.resolve("backups")));
        assertFalse(WorldPreparationState.isComplete(world));
    }

    @Test
    void releasesTheLockSoThatMinecraftCanOpenTheWorldAfterwards(@TempDir Path game) throws IOException {
        Path world = Files.createDirectories(game.resolve("world"));
        Path created = game.resolve("not-created-yet");

        assertTrue(ForceBlendServer.prepareUnopenedWorld(world, game, "26.3").isEmpty());
        assertTrue(ForceBlendServer.prepareUnopenedWorld(created, game, "26.3").isEmpty());

        assertFalse(Files.exists(created));
        try (SessionLockProcess minecraft = SessionLockProcess.start(world)) {
            assertEquals("LOCKED", minecraft.result());
        }
    }
}
