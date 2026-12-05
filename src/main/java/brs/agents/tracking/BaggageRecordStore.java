package brs.agents.tracking;

import brs.model.BaggageStatus;
import brs.model.RouteOption;
import brs.model.ScanEvent;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Data-access interface of the Baggage Tracking Agent (Phase 1 Sec. 16, report Sec. 4.1).
 * The simulated implementation can be replaced by a real airline baggage system without
 * changing the agent.
 */
public interface BaggageRecordStore {

    Optional<BaggageStatus> findStatus(String bagTag);

    List<ScanEvent> scanHistory(String bagTag);

    /**
     * Rush-tags the bag onto a recovery route (route == null: local delivery at the destination).
     *
     * @throws InvalidRouteException if the route does not start where the bag is (or will be)
     */
    BaggageStatus assignRoute(String bagTag, String caseId, RouteOption route, LocalDateTime now)
            throws InvalidRouteException;

    /** Advances the baggage handling simulation to {@code now} and returns the new scans. */
    List<BagScan> advance(LocalDateTime now);

    /** A new scan together with the bag's status after it. */
    record BagScan(String bagTag, ScanEvent scan, BaggageStatus status) { }

    class InvalidRouteException extends Exception {
        private static final long serialVersionUID = 1L;

        public InvalidRouteException(String reason) {
            super(reason);
        }
    }
}
