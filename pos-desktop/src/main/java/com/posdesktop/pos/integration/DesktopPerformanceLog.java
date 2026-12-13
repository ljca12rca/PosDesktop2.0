package com.posdesktop.pos.integration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.logging.FileHandler;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/** Local stage timings only: no customer identifiers, credentials or PDF URLs. */
final class DesktopPerformanceLog {
    private static final Logger LOG = createLogger();

    private DesktopPerformanceLog() { }

    static void completed(String stage, long started) {
        long milliseconds = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        LOG.info(() -> stage + " hilo=" + Thread.currentThread().threadId() + " tiempoMs=" + milliseconds);
    }

    private static Logger createLogger() {
        Logger logger = Logger.getLogger(DesktopPerformanceLog.class.getName());
        try {
            Path directory = Path.of(System.getProperty("user.home"), "posdesktop-media", "logs");
            Files.createDirectories(directory);
            FileHandler handler = new FileHandler(directory.resolve("rendimiento-%g.log").toString(), 1_000_000, 2, true);
            handler.setFormatter(new SimpleFormatter());
            logger.addHandler(handler);
            logger.setUseParentHandlers(false);
        } catch (IOException | SecurityException failure) {
            // Diagnostics must never prevent a receipt from printing.
        }
        return logger;
    }
}
