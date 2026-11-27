package com.mauro0805.forceblend.processing;

import com.mauro0805.forceblend.version.BlendingProfile;
import com.mauro0805.forceblend.version.SupportedMinecraftVersions;
import net.querz.nbt.io.NBTDeserializer;
import net.querz.nbt.io.NBTSerializer;
import net.querz.nbt.io.NamedTag;
import net.querz.nbt.tag.CompoundTag;
import net.querz.nbt.tag.ListTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Region files shorter than the 8 KiB Anvil header are regions without chunks, as in Minecraft itself.
 */
final class ShortRegionFileTest {
    private static final BlendingProfile PROFILE = SupportedMinecraftVersions.profileFor("26.2");
    private static final FileTime OLD_TIMESTAMP = FileTime.fromMillis(1_600_000_000_000L);
    private static final int SECTOR_BYTES = 4096;
    private static final int HEADER_BYTES = 2 * SECTOR_BYTES;

    @Test
    void zeroByteRegionFileIsAnEmptyRegionAndStaysUntouched(@TempDir Path world) throws Exception {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        Path empty = createShortRegion(regionDirectory, -1, -1955, new byte[0]);
        writeRegion(regionDirectory, 0, 0, List.of(new int[]{0, 0}));
        RecordingListener listener = new RecordingListener();

        ProcessingPlan plan = WorldProcessor.analyze("empty-region", world, PROFILE, ProcessingOptions.DEFAULT, listener);

        assertEquals(2, plan.summary().regionFiles());
        assertEquals(1, plan.summary().discoveredChunks());
        assertEquals(1, plan.summary().emptyRegionFiles());
        assertEquals(0, plan.summary().truncatedRegionFiles());
        assertEquals(List.of(new ShortRegionFile(empty, 0L)), listener.shortRegionFiles());
        assertTrue(listener.shortRegionFiles().get(0).empty());

        ProcessingReport report = WorldProcessor.apply(plan, listener);

        assertEquals(1, report.preparedChunks());
        assertEquals(1, report.emptyRegionFiles());
        assertEquals(0, report.truncatedRegionFiles());
        assertEquals(1, listener.shortRegionFiles().size(), "short files are reported once, during analysis");
        assertTrue(ChunkModifier.hasExpectedBlendingData(readChunk(regionDirectory, 0, 0), PROFILE));
        assertUnchanged(empty, new byte[0]);
        assertNoForceBlendArtifacts(regionDirectory);
    }

    @Test
    void fourKibRegionFileIsTreatedAsEmptyWithAWarningAndNeverWritten(@TempDir Path world) throws Exception {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        // A truncated header may still carry location entries. They cannot point at data, because chunk
        // payloads start at sector 2, so they must be ignored rather than read or rejected.
        byte[] truncatedHeader = ByteBuffer.allocate(SECTOR_BYTES).putInt(0, 2 << 8 | 1).array();
        Path truncated = createShortRegion(regionDirectory, 1, 0, truncatedHeader);
        writeRegion(regionDirectory, 0, 0, List.of(new int[]{0, 0}));
        RecordingListener listener = new RecordingListener();

        ProcessingPlan plan = WorldProcessor.analyze("truncated-region", world, PROFILE, ProcessingOptions.DEFAULT, listener);

        assertEquals(2, plan.summary().regionFiles());
        assertEquals(1, plan.summary().discoveredChunks());
        assertEquals(0, plan.summary().emptyRegionFiles());
        assertEquals(1, plan.summary().truncatedRegionFiles());
        assertEquals(List.of(new ShortRegionFile(truncated, SECTOR_BYTES)), listener.shortRegionFiles());
        assertFalse(listener.shortRegionFiles().get(0).empty());

        ProcessingReport report = WorldProcessor.apply(plan, listener);

        assertEquals(1, report.preparedChunks());
        assertEquals(0, report.emptyRegionFiles());
        assertEquals(1, report.truncatedRegionFiles());
        assertEquals(1, listener.shortRegionFiles().size());
        assertUnchanged(truncated, truncatedHeader);
        assertNoForceBlendArtifacts(regionDirectory);
    }

    @Test
    void theShortFileThresholdIsTheFullAnvilHeader(@TempDir Path world) throws Exception {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        createShortRegion(regionDirectory, 0, 0, new byte[1]);
        createShortRegion(regionDirectory, 0, 1, new byte[HEADER_BYTES - 1]);
        // Exactly one header with no chunks is an ordinary, valid empty region.
        createShortRegion(regionDirectory, 0, 2, new byte[HEADER_BYTES]);

        ProcessingReport report = WorldProcessor.process("threshold", world, PROFILE);

        assertEquals(3, report.regionFiles());
        assertEquals(0, report.discoveredChunks());
        assertEquals(0, report.emptyRegionFiles());
        assertEquals(2, report.truncatedRegionFiles());
        assertUnchanged(regionDirectory.resolve("r.0.0.mca"), new byte[1]);
        assertUnchanged(regionDirectory.resolve("r.0.1.mca"), new byte[HEADER_BYTES - 1]);
        assertUnchanged(regionDirectory.resolve("r.0.2.mca"), new byte[HEADER_BYTES]);
    }

    @Test
    void chunksBorderingAnEmptyRegionAreFrontierChunks(@TempDir Path temporary) throws Exception {
        Path world = temporary.resolve("with-empty-neighbour");
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        writeFullRegion(regionDirectory, 0, 0);
        Path empty = createShortRegion(regionDirectory, -1, 0, new byte[0]);

        // Control: with real terrain in r.-1.0, the western edge of r.0.0 is not a border.
        Path controlWorld = temporary.resolve("with-terrain-neighbour");
        Path controlRegions = Files.createDirectories(controlWorld.resolve("region"));
        writeFullRegion(controlRegions, 0, 0);
        writeFullRegion(controlRegions, -1, 0);
        ProcessingPlan control = WorldProcessor.analyze("control", controlWorld, PROFILE, ProcessingOptions.DEFAULT);
        int radius = RegionScanner.FRONTIER_RADIUS_CHUNKS;
        int interior = 32 - 2 * radius;
        int controlFrontier = 2048 - interior * (64 - 2 * radius);
        assertEquals(controlFrontier, control.summary().frontierChunks());

        ProcessingReport report = WorldProcessor.process("empty-neighbour", world, PROFILE);

        // Every chunk within the blending radius of any region edge, including the edge to the empty
        // region, is a frontier chunk; only the interior square is not.
        int expectedFrontier = 1024 - interior * interior;
        assertEquals(2, report.regionFiles());
        assertEquals(1024, report.discoveredChunks());
        assertEquals(expectedFrontier, report.frontierChunks());
        assertEquals(expectedFrontier, report.preparedChunks());
        assertEquals(1, report.emptyRegionFiles());
        for (int chunkX = 0; chunkX < radius; chunkX++) {
            assertTrue(
                ChunkModifier.hasExpectedBlendingData(readChunk(regionDirectory, chunkX, 16), PROFILE),
                "chunk [" + chunkX + ", 16] borders the empty region"
            );
        }
        assertFalse(ChunkModifier.hasExpectedBlendingData(readChunk(regionDirectory, radius, 16), PROFILE));
        assertFalse(ChunkModifier.hasExpectedBlendingData(readChunk(regionDirectory, 16, 16), PROFILE));
        assertUnchanged(empty, new byte[0]);
        assertNoForceBlendArtifacts(regionDirectory);
    }

    @Test
    void aShortRegionThatChangesAfterAnalysisMakesThePlanStale(@TempDir Path world) throws Exception {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        Path empty = createShortRegion(regionDirectory, 5, 5, new byte[0]);
        writeRegion(regionDirectory, 0, 0, List.of(new int[]{0, 0}));
        Path normal = regionDirectory.resolve("r.0.0.mca");
        ProcessingPlan plan = WorldProcessor.analyze("stale-short", world, PROFILE, ProcessingOptions.DEFAULT);
        byte[] normalBefore = Files.readAllBytes(normal);

        Files.write(empty, new byte[]{1, 2, 3});

        IOException failure = assertThrows(IOException.class, () -> WorldProcessor.apply(plan));
        assertTrue(failure.getMessage().contains("stale"), failure.getMessage());
        assertArrayEquals(normalBefore, Files.readAllBytes(normal));
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(empty));
        assertNoForceBlendArtifacts(regionDirectory);
    }

    @Test
    void otherHeaderCorruptionStillAbortsTheAnalysis(@TempDir Path world) throws Exception {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        createShortRegion(regionDirectory, -1, 0, new byte[0]);
        // Sector 1 belongs to the timestamp table, so no chunk can start there.
        byte[] corrupt = ByteBuffer.allocate(HEADER_BYTES).putInt(0, 1 << 8 | 1).array();
        Path corruptRegion = createShortRegion(regionDirectory, 0, 0, corrupt);

        IOException failure = assertThrows(
            IOException.class,
            () -> WorldProcessor.process("corrupt", world, PROFILE)
        );

        assertTrue(failure.getMessage().contains("Invalid region location entry"), failure.getMessage());
        assertUnchanged(corruptRegion, corrupt);
        assertNoForceBlendArtifacts(regionDirectory);
    }

    private static CompoundTag fixtureTag(int chunkX, int chunkZ) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", 4903);
        tag.putInt("xPos", chunkX);
        tag.putInt("zPos", chunkZ);
        tag.putString("Status", "minecraft:full");
        tag.putByte("isLightOn", (byte) 1);
        tag.put("Heightmaps", new CompoundTag());

        ListTag<CompoundTag> sections = new ListTag<>(CompoundTag.class);
        CompoundTag bottom = new CompoundTag();
        bottom.putByte("Y", (byte) -4);
        sections.add(bottom);
        CompoundTag top = new CompoundTag();
        top.putByte("Y", (byte) 19);
        sections.add(top);
        tag.put("sections", sections);
        return tag;
    }

    /**
     * Writes a short or header-only region file verbatim and gives it an old timestamp, so that any later
     * write by ForceBlend would be visible in its modification time.
     */
    private static Path createShortRegion(Path regionDirectory, int regionX, int regionZ, byte[] content)
        throws IOException {
        Path regionFile = regionDirectory.resolve("r." + regionX + "." + regionZ + ".mca");
        Files.write(regionFile, content);
        Files.setLastModifiedTime(regionFile, OLD_TIMESTAMP);
        return regionFile;
    }

    private static void writeFullRegion(Path regionDirectory, int regionX, int regionZ) throws IOException {
        List<int[]> chunks = new ArrayList<>(1024);
        for (int localZ = 0; localZ < 32; localZ++) {
            for (int localX = 0; localX < 32; localX++) {
                chunks.add(new int[]{localX, localZ});
            }
        }
        writeRegion(regionDirectory, regionX, regionZ, chunks);
    }

    /**
     * Writes complete-terrain chunks at the given local positions, each in its own run of sectors.
     */
    private static void writeRegion(Path regionDirectory, int regionX, int regionZ, List<int[]> localChunks)
        throws IOException {
        Path regionFile = regionDirectory.resolve("r." + regionX + "." + regionZ + ".mca");
        try (RandomAccessFile file = new RandomAccessFile(regionFile.toFile(), "rw")) {
            file.setLength(HEADER_BYTES);
            int sector = 2;
            for (int[] local : localChunks) {
                int chunkX = regionX * 32 + local[0];
                int chunkZ = regionZ * 32 + local[1];
                ByteArrayOutputStream payloadBytes = new ByteArrayOutputStream();
                try (OutputStream compressed = RegionCompression.ZLIB.compress(payloadBytes)) {
                    new NBTSerializer(false).toStream(new NamedTag("", fixtureTag(chunkX, chunkZ)), compressed);
                }
                byte[] payload = payloadBytes.toByteArray();
                int sectors = (payload.length + 5 + SECTOR_BYTES - 1) / SECTOR_BYTES;
                int index = local[0] + local[1] * 32;

                file.seek((long) index * Integer.BYTES);
                file.writeInt(sector << 8 | sectors);
                file.seek(SECTOR_BYTES + (long) index * Integer.BYTES);
                file.writeInt(123456789);
                file.seek((long) sector * SECTOR_BYTES);
                file.writeInt(payload.length + 1);
                file.writeByte(RegionCompression.ZLIB.id());
                file.write(payload);
                sector += sectors;
            }
            file.setLength((long) sector * SECTOR_BYTES);
        }
    }

    private static CompoundTag readChunk(Path regionDirectory, int chunkX, int chunkZ) throws IOException {
        int index = Math.floorMod(chunkX, 32) + Math.floorMod(chunkZ, 32) * 32;
        Path regionFile = regionDirectory.resolve(
            "r." + Math.floorDiv(chunkX, 32) + "." + Math.floorDiv(chunkZ, 32) + ".mca"
        );
        try (RandomAccessFile file = new RandomAccessFile(regionFile.toFile(), "r")) {
            file.seek((long) index * Integer.BYTES);
            int packed = file.readInt();
            file.seek((long) (packed >>> 8) * SECTOR_BYTES);
            int length = file.readInt();
            RegionCompression compression = RegionCompression.fromStoredByte(file.readUnsignedByte());
            byte[] payload = new byte[length - 1];
            file.readFully(payload);
            try (InputStream decompressed = compression.decompress(new ByteArrayInputStream(payload))) {
                return (CompoundTag) new NBTDeserializer(false).fromStream(decompressed).getTag();
            }
        }
    }

    private static void assertUnchanged(Path regionFile, byte[] expectedContent) throws IOException {
        assertTrue(Files.isRegularFile(regionFile), regionFile + " must still exist");
        assertArrayEquals(expectedContent, Files.readAllBytes(regionFile));
        assertEquals(OLD_TIMESTAMP.toMillis(), Files.getLastModifiedTime(regionFile).toMillis());
    }

    private static void assertNoForceBlendArtifacts(Path regionDirectory) throws IOException {
        try (Stream<Path> files = Files.list(regionDirectory)) {
            List<String> artifacts = files
                .map(path -> path.getFileName().toString())
                .filter(name -> name.contains(".forceblend-"))
                .toList();
            assertEquals(List.of(), artifacts);
        }
    }

    private static final class RecordingListener implements ProcessingProgressListener {
        private final List<ShortRegionFile> shortRegionFiles = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void onProgress(ProcessingProgress progress) {
        }

        @Override
        public void onShortRegionFile(ShortRegionFile file) {
            shortRegionFiles.add(file);
        }

        List<ShortRegionFile> shortRegionFiles() {
            return List.copyOf(shortRegionFiles);
        }
    }
}
