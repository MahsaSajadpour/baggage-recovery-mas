package brs.common;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Typed view of a JSON object, used as message content and for the data files.
 * Getters throw {@link ContentException} when a required field is missing or has the wrong type,
 * which the message interpreter turns into NOT-UNDERSTOOD (see report Sec. 5.3).
 */
public final class JsonObj {

    private final Map<String, Object> map;

    public JsonObj() {
        this(new LinkedHashMap<>());
    }

    private JsonObj(Map<String, Object> map) {
        this.map = map;
    }

    @SuppressWarnings("unchecked")
    public static JsonObj parse(String text) {
        Object v = Json.parse(text);
        if (!(v instanceof Map)) throw new ContentException("Content is not a JSON object");
        return new JsonObj((Map<String, Object>) v);
    }

    @SuppressWarnings("unchecked")
    static JsonObj wrap(Object v, String field) {
        if (v instanceof JsonObj) return (JsonObj) v;
        if (!(v instanceof Map)) throw new ContentException("Field '" + field + "' is not an object");
        return new JsonObj((Map<String, Object>) v);
    }

    /** Creates a content object whose "type" field names the ontology term. */
    public static JsonObj of(String type) {
        return new JsonObj().put("type", type);
    }

    public Map<String, Object> map() {
        return map;
    }

    // ------------------------------------------------------------- building

    public JsonObj put(String key, Object value) {
        if (value instanceof LocalDateTime) value = Times.fmt((LocalDateTime) value);
        else if (value instanceof Enum) value = ((Enum<?>) value).name();
        else if (value instanceof Integer) value = ((Integer) value).longValue();
        map.put(key, value);
        return this;
    }

    // ------------------------------------------------------------- reading

    public boolean has(String key) {
        return map.containsKey(key) && map.get(key) != null;
    }

    public String type() {
        return optStr("type", "");
    }

    public JsonObj require(String... keys) {
        for (String k : keys) {
            if (!has(k)) throw new ContentException("Missing required field '" + k + "'");
        }
        return this;
    }

    public String str(String key) {
        Object v = map.get(key);
        if (v == null) throw new ContentException("Missing required field '" + key + "'");
        if (!(v instanceof String)) throw new ContentException("Field '" + key + "' is not a string");
        String s = (String) v;
        if (s.isBlank()) throw new ContentException("Field '" + key + "' is empty");
        return s;
    }

    public String optStr(String key, String def) {
        Object v = map.get(key);
        return v instanceof String ? (String) v : def;
    }

    public int intVal(String key) {
        Object v = map.get(key);
        if (!(v instanceof Number)) throw new ContentException("Field '" + key + "' is not a number");
        return ((Number) v).intValue();
    }

    public int optInt(String key, int def) {
        Object v = map.get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    public boolean optBool(String key, boolean def) {
        Object v = map.get(key);
        return v instanceof Boolean ? (Boolean) v : def;
    }

    public LocalDateTime time(String key) {
        return Times.parse(str(key), key);
    }

    public LocalDateTime optTime(String key) {
        return has(key) ? time(key) : null;
    }

    public JsonObj obj(String key) {
        if (!has(key)) throw new ContentException("Missing required field '" + key + "'");
        return wrap(map.get(key), key);
    }

    public JsonObj optObj(String key) {
        return has(key) ? obj(key) : null;
    }

    public List<JsonObj> objList(String key) {
        Object v = map.get(key);
        if (v == null) return new ArrayList<>();
        if (!(v instanceof List)) throw new ContentException("Field '" + key + "' is not an array");
        List<JsonObj> out = new ArrayList<>();
        for (Object o : (List<?>) v) out.add(wrap(o, key));
        return out;
    }

    public List<String> strList(String key) {
        Object v = map.get(key);
        if (v == null) return new ArrayList<>();
        if (!(v instanceof List)) throw new ContentException("Field '" + key + "' is not an array");
        List<String> out = new ArrayList<>();
        for (Object o : (List<?>) v) {
            if (!(o instanceof String)) throw new ContentException("Field '" + key + "' must contain strings");
            out.add((String) o);
        }
        return out;
    }

    @Override
    public String toString() {
        return Json.write(map);
    }

    public String pretty() {
        return Json.pretty(map);
    }
}
