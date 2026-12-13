package com.example.student.restaurant;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.example.student.restaurant.RestaurantService.*;

class RestaurantServiceValidationTest {
    private final JdbcClient db = mock(JdbcClient.class);
    private final RestaurantService service = new RestaurantService(db);
    private static final String EMAIL = "guest@example.org";

    @ParameterizedTest
    @ValueSource(ints = {0, 101})
    void rejectsInvalidPortionCount(int quantity) {
        rejectOrder(List.of(new Item(1, quantity)));
    }

    @Test
    void rejectsEmptyCart() {
        rejectOrder(List.of());
    }

    @Test
    void rejectsOversizedCart() {
        rejectOrder(Collections.nCopies(31, new Item(1, 1)));
    }

    private void rejectOrder(List<Item> items) {
        var error = assertThrows(ResponseStatusException.class,
                () -> service.order(EMAIL, new Order(items)));
        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(db);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 361})
    void rejectsInvalidDuration(int minutes) {
        var start = OffsetDateTime.now().plusDays(1);
        var booking = new Booking(1, start, start.plusMinutes(minutes), 2);
        var error = assertThrows(ResponseStatusException.class,
                () -> service.book(EMAIL, booking));
        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(db);
    }
}
