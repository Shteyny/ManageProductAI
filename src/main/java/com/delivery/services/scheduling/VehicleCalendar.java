package com.delivery.services.scheduling;

import java.time.LocalTime;
import java.util.TreeMap;

/** Занятость одной машины в течение дня. Соседние интервалы могут иметь общую границу. */
public final class VehicleCalendar {
    private final TreeMap<LocalTime, LocalTime> intervals = new TreeMap<>();

    public boolean isFree(LocalTime start, LocalTime end) {
        var previous = intervals.lowerEntry(end);
        return start.isBefore(end) && (previous == null || !previous.getValue().isAfter(start));
    }

    public boolean reserve(LocalTime start, LocalTime end) {
        if (!isFree(start, end)) return false;
        intervals.put(start, end);
        return true;
    }
}
