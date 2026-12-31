package org.json;

import java.util.*;

public final class JSONObject {
    private static final Map<String, Map<String, Object>> snapshots = new HashMap<>();
    private final Map<String, Object> fields = new LinkedHashMap<>();
    public JSONObject() {}
    public JSONObject(String token) throws JSONException {
        if (!snapshots.containsKey(token)) throw new JSONException();
        fields.putAll(snapshots.get(token));
    }
    public Object get(String name) throws JSONException {
        if (!fields.containsKey(name)) throw new JSONException();
        return fields.get(name);
    }
    public JSONArray getJSONArray(String name) throws JSONException { return (JSONArray) get(name); }
    public JSONObject put(String name, Object value) throws JSONException { fields.put(name, value); return this; }
    @Override public String toString() {
        String token = "host-object-" + snapshots.size();
        snapshots.put(token, new LinkedHashMap<>(fields));
        return token;
    }
}
