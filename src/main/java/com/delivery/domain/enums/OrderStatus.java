package com.delivery.domain.enums;

/** Состояния заказа в процессе планирования. */
public enum OrderStatus {
    NEW, PLANNING, RESETTING, FAILED, ASSIGNED, UNPLACED, DELIVERED, CANCELLED
}
