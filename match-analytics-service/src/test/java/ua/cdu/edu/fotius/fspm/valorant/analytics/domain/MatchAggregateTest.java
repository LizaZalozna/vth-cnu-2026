package ua.cdu.edu.fotius.fspm.valorant.analytics.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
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

    private static void assertDomainCode(String expectedCode, Executable executable) {
        DomainException ex = assertThrows(DomainException.class, executable);
        assertEquals(expectedCode, ex.getCode());
    }

    @Nested
    @DisplayName("GIVEN MatchId Value Object")
    class MatchIdTests {

        @Test
        @DisplayName("WHEN value is null THEN throws INVALID_MATCH_ID")
        void shouldRejectNullMatchId() {
            assertDomainCode("INVALID_MATCH_ID", () -> new MatchId(null));
        }

        @Test
        @DisplayName("WHEN value is empty THEN throws INVALID_MATCH_ID")
        void shouldRejectEmptyMatchId() {
            assertDomainCode("INVALID_MATCH_ID", () -> new MatchId(""));
        }

        @Test
        @DisplayName("WHEN value contains only whitespace THEN throws INVALID_MATCH_ID")
        void shouldRejectWhitespaceMatchId() {
            assertDomainCode("INVALID_MATCH_ID", () -> new MatchId(" \t\n "));
        }

        @Test
        @DisplayName("WHEN value has surrounding spaces THEN strips them")
        void shouldTrimMatchId() {
            assertEquals("abc-123", new MatchId("  abc-123 ").value());
        }

        @Test
        @DisplayName("WHEN values are equal THEN value objects are equal")
        void shouldRespectEquality() {
            assertEquals(new MatchId("abc-123"), new MatchId(" abc-123 "));
            assertEquals(new MatchId("abc-123").hashCode(), new MatchId("abc-123").hashCode());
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
        @DisplayName("WHEN playerId is null THEN throws INVALID_PLAYER_ID")
        void shouldRejectNullPlayerId() {
            assertDomainCode("INVALID_PLAYER_ID",
                    () -> new UserScore(null, 1, 0, 0, 10, false));
        }

        @Test
        @DisplayName("WHEN playerId is blank THEN throws INVALID_PLAYER_ID")
        void shouldRejectBlankPlayerId() {
            assertDomainCode("INVALID_PLAYER_ID",
                    () -> new UserScore(" ", 1, 0, 0, 10, false));
        }

        @Test
        @DisplayName("WHEN kills are negative THEN throws INVALID_USER_SCORE")
        void shouldRejectNegativeKills() {
            assertDomainCode("INVALID_USER_SCORE",
                    () -> new UserScore("p-001", -1, 0, 0, 10, false));
        }

        @Test
        @DisplayName("WHEN deaths are negative THEN throws INVALID_USER_SCORE")
        void shouldRejectNegativeDeaths() {
            assertDomainCode("INVALID_USER_SCORE",
                    () -> new UserScore("p-001", 0, -1, 0, 10, false));
        }

        @Test
        @DisplayName("WHEN assists are negative THEN throws INVALID_USER_SCORE")
        void shouldRejectNegativeAssists() {
            assertDomainCode("INVALID_USER_SCORE",
                    () -> new UserScore("p-001", 0, 0, -1, 10, false));
        }

        @Test
        @DisplayName("WHEN combatScore is negative THEN throws INVALID_USER_SCORE")
        void shouldRejectNegativeCombatScore() {
            assertDomainCode("INVALID_USER_SCORE",
                    () -> new UserScore("p-001", 0, 0, 0, -1, false));
        }

        @Test
        @DisplayName("WHEN every stat is zero THEN accepts it (lower boundary)")
        void shouldAcceptZeroStats() {
            UserScore score = new UserScore("p-001", 0, 0, 0, 0, true);

            assertEquals(0, score.kills());
            assertEquals(0, score.deaths());
            assertEquals(0, score.assists());
            assertEquals(0, score.combatScore());
            assertTrue(score.isAfk());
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
        @DisplayName("WHEN id is null THEN throws INVALID_MATCH_ID")
        void shouldRejectNullId() {
            assertDomainCode("INVALID_MATCH_ID",
                    () -> new Match(null, "r-101", "Ascent", true, 5, validScore(), 25, "PROMOTED"));
        }

        @Test
        @DisplayName("WHEN score is null THEN throws INVALID_USER_SCORE")
        void shouldRejectNullScore() {
            assertDomainCode("INVALID_USER_SCORE",
                    () -> new Match(MatchId.generate(), "r-101", "Ascent", true, 5, null, 25, "PROMOTED"));
        }

        @Test
        @DisplayName("WHEN rosterId is null THEN throws INVALID_ROSTER_ID")
        void shouldRejectNullRosterId() {
            assertDomainCode("INVALID_ROSTER_ID",
                    () -> new Match(MatchId.generate(), null, "Ascent", true, 5, validScore(), 25, "PROMOTED"));
        }

        @Test
        @DisplayName("WHEN rosterId is blank THEN throws INVALID_ROSTER_ID")
        void shouldRejectBlankRosterId() {
            assertDomainCode("INVALID_ROSTER_ID",
                    () -> new Match(MatchId.generate(), " ", "Ascent", true, 5, validScore(), 25, "PROMOTED"));
        }

        @Test
        @DisplayName("WHEN mapName is null THEN throws INVALID_MAP_NAME")
        void shouldRejectNullMapName() {
            assertDomainCode("INVALID_MAP_NAME",
                    () -> new Match(MatchId.generate(), "r-101", null, true, 5, validScore(), 25, "PROMOTED"));
        }

        @Test
        @DisplayName("WHEN mapName is blank THEN throws INVALID_MAP_NAME")
        void shouldRejectBlankMapName() {
            assertDomainCode("INVALID_MAP_NAME",
                    () -> new Match(MatchId.generate(), "r-101", "", true, 5, validScore(), 25, "PROMOTED"));
        }

        @Test
        @DisplayName("WHEN roundMargin is negative THEN throws INVALID_ROUND_MARGIN")
        void shouldRejectNegativeRoundMargin() {
            assertDomainCode("INVALID_ROUND_MARGIN",
                    () -> new Match(MatchId.generate(), "r-101", "Ascent", true, -1, validScore(), 25, "PROMOTED"));
        }

        @Test
        @DisplayName("WHEN roundMargin is zero THEN accepts it (lower boundary)")
        void shouldAcceptZeroRoundMargin() {
            Match match = new Match(MatchId.generate(), "r-101", "Ascent", true, 0, validScore(), 25, "PROMOTED");

            assertEquals(0, match.getRoundMargin());
        }

        @Test
        @DisplayName("WHEN tierStatus is null THEN throws INVALID_TIER_STATUS")
        void shouldRejectNullTierStatus() {
            assertDomainCode("INVALID_TIER_STATUS",
                    () -> new Match(MatchId.generate(), "r-101", "Ascent", true, 5, validScore(), 25, null));
        }

        @Test
        @DisplayName("WHEN tierStatus is blank THEN throws INVALID_TIER_STATUS")
        void shouldRejectBlankTierStatus() {
            assertDomainCode("INVALID_TIER_STATUS",
                    () -> new Match(MatchId.generate(), "r-101", "Ascent", true, 5, validScore(), 25, "  "));
        }

        @Test
        @DisplayName("WHEN match is a loss THEN keeps negative deltaRR (loss invariant)")
        void shouldAcceptNegativeDeltaForLoss() {
            Match match = new Match(MatchId.generate(), "r-101", "Ascent", false, 2, validScore(), -15, "DEMOTED");

            assertFalse(match.isWin());
            assertEquals(-15, match.getDeltaRR());
            assertEquals("DEMOTED", match.getTierStatus());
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
            assertEquals(validMatch().getScore(), match.getScore());
        }
    }

    @Nested
    @DisplayName("GIVEN MatchHistoryItem read model")
    class MatchHistoryItemTests {

        @Test
        @DisplayName("WHEN win is true THEN result() returns WIN")
        void shouldReportWin() {
            MatchHistoryItem item = new MatchHistoryItem("m-1", "Ascent", true, 25, "PROMOTED");

            assertEquals("WIN", item.result());
            assertEquals(25, item.deltaRR());
        }

        @Test
        @DisplayName("WHEN win is false THEN result() returns LOSS and keeps negative delta")
        void shouldReportLoss() {
            MatchHistoryItem item = new MatchHistoryItem("m-1", "Ascent", false, -15, "DEMOTED");

            assertEquals("LOSS", item.result());
            assertEquals(-15, item.deltaRR());
        }
    }
}
