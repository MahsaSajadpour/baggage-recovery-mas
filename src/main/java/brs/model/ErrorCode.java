package brs.model;

/** Error codes carried in Error contents (report Table 29). */
public enum ErrorCode {
    INVALID_REQUEST,
    DUPLICATE_CASE,
    UNKNOWN_CASE,
    BAGGAGE_NOT_FOUND,
    NO_FEASIBLE_ROUTE,
    NO_ACCEPTABLE_OPTION,
    INVALID_ROUTE,
    AGENT_UNAVAILABLE,
    TOO_MANY_REPLANS,
    UNSUPPORTED;

    public static ErrorCode parse(String s) {
        try {
            return ErrorCode.valueOf(s);
        } catch (RuntimeException e) {
            return UNSUPPORTED;
        }
    }
}
