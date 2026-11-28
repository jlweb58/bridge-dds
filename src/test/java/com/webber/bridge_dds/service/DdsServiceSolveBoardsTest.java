package com.webber.bridge_dds.service;

import com.webber.bridge_dds.jna.struct.FutureTricks;
import com.webber.bridge_dds.model.Card;
import com.webber.bridge_dds.model.Deal;
import com.webber.bridge_dds.model.Player;
import com.webber.bridge_dds.parser.DealParsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@TestPropertySource(locations = "classpath:test.properties")
public class DdsServiceSolveBoardsTest {

    @Autowired
    private DdsService ddsService;

    /**
     * The best opening lead (all leads solved with solutions=3) must give the defenders exactly
     * 13 minus the declarer's double dummy tricks from CalcAllTablesPBN.
     */
    @Test
    public void testBestLeadMatchesDoubleDummyTable() {
        Random rng = new Random(3);
        List<String> pbns = new ArrayList<>();
        for (int i = 0; i < 10; i++) pbns.add(randomPbn(rng));

        int[] trumpFilter = new int[5];
        DdsService.DDSBatchResult table = ddsService.calculateFromPbnBatch(pbns, 0, trumpFilter);
        assertEquals(1, table.returnCode());

        for (int strain : new int[]{4, 0}) { // NT and a suit contract
            for (Player declarer : Player.values()) {
                Player leader = Player.values()[(declarer.ordinal() + 1) % 4];
                DdsService.SolveBatchResult solved = ddsService.solveBoardsPbn(boards(pbns), strain, leader.ordinal(), 3);
                assertEquals(1, solved.returnCode());

                for (int i = 0; i < pbns.size(); i++) {
                    FutureTricks ft = solved.solved().solvedBoard[i];
                    int best = Arrays.stream(ft.score, 0, ft.cards).max().orElseThrow();
                    int declarerTricks = table.results().results[i].get(strain, declarer.ordinal());
                    assertEquals(13 - declarerTricks, best,
                            "deal " + pbns.get(i) + ", strain " + strain + ", declarer " + declarer);
                }
            }
        }
    }

    /** Every card of the leader's hand must be resolvable, either directly or as an equal of a listed card. */
    @Test
    public void testEveryCardOfLeaderHasAScore() {
        Random rng = new Random(11);
        List<String> pbns = new ArrayList<>();
        List<Deal> deals = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Deal deal = randomDeal(rng);
            deals.add(deal);
            pbns.add(DealParsers.toPbn(deal));
        }
        DdsService.SolveBatchResult solved = ddsService.solveBoardsPbn(boards(pbns), 4, Player.WEST.ordinal(), 3);
        assertEquals(1, solved.returnCode());

        for (int i = 0; i < deals.size(); i++) {
            FutureTricks ft = solved.solved().solvedBoard[i];
            for (Card c : Card.values()) {
                int score = ft.scoreFor(c.suit().ordinal(), c.rank().ordinal() + 2);
                if (deals.get(i).ownerOf(c) == Player.WEST) {
                    assertTrue(score >= 0 && score <= 13, c + " in " + pbns.get(i));
                } else {
                    assertEquals(-1, score, c + " in " + pbns.get(i));
                }
            }
        }
    }

    private static List<DdsService.BoardInput> boards(List<String> pbns) {
        return pbns.stream().map(p -> new DdsService.BoardInput(p, null)).toList();
    }

    private static String randomPbn(Random rng) {
        return DealParsers.toPbn(randomDeal(rng));
    }

    private static Deal randomDeal(Random rng) {
        List<Card> cards = new ArrayList<>(List.of(Card.values()));
        Collections.shuffle(cards, rng);
        Deal deal = new Deal();
        for (int i = 0; i < 52; i++) deal.give(Player.values()[i / 13], cards.get(i));
        return deal;
    }
}
