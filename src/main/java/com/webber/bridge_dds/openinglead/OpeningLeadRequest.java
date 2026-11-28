package com.webber.bridge_dds.openinglead;

import com.webber.bridge_dds.handgeneration.HandGenerationParameters;
import com.webber.bridge_dds.model.Denomination;
import com.webber.bridge_dds.model.Player;

import java.util.List;
import java.util.Map;

/**
 * Opening lead simulation request. The opening leader sits to the left of the declarer and holds {@code hand};
 * the other three hands are dealt randomly from the remaining cards, optionally subject to {@code constraints}.
 *
 * @param contract    the contract to be defended
 * @param declarer    optional, defaults to SOUTH (so the opening leader is WEST)
 * @param hand        the opening leader's 13 cards, e.g. "SA", "HT", "C2"
 * @param leads       1 to 6 distinct candidate opening leads from {@code hand}
 * @param constraints optional per-seat constraints for the leader's partner, dummy and declarer
 * @param samples     optional number of deals to simulate, defaults to 500 (capped by the server)
 * @param seed        optional random seed for reproducible results
 * @param evaluator   optional point-count evaluator used for constraints (see HandEvaluatorType); defaults to "standard"
 */
public record OpeningLeadRequest(
        Contract contract,
        Player declarer,
        List<String> hand,
        List<String> leads,
        Map<Player, HandGenerationParameters> constraints,
        Integer samples,
        Long seed,
        String evaluator
) {
    public record Contract(int level, Denomination denomination) { }
}
