package com.jaycodesx.mortgage.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The clock the pricing engine reads. Which terms version, markup version and rate sheet apply
 * depends on the time of pricing, so the time comes from one injectable place and tests can
 * move it.
 *
 * <p>The clock is UTC. Every effective time in this service (a version's effectiveFrom, a rate
 * sheet's effectiveAt and expiresAt) is a UTC date-time stored without a zone, so the answer to
 * "what is in effect now" does not depend on where the JVM happens to run. A client that takes
 * a local time from a person converts it to UTC before sending it.
 */
@Configuration
public class TimeConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
