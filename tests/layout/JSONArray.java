package org.json;

import java.util.*;

public final class JSONArray {
    private final List<Object> values = new ArrayList<>();
    public JSONArray() {}
    public JSONArray(Collection<?> source) { values.addAll(source); }
    public int length() { return values.size(); }
    public Object get(int index) { return values.get(index); }
    public JSONArray getJSONArray(int index) { return (JSONArray) get(index); }
    public JSONArray put(Object value) { values.add(value); return this; }
}
