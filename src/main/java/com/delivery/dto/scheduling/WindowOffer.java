package com.delivery.dto.scheduling;

import java.util.List;

public record WindowOffer(String timeWindowId, String storeId, int startMinute, int endMinute,
                          List<TimeSlot> occupied) {
    public WindowOffer {
        if (timeWindowId == null || timeWindowId.isBlank() || storeId == null || storeId.isBlank()
                || startMinute < 0 || startMinute >= endMinute || endMinute > 1440) {
            throw new IllegalArgumentException("Некорректное предложение временного окна.");
        }
        occupied = List.copyOf(occupied);
    }
}
