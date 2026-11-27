package com.mauro0805.forceblend.processing;

/**
 * Totals of one applied processing plan.
 *
 * @param emptyRegionFiles zero-byte region files that were treated as regions without chunks
 * @param truncatedRegionFiles region files of 1 to 8191 bytes that were treated as regions without chunks
 */
public record ProcessingReport(
    int regionFiles,
    int discoveredChunks,
    int frontierChunks,
    int preparedChunks,
    int repairedChunks,
    int skippedChunks,
    int alreadyPreparedChunks,
    int emptyRegionFiles,
    int truncatedRegionFiles
) {
    public static final ProcessingReport EMPTY = new ProcessingReport(0, 0, 0, 0, 0, 0, 0, 0, 0);

    public ProcessingReport add(ProcessingReport other) {
        return new ProcessingReport(
            regionFiles + other.regionFiles,
            discoveredChunks + other.discoveredChunks,
            frontierChunks + other.frontierChunks,
            preparedChunks + other.preparedChunks,
            repairedChunks + other.repairedChunks,
            skippedChunks + other.skippedChunks,
            alreadyPreparedChunks + other.alreadyPreparedChunks,
            emptyRegionFiles + other.emptyRegionFiles,
            truncatedRegionFiles + other.truncatedRegionFiles
        );
    }
}
