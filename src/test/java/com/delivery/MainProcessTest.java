package com.delivery;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

/** Отдельные JVM проверяют реальный Main и завершение системных потоков JADE. */
class MainProcessTest {
    @TempDir Path temp;
    private int run(Path input) throws Exception { return run(input, "60"); }
    private int run(Path input, String speed) throws Exception {
        Path log = temp.resolve("main.log");
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                "-Ddelivery.batch=true", "-Ddelivery.averageSpeedKmh=" + speed, "-Ddelivery.input=" + input,
                "-Ddelivery.outputDir=" + temp.resolve("reports"), "com.delivery.Main")
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        boolean exited = process.waitFor(30, TimeUnit.SECONDS);
        if (!exited) { process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS); }
        assertTrue(exited, "Main не завершился: " + Files.readString(log));
        return process.exitValue();
    }
    @Test void batchMainExportsTravelPlanAndExits() throws Exception {
        assertEquals(0, run(Path.of("data/input/demo-travel.json")));
        try (var reports = Files.list(temp.resolve("reports"))) {
            var report = reports.findFirst().orElseThrow();
            var json = new ObjectMapper().readTree(report.resolve("plan.json").toFile());
            assertEquals(2, json.get("schemaVersion").intValue());
            assertEquals(682, json.get("plan").get("results").get(1).get("assignment").get("startMinute").intValue());
        }
    }
    @Test void invalidSpeedReturnsFailureWithoutWaitingForRunTimeout() throws Exception {
        assertNotEquals(0, run(Path.of("data/input/delivery-data.json"), "0"));
        assertFalse(Files.exists(temp.resolve("reports")));
    }
    @Test void invalidInputMainReturnsFailureAndStillExits() throws Exception {
        Path invalid = temp.resolve("bad.json"); Files.writeString(invalid, "{}");
        assertNotEquals(0, run(invalid));
        assertFalse(Files.exists(temp.resolve("reports")));
    }
}
