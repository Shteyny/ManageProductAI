package com.delivery.io;

import com.delivery.dto.InitializationData;
import com.delivery.dto.input.InputIssue;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import java.nio.file.Path;
import java.util.List;

/** Строгий JSON: повторные ключи, лишние значения и неявное приведение входных типов запрещены. */
public class JsonImporter<T> implements DataImporter<T> {
    private final ObjectMapper mapper = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final Class<T> targetType;
    public JsonImporter(Class<T> targetType) { this.targetType = targetType; }

    @Override public T importData(Path path) throws Exception {
        try {
            if (targetType == InitializationData.class) {
                return targetType.cast(InputDataSchema.convert(mapper.readTree(path.toFile()), key -> key));
            }
            return mapper.readValue(path.toFile(), targetType);
        } catch (JsonProcessingException exception) {
            String position = exception.getLocation() == null ? "" : " (строка " + exception.getLocation().getLineNr()
                    + ", столбец " + exception.getLocation().getColumnNr() + ")";
            InputValidationException failure = new InputValidationException(List.of(new InputIssue(path.toString(), "JSON_SYNTAX", "Некорректный JSON" + position + ". Проверьте структуру и повторные ключи.")));
            failure.initCause(exception); throw failure;
        }
    }
}
