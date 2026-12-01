package com.delivery.dto.input;

/** Адрес JSON-поля / Excel-ячейки и понятная диагностика входных данных. */
public record InputIssue(String location, String code, String message) {}
