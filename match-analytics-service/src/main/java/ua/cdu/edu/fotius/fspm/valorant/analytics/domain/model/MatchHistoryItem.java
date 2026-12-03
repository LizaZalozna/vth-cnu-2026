package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

public record MatchHistoryItem(
        String matchId,
        String mapName,
        boolean isWin,
        int deltaRR,
        String tierStatus
)
{
    public String result() {
        return isWin ? "WIN" : "LOSS";
    }
}