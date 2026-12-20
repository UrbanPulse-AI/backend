package com.urbanpulse.events;

import com.urbanpulse.api.ComplaintRequest;
import com.urbanpulse.model.Category;
import com.urbanpulse.service.ComplaintService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** The default: streaming off, so nothing is written to the outbox and no relay exists. */
@SpringBootTest
@ActiveProfiles("test")
class OutboxDisabledTest {

    @Autowired
    private ComplaintService service;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private ApplicationContext context;

    @Test
    void nothingIsRecordedWhenStreamingIsOff() {
        ComplaintRequest r = new ComplaintRequest();
        r.setDescription("Garbage pile near the bus stand");
        r.setCategory(Category.GARBAGE);
        r.setLatitude(30.35);
        r.setLongitude(76.36);
        service.create(r);

        assertThat(outbox.count()).isZero();
        assertThat(context.getBeansOfType(OutboxRelay.class)).isEmpty();
    }
}
