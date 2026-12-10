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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Worlds upgraded from 1.17 or older still contain chunks in the pre-1.18 format until the game loads them.
 */
final class LegacyChunkFormatTest {
    private static final BlendingProfile PROFILE = SupportedMinecraftVersions.profileFor("1.18.2");
    private static final int LEGACY_DATA_VERSION = 2730;

    @Test
    void aPre118ChunkNextToModernTerrainIsLeftUnchangedInsteadOfAbortingTheAnalysis(@TempDir Path world)
        throws Exception {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        CompoundTag legacy = legacyChunk(1, 0);
        writeRegion(regionDirectory.resolve("r.0.0.mca"), List.of(modernChunk(0, 0), legacy));

        ProcessingPlan plan = WorldProcessor.analyze("legacy", world, PROFILE, ProcessingOptions.DEFAULT);
        assertEquals(2, plan.summary().discoveredChunks());
        assertEquals(1, plan.summary().selectedChunks());

        ProcessingReport report = WorldProcessor.apply(plan);

        assertEquals(1, report.preparedChunks());
        assertEquals(legacy, readChunk(regionDirectory.resolve("r.0.0.mca"), 1));
        assertNotNull(readChunk(regionDirectory.resolve("r.0.0.mca"), 0).getCompoundTag(ChunkModifier.BLENDING_DATA_KEY));
    }

    @Test
    void aMisplacedPre118ChunkStillAbortsTheAnalysis(@TempDir Path world) throws Exception {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        writeRegion(regionDirectory.resolve("r.0.0.mca"), List.of(modernChunk(0, 0), legacyChunk(5, 0)));
        byte[] before = Files.readAllBytes(regionDirectory.resolve("r.0.0.mca"));

        IOException exception = assertThrows(
            IOException.class,
            () -> WorldProcessor.analyze("legacy", world, PROFILE, ProcessingOptions.DEFAULT)
        );

        assertTrue(messages(exception).contains("wrong position"), messages(exception));
        assertArrayEquals(before, Files.readAllBytes(regionDirectory.resolve("r.0.0.mca")));
    }

    @Test
    void aModernChunkWithoutRootCoordinatesStillAbortsTheAnalysis(@TempDir Path world) throws Exception {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        CompoundTag broken = modernChunk(1, 0);
        broken.remove("xPos");
        CompoundTag level = new CompoundTag();
        level.putInt("xPos", 1);
        level.putInt("zPos", 0);
        broken.put("Level", level);
        writeRegion(regionDirectory.resolve("r.0.0.mca"), List.of(modernChunk(0, 0), broken));

        IOException exception = assertThrows(
            IOException.class,
            () -> WorldProcessor.analyze("legacy", world, PROFILE, ProcessingOptions.DEFAULT)
        );

        assertTrue(messages(exception).contains("missing integer xPos/zPos"), messages(exception));
    }

    private static String messages(Throwable exception) {
        StringBuilder messages = new StringBuilder();
        for (Throwable current = exception; current != null; current = current.getCause()) {
            messages.append(current.getMessage()).append('\n');
        }
        return messages.toString();
    }

    private static CompoundTag modernChunk(int chunkX, int chunkZ) {
        CompoundTag chunk = new CompoundTag();
        chunk.putInt("DataVersion", 3120);
        chunk.putInt("xPos", chunkX);
        chunk.putInt("zPos", chunkZ);
        chunk.putString("Status", "minecraft:full");
        ListTag<CompoundTag> sections = new ListTag<>(CompoundTag.class);
        for (int y : new int[] {-4, 19}) {
            CompoundTag section = new CompoundTag();
            section.putByte("Y", (byte) y);
            sections.add(section);
        }
        chunk.put("sections", sections);
        return chunk;
    }

    private static CompoundTag legacyChunk(int chunkX, int chunkZ) {
        CompoundTag level = new CompoundTag();
        level.putInt("xPos", chunkX);
        level.putInt("zPos", chunkZ);
        level.putString("Status", "full");
        level.put("Sections", new ListTag<>(CompoundTag.class));
        CompoundTag chunk = new CompoundTag();
        chunk.putInt("DataVersion", LEGACY_DATA_VERSION);
        chunk.put("Level", level);
        return chunk;
    }

    /** Writes the chunks into consecutive header slots, starting at slot 0. */
    private static void writeRegion(Path regionFile, List<CompoundTag> chunks) throws IOException {
        List<byte[]> payloads = new ArrayList<>();
        for (CompoundTag chunk : chunks) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (OutputStream compressed = RegionCompression.ZLIB.compress(bytes)) {
                new NBTSerializer(false).toStream(new NamedTag("", chunk), compressed);
            }
            payloads.add(bytes.toByteArray());
        }
        try (RandomAccessFile file = new RandomAccessFile(regionFile.toFile(), "rw")) {
            int sector = 2;
            for (int slot = 0; slot < payloads.size(); slot++) {
                byte[] payload = payloads.get(slot);
                int sectors = (payload.length + 5 + 4095) / 4096;
                file.setLength((long) (sector + sectors) * 4096);
                file.seek((long) slot * 4);
                file.writeInt(sector << 8 | sectors);
                file.seek((long) sector * 4096);
                file.writeInt(payload.length + 1);
                file.writeByte(RegionCompression.ZLIB.id());
                file.write(payload);
                sector += sectors;
            }
        }
    }

    private static CompoundTag readChunk(Path regionFile, int slot) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(regionFile.toFile(), "r")) {
            file.seek((long) slot * 4);
            int offset = file.readInt() >>> 8;
            file.seek((long) offset * 4096);
            int length = file.readInt();
            RegionCompression compression = RegionCompression.fromStoredByte(file.readUnsignedByte());
            byte[] payload = new byte[length - 1];
            file.readFully(payload);
            try (InputStream decompressed = compression.decompress(new ByteArrayInputStream(payload))) {
                return (CompoundTag) new NBTDeserializer(false).fromStream(decompressed).getTag();
            }
        }
    }
}
