package com.sobolarent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;

/**
 * Sobola Rent API. Every direct sub-package of {@code com.sobolarent} is a Spring Modulith
 * application module: {@code platform} (shared, open) plus one module per business feature.
 */
@Modulithic(sharedModules = "platform")
@SpringBootApplication
public class SobolaRentApplication {

    public static void main(String[] args) {
        SpringApplication.run(SobolaRentApplication.class, args);
    }
}
