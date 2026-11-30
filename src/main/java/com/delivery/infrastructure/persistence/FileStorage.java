package com.delivery.infrastructure.persistence;

import java.nio.file.Path;

/** Базовая точка расширения для файлового хранения. */
public class FileStorage {
    public boolean exists(Path path) {
        return path != null && path.toFile().exists();
    }
}
