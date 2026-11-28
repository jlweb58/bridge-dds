package com.webber.bridge_dds.service;

import com.webber.bridge_dds.handgeneration.HandGenerationParameters;
import com.webber.bridge_dds.model.Card;
import com.webber.bridge_dds.model.Player;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Request parsing and validation shared by the sampling based analyses (single dummy, opening lead).
 * All methods throw {@link ResponseStatusException} with status 400 for invalid input.
 */
public final class DealRequestSupport {

    private DealRequestSupport() {
    }

    public static void validateConstraint(Player player, HandGenerationParameters c) {
        String field = "constraints[" + player + "]";
        if (c == null) throw badRequest(field + " must not be null");
        if (c.minPoints() != null && c.minPoints() < 0) {
            throw badRequest(field + ".minPoints must be >= 0");
        }
        if (c.minPoints() != null && c.maxPoints() != null && c.maxPoints() < c.minPoints()) {
            throw badRequest(field + ".maxPoints must be >= minPoints");
        }
        if (c.handDistribution() != null && c.handDistribution().suitLengths() != null) {
            c.handDistribution().suitLengths().forEach((suit, range) -> {
                if (range == null || range.min() < 0 || range.max() > 13 || range.min() > range.max()) {
                    throw badRequest(field + ".handDistribution[" + suit + "] must satisfy 0 <= min <= max <= 13");
                }
            });
        }
    }

    public static HandEvaluatorType parseEvaluator(String evaluator) {
        if (evaluator == null) return HandEvaluatorType.STANDARD;
        try {
            return HandEvaluatorType.fromId(evaluator);
        } catch (IllegalArgumentException ex) {
            throw badRequest(ex.getMessage());
        }
    }

    /** Parses exactly 13 distinct cards. */
    public static List<Card> parseHand(List<String> codes, String fieldName) {
        List<Card> cards = parseCards(codes, fieldName);
        if (cards.size() != 13 || EnumSet.copyOf(cards).size() != 13) {
            throw badRequest(fieldName + " must contain exactly 13 distinct cards; got " + cards.size());
        }
        return cards;
    }

    public static List<Card> parseCards(List<String> codes, String fieldName) {
        if (codes == null) {
            throw badRequest(fieldName + " is required");
        }
        List<Card> out = new ArrayList<>(codes.size());
        for (String code : codes) {
            try {
                out.add(Card.fromCode(code));
            } catch (IllegalArgumentException ex) {
                throw badRequest("Invalid card in " + fieldName + ": " + code);
            }
        }
        return out;
    }

    /** DDS hand encoding: N=0, E=1, S=2, W=3. */
    public static int ddsHandIndex(Player p) {
        return switch (p) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
        };
    }

    /** 422 response for when the constraints did not admit a single deal. */
    public static ResponseStatusException noMatchingDeals(long attempts) {
        return new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "No deals matching the constraints could be generated after " + attempts
                        + " attempts. The constraints may be too restrictive or incompatible with the known hands."
        );
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
