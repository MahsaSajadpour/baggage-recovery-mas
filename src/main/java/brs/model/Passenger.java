package brs.model;

import brs.common.JsonObj;

/** Passenger profile, local knowledge of the Passenger Agent (report Table 21). Never sent to other agents. */
public record Passenger(String passengerId, String name, String contact, String deliveryAddress,
                        RecoveryPreferences preferences) {

    /** Recovery preferences; maxConnections = -1 means no hard limit. */
    public record RecoveryPreferences(Priority priority, int maxConnections) {
        public boolean hasLimit() {
            return maxConnections >= 0;
        }

        @Override
        public String toString() {
            return "priority=" + priority + (hasLimit() ? ", maxConnections=" + maxConnections : "");
        }
    }

    public static Passenger fromJson(JsonObj j) {
        JsonObj p = j.obj("preferences");
        return new Passenger(j.str("passengerId"), j.str("name"), j.optStr("contact", ""),
                j.str("deliveryAddress"),
                new RecoveryPreferences(Priority.valueOf(p.str("priority")), p.optInt("maxConnections", -1)));
    }
}
