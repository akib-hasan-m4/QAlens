package com.qalens.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Background jobs for the web server only: a scheduler thread would keep the command-line profiles from exiting. */
@Configuration
@ConditionalOnWebApplication
@EnableScheduling
public class SchedulingConfig {
}
