package com.delivery.services.scheduling;

import com.delivery.domain.model.Order;
import com.delivery.dto.scheduling.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PlacementRulesTest {
    private Order order() {
        Order order = new Order();
        order.setId("O"); order.setQuantity(5); order.setStoreId("S");
        return order;
    }

    @Test void findsGapConsideringBothVehicleAndWindowBookings() {
        var vehicle = new VehicleOffer("V", true, 10, List.of(new TimeSlot(540, 570)));
        var window = new WindowOffer("TW", "S", 540, 660, List.of(new TimeSlot(570, 600)));
        var candidates = PlacementRules.candidates(order(), List.of(vehicle), List.of(window), 30);
        assertEquals(1, candidates.size());
        assertEquals(600, candidates.get(0).startMinute());
        assertEquals(630, candidates.get(0).endMinute());
    }

    @Test void ignoresUnavailableSmallVehiclesWrongStoresAndTooShortWindows() {
        var good = new VehicleOffer("V", true, 10, List.of());
        var unavailable = new VehicleOffer("X", false, 10, List.of());
        var small = new VehicleOffer("Y", true, 4, List.of());
        var window = new WindowOffer("TW", "S", 540, 560, List.of());
        var wrongStore = new WindowOffer("OTHER", "OTHER", 540, 660, List.of());
        assertTrue(PlacementRules.candidates(order(), List.of(good, unavailable, small),
                List.of(window, wrongStore), 30).isEmpty());
    }

    @Test void sortsCandidatesByTimeThenVehicleAndWindowId() {
        var vehicles = List.of(new VehicleOffer("B", true, 10, List.of()), new VehicleOffer("A", true, 10, List.of()));
        var windows = List.of(new WindowOffer("late", "S", 600, 660, List.of()),
                new WindowOffer("early", "S", 540, 600, List.of()));
        var candidates = PlacementRules.candidates(order(), vehicles, windows, 30);
        assertEquals(List.of("A", "B", "A", "B"), candidates.stream().map(a -> a.vehicleId()).toList());
        assertEquals(List.of(540, 540, 600, 600), candidates.stream().map(a -> a.startMinute()).toList());
    }

    @Test void rejectsInvalidOrderAndPreservesMinutePrecision() {
        Order invalid = order(); invalid.setQuantity(0);
        assertThrows(IllegalArgumentException.class,
                () -> PlacementRules.candidates(invalid, List.of(), List.of(), 30));
        assertEquals(1440, PlacementRules.minute("24:00"));
        assertEquals(570, PlacementRules.minute("09:30"));
        assertThrows(IllegalArgumentException.class, () -> PlacementRules.minute("09:30:01"));
    }
}
