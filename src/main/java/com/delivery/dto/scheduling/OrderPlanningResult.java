package com.delivery.dto.scheduling;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.DeliveryAssignment;

public record OrderPlanningResult(String orderId, OrderStatus status,
                                  DeliveryAssignment assignment, String reason) {
    public OrderPlanningResult {
        if (orderId == null || orderId.isBlank()
                || (status != OrderStatus.ASSIGNED && status != OrderStatus.UNPLACED)
                || (status == OrderStatus.ASSIGNED && (assignment == null || !orderId.equals(assignment.orderId())))
                || (status == OrderStatus.UNPLACED && (assignment != null || reason == null || reason.isBlank()))) {
            throw new IllegalArgumentException("Некорректный результат планирования заказа.");
        }
    }
    public static OrderPlanningResult assigned(DeliveryAssignment assignment) {
        return new OrderPlanningResult(assignment.orderId(), OrderStatus.ASSIGNED, assignment, null);
    }
    public static OrderPlanningResult unplaced(String orderId, String reason) {
        return new OrderPlanningResult(orderId, OrderStatus.UNPLACED, null, reason);
    }
}
