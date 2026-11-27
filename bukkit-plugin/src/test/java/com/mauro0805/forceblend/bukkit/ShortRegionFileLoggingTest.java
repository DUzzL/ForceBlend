package com.mauro0805.forceblend.bukkit;

import com.mauro0805.forceblend.processing.ShortRegionFile;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShortRegionFileLoggingTest {
    @Test
    void truncatedRegionFilesAreRelayedAsWarnings() {
        List<LogRecord> records = new ArrayList<>();
        Logger logger = capturingLogger(records);

        OfflinePreparation.logShortRegionFile(new ShortRegionFile(Path.of("r.0.0.mca"), 4096),
                line -> OfflinePreparation.relay(line, logger));

        assertEquals(1, records.size());
        assertEquals(Level.WARNING, records.get(0).getLevel());
        assertTrue(records.get(0).getMessage().contains("r.0.0.mca is only 4096 bytes"));
    }

    @Test
    void emptyRegionFilesAreNotLoggedOneByOne() {
        List<String> lines = new ArrayList<>();

        OfflinePreparation.logShortRegionFile(new ShortRegionFile(Path.of("r.-1.-1955.mca"), 0), lines::add);

        assertEquals(List.of(), lines);
    }

    @Test
    void ordinaryWorkerLinesStayAtInfo() {
        List<LogRecord> records = new ArrayList<>();

        OfflinePreparation.relay("Analysis completed: affected=1", capturingLogger(records));

        assertEquals(1, records.size());
        assertEquals(Level.INFO, records.get(0).getLevel());
    }

    private static Logger capturingLogger(List<LogRecord> records) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { records.add(record); }
            @Override public void flush() {}
            @Override public void close() {}
        });
        return logger;
    }
}
