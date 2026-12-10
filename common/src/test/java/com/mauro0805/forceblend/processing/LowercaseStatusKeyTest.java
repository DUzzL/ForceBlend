package com.mauro0805.forceblend.processing;

import com.mauro0805.forceblend.version.BlendingProfile;
import com.mauro0805.forceblend.version.SupportedMinecraftVersions;
import net.querz.nbt.tag.CompoundTag;
import net.querz.nbt.tag.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Minecraft 26.4 renamed the chunk's {@code Status} entry to {@code status} (data fixer at DataVersion 5116).
 */
final class LowercaseStatusKeyTest {
    private static final int MINECRAFT_26_4_DATA_VERSION = 5136;
    private static final BlendingProfile PROFILE = SupportedMinecraftVersions.profileFor("26.4");

    private static CompoundTag chunk(String statusKey, String status) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", MINECRAFT_26_4_DATA_VERSION);
        tag.putInt("xPos", 0);
        tag.putInt("zPos", 0);
        tag.putString(statusKey, status);
        tag.putByte("isLightOn", (byte) 1);
        tag.put("Heightmaps", new CompoundTag());

        ListTag<CompoundTag> sections = new ListTag<>(CompoundTag.class);
        for (int y = -4; y < 20; y++) {
            CompoundTag section = new CompoundTag();
            section.putByte("Y", (byte) y);
            section.put("block_states", new CompoundTag());
            sections.add(section);
        }
        tag.put("sections", sections);
        return tag;
    }

    private static CompoundTag minecraftMarker() {
        CompoundTag blendingData = new CompoundTag();
        blendingData.putInt(ChunkModifier.MIN_SECTION_KEY, -4);
        blendingData.putInt(ChunkModifier.MAX_SECTION_KEY, 20);
        return blendingData;
    }

    @Test
    void preparesAFullChunkSavedByMinecraft264() {
        CompoundTag tag = chunk("status", "minecraft:full");

        assertTrue(ChunkModifier.inspect(tag, PROFILE).completeTerrain());
        assertEquals(ChunkModification.PREPARED, ChunkModifier.apply(tag, PROFILE));
        assertTrue(ChunkModifier.hasExpectedBlendingData(tag, PROFILE));
        assertEquals("minecraft:full", tag.getString("status"));
        assertFalse(tag.containsKey("Status"));
    }

    @Test
    void keepsMinecraftsMarkerOnAFullChunkSavedByMinecraft264() {
        CompoundTag tag = chunk("status", "minecraft:full");
        tag.put(ChunkModifier.BLENDING_DATA_KEY, minecraftMarker());

        assertFalse(ChunkModifier.inspect(tag, PROFILE).unsafeMarker());
        assertEquals(ChunkModification.ALREADY_PREPARED, ChunkModifier.apply(tag, PROFILE));
        assertEquals(minecraftMarker(), tag.getCompoundTag(ChunkModifier.BLENDING_DATA_KEY));
        assertTrue(tag.containsKey("Heightmaps"));
        assertTrue(tag.containsKey("isLightOn"));
    }

    @Test
    void stillTreatsALowercaseIncompleteStatusAsIncomplete() {
        CompoundTag tag = chunk("status", "minecraft:noise_biomes");
        tag.put(ChunkModifier.BLENDING_DATA_KEY, minecraftMarker());

        assertFalse(ChunkModifier.inspect(tag, PROFILE).completeTerrain());
        assertEquals(ChunkModification.REPAIRED_UNSAFE_MARKER, ChunkModifier.apply(tag, PROFILE));
        assertNull(tag.get(ChunkModifier.BLENDING_DATA_KEY));
    }

    @Test
    void stillReadsTheStatusOfChunksWrittenBefore264() {
        CompoundTag tag = chunk("Status", "minecraft:full");
        tag.putInt("DataVersion", 5023);

        assertEquals(ChunkModification.PREPARED, ChunkModifier.apply(tag, PROFILE));
        assertTrue(ChunkModifier.hasExpectedBlendingData(tag, PROFILE));
    }
}
