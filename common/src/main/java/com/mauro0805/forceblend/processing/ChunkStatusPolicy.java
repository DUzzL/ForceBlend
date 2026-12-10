package com.mauro0805.forceblend.processing;

import net.querz.nbt.tag.CompoundTag;
import net.querz.nbt.tag.StringTag;
import net.querz.nbt.tag.Tag;

/**
 * Restricts forced blending to complete chunks that contain stable player-visible terrain.
 */
final class ChunkStatusPolicy {
    /** Minecraft 26.4 (DataVersion 5116 and later) stores the generation status under this key. */
    private static final String STATUS_KEY = "status";
    /** Key used by every earlier chunk format; Minecraft's data fixer renames it on load. */
    private static final String LEGACY_STATUS_KEY = "Status";
    private static final String FULL_STATUS = "minecraft:full";

    private ChunkStatusPolicy() {
    }

    static boolean isEligibleForBlending(CompoundTag chunkTag) {
        String status = status(chunkTag);
        return status != null && FULL_STATUS.equals(ensureNamespaced(status));
    }

    /**
     * Returns the stored generation status, or {@code null} when the chunk has none.
     * Chunks written before and after Minecraft 26.4 can sit side by side in the same region file.
     */
    static String status(CompoundTag chunkTag) {
        String status = stringValue(chunkTag.get(STATUS_KEY));
        return status != null ? status : stringValue(chunkTag.get(LEGACY_STATUS_KEY));
    }

    private static String stringValue(Tag<?> rawStatus) {
        if (!(rawStatus instanceof StringTag statusTag) || statusTag.getValue().isBlank()) {
            return null;
        }
        return statusTag.getValue();
    }

    private static String ensureNamespaced(String status) {
        return status.indexOf(':') < 0 ? "minecraft:" + status : status;
    }
}
