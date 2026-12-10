package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryItem;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.UserScore;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("Application Service Unit Tests: MatchApplicationService orchestration")
class MatchApplicationServiceTest {

    private static final String ROSTER_ID = "r-101";
    private static final String TOKEN = "Bearer jwt-token";
    private static final String MAP = "Ascent";

    private MatchRepository matchRepository;
    private RankCalculatorClient rankClient;
    private RosterServiceClient rosterClient;
    private MatchApplicationService service;

    private final UserScore score = new UserScore("p-001", 22, 12, 5, 310, false);

    @BeforeEach
    void setUp() {
        matchRepository = Mockito.mock(MatchRepository.class);
        rankClient = Mockito.mock(RankCalculatorClient.class);
        rosterClient = Mockito.mock(RosterServiceClient.class);
        service = new MatchApplicationService(matchRepository, rankClient, rosterClient);
    }

    private void rosterIs(String status) {
        when(rosterClient.getRoster(anyString(), anyString()))
                .thenReturn(new RosterServiceClient.RosterResponse(ROSTER_ID, "p-001", MAP, status, null, null));
    }

    @Test
    @DisplayName("GIVEN LOCKED roster WHEN submitMatch THEN calculates rating, archives roster and saves match")
    void shouldSubmitMatch() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));

        Match result = service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN);

        assertNotNull(result.getId());
        assertEquals(ROSTER_ID, result.getRosterId());
        assertEquals(MAP, result.getMapName());
        assertTrue(result.isWin());
        assertEquals(5, result.getRoundMargin());
        assertEquals(score, result.getScore());
        assertEquals(25, result.getDeltaRR());
        assertEquals("PROMOTED", result.getTierStatus());

        ArgumentCaptor<RankCalculatorClient.RankCalculationRequest> rankRequest =
                ArgumentCaptor.forClass(RankCalculatorClient.RankCalculationRequest.class);
        verify(rankClient).calculateRating(rankRequest.capture());
        assertEquals(22, rankRequest.getValue().kills());
        assertEquals(12, rankRequest.getValue().deaths());
        assertEquals(5, rankRequest.getValue().assists());
        assertEquals(310, rankRequest.getValue().combatScore());
        assertFalse(rankRequest.getValue().isAfk());

        verify(rosterClient).archiveRoster(ROSTER_ID, TOKEN);
        verify(matchRepository).save(result);
    }

    @Test
    @DisplayName("GIVEN DRAFT roster WHEN submitMatch THEN throws ROSTER_NOT_LOCKED and never archives/saves")
    void shouldRejectDraftRoster() {
        rosterIs("DRAFT");

        DomainException ex = assertThrows(DomainException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals("ROSTER_NOT_LOCKED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
        verify(rosterClient, never()).archiveRoster(anyString(), anyString());
    }

    @Test
    @DisplayName("GIVEN ARCHIVED roster WHEN submitMatch THEN throws ROSTER_ALREADY_SUBMITTED")
    void shouldRejectArchivedRoster() {
        rosterIs("ARCHIVED");

        DomainException ex = assertThrows(DomainException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals("ROSTER_ALREADY_SUBMITTED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN roster service returns 404 WHEN submitMatch THEN throws ROSTER_NOT_FOUND")
    void shouldMapRosterNotFound() {
        when(rosterClient.getRoster(anyString(), anyString()))
                .thenThrow(new HttpClientResponseException("not found",
                        HttpResponse.status(HttpStatus.NOT_FOUND)));

        DomainException ex = assertThrows(DomainException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals("ROSTER_NOT_FOUND", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN roster service fails unexpectedly WHEN submitMatch THEN throws ROSTER_STATUS_UNAVAILABLE")
    void shouldFailFastWhenRosterServiceUnavailable() {
        when(rosterClient.getRoster(anyString(), anyString()))
                .thenThrow(new RuntimeException("connection refused"));

        DomainException ex = assertThrows(DomainException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals("ROSTER_STATUS_UNAVAILABLE", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN archive returns 409 WHEN submitMatch THEN throws ROSTER_ALREADY_SUBMITTED and does not save")
    void shouldRejectWhenArchiveRaceCondition() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new HttpClientResponseException("already archived",
                HttpResponse.status(HttpStatus.CONFLICT)))
                .when(rosterClient).archiveRoster(anyString(), anyString());

        DomainException ex = assertThrows(DomainException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals("ROSTER_ALREADY_SUBMITTED", ex.getCode());
        verify(matchRepository, never()).save(any());
    }

    @Test
    @DisplayName("GIVEN archive fails with 500 WHEN submitMatch THEN throws ROSTER_ARCHIVE_FAILED and does not save")
    void shouldRejectWhenArchiveFails() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new HttpClientResponseException("server error",
                HttpResponse.status(HttpStatus.INTERNAL_SERVER_ERROR)))
                .when(rosterClient).archiveRoster(anyString(), anyString());

        DomainException ex = assertThrows(DomainException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals("ROSTER_ARCHIVE_FAILED", ex.getCode());
        verify(matchRepository, never()).save(any());
    }

    @Test
    @DisplayName("GIVEN repository save fails WHEN submitMatch THEN compensates by unarchiving and throws MATCH_PERSISTENCE_FAILED")
    void shouldCompensateWhenPersistenceFails() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new RuntimeException("db down")).when(matchRepository).save(any());

        DomainException ex = assertThrows(DomainException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals("MATCH_PERSISTENCE_FAILED", ex.getCode());
        verify(rosterClient).unarchiveRoster(ROSTER_ID, TOKEN);
    }

    @Test
    @DisplayName("GIVEN compensation itself fails WHEN submitMatch THEN still throws MATCH_PERSISTENCE_FAILED (does not mask original error)")
    void shouldNotMaskErrorWhenCompensationFails() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new RuntimeException("db down")).when(matchRepository).save(any());
        doThrow(new RuntimeException("roster service down"))
                .when(rosterClient).unarchiveRoster(anyString(), anyString());

        DomainException ex = assertThrows(DomainException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals("MATCH_PERSISTENCE_FAILED", ex.getCode());
        verify(rosterClient).unarchiveRoster(ROSTER_ID, TOKEN);
    }

    @Test
    @DisplayName("GIVEN match history WHEN requested THEN delegates to repository port")
    void shouldDelegateHistoryToRepository() {
        List<MatchHistoryItem> expected = List.of(
                new MatchHistoryItem("m-1", MAP, true, 25, "PROMOTED"));
        when(matchRepository.findHistoryByPlayer(eq("p-001"))).thenReturn(expected);

        List<MatchHistoryItem> actual = service.getMatchHistory("p-001");

        assertEquals(expected, actual);
        verify(matchRepository).findHistoryByPlayer("p-001");
    }
}
