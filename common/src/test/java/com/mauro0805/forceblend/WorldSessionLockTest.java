package com.mauro0805.forceblend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WorldSessionLockTest {
    private static Path worldWithLockFile(Path directory) throws IOException {
        Path world = Files.createDirectories(directory.resolve("world"));
        Files.writeString(world.resolve(WorldSessionLock.FILE_NAME), "☃");
        return world;
    }

    @Test
    void holdsTheLockUntilItIsClosedAndLeavesTheLockFileAlone(@TempDir Path directory) throws IOException {
        Path world = worldWithLockFile(directory);

        try (WorldSessionLock ignored = WorldSessionLock.acquire(world)) {
            assertThrows(WorldInUseException.class, () -> WorldSessionLock.acquire(world));
            assertThrows(WorldInUseException.class, () -> WorldSessionLock.requireUnused(world));
        }

        WorldSessionLock.requireUnused(world);
        try (WorldSessionLock ignored = WorldSessionLock.acquire(world)) {
            assertThrows(WorldInUseException.class, () -> WorldSessionLock.requireUnused(world));
        }
        // Read only after the lock is gone: Windows does not let another handle read a locked file.
        assertEquals("☃", Files.readString(world.resolve(WorldSessionLock.FILE_NAME)));
    }

    @Test
    void aWorldThatWasNeverOpenedIsNotInUse(@TempDir Path directory) throws IOException {
        Path world = Files.createDirectories(directory.resolve("world"));
        Path missing = directory.resolve("not-created-yet");

        WorldSessionLock.requireUnused(world);
        WorldSessionLock.requireUnused(missing);
        assertFalse(Files.exists(world.resolve(WorldSessionLock.FILE_NAME)));

        try (WorldSessionLock ignored = WorldSessionLock.acquire(missing)) {
            assertFalse(Files.exists(missing));
        }
        try (WorldSessionLock ignored = WorldSessionLock.acquire(world)) {
            assertTrue(Files.isRegularFile(world.resolve(WorldSessionLock.FILE_NAME)));
            assertThrows(WorldInUseException.class, () -> WorldSessionLock.requireUnused(world));
        }
    }

    @Test
    void refusesAWorldThatAnotherProcessHasOpen(@TempDir Path directory) throws IOException {
        Path world = worldWithLockFile(directory);

        try (SessionLockProcess minecraft = SessionLockProcess.start(world)) {
            assertEquals("LOCKED", minecraft.result());
            assertThrows(WorldInUseException.class, () -> WorldSessionLock.acquire(world));
            assertThrows(WorldInUseException.class, () -> WorldSessionLock.requireUnused(world));
            // The refused attempts opened and closed the file. That must not have cost the other process its lock.
            try (SessionLockProcess second = SessionLockProcess.start(world)) {
                assertEquals("BUSY", second.result());
            }
        }

        WorldSessionLock.requireUnused(world);
        assertEquals("☃", Files.readString(world.resolve(WorldSessionLock.FILE_NAME)));
    }

    @Test
    void anotherProcessCannotOpenTheWorldWhileTheLockIsHeld(@TempDir Path directory) throws IOException {
        Path world = worldWithLockFile(directory);

        try (WorldSessionLock ignored = WorldSessionLock.acquire(world)) {
            try (SessionLockProcess minecraft = SessionLockProcess.start(world)) {
                assertEquals("BUSY", minecraft.result());
            }
        }
        try (SessionLockProcess minecraft = SessionLockProcess.start(world)) {
            assertEquals("LOCKED", minecraft.result());
        }
    }
}
