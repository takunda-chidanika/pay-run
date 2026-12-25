package com.payrun.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PayRunApplication {

    public static void main(String[] args) {
        SpringApplication.run(PayRunApplication.class, args);
    }
}
