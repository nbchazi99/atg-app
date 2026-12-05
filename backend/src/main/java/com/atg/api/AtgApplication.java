package com.atg.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class AtgApplication {
    public static void main(String[] args) {
        SpringApplication.run(AtgApplication.class, args);
    }
}
