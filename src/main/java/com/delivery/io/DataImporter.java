package com.delivery.io;

import java.nio.file.Path;

/** Контракт импорта входных данных. */
public interface DataImporter<T> {
    T importData(Path path) throws Exception;
}
