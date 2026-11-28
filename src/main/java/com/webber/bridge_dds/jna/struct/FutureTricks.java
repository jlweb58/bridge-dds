package com.webber.bridge_dds.jna.struct;

import com.sun.jna.Structure;

import java.util.List;

/**
 * DDS {@code struct FutureTricks}: the result of solving one board.
 * <p>
 * The first {@code cards} entries describe the playable cards: {@code suit} (0=S, 1=H, 2=D, 3=C),
 * {@code rank} (2..14), {@code score} (tricks for the side to play) and {@code equals}, the lower-ranked
 * equivalent cards in DDS holding encoding (bit r set for rank r). Equivalent cards are not listed separately.
 */
public class FutureTricks extends Structure {

    public int nodes;
    public int cards;
    public int[] suit = new int[13];
    public int[] rank = new int[13];
    public int[] equals = new int[13];
    public int[] score = new int[13];

    @Override
    protected List<String> getFieldOrder() {
        return List.of("nodes", "cards", "suit", "rank", "equals", "score");
    }

    /**
     * @param ddsSuit  0=S, 1=H, 2=D, 3=C
     * @param ddsRank  2..14
     * @return the score for playing this card (directly listed or equivalent to a listed card), or -1 if
     *         the card is not among the solutions
     */
    public int scoreFor(int ddsSuit, int ddsRank) {
        int bit = 1 << ddsRank;
        for (int i = 0; i < cards; i++) {
            if (suit[i] == ddsSuit && (rank[i] == ddsRank || (equals[i] & bit) != 0)) {
                return score[i];
            }
        }
        return -1;
    }
}
