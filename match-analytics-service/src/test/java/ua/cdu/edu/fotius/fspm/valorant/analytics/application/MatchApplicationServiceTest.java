package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.http.exceptions.HttpStatusException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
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
    @DisplayName("GIVEN DRAFT roster WHEN submitMatch THEN rejects with 400 and never archives/saves")
    void shouldRejectDraftRoster() {
        rosterIs("DRAFT");

        HttpStatusException ex = assertThrows(HttpStatusException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        verifyNoInteractions(rankClient, matchRepository);
        verify(rosterClient, never()).archiveRoster(anyString(), anyString());
    }

    @Test
    @DisplayName("GIVEN ARCHIVED roster WHEN submitMatch THEN rejects with 409 (already submitted)")
    void shouldRejectArchivedRoster() {
        rosterIs("ARCHIVED");

        HttpStatusException ex = assertThrows(HttpStatusException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN roster service returns 404 WHEN submitMatch THEN maps to 400 Bad Request")
    void shouldMapRosterNotFoundToBadRequest() {
        when(rosterClient.getRoster(anyString(), anyString()))
                .thenThrow(new HttpClientResponseException("not found",
                        HttpResponse.status(HttpStatus.NOT_FOUND)));

        HttpStatusException ex = assertThrows(HttpStatusException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN roster service fails unexpectedly WHEN submitMatch THEN fails fast with 400")
    void shouldFailFastWhenRosterServiceUnavailable() {
        when(rosterClient.getRoster(anyString(), anyString()))
                .thenThrow(new RuntimeException("connection refused"));

        HttpStatusException ex = assertThrows(HttpStatusException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN archive returns 409 WHEN submitMatch THEN rejects with 409 and does not save")
    void shouldRejectWhenArchiveRaceCondition() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new HttpClientResponseException("already archived",
                HttpResponse.status(HttpStatus.CONFLICT)))
                .when(rosterClient).archiveRoster(anyString(), anyString());

        HttpStatusException ex = assertThrows(HttpStatusException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        verify(matchRepository, never()).save(any());
    }

    @Test
    @DisplayName("GIVEN archive fails with 500 WHEN submitMatch THEN rejects with 400 and does not save")
    void shouldRejectWhenArchiveFails() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new HttpClientResponseException("server error",
                HttpResponse.status(HttpStatus.INTERNAL_SERVER_ERROR)))
                .when(rosterClient).archiveRoster(anyString(), anyString());

        HttpStatusException ex = assertThrows(HttpStatusException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        verify(matchRepository, never()).save(any());
    }

    @Test
    @DisplayName("GIVEN repository save fails WHEN submitMatch THEN compensates by unarchiving and throws 500")
    void shouldCompensateWhenPersistenceFails() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new RuntimeException("db down")).when(matchRepository).save(any());

        HttpStatusException ex = assertThrows(HttpStatusException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, ex.getStatus());
        verify(rosterClient).unarchiveRoster(ROSTER_ID, TOKEN);
    }

    @Test
    @DisplayName("GIVEN compensation itself fails WHEN submitMatch THEN still throws 500 (does not mask original error)")
    void shouldNotMaskErrorWhenCompensationFails() {
        rosterIs("LOCKED");
        when(rankClient.calculateRating(any()))
                .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new RuntimeException("db down")).when(matchRepository).save(any());
        doThrow(new RuntimeException("roster service down"))
                .when(rosterClient).unarchiveRoster(anyString(), anyString());

        HttpStatusException ex = assertThrows(HttpStatusException.class,
                () -> service.submitMatch(ROSTER_ID, MAP, true, 5, score, TOKEN));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, ex.getStatus());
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
