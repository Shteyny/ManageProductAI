package com.delivery.io;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;

/** Импорт данных из JSON в указанный тип. */
public class JsonImporter<T> implements DataImporter<T> {
    private final ObjectMapper mapper = new ObjectMapper();
    private final Class<T> targetType;

    public JsonImporter(Class<T> targetType) { this.targetType = targetType; }

    @Override
    public T importData(Path path) throws Exception {
        return mapper.readValue(path.toFile(), targetType);
    }
}
