package brs.agents.passenger;

import brs.model.Passenger.RecoveryPreferences;
import brs.model.PassengerSelection;
import brs.model.PassengerSelection.Rank;
import brs.model.RouteOption;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Decision component of the Passenger Agent (report UC-PA4, goal G3.2).
 * Options with more connections than maxConnections are not acceptable. The others are scored,
 * lower is better, with delay = minutes after the earliest acceptable arrival:
 * <pre>
 *   FASTEST            = delay + connections
 *   FEWEST_CONNECTIONS = 1000 * connections + delay
 *   BALANCED           = delay + 180 * connections
 * </pre>
 */
public final class PreferenceEvaluator {

    public boolean acceptable(RouteOption o, RecoveryPreferences prefs) {
        return !prefs.hasLimit() || o.connections() <= prefs.maxConnections();
    }

    public long score(RouteOption o, LocalDateTime earliest, RecoveryPreferences prefs) {
        long delay = Duration.between(earliest, o.arrival()).toMinutes();
        int c = o.connections();
        return switch (prefs.priority()) {
            case FASTEST -> delay + c;
            case FEWEST_CONNECTIONS -> 1000L * c + delay;
            case BALANCED -> delay + 180L * c;
        };
    }

    /** Complete ranking: acceptable options by score, then the unacceptable ones. */
    public List<Rank> rank(List<RouteOption> options, RecoveryPreferences prefs) {
        List<RouteOption> pool = options.stream().filter(o -> acceptable(o, prefs)).toList();
        if (pool.isEmpty()) pool = options;
        LocalDateTime earliest = pool.stream().map(RouteOption::arrival).min(Comparator.naturalOrder()).orElse(null);
        List<Rank> ranking = new ArrayList<>();
        for (RouteOption o : options) {
            ranking.add(new Rank(o.optionId(), earliest == null ? 0 : score(o, earliest, prefs), acceptable(o, prefs)));
        }
        ranking.sort(Comparator.comparing((Rank r) -> !r.acceptable()).thenComparingLong(Rank::score));
        return ranking;
    }

    /** The passenger's choice, or empty if no option satisfies the hard constraint. */
    public Optional<PassengerSelection> evaluate(String caseId, List<RouteOption> options, RecoveryPreferences prefs) {
        List<Rank> ranking = rank(options, prefs);
        if (ranking.isEmpty() || !ranking.get(0).acceptable()) return Optional.empty();
        Rank best = ranking.get(0);
        String rationale = "priority=" + prefs.priority() + "; best score " + best.score();
        return Optional.of(new PassengerSelection(caseId, best.optionId(), ranking, rationale));
    }
}
