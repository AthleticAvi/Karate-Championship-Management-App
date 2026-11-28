package com.management.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * What an athlete may be given, bound from {@code athletes.*} and validated at startup: a bad value
 * stops the application.
 *
 * @param weightLimitKg the heaviest weight an athlete may be given, in kilograms: more is refused.
 *     The owner's bound, stated in the API description as the maximum of {@code weightKg}
 */
@Validated
@ConfigurationProperties("athletes")
public record AthleteProperties(@NotNull @Positive BigDecimal weightLimitKg) {}
