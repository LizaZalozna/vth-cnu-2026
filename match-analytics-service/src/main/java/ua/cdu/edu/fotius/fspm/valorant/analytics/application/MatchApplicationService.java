package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.http.exceptions.HttpStatusException;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.*;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.*;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;

@Singleton
public class MatchApplicationService {

    private static final Logger log = LoggerFactory.getLogger(MatchApplicationService.class);

    private final MatchRepository matchRepository;
    private final RankCalculatorClient rankClient;
    private final RosterServiceClient rosterClient;

    @Inject
    public MatchApplicationService(MatchRepository matchRepository,
                                   RankCalculatorClient rankClient,
                                   RosterServiceClient rosterClient) {
        this.matchRepository = matchRepository;
        this.rankClient = rankClient;
        this.rosterClient = rosterClient;
    }


    public Match submitMatch(String rosterId, String mapName, boolean isWin, int roundMargin,
                             UserScore score, String token) {
        checkRosterIsLocked(rosterId, token);

        var rankRes = rankClient.calculateRating(new RankCalculatorClient.RankCalculationRequest(
                isWin, roundMargin, score.kills(), score.deaths(), score.assists(),
                score.combatScore(), score.isAfk()));
        log.info("submitMatch - rank calc: deltaRR={}, tierStatus={}", rankRes.deltaRR(), rankRes.tierStatus());

        Match match = new Match(
                MatchId.generate(),
                rosterId,
                mapName,
                isWin,
                roundMargin,
                score,
                rankRes.deltaRR(),
                rankRes.tierStatus()
        );

        archiveRoster(rosterId, token);

        try {
            matchRepository.save(match);
        } catch (Exception e) {
            compensateUnarchive(rosterId, token);
            throw new HttpStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to persist match: " + e.getMessage()
            );
        }

        log.info("submitMatch - match recorded: matchId={}", match.getId().value());
        return match;
    }

    public List<MatchHistoryItem> getMatchHistory(String playerId) {
        return matchRepository.findHistoryByPlayer(playerId);
    }

    private void checkRosterIsLocked(String rosterId, String authHeader) {
        try {
            var roster = rosterClient.getRoster(rosterId, authHeader);
            if ("ARCHIVED".equals(roster.status())) {
                log.warn("POST /matches/submit - roster {} is ARCHIVED (already submitted), rejecting", rosterId);
                throw new HttpStatusException(
                        HttpStatus.CONFLICT,
                        "Match already submitted for roster " + rosterId
                );
            }
            if (!"LOCKED".equals(roster.status())) {
                log.warn("POST /matches/submit - roster {} is {} (not LOCKED), rejecting", rosterId, roster.status());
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
                        "Roster not found for roster " + rosterId
                );
            }
            throw new HttpStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Could not verify roster status for roster " + rosterId + ": " + e.getMessage()
            );
        } catch (Exception e) {
            throw new HttpStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Could not verify roster status for roster " + rosterId + ": " + e.getMessage()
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

    private void compensateUnarchive(String rosterId, String authHeader) {
        try {
            rosterClient.unarchiveRoster(rosterId, authHeader);
            log.info("submitMatch - compensated: roster {} unarchived", rosterId);
        } catch (Exception e) {
            log.warn("submitMatch - compensation failed for roster {}: {}", rosterId, e.getMessage());
        }
    }
}
