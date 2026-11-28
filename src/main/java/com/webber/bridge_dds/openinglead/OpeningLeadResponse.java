package com.webber.bridge_dds.openinglead;

import com.webber.bridge_dds.model.Player;

import java.util.List;

/**
 * @param contract the contract that was analysed
 * @param declarer the declarer
 * @param leader   the opening leader (declarer's left-hand opponent)
 * @param samples  number of deals actually simulated
 * @param leads    one result per requested lead, in request order
 */
public record OpeningLeadResponse(
        OpeningLeadRequest.Contract contract,
        Player declarer,
        Player leader,
        int samples,
        List<LeadResult> leads
) {
    /**
     * @param card          the lead, e.g. "SK"
     * @param averageTricks average number of tricks taken by the defenders, rounded to 2 decimals
     * @param setPercentage percentage (0..100) of deals on which the contract is defeated, rounded to 2 decimals
     */
    public record LeadResult(String card, double averageTricks, double setPercentage) { }
}
