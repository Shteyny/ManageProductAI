package com.delivery.infrastructure.persistence;

import java.io.IOException;
import java.nio.file.*;
import java.util.Comparator;

/** Запись полного пакета в отдельный каталог без перезаписи прежних результатов. */
public class FileStorage {
    @FunctionalInterface
    public interface DirectoryWriter { void write(Path directory) throws IOException; }

    public boolean exists(Path path) { return path != null && Files.exists(path); }

    public Path publishReport(Path outputDirectory, DirectoryWriter writer) throws IOException {
        Path root = outputDirectory.toAbsolutePath().normalize();
        Files.createDirectories(root);
        Path staging = Files.createTempDirectory(root, ".delivery-report-");
        Path destination = root.resolve(staging.getFileName().toString().substring(1));
        try {
            writer.write(staging);
            // Без REPLACE_EXISTING: уже опубликованные каталоги не заменяются.
            return Files.move(staging, destination);
        } catch (IOException | RuntimeException exception) {
            try {
                try (var paths = Files.walk(staging)) {
                    for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                }
            } catch (IOException cleanup) { exception.addSuppressed(cleanup); }
            throw exception;
        }
    }
}
