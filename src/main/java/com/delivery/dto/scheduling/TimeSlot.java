package com.delivery.dto.scheduling;

public record TimeSlot(int startMinute, int endMinute) {
    public TimeSlot {
        if (startMinute < 0 || endMinute > 1440 || startMinute >= endMinute) {
            throw new IllegalArgumentException("Некорректный временной интервал.");
        }
    }
}
