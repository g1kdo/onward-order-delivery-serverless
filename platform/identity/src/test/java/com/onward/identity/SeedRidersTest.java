package com.onward.identity;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SeedRidersTest {

    @Test
    void readsTheRiderList() {
        assertEquals(Set.of("ama@example.com", "kofi@example.com"),
                SeedRiders.emails(Map.of("RiderEmails", List.of(" Ama@Example.com", "kofi@example.com", ""))));
        assertEquals(Set.of(), SeedRiders.emails(null));
    }

    @Test
    void refusesAnythingThatIsNotAnEmail() {
        assertThrows(IllegalArgumentException.class,
                () -> SeedRiders.emails(Map.of("RiderEmails", List.of("not-an-email"))));
        assertThrows(IllegalArgumentException.class,
                () -> SeedRiders.emails(Map.of("RiderEmails", List.of("a@b.com<script>"))));
    }

    @Test
    void findsRidersTakenOffTheList() {
        assertEquals(Set.of("old@example.com"),
                SeedRiders.removed(Set.of("old@example.com", "ama@example.com"), Set.of("ama@example.com")));
    }
}
