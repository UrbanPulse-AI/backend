package com.urbanpulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the UrbanPulse AI backend.
 *
 * Component scanning starts here and covers all com.urbanpulse.* packages:
 * api (controllers), model (entities), repository (Spring Data JPA),
 * service (business logic), and classifier (routing intent).
 */
@SpringBootApplication
public class UrbanPulseApplication {

    public static void main(String[] args) {
        SpringApplication.run(UrbanPulseApplication.class, args);
    }
}
