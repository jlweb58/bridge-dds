package com.webber.bridge_dds.jna.struct;

import com.sun.jna.Structure;

import java.util.List;

/** DDS {@code struct BoardsPBN}: input for SolveAllBoards. */
public class BoardsPBN extends Structure {

    public static final int MAXNOOFBOARDS = 200;

    public int noOfBoards;
    public DealPBN[] deals = (DealPBN[]) new DealPBN().toArray(MAXNOOFBOARDS);
    public int[] target = new int[MAXNOOFBOARDS];
    public int[] solutions = new int[MAXNOOFBOARDS];
    public int[] mode = new int[MAXNOOFBOARDS];

    @Override
    protected List<String> getFieldOrder() {
        return List.of("noOfBoards", "deals", "target", "solutions", "mode");
    }
}
