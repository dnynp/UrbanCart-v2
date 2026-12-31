package com.urbancart;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class UrbanCartApplication {
    public static void main(String[] args) {
        SpringApplication.run(UrbanCartApplication.class, args);
    }
}
