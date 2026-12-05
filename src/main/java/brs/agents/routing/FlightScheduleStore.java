package brs.agents.routing;

import brs.model.Flight;

import java.util.List;
import java.util.Optional;

/** Data-access interface of the Routing Agent (Phase 1 Sec. 16, report Sec. 4.1). */
public interface FlightScheduleStore {

    List<Flight> allFlights();

    Optional<Flight> flight(String flightNo);
}
