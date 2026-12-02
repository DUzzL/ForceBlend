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

final class BelowZeroRetrogenTest {
    private static final BlendingProfile PROFILE = SupportedMinecraftVersions.profileFor("26.3");
    private static final BlendingProfile MINECRAFT_1_18_PROFILE = SupportedMinecraftVersions.profileFor("1.18.2");

    /**
     * A pre-1.18 chunk the way Minecraft's data fixer leaves it: status reset, the previous status kept as
     * the retrogen target, and Minecraft's own blending marker.
     */
    private static CompoundTag upgradedChunk(int dataVersion, CompoundTag blendingData) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", dataVersion);
        tag.putInt("xPos", 0);
        tag.putInt("zPos", 0);
        tag.putString("Status", "minecraft:empty");
        tag.putByte("isLightOn", (byte) 1);
        tag.put("Heightmaps", new CompoundTag());
        tag.put("sections", new ListTag<>(CompoundTag.class));
        tag.put(ChunkModifier.BLENDING_DATA_KEY, blendingData);

        CompoundTag retrogen = new CompoundTag();
        retrogen.putString("target_status", "minecraft:full");
        tag.put("below_zero_retrogen", retrogen);
        return tag;
    }

    private static CompoundTag modernMarker() {
        CompoundTag blendingData = new CompoundTag();
        blendingData.putInt(ChunkModifier.MIN_SECTION_KEY, -4);
        blendingData.putInt(ChunkModifier.MAX_SECTION_KEY, 20);
        return blendingData;
    }

    private static CompoundTag legacyMarker() {
        CompoundTag blendingData = new CompoundTag();
        blendingData.putBoolean("old_noise", true);
        return blendingData;
    }

    @Test
    void keepsMinecraftsMarkerOnAChunkThatIsStillBeingRegeneratedBelowZero() {
        CompoundTag tag = upgradedChunk(4903, modernMarker());

        assertFalse(ChunkModifier.inspect(tag, PROFILE).unsafeMarker());
        assertEquals(ChunkModification.SKIPPED_INCOMPLETE, ChunkModifier.apply(tag, PROFILE));
        assertEquals(modernMarker(), tag.getCompoundTag(ChunkModifier.BLENDING_DATA_KEY));
        assertTrue(tag.containsKey("below_zero_retrogen"));
        assertTrue(tag.containsKey("Heightmaps"));
        assertTrue(tag.containsKey("isLightOn"));
    }

    @Test
    void keepsMinecraftsLegacyMarkerOnAnUpgradedChunk() {
        CompoundTag tag = upgradedChunk(2975, legacyMarker());

        assertFalse(ChunkModifier.inspect(tag, MINECRAFT_1_18_PROFILE).unsafeMarker());
        assertEquals(ChunkModification.SKIPPED_INCOMPLETE, ChunkModifier.apply(tag, MINECRAFT_1_18_PROFILE));
        assertEquals(legacyMarker(), tag.getCompoundTag(ChunkModifier.BLENDING_DATA_KEY));
    }

    @Test
    void stillRemovesAMarkerFromAnIncompleteChunkWithoutRetrogenData() {
        CompoundTag tag = upgradedChunk(4903, modernMarker());
        tag.remove("below_zero_retrogen");

        assertTrue(ChunkModifier.inspect(tag, PROFILE).unsafeMarker());
        assertEquals(ChunkModification.REPAIRED_UNSAFE_MARKER, ChunkModifier.apply(tag, PROFILE));
        assertNull(tag.get(ChunkModifier.BLENDING_DATA_KEY));
    }
}
