package com.delivery.dto.scheduling;

/** Ключ операции предотвращает повторный сброс уже заново назначенного заказа. */
public record ResetOrderRequest(String operationId) {
    public ResetOrderRequest {
        if (operationId == null || operationId.isBlank()) throw new IllegalArgumentException("Не указан ключ сброса.");
    }
}
