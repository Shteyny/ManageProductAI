package com.delivery.io;

import com.delivery.dto.export.ReportSnapshot;
import com.delivery.infrastructure.persistence.FileStorage;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.*;

/** Публикует один согласованный пакет JSON, XLSX и пяти CSV. */
public class ReportService {
    private final FileStorage storage;
    private final ReportExporter exporter;

    public ReportService() { this(new FileStorage(), new ReportExporter()); }
    public ReportService(FileStorage storage, ReportExporter exporter) { this.storage = storage; this.exporter = exporter; }

    public Path save(ReportSnapshot snapshot, Path outputDirectory) throws IOException {
        // Снимок отделён от изменяемого плана; все форматы получают одни и те же данные.
        ObjectMapper mapper = new ObjectMapper();
        ReportSnapshot frozen = mapper.convertValue(snapshot, ReportSnapshot.class);
        return storage.publishReport(outputDirectory, directory -> {
            try (var stream = Files.newOutputStream(directory.resolve("plan.json"), StandardOpenOption.CREATE_NEW)) {
                mapper.writerWithDefaultPrettyPrinter().writeValue(stream, frozen);
            }
            exporter.exportCsv(frozen, directory);
            exporter.exportExcel(frozen, directory.resolve("delivery-plan.xlsx"));
        });
    }
}
