package com.delivery.dto.validation;

/** Стабильный код нарушения, затронутый заказ/ресурс и русская диагностика. */
public record ConstraintViolation(ConstraintCode code, String orderId, String resourceId, String message) {}
