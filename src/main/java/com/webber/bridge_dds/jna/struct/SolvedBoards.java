package com.webber.bridge_dds.jna.struct;

import com.sun.jna.Structure;

import java.util.List;

/** DDS {@code struct SolvedBoards}: output of SolveAllBoards. */
public class SolvedBoards extends Structure {

    public int noOfBoards;
    public FutureTricks[] solvedBoard = (FutureTricks[]) new FutureTricks().toArray(BoardsPBN.MAXNOOFBOARDS);

    @Override
    protected List<String> getFieldOrder() {
        return List.of("noOfBoards", "solvedBoard");
    }
}
