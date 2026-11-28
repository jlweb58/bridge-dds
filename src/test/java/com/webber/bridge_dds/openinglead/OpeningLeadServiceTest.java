package com.webber.bridge_dds.openinglead;

import com.webber.bridge_dds.handgeneration.HandDistribution;
import com.webber.bridge_dds.handgeneration.HandGenerationParameters;
import com.webber.bridge_dds.handgeneration.SuitLengthRange;
import com.webber.bridge_dds.model.Denomination;
import com.webber.bridge_dds.model.Player;
import com.webber.bridge_dds.model.Suit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@TestPropertySource(locations = "classpath:test.properties")
public class OpeningLeadServiceTest {

    // KQJ5 / T83 / 9742 / Q6
    private static final List<String> HAND = List.of(
            "SK", "SQ", "SJ", "S5", "HT", "H8", "H3", "D9", "D7", "D4", "D2", "CQ", "C6");

    private static final OpeningLeadRequest.Contract THREE_NT = new OpeningLeadRequest.Contract(3, Denomination.NOTRUMP);

    @Autowired
    private OpeningLeadService openingLeadService;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    public void testRequestJsonDeserialization() {
        String json = """
                {"contract":{"level":4,"denomination":"HEARTS"},
                 "hand":["SK","SQ"],"leads":["SK"],
                 "constraints":{"SOUTH":{"minPoints":12,"maxPoints":14,
                                         "handDistribution":{"suitLengths":{"HEARTS":{"min":6,"max":7}}}}}}
                """;
        OpeningLeadRequest request = jsonMapper.readValue(json, OpeningLeadRequest.class);
        assertEquals(new OpeningLeadRequest.Contract(4, Denomination.HEARTS), request.contract());
        assertNull(request.declarer());
        assertNull(request.samples());
        assertEquals(new SuitLengthRange(6, 7),
                request.constraints().get(Player.SOUTH).handDistribution().suitLengths().get(Suit.HEARTS));
    }

    @Test
    public void testDefaults() {
        OpeningLeadResponse response = openingLeadService.simulate(
                new OpeningLeadRequest(THREE_NT, null, HAND, List.of("SK"), null, null, 1L, null));

        assertEquals(THREE_NT, response.contract());
        assertEquals(Player.SOUTH, response.declarer());
        assertEquals(Player.WEST, response.leader());
        assertEquals(OpeningLeadService.DEFAULT_SAMPLES, response.samples());
        assertEquals(1, response.leads().size());
    }

    @Test
    public void testResultsPerLeadInRequestOrder() {
        OpeningLeadResponse response = openingLeadService.simulate(
                new OpeningLeadRequest(THREE_NT, Player.NORTH, HAND, List.of("D2", "SK"), null, 60, 2L, null));

        assertEquals(Player.EAST, response.leader());
        assertEquals(60, response.samples());
        assertEquals(List.of("D2", "SK"), response.leads().stream().map(OpeningLeadResponse.LeadResult::card).toList());
        for (OpeningLeadResponse.LeadResult r : response.leads()) {
            assertTrue(r.averageTricks() >= 0 && r.averageTricks() <= 13, r.toString());
            assertTrue(r.setPercentage() >= 0 && r.setPercentage() <= 100, r.toString());
            assertEquals(r.averageTricks(), Math.round(r.averageTricks() * 100) / 100.0);
            assertEquals(r.setPercentage(), Math.round(r.setPercentage() * 100) / 100.0);
        }
    }

    /**
     * Up to four leads are solved one by one, more leads in one DDS search for all cards. With the same seed
     * both must give the same result. SK and SQ are equivalent (KQJ), so they must give the same result too.
     */
    @Test
    public void testSolveModesAgree() {
        Map<Player, HandGenerationParameters> constraints = Map.of(
                Player.SOUTH, new HandGenerationParameters(15, 17, null, null, null));

        OpeningLeadResponse separately = openingLeadService.simulate(new OpeningLeadRequest(
                new OpeningLeadRequest.Contract(4, Denomination.HEARTS), null, HAND,
                List.of("SK", "D2"), constraints, 60, 5L, null));
        OpeningLeadResponse allLeads = openingLeadService.simulate(new OpeningLeadRequest(
                new OpeningLeadRequest.Contract(4, Denomination.HEARTS), null, HAND,
                List.of("HT", "SK", "C6", "D2", "SQ"), constraints, 60, 5L, null));

        assertEquals(separately.leads().get(0), allLeads.leads().get(1));
        assertEquals(separately.leads().get(1), allLeads.leads().get(3));

        OpeningLeadResponse.LeadResult sk = allLeads.leads().get(1);
        OpeningLeadResponse.LeadResult sq = allLeads.leads().get(4);
        assertEquals(sk.averageTricks(), sq.averageTricks());
        assertEquals(sk.setPercentage(), sq.setPercentage());
    }

    @Test
    public void testImpossibleConstraintsAreRejected() {
        // West holds 4 spades, so East cannot hold 10+
        EnumMap<Suit, SuitLengthRange> shape = new EnumMap<>(Suit.class);
        shape.put(Suit.SPADES, new SuitLengthRange(10, 13));
        Map<Player, HandGenerationParameters> constraints =
                Map.of(Player.EAST, new HandGenerationParameters(null, null, new HandDistribution(shape), null, null));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> openingLeadService.simulate(
                new OpeningLeadRequest(THREE_NT, null, HAND, List.of("SK"), constraints, 20, 1L, null)));
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getStatusCode());
    }

    @Test
    public void testInvalidRequestsAreRejected() {
        assertBadRequest(new OpeningLeadRequest(THREE_NT, null, HAND, List.of("SA"), null, 20, 1L, null));
        assertBadRequest(new OpeningLeadRequest(THREE_NT, null, HAND, List.of("SK", "SK"), null, 20, 1L, null));
        assertBadRequest(new OpeningLeadRequest(THREE_NT, null, HAND, List.of(), null, 20, 1L, null));
        assertBadRequest(new OpeningLeadRequest(THREE_NT, null, HAND,
                List.of("SK", "SQ", "SJ", "S5", "HT", "H8", "H3"), null, 20, 1L, null));
        assertBadRequest(new OpeningLeadRequest(THREE_NT, null, HAND.subList(0, 12), List.of("SK"), null, 20, 1L, null));
        assertBadRequest(new OpeningLeadRequest(new OpeningLeadRequest.Contract(8, Denomination.NOTRUMP),
                null, HAND, List.of("SK"), null, 20, 1L, null));
        assertBadRequest(new OpeningLeadRequest(null, null, HAND, List.of("SK"), null, 20, 1L, null));
        assertBadRequest(new OpeningLeadRequest(THREE_NT, null, HAND, List.of("SK"), null, 0, 1L, null));
        assertBadRequest(new OpeningLeadRequest(THREE_NT, null, HAND, List.of("SK"),
                Map.of(Player.WEST, new HandGenerationParameters(10, 12, null, null, null)), 20, 1L, null));
    }

    private void assertBadRequest(OpeningLeadRequest request) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> openingLeadService.simulate(request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode(), ex.getReason());
    }
}
