package com.delivery.services.scheduling;

import com.delivery.communication.RequestRefusedException;
import com.delivery.domain.model.DeliveryAssignment;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class ReservationBookTest {
    private DeliveryAssignment assignment(String key, int quantity, int start, int end) {
        return new DeliveryAssignment(key, key, "S", "V", "TW", quantity, start, end);
    }

    @Test void capacityIsSharedByAllStopsOfOneLoadedTrip() {
        ReservationBook book = new ReservationBook(10);
        book.reserve("owner1", assignment("a", 6, 540, 570));
        assertThrows(RequestRefusedException.class, () -> book.reserve("owner2", assignment("b", 5, 600, 630)));
        book.reserve("owner2", assignment("b", 4, 570, 600));
        assertEquals(0, book.remainingCapacity());
    }

    @Test void preventsOverlapsButAllowsTouchingIntervals() {
        ReservationBook book = new ReservationBook(100);
        book.reserve("owner1", assignment("a", 1, 540, 570));
        assertThrows(RequestRefusedException.class, () -> book.reserve("owner2", assignment("b", 1, 569, 600)));
        book.reserve("owner2", assignment("b", 1, 570, 600));
        assertEquals(2, book.occupied().size());
    }

    @Test void abandonedHoldExpiresWhileConfirmedReservationSurvives() {
        AtomicLong now = new AtomicLong(100);
        ReservationBook book = new ReservationBook(10, now::get);
        book.reserve("owner1", assignment("a", 4, 540, 570));
        book.reserve("owner2", assignment("b", 3, 570, 600));
        book.confirm("owner2", "b");
        now.addAndGet(ReservationBook.HOLD_MILLIS);
        assertEquals(7, book.remainingCapacity());
        assertEquals(1, book.occupied().size());
        assertThrows(RequestRefusedException.class, () -> book.confirm("owner1", "a"));
        book.release("owner2", "b");
        assertEquals(10, book.remainingCapacity());
    }

    @Test void retriesAreIdempotentAndOtherOwnersCannotAlterReservations() {
        ReservationBook book = new ReservationBook(10);
        DeliveryAssignment assignment = assignment("a", 5, 540, 570);
        book.reserve("owner", assignment);
        book.reserve("owner", assignment);
        book.confirm("owner", "a");
        book.confirm("owner", "a");
        assertEquals(5, book.remainingCapacity());
        assertThrows(RequestRefusedException.class, () -> book.release("intruder", "a"));
        assertThrows(RequestRefusedException.class, () -> book.confirm("intruder", "a"));
        assertThrows(RequestRefusedException.class, () -> book.reserve("owner", assignment("a", 6, 540, 570)));
        book.release("owner", "a");
        book.release("owner", "a");
        assertEquals(10, book.remainingCapacity());
    }
}
