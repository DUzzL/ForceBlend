package com.mauro0805.forceblend;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * A second JVM that treats {@code session.lock} the way Minecraft does. It uses plain JDK calls on purpose, so
 * the tests show how ForceBlend's lock and Minecraft's lock exclude each other across processes.
 */
public final class SessionLockProcess implements AutoCloseable {
    private final Process process;
    private final BufferedReader output;

    private SessionLockProcess(Process process) {
        this.process = process;
        output = process.inputReader(StandardCharsets.UTF_8);
    }

    /** Child entry point: reports whether it got the lock and keeps it until its input is closed. */
    public static void main(String[] arguments) throws IOException {
        try (FileChannel channel = FileChannel.open(
            Path.of(arguments[0]).resolve("session.lock"),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE
        )) {
            FileLock lock = channel.tryLock();
            System.out.println(lock == null ? "BUSY" : "LOCKED");
            if (lock != null) {
                while (System.in.read() != -1) {
                    // Hold the lock until the parent closes the pipe.
                }
            }
        }
    }

    /** Starts the child and returns once it has reported its result. */
    public static SessionLockProcess start(Path worldDirectory) throws IOException {
        String classes;
        try {
            classes = Path.of(SessionLockProcess.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
        } catch (Exception exception) {
            throw new IOException("Cannot locate the test classes", exception);
        }
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        ProcessBuilder builder = new ProcessBuilder(List.of(
            Path.of(System.getProperty("java.home"), "bin", executable).toString(),
            "-Xms16m", "-Xmx64m", "-cp", classes + File.pathSeparator, SessionLockProcess.class.getName(),
            worldDirectory.toString()
        )).redirectErrorStream(true);
        for (String name : List.of("_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS")) {
            builder.environment().remove(name);
        }
        return new SessionLockProcess(builder.start());
    }

    /** @return {@code LOCKED} or {@code BUSY} */
    public String result() throws IOException {
        String line = output.readLine();
        if (!"LOCKED".equals(line) && !"BUSY".equals(line)) {
            throw new IOException("Unexpected lock process output: " + line);
        }
        return line;
    }

    @Override
    public void close() throws IOException {
        try {
            process.getOutputStream().close();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("The lock process did not exit");
            }
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while stopping the lock process", exception);
        } finally {
            output.close();
        }
    }
}
