package com.delivery.rental;

import com.delivery.communication.rental.RentalRequest;
import com.delivery.rental.domain.RentalCar;
import com.delivery.rental.services.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReservationTest {
    @Test void negativeSaving() {
        var before = new com.delivery.services.cost.DeliveryCostService.Cost(
                java.math.BigDecimal.TEN, java.math.BigDecimal.ZERO, 1, 0);
        var after = new com.delivery.services.cost.DeliveryCostService.Cost(
                java.math.BigDecimal.TEN, java.math.BigDecimal.ONE, 1, 1);
        assertEquals(-1, before.saving(after).intValueExact());
        assertEquals("-10.00%", before.percent(after));
    }

    @Test void calendarAndPrices() throws Exception {
        var car = new ObjectMapper().readValue(new File("data/input/rental-cars.json"), RentalCar[].class)[0];
        var calendar = new RentalReservationService(car);
        var first = new RentalRequest("a", 1, 100, 10, 2, null, null);
        var second = new RentalRequest("b", 50, 200, 10, 2, null, null);
        assertEquals(900, calendar.reserve(first).price().intValueExact());
        assertEquals(calendar.reserve(first), calendar.quote(first));
        assertNull(calendar.reserve(second));
        assertNull(calendar.quote(new RentalRequest("c", 100, 200, 10, 2, "REEFER", null)));
        assertEquals(RentalCar.Status.RENTED, calendar.status(50));
        calendar.release("a");
        assertNull(calendar.reserve(first));
        assertNotNull(calendar.reserve(second));
        assertEquals(4950, new RentalPricingService().quote(car, 25 * 3600000L).intValueExact());
    }
}
