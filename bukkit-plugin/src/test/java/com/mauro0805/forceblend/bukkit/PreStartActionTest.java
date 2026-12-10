package com.mauro0805.forceblend.bukkit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PreStartActionTest {
    @TempDir Path game;

    private int run(ByteArrayOutputStream errors, String settings, String... extra) throws IOException {
        Path file = game.resolve(PreStartSettings.FILE_NAME);
        Files.writeString(file, settings);
        String[] base = {"--settings", file.toString(), "--world-container", game.toString(), "--world", "world",
                "--minecraft-version", "1.18.2"};
        String[] args = new String[base.length + extra.length];
        System.arraycopy(base, 0, args, 0, base.length);
        System.arraycopy(extra, 0, args, base.length, extra.length);
        try (PrintStream output = new PrintStream(new ByteArrayOutputStream());
             PrintStream error = new PrintStream(errors, true, StandardCharsets.UTF_8)) {
            return ForceBlendPreStart.execute(args, output, error);
        }
    }

    @Test
    void anExplicitPrepareDoesNotReportSuccessWhenTheSettingsDisablePreparation() throws IOException {
        ByteArrayOutputStream errors = new ByteArrayOutputStream();

        assertEquals(1, run(errors, "accept-world-preparation=true\npreparation-enabled=false\n", "--action", "prepare"));
        assertTrue(errors.toString(StandardCharsets.UTF_8).contains("preparation-enabled=false"));
        assertFalse(Files.exists(game.resolve("backups")));
    }

    @Test
    void disablingPreparationInTheSettingsStillSkipsWithoutAnError() throws IOException {
        ByteArrayOutputStream errors = new ByteArrayOutputStream();

        assertEquals(0, run(errors, "accept-world-preparation=true\npreparation-enabled=false\n"));
        assertEquals(0, run(errors, "accept-world-preparation=true\npreparation-enabled=false\n", "--action", "unchanged"));
        assertEquals(0, run(errors, "accept-world-preparation=true\nautomatic-processing=false\n", "--action", "prepare"));
        assertEquals("", errors.toString(StandardCharsets.UTF_8));
    }
}
