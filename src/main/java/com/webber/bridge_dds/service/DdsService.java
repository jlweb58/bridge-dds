package com.webber.bridge_dds.service;

import com.webber.bridge_dds.jna.struct.AllParResults;
import com.webber.bridge_dds.jna.struct.BoardsPBN;
import com.webber.bridge_dds.jna.DDS;
import com.webber.bridge_dds.jna.struct.DDSInfo;
import com.webber.bridge_dds.jna.struct.DDTableDealsPBN;
import com.webber.bridge_dds.jna.struct.DDTablesRes;
import com.webber.bridge_dds.jna.struct.DealPBN;
import com.webber.bridge_dds.jna.struct.SolvedBoards;
import com.webber.bridge_dds.model.Card;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Semaphore;

@Service
public class DdsService {

    private final DDS dds = DDS.INSTANCE;

    /**
     * Serialize all calls into the native DDS library.
     * DDS may use OpenMP internally, but many builds are not safe for concurrent external calls.
     */
    private final Semaphore nativeGate = new Semaphore(1);


    public DdsService() {
        withNativeGate(() -> {
            System.out.println(dds.SetMaxThreads(0));
            DDSInfo info = new DDSInfo();
            info.write();
            int rc = dds.GetDDSInfo(info);
            info.read();
            System.out.println("GetDDSInfo rc=" + rc);

            System.out.println("DDS Info: " + info.toPrettyString());
        });
    }

    public DDSResult calculateFromPbn(String pbn, int mode, int[] trumpFilter) {
        if (trumpFilter == null || trumpFilter.length != DDTableDealsPBN.DDS_STRAINS) {
            trumpFilter = new int[DDTableDealsPBN.DDS_STRAINS];
        } else {
            trumpFilter = Arrays.copyOf(trumpFilter, trumpFilter.length); // defensive copy for concurrency
        }

        DDTableDealsPBN deals = new DDTableDealsPBN();
        deals.noOfTables = 1;
        putPbn80(deals.deals[0].cards, pbn);

        DDTablesRes results = new DDTablesRes();
        AllParResults pres = new AllParResults();

        deals.write();
        results.write();
        pres.write();

        final int[] finalTrumpFilter = trumpFilter;
        int ret = withNativeGate(() -> dds.CalcAllTablesPBN(deals, mode, finalTrumpFilter, results, pres));

        results.read();
        pres.read();

        return new DDSResult(ret, results, pres);
    }

    public DDSBatchResult calculateFromPbnBatch(List<String> pbns, int mode, int[] trumpFilter) {
        if (pbns == null || pbns.isEmpty()) {
            throw new IllegalArgumentException("pbns must be non-empty");
        }
        if (pbns.size() > DDTableDealsPBN.MAXNOOFTABLES) {
            throw new IllegalArgumentException("pbns size must be <= " + DDTableDealsPBN.MAXNOOFTABLES);
        }
        if (trumpFilter == null || trumpFilter.length != DDTableDealsPBN.DDS_STRAINS) {
            trumpFilter = new int[DDTableDealsPBN.DDS_STRAINS];
        } else {
            trumpFilter = Arrays.copyOf(trumpFilter, trumpFilter.length); // defensive copy for concurrency
        }

        DDTableDealsPBN deals = new DDTableDealsPBN();
        deals.noOfTables = pbns.size();

        for (int i = 0; i < pbns.size(); i++) {
            String pbn = pbns.get(i);
            putPbn80(deals.deals[i].cards, pbn);
        }

        DDTablesRes results = new DDTablesRes();
        AllParResults pres = new AllParResults();

        deals.write();
        results.write();
        pres.write();

        final int[] finalTrumpFilter = trumpFilter;
        int ret = withNativeGate(() -> dds.CalcAllTablesPBN(deals, mode, finalTrumpFilter, results, pres));

        results.read();
        pres.read();

        return new DDSBatchResult(ret, results, pres);
    }

    /**
     * Solves a batch of boards that all have the same trump suit and the same hand on lead to the first trick.
     *
     * @param boards    at most {@link BoardsPBN#MAXNOOFBOARDS} boards
     * @param trump     DDS suit encoding (0=S, 1=H, 2=D, 3=C, 4=NT)
     * @param first     DDS hand encoding (0=N, 1=E, 2=S, 3=W) of the hand leading to the first trick
     * @param solutions DDS solutions parameter; 1 returns the best score, 3 the score of every playable card
     * @return the raw DDS result; {@code solved.solvedBoard[i]} holds the scores for {@code boards.get(i)},
     *         always counted for the side that is next to play
     */
    public SolveBatchResult solveBoardsPbn(List<BoardInput> boards, int trump, int first, int solutions) {
        if (boards == null || boards.isEmpty()) {
            throw new IllegalArgumentException("boards must be non-empty");
        }
        if (boards.size() > BoardsPBN.MAXNOOFBOARDS) {
            throw new IllegalArgumentException("boards size must be <= " + BoardsPBN.MAXNOOFBOARDS);
        }

        BoardsPBN input = new BoardsPBN();
        input.noOfBoards = boards.size();
        for (int i = 0; i < boards.size(); i++) {
            BoardInput board = boards.get(i);
            DealPBN deal = input.deals[i];
            deal.trump = trump;
            deal.first = first;
            if (board.playedLead() != null) {
                deal.currentTrickSuit[0] = board.playedLead().suit().ordinal();
                deal.currentTrickRank[0] = board.playedLead().rank().ordinal() + 2;
            }
            putPbn80(deal.remainCards, board.pbn());
            input.target[i] = -1;   // find the maximum number of tricks
            input.solutions[i] = solutions;
            input.mode[i] = 1;      // always search, even if only one card can be played
        }

        SolvedBoards solved = new SolvedBoards();

        input.write();
        solved.write();

        int ret = withNativeGate(() -> dds.SolveAllBoards(input, solved));

        solved.read();

        return new SolveBatchResult(ret, solved);
    }

    /**
     * @param pbn        the cards not yet played, in PBN notation
     * @param playedLead the card already led to the first trick (and therefore missing from {@code pbn}),
     *                   or null if nothing has been played yet
     */
    public record BoardInput(String pbn, Card playedLead) {
    }

    public record SolveBatchResult(int returnCode, SolvedBoards solved) {
    }

    public record DDSBatchResult(int returnCode, DDTablesRes results, AllParResults parResults) {
    }

    /**
     * Simple DTO to return results from DDS
     */
    public record DDSResult(int returnCode, DDTablesRes results, AllParResults parResults) {
    }


    private static void putPbn80(byte[] dest80, String pbn) {
        Arrays.fill(dest80, (byte) 0); // NUL padding is safest for C strings

        int n = Math.min(pbn.length(), dest80.length - 1); // keep room for trailing '\0'
        for (int i = 0; i < n; i++) {
            char c = pbn.charAt(i);
            // ASCII-only conversion; non-ASCII characters replaced with '?'
            dest80[i] = (byte) (c <= 127 ? c : '?');
        }
        dest80[n] = 0;
    }


    private void withNativeGate(Runnable r) {
        try {
            nativeGate.acquire();
            r.run();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while waiting to call native DDS", e);
        } finally {
            nativeGate.release();
        }
    }

    private int withNativeGate(IntSupplier supplier) {
        try {
            nativeGate.acquire();
            return supplier.getAsInt();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while waiting to call native DDS", e);
        } finally {
            nativeGate.release();
        }
    }

    @FunctionalInterface
    private interface IntSupplier {
        int getAsInt();
    }
}
