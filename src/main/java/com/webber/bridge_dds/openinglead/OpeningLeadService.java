package com.webber.bridge_dds.openinglead;

import com.webber.bridge_dds.handgeneration.HandGenerationParameters;
import com.webber.bridge_dds.handgeneration.HandParametersMatcher;
import com.webber.bridge_dds.jna.struct.BoardsPBN;
import com.webber.bridge_dds.jna.struct.FutureTricks;
import com.webber.bridge_dds.model.Card;
import com.webber.bridge_dds.model.Deal;
import com.webber.bridge_dds.model.Player;
import com.webber.bridge_dds.parser.DealParsers;
import com.webber.bridge_dds.service.ConstrainedDealSampler;
import com.webber.bridge_dds.service.DdsService;
import com.webber.bridge_dds.service.DealRequestSupport;
import com.webber.bridge_dds.service.HandEvaluatorFactory;
import com.webber.bridge_dds.service.HandEvaluatorType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Simulates candidate opening leads: deals the three unknown hands according to the constraints and
 * computes, double dummy, how many tricks the defenders take after each lead.
 */
@Slf4j
@Service
public class OpeningLeadService {

    static final int DEFAULT_SAMPLES = 1000;

    static final int MAX_SAMPLES = 5000;

    static final int MAX_LEADS = 6;

    /**
     * Up to this many leads, each lead is played to the first trick and solved separately (DDS solutions=1).
     * For more leads it is cheaper to let DDS score every possible lead in one search (solutions=3), which
     * costs about as much as four or five single-lead searches.
     */
    static final int MAX_LEADS_SOLVED_SEPARATELY = 4;

    /**
     * Deals sampled per batch. Fixed (independent of the number of leads) so that a seed always produces the
     * same deals; the boards of a batch are passed to DDS in chunks of at most {@link BoardsPBN#MAXNOOFBOARDS}.
     */
    private static final int DEALS_PER_BATCH = 200;

    private final DdsService ddsService;

    private final HandEvaluatorFactory handEvaluatorFactory;

    private final HandParametersMatcher handParametersMatcher;

    public OpeningLeadService(DdsService ddsService, HandEvaluatorFactory handEvaluatorFactory,
                              HandParametersMatcher handParametersMatcher) {
        this.ddsService = ddsService;
        this.handEvaluatorFactory = handEvaluatorFactory;
        this.handParametersMatcher = handParametersMatcher;
    }

    public OpeningLeadResponse simulate(OpeningLeadRequest req) {
        long start = System.currentTimeMillis();
        validate(req);

        Player declarer = req.declarer() == null ? Player.SOUTH : req.declarer();
        Player leader = leftHandOpponent(declarer);
        List<Card> hand = DealRequestSupport.parseHand(req.hand(), "hand");
        List<Card> leads = parseLeads(req.leads(), hand);
        Map<Player, HandGenerationParameters> constraints = req.constraints() == null ? Map.of() : req.constraints();
        validateConstraints(constraints, leader);
        HandEvaluatorType evaluatorType = DealRequestSupport.parseEvaluator(req.evaluator());

        int requestedSamples = Math.min(req.samples() == null ? DEFAULT_SAMPLES : req.samples(), MAX_SAMPLES);
        // the defenders defeat the contract with 13 - (level + 6) + 1 tricks
        int setTricks = 8 - req.contract().level();

        boolean solveSeparately = leads.size() <= MAX_LEADS_SOLVED_SEPARATELY;
        int batches = (requestedSamples + DEALS_PER_BATCH - 1) / DEALS_PER_BATCH;

        Map<Player, List<Card>> knownHands = Map.of(leader, hand);
        LeadContext ctx = new LeadContext(
                leads, req.contract().denomination().ddsIndex(), DealRequestSupport.ddsHandIndex(leader),
                setTricks, solveSeparately);

        long seed = req.seed() != null ? req.seed() : System.nanoTime();
        Random master = new Random(seed);
        ConstrainedDealSampler.SamplingProgress progress = new ConstrainedDealSampler.SamplingProgress();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<BatchOutcome>> futures = new ArrayList<>(batches);
            for (int b = 0; b < batches; b++) {
                int batchCount = Math.min(DEALS_PER_BATCH, requestedSamples - b * DEALS_PER_BATCH);
                long batchSeed = master.nextLong();
                futures.add(executor.submit(() -> runBatch(
                        batchCount, batchSeed, knownHands, constraints, evaluatorType, progress, ctx)));
            }

            int samples = 0;
            long attempts = 0;
            long[] trickSums = new long[leads.size()];
            int[] sets = new int[leads.size()];
            for (Future<BatchOutcome> f : futures) {
                BatchOutcome o = f.get();
                samples += o.samples();
                attempts += o.attempts();
                for (int l = 0; l < leads.size(); l++) {
                    trickSums[l] += o.trickSums()[l];
                    sets[l] += o.sets()[l];
                }
            }

            if (samples == 0) {
                throw DealRequestSupport.noMatchingDeals(attempts);
            }

            List<OpeningLeadResponse.LeadResult> results = new ArrayList<>(leads.size());
            for (int l = 0; l < leads.size(); l++) {
                results.add(new OpeningLeadResponse.LeadResult(
                        leads.get(l).toCode(),
                        round2(trickSums[l] / (double) samples),
                        round2(100.0 * sets[l] / samples)));
            }

            log.info("Opening lead simulation took {}ms: {} leads, {} of {} requested samples, {} deal attempts, seed {}",
                    System.currentTimeMillis() - start, leads.size(), samples, requestedSamples, attempts, seed);
            return new OpeningLeadResponse(req.contract(), declarer, leader, samples, results);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof ResponseStatusException rse) throw rse;
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Opening lead simulation failed", ex);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Opening lead simulation failed", ex);
        }
    }

    private BatchOutcome runBatch(
            int batchCount,
            long seed,
            Map<Player, List<Card>> knownHands,
            Map<Player, HandGenerationParameters> constraints,
            HandEvaluatorType evaluatorType,
            ConstrainedDealSampler.SamplingProgress progress,
            LeadContext ctx
    ) {
        Random rng = new Random(seed);
        ConstrainedDealSampler sampler = new ConstrainedDealSampler(
                knownHands, constraints, handParametersMatcher, handEvaluatorFactory.fromType(evaluatorType));
        List<Deal> deals = sampler.sampleBatch(rng, batchCount, progress);

        int nLeads = ctx.leads().size();
        long[] trickSums = new long[nLeads];
        int[] sets = new int[nLeads];
        if (deals.isEmpty()) {
            return new BatchOutcome(0, sampler.attempts(), trickSums, sets);
        }

        List<DdsService.BoardInput> boards = new ArrayList<>();
        for (Deal deal : deals) {
            if (ctx.solveSeparately()) {
                for (Card lead : ctx.leads()) boards.add(new DdsService.BoardInput(pbnWithout(deal, lead), lead));
            } else {
                boards.add(new DdsService.BoardInput(DealParsers.toPbn(deal), null));
            }
        }

        List<FutureTricks> solved = solve(boards, ctx);

        for (int d = 0; d < deals.size(); d++) {
            for (int l = 0; l < nLeads; l++) {
                int defenderTricks;
                if (ctx.solveSeparately()) {
                    // after the lead the declaring side is next to play, so DDS counts the declaring side's tricks
                    defenderTricks = 13 - solved.get(d * nLeads + l).score[0];
                } else {
                    Card lead = ctx.leads().get(l);
                    FutureTricks ft = solved.get(d);
                    defenderTricks = ft.scoreFor(lead.suit().ordinal(), lead.rank().ordinal() + 2);
                    if (defenderTricks < 0) {
                        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                "DDS returned no result for lead " + lead.toCode());
                    }
                }
                trickSums[l] += defenderTricks;
                if (defenderTricks >= ctx.setTricks()) sets[l]++;
            }
        }
        return new BatchOutcome(deals.size(), sampler.attempts(), trickSums, sets);
    }

    /** Solves the boards in chunks that fit into one DDS call, returning one result per board. */
    private List<FutureTricks> solve(List<DdsService.BoardInput> boards, LeadContext ctx) {
        List<FutureTricks> out = new ArrayList<>(boards.size());
        for (int from = 0; from < boards.size(); from += BoardsPBN.MAXNOOFBOARDS) {
            List<DdsService.BoardInput> chunk = boards.subList(from, Math.min(from + BoardsPBN.MAXNOOFBOARDS, boards.size()));
            DdsService.SolveBatchResult raw = ddsService.solveBoardsPbn(
                    chunk, ctx.ddsTrump(), ctx.ddsLeader(), ctx.solveSeparately() ? 1 : 3);
            if (raw.returnCode() != 1) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "DDS SolveAllBoards failed with return code " + raw.returnCode());
            }
            out.addAll(List.of(raw.solved().solvedBoard).subList(0, chunk.size()));
        }
        return out;
    }

    private static void validate(OpeningLeadRequest req) {
        if (req == null) throw badRequest("Request body is required");
        if (req.contract() == null) throw badRequest("\"contract\" is required");
        if (req.contract().denomination() == null) throw badRequest("\"contract.denomination\" is required");
        if (req.contract().level() < 1 || req.contract().level() > 7) {
            throw badRequest("\"contract.level\" must be 1..7");
        }
        if (req.samples() != null && req.samples() <= 0) throw badRequest("\"samples\" must be > 0");
    }

    private static List<Card> parseLeads(List<String> codes, List<Card> hand) {
        if (codes == null || codes.isEmpty()) throw badRequest("\"leads\" must contain at least one card");
        if (codes.size() > MAX_LEADS) throw badRequest("\"leads\" must not contain more than " + MAX_LEADS + " cards");
        List<Card> leads = DealRequestSupport.parseCards(codes, "leads");
        if (EnumSet.copyOf(leads).size() != leads.size()) throw badRequest("\"leads\" must not contain duplicates");
        for (Card lead : leads) {
            if (!hand.contains(lead)) throw badRequest("Lead " + lead.toCode() + " is not in \"hand\"");
        }
        return leads;
    }

    private static void validateConstraints(Map<Player, HandGenerationParameters> constraints, Player leader) {
        if (constraints.containsKey(leader)) {
            throw badRequest("constraints[" + leader + "] not allowed: the opening leader's hand is given in \"hand\"");
        }
        constraints.forEach(DealRequestSupport::validateConstraint);
    }

    private static Player leftHandOpponent(Player p) {
        return switch (p) {
            case NORTH -> Player.EAST;
            case EAST -> Player.SOUTH;
            case SOUTH -> Player.WEST;
            case WEST -> Player.NORTH;
        };
    }

    /** PBN of the deal with {@code playedCard} removed, as DDS expects once that card has been played. */
    private static String pbnWithout(Deal deal, Card playedCard) {
        Deal rest = new Deal();
        for (Player p : Player.values()) {
            for (Card c : Card.values()) {
                if (c != playedCard && deal.hand(p).contains(c)) rest.give(p, c);
            }
        }
        return DealParsers.toPbn(rest);
    }

    private static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private record LeadContext(List<Card> leads, int ddsTrump, int ddsLeader, int setTricks, boolean solveSeparately) { }

    private record BatchOutcome(int samples, long attempts, long[] trickSums, int[] sets) { }
}
