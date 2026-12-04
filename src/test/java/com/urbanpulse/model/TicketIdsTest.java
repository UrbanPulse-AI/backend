package com.urbanpulse.model;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TicketIdsTest {

    @Test
    void idsAreReadableAndDoNotRepeat() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            String id = TicketIds.next();
            assertThat(id).matches("UP-[23456789ABCDEFGHJKMNPQRSTVWXYZ]{8}");
            seen.add(id);
        }
        assertThat(seen).hasSize(10_000);
    }

    @Test
    void normalizeAcceptsWhatCitizensTypeAndRejectsTheRest() {
        assertThat(TicketIds.normalize(" up-7k3m9qx2 ")).isEqualTo("UP-7K3M9QX2");
        assertThat(TicketIds.normalize("7K3M9QX2")).isEqualTo("UP-7K3M9QX2");
        assertThat(TicketIds.normalize("UP 7K3M9QX2")).isEqualTo("UP-7K3M9QX2");
        assertThat(TicketIds.normalize("UP-00000042")).isEqualTo("UP-00000042"); // migrated complaints
        assertThat(TicketIds.normalize("UP-1234")).isNull();
        assertThat(TicketIds.normalize("UP-OOOOOOOO")).isNull();
        assertThat(TicketIds.normalize("../../etc")).isNull();
        assertThat(TicketIds.normalize(null)).isNull();
    }
}
