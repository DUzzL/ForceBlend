package com.mauro0805.forceblend.processing;

/**
 * Receives serialized, observational progress updates from the processing core.
 */
@FunctionalInterface
public interface ProcessingProgressListener {
    ProcessingProgressListener NO_OP = progress -> {
    };

    void onProgress(ProcessingProgress progress);

    /**
     * Opts into potentially high-volume region and chunk diagnostics.
     */
    default boolean detailedEventsEnabled() {
        return false;
    }

    default void onRegionEvent(ProcessingRegionEvent event) {
    }

    default void onChunkEvent(ChunkProcessingEvent event) {
    }

    /**
     * Reported once per analysis for every region file shorter than the Anvil header, regardless of
     * {@link #detailedEventsEnabled()}. Such files are treated as regions without chunks and are never modified.
     * Callers should log truncated files as warnings and empty files at most at debug level, because worlds can
     * contain thousands of zero-byte region files.
     */
    default void onShortRegionFile(ShortRegionFile file) {
    }
}
