package brs.agents.routing;

import brs.model.Flight;
import brs.model.RouteLeg;
import brs.model.RouteOption;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Processing component of the Routing Agent (report UC-RT1): depth-first search over the
 * flight schedule for feasible recovery routes.
 * <ul>
 *   <li>first departure &ge; availableFrom + 45 min (minimum handling) and within 36 h,</li>
 *   <li>each connection &ge; 60 min, no station visited twice, at most maxConnections + 1 legs,</li>
 *   <li>excluded flights and flights known to be cancelled at {@code now} are skipped.</li>
 * </ul>
 * Results are sorted by arrival, then connections, then departure, cut to maxOptions and tagged.
 */
public final class RouteFinder {

    public static final int MIN_HANDLING_MINUTES = 45;
    public static final int MIN_CONNECTION_MINUTES = 60;
    public static final int SEARCH_WINDOW_HOURS = 36;

    public static final String EARLIEST_ARRIVAL = "EARLIEST_ARRIVAL";
    public static final String FEWEST_CONNECTIONS = "FEWEST_CONNECTIONS";
    public static final String SHORTEST_TRAVEL = "SHORTEST_TRAVEL";

    private final FlightScheduleStore store;

    public RouteFinder(FlightScheduleStore store) {
        this.store = store;
    }

    public List<RouteOption> find(String origin, String destination, LocalDateTime availableFrom, LocalDateTime now,
                                  Set<String> excluded, int maxConnections, int maxOptions) {
        List<Flight> usable = new ArrayList<>();
        for (Flight f : store.allFlights()) {
            if (excluded.contains(f.flightNo()) || f.isCancelledAt(now)) continue;
            usable.add(f);
        }
        LocalDateTime earliest = availableFrom.plusMinutes(MIN_HANDLING_MINUTES);
        LocalDateTime latest = availableFrom.plusHours(SEARCH_WINDOW_HOURS);
        List<List<RouteLeg>> found = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        visited.add(origin);
        dfs(origin, destination, earliest, latest, usable, maxConnections + 1, new ArrayList<>(), visited, found);

        List<RouteOption> options = new ArrayList<>();
        for (List<RouteLeg> legs : found) options.add(new RouteOption("tmp", legs, List.of()));
        options.sort(Comparator.comparing(RouteOption::arrival)
                .thenComparingInt(RouteOption::connections)
                .thenComparing(RouteOption::departure));
        if (options.size() > maxOptions) options = new ArrayList<>(options.subList(0, maxOptions));
        return annotate(options);
    }

    private void dfs(String at, String destination, LocalDateTime notBefore, LocalDateTime latestFirstDeparture,
                     List<Flight> flights, int maxLegs, List<RouteLeg> path, Set<String> visited,
                     List<List<RouteLeg>> out) {
        if (path.size() >= maxLegs) return;
        for (Flight f : flights) {
            if (!f.origin().equals(at)) continue;
            if (f.departure().isBefore(notBefore)) continue;
            if (path.isEmpty() && f.departure().isAfter(latestFirstDeparture)) continue;
            if (visited.contains(f.destination())) continue;
            RouteLeg leg = f.toLeg();
            path.add(leg);
            if (f.destination().equals(destination)) {
                out.add(new ArrayList<>(path));
            } else {
                visited.add(f.destination());
                dfs(f.destination(), destination, f.arrival().plusMinutes(MIN_CONNECTION_MINUTES),
                        latestFirstDeparture, flights, maxLegs, path, visited, out);
                visited.remove(f.destination());
            }
            path.remove(path.size() - 1);
        }
    }

    /** Numbers the options OPT-1.. and tags the best ones on each criterion. */
    static List<RouteOption> annotate(List<RouteOption> options) {
        if (options.isEmpty()) return options;
        LocalDateTime bestArrival = options.stream().map(RouteOption::arrival).min(Comparator.naturalOrder()).get();
        int fewest = options.stream().mapToInt(RouteOption::connections).min().getAsInt();
        long shortest = options.stream().mapToLong(RouteOption::travelMinutes).min().getAsLong();
        List<RouteOption> out = new ArrayList<>();
        int i = 1;
        for (RouteOption o : options) {
            List<String> tags = new ArrayList<>();
            if (o.arrival().equals(bestArrival)) tags.add(EARLIEST_ARRIVAL);
            if (o.connections() == fewest) tags.add(FEWEST_CONNECTIONS);
            if (o.travelMinutes() == shortest) tags.add(SHORTEST_TRAVEL);
            out.add(new RouteOption("OPT-" + i++, o.legs(), tags));
        }
        return out;
    }

    static long minutes(LocalDateTime a, LocalDateTime b) {
        return Duration.between(a, b).toMinutes();
    }
}
