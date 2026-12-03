package ua.cdu.edu.fotius.fspm.valorant.analytics.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryItem;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.UserScore;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Pure Domain Unit Tests: Match Aggregate & Value Objects")
class MatchAggregateTest {

    private static UserScore validScore() {
        return new UserScore("p-001", 22, 12, 5, 310, false);
    }

    private static Match validMatch() {
        return new Match(MatchId.generate(), "r-101", "Ascent", true, 5, validScore(), 25, "PROMOTED");
    }

    @Nested
    @DisplayName("GIVEN MatchId Value Object")
    class MatchIdTests {

        @Test
        @DisplayName("WHEN value is blank THEN throws INVALID_MATCH_ID")
        void shouldRejectBlankMatchId() {
            DomainException ex = assertThrows(DomainException.class, () -> new MatchId("   "));
            assertEquals("INVALID_MATCH_ID", ex.getCode());
        }

        @Test
        @DisplayName("WHEN value is null THEN throws INVALID_MATCH_ID")
        void shouldRejectNullMatchId() {
            DomainException ex = assertThrows(DomainException.class, () -> new MatchId(null));
            assertEquals("INVALID_MATCH_ID", ex.getCode());
        }

        @Test
        @DisplayName("WHEN value has surrounding spaces THEN strips them")
        void shouldTrimMatchId() {
            assertEquals("abc-123", new MatchId("  abc-123 ").value());
        }

        @Test
        @DisplayName("WHEN generate is called THEN returns a non-blank unique UUID")
        void shouldGenerateUniqueIds() {
            MatchId first = MatchId.generate();
            MatchId second = MatchId.generate();

            assertNotNull(first.value());
            assertFalse(first.value().isBlank());
            assertNotEquals(first, second);
        }
    }

    @Nested
    @DisplayName("GIVEN UserScore Value Object")
    class UserScoreTests {

        @Test
        @DisplayName("WHEN playerId is blank THEN throws INVALID_PLAYER_ID")
        void shouldRejectBlankPlayerId() {
            DomainException ex = assertThrows(DomainException.class,
                    () -> new UserScore(" ", 1, 0, 0, 10, false));
            assertEquals("INVALID_PLAYER_ID", ex.getCode());
        }

        @Test
        @DisplayName("WHEN any stat is negative THEN throws INVALID_USER_SCORE")
        void shouldRejectNegativeStats() {
            DomainException ex = assertThrows(DomainException.class,
                    () -> new UserScore("p-001", -1, 0, 0, 10, false));
            assertEquals("INVALID_USER_SCORE", ex.getCode());
        }

        @Test
        @DisplayName("WHEN stats are valid THEN exposes them unchanged")
        void shouldKeepValidStats() {
            UserScore score = new UserScore("p-001", 22, 12, 5, 310, true);

            assertEquals("p-001", score.playerId());
            assertEquals(22, score.kills());
            assertEquals(12, score.deaths());
            assertEquals(5, score.assists());
            assertEquals(310, score.combatScore());
            assertTrue(score.isAfk());
        }
    }

    @Nested
    @DisplayName("GIVEN Match Aggregate Root")
    class MatchTests {

        @Test
        @DisplayName("WHEN rosterId is blank THEN throws INVALID_ROSTER_ID")
        void shouldRejectBlankRosterId() {
            DomainException ex = assertThrows(DomainException.class,
                    () -> new Match(MatchId.generate(), " ", "Ascent", true, 5, validScore(), 25, "PROMOTED"));
            assertEquals("INVALID_ROSTER_ID", ex.getCode());
        }

        @Test
        @DisplayName("WHEN mapName is blank THEN throws INVALID_MAP_NAME")
        void shouldRejectBlankMapName() {
            DomainException ex = assertThrows(DomainException.class,
                    () -> new Match(MatchId.generate(), "r-101", "", true, 5, validScore(), 25, "PROMOTED"));
            assertEquals("INVALID_MAP_NAME", ex.getCode());
        }

        @Test
        @DisplayName("WHEN roundMargin is negative THEN throws INVALID_ROUND_MARGIN")
        void shouldRejectNegativeRoundMargin() {
            DomainException ex = assertThrows(DomainException.class,
                    () -> new Match(MatchId.generate(), "r-101", "Ascent", true, -1, validScore(), 25, "PROMOTED"));
            assertEquals("INVALID_ROUND_MARGIN", ex.getCode());
        }

        @Test
        @DisplayName("WHEN tierStatus is blank THEN throws INVALID_TIER_STATUS")
        void shouldRejectBlankTierStatus() {
            DomainException ex = assertThrows(DomainException.class,
                    () -> new Match(MatchId.generate(), "r-101", "Ascent", true, 5, validScore(), 25, "  "));
            assertEquals("INVALID_TIER_STATUS", ex.getCode());
        }

        @Test
        @DisplayName("WHEN match is created THEN trims text fields and exposes all data")
        void shouldTrimAndExposeData() {
            Match match = new Match(MatchId.generate(), "  r-101 ", " Ascent ",
                    true, 5, validScore(), 25, " PROMOTED ");

            assertEquals("r-101", match.getRosterId());
            assertEquals("Ascent", match.getMapName());
            assertEquals("PROMOTED", match.getTierStatus());
            assertTrue(match.isWin());
            assertEquals(5, match.getRoundMargin());
            assertEquals(25, match.getDeltaRR());
            assertEquals(validScore(), match.getScore());
            assertNotNull(match.getId());
        }
    }

    @Nested
    @DisplayName("GIVEN MatchHistoryItem read model")
    class MatchHistoryItemTests {

        @Test
        @DisplayName("WHEN win is true THEN result() returns WIN")
        void shouldReportWin() {
            assertEquals("WIN", new MatchHistoryItem("m-1", "Ascent", true, 25, "PROMOTED").result());
        }

        @Test
        @DisplayName("WHEN win is false THEN result() returns LOSS")
        void shouldReportLoss() {
            assertEquals("LOSS", new MatchHistoryItem("m-1", "Ascent", false, -15, "DEMOTED").result());
        }
    }
}
