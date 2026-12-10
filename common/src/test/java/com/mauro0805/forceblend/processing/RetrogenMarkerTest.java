package com.mauro0805.forceblend.processing;

import com.mauro0805.forceblend.version.BlendingProfile;
import com.mauro0805.forceblend.version.SupportedMinecraftVersions;
import net.querz.nbt.tag.CompoundTag;
import net.querz.nbt.tag.ListTag;
import net.querz.nbt.tag.StringTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Minecraft 26.4 upgrades every chunk from an older release through {@code MoveNoiseBiomesFix} and
 * {@code BlendingDataFix}: the status drops to {@code noise_biomes}, the previous status becomes the target in
 * {@code retrogen}, and Minecraft adds its own blending marker.
 */
final class RetrogenMarkerTest {
    private static final int MINECRAFT_26_4_DATA_VERSION = 5136;
    // The section-range format is the same for 26.1 and later.
    private static final BlendingProfile PROFILE = SupportedMinecraftVersions.profileFor("26.3");

    private static CompoundTag upgradedChunk(String targetStatus) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", MINECRAFT_26_4_DATA_VERSION);
        tag.putInt("xPos", 0);
        tag.putInt("zPos", 0);
        tag.putString("status", "minecraft:noise_biomes");
        tag.putByte("isLightOn", (byte) 1);
        tag.put("Heightmaps", new CompoundTag());
        tag.put("sections", new ListTag<>(CompoundTag.class));
        tag.put(ChunkModifier.BLENDING_DATA_KEY, minecraftMarker());

        CompoundTag retrogen = new CompoundTag();
        retrogen.putString("target_status", targetStatus);
        ListTag<StringTag> statusesToRerun = new ListTag<>(StringTag.class);
        statusesToRerun.addString("minecraft:biomes");
        retrogen.put("statuses_to_rerun", statusesToRerun);
        tag.put("retrogen", retrogen);
        return tag;
    }

    private static CompoundTag minecraftMarker() {
        CompoundTag blendingData = new CompoundTag();
        blendingData.putInt(ChunkModifier.MIN_SECTION_KEY, -4);
        blendingData.putInt(ChunkModifier.MAX_SECTION_KEY, 20);
        return blendingData;
    }

    @Test
    void keepsMinecraftsMarkerOnAFullChunkUpgradedBy264() {
        CompoundTag tag = upgradedChunk("minecraft:full");

        assertFalse(ChunkModifier.inspect(tag, PROFILE).unsafeMarker());
        assertEquals(ChunkModification.SKIPPED_INCOMPLETE, ChunkModifier.apply(tag, PROFILE));
        assertEquals(minecraftMarker(), tag.getCompoundTag(ChunkModifier.BLENDING_DATA_KEY));
        assertTrue(tag.containsKey("retrogen"));
        assertTrue(tag.containsKey("Heightmaps"));
        assertTrue(tag.containsKey("isLightOn"));
    }

    @Test
    void keepsMinecraftsMarkerOnAPartialChunkUpgradedBy264() {
        CompoundTag tag = upgradedChunk("minecraft:initialize_light");

        assertFalse(ChunkModifier.inspect(tag, PROFILE).unsafeMarker());
        assertEquals(ChunkModification.SKIPPED_INCOMPLETE, ChunkModifier.apply(tag, PROFILE));
        assertEquals(minecraftMarker(), tag.getCompoundTag(ChunkModifier.BLENDING_DATA_KEY));
    }

    @Test
    void stillRemovesAMarkerFromAnIncompleteChunkWithoutRetrogenData() {
        CompoundTag tag = upgradedChunk("minecraft:full");
        tag.remove("retrogen");

        assertTrue(ChunkModifier.inspect(tag, PROFILE).unsafeMarker());
        assertEquals(ChunkModification.REPAIRED_UNSAFE_MARKER, ChunkModifier.apply(tag, PROFILE));
        assertNull(tag.get(ChunkModifier.BLENDING_DATA_KEY));
    }
}
