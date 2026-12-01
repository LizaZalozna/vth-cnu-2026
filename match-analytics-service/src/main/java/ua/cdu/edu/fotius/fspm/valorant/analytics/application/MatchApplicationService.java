package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.*;
//import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;

@Singleton
public class MatchApplicationService {

    private static final Logger log = LoggerFactory.getLogger(MatchController.class);

    private final MatchRepository matchRepository;
    private final RankCalculatorClient rankClient;
    private final RosterServiceClient rosterClient;

    @Inject
    public MatchController(MatchRepository matchRepository, RankCalculatorClient rankClient, RosterServiceClient rosterClient) {
        this.matchRepository = matchRepository;
        this.rankClient = rankClient;
        this.rosterClient = rosterClient;
    }

    public Match submitMatch(String rosterId, String mapName, boolean isWin, int roundMargin, UserScore score, String token) {

        checkRosterIsLocked(rosterId, authHeader);
        var rankRes = rankClient.calculateRating(new RankCalculatorClient.RankCalculationRequest(
                isWin, roundMargin, score.kills, score.deaths, score.assists, score.combatScore, score.isAfk));
        log.info("submitMatch - rank calc: deltaRR={}, tierStatus={}", rankRes.deltaRR(), rankRes.tierStatus());

        Match match = Match.record(rosterId, mapName, score, performance,
                new RatingChange(rankRes.deltaRR(), rankRes.tierStatus()));

        archiveRoster(rosterId, authHeader);

        Match match = new Match(
                UUID.randomUUID().toString(),
                rosterId,
                mapName,
                isWin,
                roundMargin,
                score,
                rankRes.deltaRR(),
                rankRes.tierStatus()
        );
        try {
          //  matchRepository.save(match);
        } catch (Exception e) {
            compensateArchive(rosterId, authHeader);
            throw new HttpStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to persist match: " + e.getMessage()
            )
        }

        log.info("submitMatch - match recorded: matchId={}", match.getId().value());
        return match;
    }

    public List<MatchHistoryUnit> getMatchHistory(PlayerId playerId) {
        //return matchRepository.findHistoryByPlayer(playerId);
    }

    private void checkRosterIsLocked(RosterId rosterId, String authHeader) {
        try {
            var roster = rosterClient.getRoster(request.rosterId(), token);
            if ("ARCHIVED".equals(roster.status())) {
                log.warn("POST /matches/submit - roster {} is ARCHIVED (already submitted), rejecting", request.rosterId());
                throw new HttpStatusException(
                        HttpStatus.CONFLICT,
                        "Match already submitted for roster " + request.rosterId()
                );
            }
            if (!"LOCKED".equals(roster.status())) {
                log.warn("POST /matches/submit - roster {} is {} (not LOCKED), rejecting", request.rosterId(), roster.status());
                throw new HttpStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Roster must be LOCKED before match submission (current status: " + roster.status() + ")"
                );
            }
        } catch (HttpStatusException e) {
            throw e;
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 404) {
                throw new HttpStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Roster not found for roster " + request.rosterId()
                );
            }
            throw new HttpStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Could not verify roster status for roster " + request.rosterId() + ": " + e.getMessage()
            );
        } catch (Exception e) {
            throw new HttpStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Could not verify roster status for roster " + request.rosterId() + ": " + e.getMessage()
            );
        }
    }

    private void archiveRoster(String rosterId, String token) {
        try {
            rosterClient.archiveRoster(rosterId, token);
            log.info("submitMatch - roster {} archived", rosterId);
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 409) {
                log.warn("submitMatch - roster {} already archived (409)", rosterId);
                throw new HttpStatusException(
                        HttpStatus.CONFLICT,
                        "Match already submitted for roster " + rosterId
                );
            }
            log.warn("Failed to archive roster " + rosterId + ": " + e.getMessage());
            throw new HttpStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Failed to archive roster " + rosterId + ": " + e.getMessage()
            );
        } catch (Exception e) {
            log.warn("Failed to archive roster " + rosterId + ": " + e.getMessage());
            throw new HttpStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Failed to archive roster " + rosterId + ": " + e.getMessage()
            );
        }
    }

    private void compensateUnarchive(RosterId rosterId, String authHeader) {
        try {
            rosterClient.unarchiveRoster(rosterId, authHeader);
            log.info("submitMatch - compensated: roster {} unarchived", rosterId);
        } catch (Exception e) {
            log.warn("submitMatch - compensation failed for roster {}: {}", rosterId, e.getMessage());
        }
    }
}
