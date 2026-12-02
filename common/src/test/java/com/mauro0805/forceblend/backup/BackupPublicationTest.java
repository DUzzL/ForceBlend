package com.mauro0805.forceblend.backup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BackupPublicationTest {
    private static Path archive(Path directory) throws IOException {
        return Files.writeString(directory.resolve(".backup.zip.part"), "finished archive");
    }

    @Test
    void theFinalNameIsNeverVisibleAsAnEmptyFile(@TempDir Path directory) throws IOException {
        Path source = archive(directory);
        Path candidate = directory.resolve("2026-01-01_00-00-00.zip");
        List<Long> sizesWhenTheNameAppeared = new ArrayList<>();

        assertTrue(WorldBackupService.publish(source, candidate, (link, existing) -> {
            assertFalse(Files.exists(link));
            Files.createLink(link, existing);
            sizesWhenTheNameAppeared.add(Files.size(link));
        }));

        assertEquals(List.of(Files.size(source)), sizesWhenTheNameAppeared);
        assertEquals("finished archive", Files.readString(candidate));
    }

    @Test
    void aTakenNameIsReportedAndTheExistingBackupIsKept(@TempDir Path directory) throws IOException {
        Path source = archive(directory);
        Path candidate = Files.writeString(directory.resolve("2026-01-01_00-00-00.zip"), "older backup");

        assertFalse(WorldBackupService.publish(source, candidate, Files::createLink));
        assertFalse(WorldBackupService.publish(source, candidate, (link, existing) -> {
            throw new UnsupportedOperationException("no hard links");
        }));

        assertEquals("older backup", Files.readString(candidate));
        assertEquals("finished archive", Files.readString(source));
    }

    @Test
    void fallsBackToMovingTheArchiveWhereHardLinksAreUnavailable(@TempDir Path directory) throws IOException {
        for (RuntimeException failure : List.of(
            new UnsupportedOperationException("no hard links"),
            new SecurityException("links denied")
        )) {
            Path source = archive(directory);
            Path candidate = directory.resolve(failure.getClass().getSimpleName() + ".zip");

            assertTrue(WorldBackupService.publish(source, candidate, (link, existing) -> {
                throw failure;
            }));

            assertEquals("finished archive", Files.readString(candidate));
            assertFalse(Files.exists(source));
        }
        Path source = archive(directory);
        Path candidate = directory.resolve("io.zip");
        assertTrue(WorldBackupService.publish(source, candidate, (link, existing) -> {
            throw new IOException("hard links are not supported by this file system");
        }));
        assertEquals("finished archive", Files.readString(candidate));
        assertFalse(WorldBackupService.publish(archive(directory), candidate, (link, existing) -> {
            throw new FileAlreadyExistsException(link.toString());
        }));
    }
}
