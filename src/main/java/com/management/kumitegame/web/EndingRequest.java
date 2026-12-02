package com.management.kumitegame.web;

import com.management.kumitegame.domain.Outcome;
import com.management.kumitegame.domain.ResultReason;
import com.management.kumitegame.domain.Side;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * The end of a game in one command: a TIME_UP on the main clock while the game is FIGHTING, the
 * result, then its approval. Each step takes the fields it takes when sent alone, and an id of its
 * own, made by the client and sent again on a retry.
 *
 * @param timeUpId the TIME_UP's id; required, though no TIME_UP is recorded unless FIGHTING
 * @param timeShownMs what the main clock's screen showed
 * @param resultId the result's id
 * @param reasonDetail such as the 10-second rule on a KIKEN
 * @param bothDisqualified keeps the fact in a medal game decided on points
 * @param approvalId the APPROVE's id
 * @param expectedVersion the game's {@code version} the ending was chosen against
 */
public record EndingRequest(
    @NotBlank @Size(max = 64) String timeUpId,
    @NotNull @PositiveOrZero Long timeShownMs,
    @NotBlank @Size(max = 64) String resultId,
    @NotNull Outcome outcome,
    @Nullable Side winner,
    @NotNull ResultReason reason,
    @Nullable @Size(max = 200) String reasonDetail,
    boolean bothDisqualified,
    @NotBlank @Size(max = 64) String approvalId,
    @Schema(
            description =
                "The game's version the screen showed. A stale one answers 409 with the game as it"
                    + " now stands")
        @NotNull
        Long expectedVersion) {}
