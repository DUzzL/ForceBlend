package com.mauro0805.forceblend;

import com.mauro0805.forceblend.backup.BackupProgress;
import com.mauro0805.forceblend.backup.BackupProgressListener;
import com.mauro0805.forceblend.config.ForceBlendConfig;
import com.mauro0805.forceblend.config.ForceBlendConfigStore;
import com.mauro0805.forceblend.config.RunMode;
import com.mauro0805.forceblend.processing.ProcessingReport;
import com.mauro0805.forceblend.version.BlendingDataFormat;
import com.mauro0805.forceblend.version.SupportedMinecraftVersions;
import net.querz.nbt.io.NBTSerializer;
import net.querz.nbt.io.NamedTag;
import net.querz.nbt.tag.CompoundTag;
import net.querz.nbt.tag.ListTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

final class WorldPreparerTest {
    @Test
    void headlessBackupProgressIsLoggedFirstThrottledAndLast() {
        List<String> lines = new ArrayList<>();
        long[] now = {0};
        BackupProgressListener listener = WorldPreparer.headlessBackupProgress("world", lines::add, () -> now[0]);
        long gib = 1024L * 1024L * 1024L;

        listener.onProgress(new BackupProgress(4, 40 * gib, 1, gib, "level.dat"));
        now[0] = WorldPreparer.BACKUP_PROGRESS_INTERVAL_NANOS - 1;
        listener.onProgress(new BackupProgress(4, 40 * gib, 2, 10 * gib, "region/r.0.0.mca"));
        now[0] = WorldPreparer.BACKUP_PROGRESS_INTERVAL_NANOS;
        listener.onProgress(new BackupProgress(4, 40 * gib, 3, 20 * gib, "region/r.0.1.mca"));
        now[0]++;
        listener.onProgress(new BackupProgress(4, 40 * gib, 4, 40 * gib, "region/r.1.0.mca"));

        assertEquals(3, lines.size());
        assertTrue(lines.get(0).contains("2.5% (1/4 files, 1.00 GiB/40.00 GiB)"), lines.get(0));
        assertEquals(
            "ForceBlend backup of 'world': 50.0% (3/4 files, 20.00 GiB/40.00 GiB), about 10s remaining",
            lines.get(1)
        );
        assertTrue(lines.get(2).contains("100.0% (4/4 files"), lines.get(2));
    }

    @Test
    void backupProgressDescriptionHandlesSmallAndEmptyWorlds() {
        assertEquals(
            "ForceBlend backup of 'w': 50.0% (1/2 files, 0.5 MiB/1.0 MiB), about 1h 2m remaining",
            WorldPreparer.describeBackupProgress("w", new BackupProgress(2, 1 << 20, 1, 1 << 19, "a"),
                3_720_000_000_000L)
        );
        assertTrue(WorldPreparer.describeBackupProgress("w", new BackupProgress(1, 0, 1, 0, "a"), 0)
            .contains("100.0% (1/1 files, 0.0 MiB/0.0 MiB), about 0s remaining"));
    }

    @Test
    void headlessRunBacksUpOriginalDataAndSkipsTheSecondOpening(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        Path region = writeChunk(world, 0);
        byte[] original = Files.readAllBytes(region);

        ProcessingReport report = WorldPreparer.prepare("world", world, game, "26.3").orElseThrow();

        assertEquals(1, report.preparedChunks());
        assertTrue(WorldPreparationState.isComplete(world));
        assertTrue(Files.readString(world.resolve(WorldPreparationState.MARKER_FILE)).contains("\"completed\": true"));
        List<Path> backups = backups(game);
        assertEquals(1, backups.size());
        try (ZipFile zip = new ZipFile(backups.get(0).toFile())) {
            assertArrayEquals(original, zip.getInputStream(zip.getEntry("world/region/r.0.0.mca")).readAllBytes());
            assertNull(zip.getEntry("world/" + WorldPreparationState.MARKER_FILE));
        }
        byte[] prepared = Files.readAllBytes(region);
        assertTrue(WorldPreparer.prepare("world", world, game, "26.3").isEmpty());
        assertArrayEquals(prepared, Files.readAllBytes(region));
        assertEquals(1, backups(game).size());
    }

    @Test
    void legacyMarkerIsHonoredEvenWhenItsOldJsonIsNotStrict(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        Path region = writeChunk(world, 0);
        byte[] original = Files.readAllBytes(region);
        Files.writeString(world.resolve(WorldPreparationState.LEGACY_MARKER_FILE), "{\"preparedChunks\": 1,}");

        assertTrue(WorldPreparer.prepare("world", world, game, "26.3").isEmpty());
        assertArrayEquals(original, Files.readAllBytes(region));
        assertFalse(Files.exists(game.resolve("backups")));
    }

    @Test
    void everyOpeningIgnoresCompletionMarkers(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        writeChunk(world, 0);
        WorldPreparationState.markComplete(world);
        saveConfig(game, new ForceBlendConfig(true, false, false, 0, 1, RunMode.EVERY_OPEN));

        assertEquals(1, WorldPreparer.prepare("world", world, game, "26.3").orElseThrow().preparedChunks());
        assertEquals(1, backups(game).size());
        Path region = world.resolve("region").resolve("r.0.0.mca");
        byte[] prepared = Files.readAllBytes(region);
        // Nothing is left to change, so the second opening neither writes terrain nor needs another backup.
        assertEquals(0, WorldPreparer.prepare("world", world, game, "26.3").orElseThrow().preparedChunks());
        assertArrayEquals(prepared, Files.readAllBytes(region));
        assertEquals(1, backups(game).size());
    }

    @Test
    void aWorldThatNeedsNoChangesIsMarkedCompleteWithoutABackup(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        writeChunk(world, 0);
        saveConfig(game, new ForceBlendConfig(true, false, false, 0, 1, RunMode.EVERY_OPEN));
        WorldPreparer.prepare("world", world, game, "26.3").orElseThrow();
        assertFalse(WorldPreparationState.isComplete(world));
        saveConfig(game, new ForceBlendConfig(true, false, false, 0, 1, RunMode.ONCE));

        ProcessingReport report = WorldPreparer.prepare("world", world, game, "26.3").orElseThrow();

        assertEquals(0, report.preparedChunks());
        assertTrue(WorldPreparationState.isComplete(world));
        assertEquals(1, backups(game).size());
    }

    @Test
    void chunkLimitDoesNotMarkCompletionWhileWorkRemains(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        writeChunk(world, 0);
        writeChunk(world, 32);
        saveConfig(game, new ForceBlendConfig(true, false, false, 1, 2, RunMode.ONCE));

        assertEquals(1, WorldPreparer.prepare("world", world, game, "26.3").orElseThrow().preparedChunks());
        assertFalse(WorldPreparationState.isComplete(world));
        assertEquals(1, WorldPreparer.prepare("world", world, game, "26.3").orElseThrow().preparedChunks());
        assertTrue(WorldPreparationState.isComplete(world));
        assertTrue(WorldPreparer.prepare("world", world, game, "26.3").isEmpty());
    }

    @Test
    void backupFailurePreventsRegionWritesAndCompletion(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        Path region = writeChunk(world, 0);
        byte[] original = Files.readAllBytes(region);
        Files.writeString(game.resolve("backups"), "unusable backup destination");

        assertThrows(IOException.class, () -> WorldPreparer.prepare("world", world, game, "26.3"));
        assertArrayEquals(original, Files.readAllBytes(region));
        assertFalse(WorldPreparationState.isComplete(world));
    }

    @Test
    void theBackupAndThePreparationRunWhileTheWorldLockIsHeld(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        writeChunk(world, 0);

        try (WorldSessionLock ignored = WorldSessionLock.acquire(world)) {
            assertEquals(1, WorldPreparer.prepare("world", world, game, "26.3").orElseThrow().preparedChunks());
        }

        assertTrue(WorldPreparationState.isComplete(world));
        try (ZipFile zip = new ZipFile(backups(game).get(0).toFile())) {
            assertNull(zip.getEntry("world/" + WorldSessionLock.FILE_NAME));
        }
    }

    @Test
    void disabledHeadlessProcessingDoesNotWriteWorldState(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        Path region = writeChunk(world, 0);
        byte[] original = Files.readAllBytes(region);
        saveConfig(game, new ForceBlendConfig(false, false, false, 0, 1));

        assertTrue(WorldPreparer.prepare("world", world, game, "26.3").isEmpty());
        assertArrayEquals(original, Files.readAllBytes(region));
        assertFalse(WorldPreparationState.isComplete(world));
    }

    @Test
    void aNewWorldIsNotMarkedBeforeTerrainExists(@TempDir Path game) throws Exception {
        Path world = game.resolve("not-created-yet");
        assertTrue(WorldPreparer.prepare("new-world", world, game, "26.3").isEmpty());
        assertFalse(Files.exists(world));
        assertFalse(Files.exists(game.resolve("backups")));
    }

    @Test
    void rejectsMalformedTerrainWithoutWritingCompletion(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        Path regions = Files.createDirectories(world.resolve("region"));
        Path malformed = regions.resolve("r.0.0.mca");
        // A full header whose first entry points into the timestamp table.
        byte[] original = ByteBuffer.allocate(8192).putInt(0, 1 << 8 | 1).array();
        Files.write(malformed, original);

        assertThrows(IOException.class, () -> WorldPreparer.prepare("world", world, game, "26.3"));
        assertArrayEquals(original, Files.readAllBytes(malformed));
        assertFalse(WorldPreparationState.isComplete(world));
    }

    @Test
    void aTruncatedRegionFileIsAnEmptyRegionAndStaysUntouched(@TempDir Path game) throws Exception {
        Path world = Files.createDirectories(game.resolve("world"));
        Path regions = Files.createDirectories(world.resolve("region"));
        Path truncated = regions.resolve("r.0.0.mca");
        byte[] original = {1, 2, 3};
        Files.write(truncated, original);

        assertTrue(WorldPreparer.prepare("world", world, game, "26.3").isEmpty());
        assertArrayEquals(original, Files.readAllBytes(truncated));
        assertFalse(WorldPreparationState.isComplete(world));
        assertFalse(Files.exists(game.resolve("backups")));
    }

    @Test
    void completionMarkerMustBeARegularFile(@TempDir Path world) throws IOException {
        Files.createDirectory(world.resolve(WorldPreparationState.MARKER_FILE));
        assertThrows(IOException.class, () -> WorldPreparationState.isComplete(world));
    }

    @Test
    void versionRangeIncludesTheAudited26xFamily() {
        for (String version : List.of("26.1", "26.1.2", "26.2", "26.3", "26.4", "26.4.1")) {
            assertEquals(BlendingDataFormat.SECTION_RANGE, SupportedMinecraftVersions.profileFor(version).format());
        }
        assertEquals(BlendingDataFormat.LEGACY_OLD_NOISE, SupportedMinecraftVersions.profileFor("1.18.2").format());
        assertThrows(IllegalArgumentException.class, () -> SupportedMinecraftVersions.profileFor("26.5"));
        assertThrows(IllegalArgumentException.class, () -> SupportedMinecraftVersions.profileFor("26.3.1"));
        assertThrows(IllegalArgumentException.class, () -> SupportedMinecraftVersions.profileFor("26.4.2"));
    }

    private static void saveConfig(Path game, ForceBlendConfig config) throws IOException {
        new ForceBlendConfigStore(ForceBlendConfigStore.defaultPath(game)).save(config);
    }

    private static List<Path> backups(Path game) throws IOException {
        try (var files = Files.list(game.resolve("backups/forceblend/world"))) {
            return files.filter(path -> path.toString().endsWith(".zip")).sorted().toList();
        }
    }

    private static Path writeChunk(Path world, int chunkX) throws IOException {
        Path regions = Files.createDirectories(world.resolve("region"));
        Files.writeString(world.resolve("level.dat"), "test level metadata", StandardCharsets.UTF_8);
        CompoundTag chunk = new CompoundTag();
        chunk.putInt("DataVersion", 4903);
        chunk.putInt("xPos", chunkX);
        chunk.putInt("zPos", 0);
        chunk.putString("Status", "minecraft:full");
        ListTag<CompoundTag> sections = new ListTag<>(CompoundTag.class);
        CompoundTag bottom = new CompoundTag();
        bottom.putByte("Y", (byte) -4);
        sections.add(bottom);
        CompoundTag top = new CompoundTag();
        top.putByte("Y", (byte) 19);
        sections.add(top);
        chunk.put("sections", sections);
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (DeflaterOutputStream stream = new DeflaterOutputStream(compressed)) {
            new NBTSerializer(false).toStream(new NamedTag("", chunk), stream);
        }
        byte[] payload = compressed.toByteArray();
        Path region = regions.resolve("r." + Math.floorDiv(chunkX, 32) + ".0.mca");
        try (RandomAccessFile file = new RandomAccessFile(region.toFile(), "rw")) {
            file.setLength(3L * 4096);
            file.seek((long) Math.floorMod(chunkX, 32) * 4);
            file.writeInt(2 << 8 | 1);
            file.seek(8192L);
            file.writeInt(payload.length + 1);
            file.writeByte(2);
            file.write(payload);
        }
        return region;
    }
}
