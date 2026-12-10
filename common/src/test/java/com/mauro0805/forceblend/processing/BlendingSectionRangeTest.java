package com.mauro0805.forceblend.processing;

import com.mauro0805.forceblend.version.BlendingProfile;
import com.mauro0805.forceblend.version.SupportedMinecraftVersions;
import net.querz.nbt.tag.CompoundTag;
import net.querz.nbt.tag.DoubleTag;
import net.querz.nbt.tag.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BlendingSectionRangeTest {
    private static final BlendingProfile PROFILE = SupportedMinecraftVersions.profileFor("26.3");

    private static CompoundTag chunk(int lowestBlockSection, int highestBlockSection, int... lightOnlySections) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", 4903);
        tag.putInt("xPos", 0);
        tag.putInt("zPos", 0);
        tag.putString("Status", "minecraft:full");
        tag.putByte("isLightOn", (byte) 1);
        tag.put("Heightmaps", new CompoundTag());

        ListTag<CompoundTag> sections = new ListTag<>(CompoundTag.class);
        for (int y : lightOnlySections) {
            CompoundTag section = new CompoundTag();
            section.putByte("Y", (byte) y);
            section.putByteArray("SkyLight", new byte[2048]);
            sections.add(section);
        }
        for (int y = lowestBlockSection; y <= highestBlockSection; y++) {
            CompoundTag section = new CompoundTag();
            section.putByte("Y", (byte) y);
            section.put("block_states", new CompoundTag());
            section.put("biomes", new CompoundTag());
            sections.add(section);
        }
        tag.put("sections", sections);
        return tag;
    }

    private static void assertRange(CompoundTag chunk, int minimum, int maximum) {
        CompoundTag blendingData = chunk.getCompoundTag(ChunkModifier.BLENDING_DATA_KEY);
        assertEquals(minimum, blendingData.getInt(ChunkModifier.MIN_SECTION_KEY));
        assertEquals(maximum, blendingData.getInt(ChunkModifier.MAX_SECTION_KEY));
    }

    @Test
    void defaultOverworldKeepsMinecraftsRange() {
        CompoundTag chunk = chunk(-4, 19);

        assertEquals(ChunkModification.PREPARED, ChunkModifier.apply(chunk, PROFILE));
        assertRange(chunk, -4, 20);
    }

    @Test
    void lightOnlySectionsOutsideTheWorldDoNotWidenTheRange() {
        CompoundTag chunk = chunk(-4, 19, -5, 20);

        assertEquals(ChunkModification.PREPARED, ChunkModifier.apply(chunk, PROFILE));
        assertRange(chunk, -4, 20);
    }

    @Test
    void aMarkerWrittenByMinecraftIsKeptWhenLightSectionsArePresent() {
        CompoundTag chunk = chunk(-4, 19, -5, 20);
        CompoundTag blendingData = new CompoundTag();
        blendingData.putInt(ChunkModifier.MIN_SECTION_KEY, -4);
        blendingData.putInt(ChunkModifier.MAX_SECTION_KEY, 20);
        ListTag<DoubleTag> heights = new ListTag<>(DoubleTag.class);
        heights.add(new DoubleTag(1.0));
        heights.add(new DoubleTag(2.0));
        blendingData.put("heights", heights);
        chunk.put(ChunkModifier.BLENDING_DATA_KEY, blendingData);

        assertEquals(ChunkModification.ALREADY_PREPARED, ChunkModifier.apply(chunk, PROFILE));
        assertEquals(2, chunk.getCompoundTag(ChunkModifier.BLENDING_DATA_KEY).getListTag("heights").size());
        assertTrue(chunk.containsKey("Heightmaps"));
        assertTrue(chunk.containsKey("isLightOn"));
    }

    @Test
    void tallerAndDeeperWorldsStoreAnExclusiveUpperSection() {
        CompoundTag chunk = chunk(-8, 31, -9, 32);

        assertEquals(ChunkModification.PREPARED, ChunkModifier.apply(chunk, PROFILE));
        assertRange(chunk, -8, 32);
    }

    @Test
    void lowerWorldsKeepTheProfileRange() {
        CompoundTag chunk = chunk(0, 15);

        assertEquals(ChunkModification.PREPARED, ChunkModifier.apply(chunk, PROFILE));
        assertRange(chunk, -4, 20);
    }
}
