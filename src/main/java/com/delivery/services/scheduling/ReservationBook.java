package com.delivery.services.scheduling;

import com.delivery.communication.RequestRefusedException;
import com.delivery.domain.model.DeliveryAssignment;
import com.delivery.dto.scheduling.TimeSlot;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/** Локальный реестр ресурса. Все обращения выполняются потоком его JADE-агента. */
public class ReservationBook {
    public static final long HOLD_MILLIS = 30_000;
    private record Entry(String owner, DeliveryAssignment assignment, long expiresAt, boolean confirmed) {}
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final double capacity;
    private final LongSupplier clock;

    public ReservationBook(double capacity) {
        this(capacity, System::currentTimeMillis);
    }

    public ReservationBook(double capacity, LongSupplier clock) {
        if (!Double.isFinite(capacity) || capacity < 0) {
            throw new IllegalArgumentException("Вместимость должна быть конечной и неотрицательной.");
        }
        this.capacity = capacity;
        this.clock = clock;
    }

    private void expire() {
        long now = clock.getAsLong();
        entries.values().removeIf(entry -> !entry.confirmed() && entry.expiresAt() <= now);
    }

    public double remainingCapacity() {
        expire();
        return capacity - entries.values().stream().mapToDouble(e -> e.assignment().quantity()).sum();
    }

    public List<TimeSlot> occupied() {
        expire();
        return entries.values().stream()
                .map(e -> new TimeSlot(e.assignment().startMinute(), e.assignment().endMinute())).toList();
    }

    public List<DeliveryAssignment> assignments() {
        expire();
        return entries.values().stream().map(Entry::assignment).toList();
    }

    public void reserve(String owner, DeliveryAssignment assignment) {
        expire();
        Entry previous = entries.get(assignment.reservationId());
        if (previous != null) {
            requireOwner(owner, previous);
            if (!previous.assignment().equals(assignment)) {
                throw new RequestRefusedException("Идентификатор резервирования уже занят другим назначением.");
            }
            return;
        }
        if (assignment.quantity() > remainingCapacity()) {
            throw new RequestRefusedException("Недостаточно свободной вместимости.");
        }
        if (occupied().stream().anyMatch(slot -> assignment.startMinute() < slot.endMinute()
                && slot.startMinute() < assignment.endMinute())) {
            throw new RequestRefusedException("Интервал уже занят.");
        }
        entries.put(assignment.reservationId(), new Entry(owner, assignment,
                clock.getAsLong() + HOLD_MILLIS, false));
    }

    public void confirm(String owner, String reservationId) {
        expire();
        Entry previous = entries.get(reservationId);
        if (previous == null) {
            throw new RequestRefusedException("Предварительная бронь не найдена или истекла.");
        }
        requireOwner(owner, previous);
        entries.put(reservationId, new Entry(owner, previous.assignment(), previous.expiresAt(), true));
    }

    public void release(String owner, String reservationId) {
        expire();
        Entry previous = entries.get(reservationId);
        if (previous != null) {
            requireOwner(owner, previous);
            entries.remove(reservationId);
        }
    }

    private void requireOwner(String owner, Entry entry) {
        if (!entry.owner().equals(owner)) {
            throw new RequestRefusedException("Бронь принадлежит другому агенту.");
        }
    }
}
