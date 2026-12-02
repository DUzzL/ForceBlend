package com.mauro0805.forceblend.processing;

import com.mauro0805.forceblend.version.BlendingProfile;
import com.mauro0805.forceblend.version.SupportedMinecraftVersions;
import net.querz.nbt.io.NBTSerializer;
import net.querz.nbt.io.NamedTag;
import net.querz.nbt.tag.CompoundTag;
import net.querz.nbt.tag.ListTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RegionFailureTest {
    private static final BlendingProfile PROFILE = SupportedMinecraftVersions.profileFor("26.3");

    private static Path writeRegion(Path world, int regionX) throws IOException {
        Path regionDirectory = Files.createDirectories(world.resolve("region"));
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", 4903);
        tag.putInt("xPos", regionX * 32);
        tag.putInt("zPos", 0);
        tag.putString("Status", "minecraft:full");
        ListTag<CompoundTag> sections = new ListTag<>(CompoundTag.class);
        CompoundTag section = new CompoundTag();
        section.putByte("Y", (byte) 0);
        sections.add(section);
        tag.put("sections", sections);

        ByteArrayOutputStream payloadBytes = new ByteArrayOutputStream();
        try (OutputStream compressed = RegionCompression.ZLIB.compress(payloadBytes)) {
            new NBTSerializer(false).toStream(new NamedTag("", tag), compressed);
        }
        byte[] payload = payloadBytes.toByteArray();
        Path regionFile = regionDirectory.resolve("r." + regionX + ".0.mca");
        try (RandomAccessFile file = new RandomAccessFile(regionFile.toFile(), "rw")) {
            file.setLength(3L * 4096);
            file.writeInt(2 << 8 | 1);
            file.seek(8192L);
            file.writeInt(payload.length + 1);
            file.writeByte(RegionCompression.ZLIB.id());
            file.write(payload);
        }
        return regionFile;
    }

    @Test
    void regionsThatHaveNotStartedAreNotRewrittenAfterAnotherRegionFailed(@TempDir Path world) throws Exception {
        Path first = writeRegion(world, 0);
        Path second = writeRegion(world, 1);
        Path third = writeRegion(world, 2);
        byte[] firstBefore = Files.readAllBytes(first);
        byte[] secondBefore = Files.readAllBytes(second);
        byte[] thirdBefore = Files.readAllBytes(third);
        // Two workers and three regions: the third region waits in the queue while the first two are applied.
        ProcessingPlan plan = WorldProcessor.analyze(
            "failure",
            world,
            PROFILE,
            new ProcessingOptions(2, ProcessingOptions.UNLIMITED_CHUNKS)
        );
        assertEquals(3, plan.summary().selectedRegions());
        CountDownLatch firstIsCommitting = new CountDownLatch(1);
        CountDownLatch thirdCommitted = new CountDownLatch(1);

        IOException exception = assertThrows(IOException.class, () -> RegionScanner.apply(
            plan,
            ProcessingProgressListener.NO_OP,
            (source, target) -> {
                try {
                    if (target.equals(first)) {
                        // Keeps the caller waiting for this region, so that it cannot see the failure of the
                        // second region yet. The queued third region gets time to run if nothing stops it.
                        firstIsCommitting.countDown();
                        thirdCommitted.await(500, TimeUnit.MILLISECONDS);
                    } else if (target.equals(second)) {
                        assertTrue(firstIsCommitting.await(30, TimeUnit.SECONDS));
                        throw new IOException("Injected region move failure");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(interrupted);
                }
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
                if (target.equals(third)) {
                    thirdCommitted.countDown();
                }
            }
        ));

        assertTrue(exception.getMessage().contains("Injected"), exception.toString());
        assertFalse(Arrays.equals(firstBefore, Files.readAllBytes(first)));
        assertArrayEquals(secondBefore, Files.readAllBytes(second));
        assertArrayEquals(thirdBefore, Files.readAllBytes(third));
        try (var files = Files.list(world.resolve("region"))) {
            assertEquals(3, files.count());
        }
    }
}
