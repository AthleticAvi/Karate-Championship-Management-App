package com.management.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on the framework's task scheduler, which the heartbeat on a game's open streams runs on.
 *
 * <p>Nothing that holds a game's state or writes runs on it: the server never ticks a clock, and a
 * time up is derived on the next read. See {@code [no-tick]} in {@code
 * context/workflow/design/timers.md}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfiguration {}
