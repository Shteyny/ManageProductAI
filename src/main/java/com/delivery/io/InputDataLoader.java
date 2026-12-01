package com.delivery.io;

import com.delivery.dto.InitializationData;
import com.delivery.dto.input.InputIssue;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Выбор импорта по расширению. Полная проверка заканчивается до создания первого агента. */
public class InputDataLoader {
    public InitializationData load(Path path) throws Exception {
        if (path == null || !Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new InputValidationException(List.of(new InputIssue(String.valueOf(path), "INPUT_FILE", "Входной файл не найден или недоступен для чтения.")));
        }
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        try {
            if (name.endsWith(".json")) return new JsonImporter<>(InitializationData.class).importData(path);
            if (name.endsWith(".xlsx") || name.endsWith(".xls")) return new ExcelImporter().importData(path);
        } catch (InputValidationException exception) { throw exception; }
        catch (IOException | RuntimeException exception) {
            InputValidationException failure = new InputValidationException(List.of(new InputIssue(path.toString(), "READ_ERROR", "Не удалось прочитать файл. Проверьте формат и целостность данных.")));
            failure.initCause(exception); throw failure;
        }
        throw new InputValidationException(List.of(new InputIssue(path.toString(), "UNSUPPORTED_FORMAT", "Поддерживаются только .json, .xlsx и .xls.")));
    }
}
