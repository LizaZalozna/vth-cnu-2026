package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.*;
import java.util.List;
import java.util.Optional;

public interface MatchRepository {
    void save(Match match);
    List<MatchHistoryItem> findHistoryByPlayer(String playerId);
}
