package com.management.kumitegame.web;

import com.management.kumitegame.domain.ScoreLevel;
import com.management.web.EveryKeyOf;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import java.util.Map;

/**
 * Every setting a game may change before it starts, in whole milliseconds. The rulebook version,
 * the pause delay limit and the panel limit are not here: they stay what configuration gave the
 * game.
 *
 * @param pointValues what each score level is worth: every level, IPPON, WAZA_ARI and YUKO
 * @param expectedVersion the game's {@code version} the change was chosen against
 */
public record SettingsRequest(
    @Positive long durationMs,
    @NotEmpty List<@NotNull @Positive Long> durationsOfferedMs,
    @NotNull @EveryKeyOf(ScoreLevel.class)
        Map<@NotNull ScoreLevel, @NotNull @Positive Integer> pointValues,
    @Positive int leadToWin,
    @Positive long finalWindowMs,
    @PositiveOrZero long lateScoreWindowMs,
    @Positive int chuiLimit,
    @Positive int roundRobinForfeitPoints,
    @NotEmpty List<@NotNull @Positive Long> addTimeStepsMs,
    @Positive long medicalTimeMs,
    @PositiveOrZero long timeShownToleranceMs,
    @Schema(
            description =
                "The game's version the screen showed. A stale one answers 409 with the game as it"
                    + " now stands")
        @NotNull
        Long expectedVersion) {}
