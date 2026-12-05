package brs.common;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** Time encoding shared by all agents: UTC, yyyy-MM-ddTHH:mm (report Sec. 4.1). */
public final class Times {

    public static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private Times() { }

    public static String fmt(LocalDateTime t) {
        return t == null ? null : FORMAT.format(t);
    }

    public static LocalDateTime parse(String s, String field) {
        try {
            return LocalDateTime.parse(s, FORMAT);
        } catch (DateTimeParseException e) {
            throw new ContentException("Field '" + field + "' is not a time (yyyy-MM-ddTHH:mm): " + s);
        }
    }

    public static LocalDateTime max(LocalDateTime a, LocalDateTime b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    /** Short form used in console messages, e.g. "11-11 06:25". */
    public static String shortFmt(LocalDateTime t) {
        return t == null ? "-" : DateTimeFormatter.ofPattern("MM-dd HH:mm").format(t);
    }
}
