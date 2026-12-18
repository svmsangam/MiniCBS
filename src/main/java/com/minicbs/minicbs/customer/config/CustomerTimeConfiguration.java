package com.minicbs.minicbs.customer.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class CustomerTimeConfiguration {

    @Bean
    public Clock customerClock() {
        return Clock.systemUTC();
    }
}
