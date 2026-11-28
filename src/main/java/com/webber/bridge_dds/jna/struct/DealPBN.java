package com.webber.bridge_dds.jna.struct;

import com.sun.jna.Structure;

import java.util.List;

/**
 * DDS {@code struct DealPBN}: a (possibly partly played) deal to be solved by SolveBoardPBN / SolveAllBoards.
 * <p>
 * {@code trump} uses the DDS suit encoding (0=S, 1=H, 2=D, 3=C, 4=NT), {@code first} the DDS hand encoding
 * (0=N, 1=E, 2=S, 3=W) and is the hand leading to the current trick. The current trick arrays hold the
 * cards already played to the trick (rank 2..14, 0 for none).
 */
public class DealPBN extends Structure {

    public static final int REMAIN_CARDS_LEN = 80;

    public int trump;
    public int first;
    public int[] currentTrickSuit = new int[3];
    public int[] currentTrickRank = new int[3];
    public byte[] remainCards = new byte[REMAIN_CARDS_LEN];

    @Override
    protected List<String> getFieldOrder() {
        return List.of("trump", "first", "currentTrickSuit", "currentTrickRank", "remainCards");
    }
}
