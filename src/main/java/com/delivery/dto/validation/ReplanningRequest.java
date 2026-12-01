package com.delivery.dto.validation;

/** Явный возврат отклонённого плана следующему сценарию переразмещения. */
public record ReplanningRequest(String planId, ValidationReport report) {}
