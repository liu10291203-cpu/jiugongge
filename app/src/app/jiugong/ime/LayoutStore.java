package app.jiugong.ime;

import android.content.SharedPreferences;
import org.json.*;
import java.util.*;
import static app.jiugong.ime.LayoutGrid.*;

final class LayoutStore {
    private static final int VERSION = 1;

    static KeyLayout read(SharedPreferences settings) {
        KeyLayout result = null;
        for (String id : Arrays.asList(ZH, EN, NUM, SYM)) {
            try {
                String raw = settings.getString(InputSettings.LAYOUT + id, null);
                if (raw == null || raw.length() > 16384) continue;
                if (result == null) result = new KeyLayout();
                restore(result, id, new JSONObject(raw));
            } catch (JSONException | RuntimeException invalid) {
                if (result != null) result.reset(id);
            }
        }
        if (result != null) result.repair();
        return result;
    }

    private static void restore(KeyLayout result, String id, JSONObject object) throws JSONException {
        if (!Integer.valueOf(VERSION).equals(object.get("version")) || !id.equals(object.get("pageId"))) return;
        JSONArray data = object.getJSONArray("keys");
        if (data.length() != defaults(id).length) return;
        String[] keys = new String[data.length()];
        for (int cell = 0; cell < keys.length; cell++) keys[cell] = (String) data.get(cell);
        JSONArray groups = object.getJSONArray("groups");
        List<List<Integer>> merged = new ArrayList<>();
        for (int index = 0; index < groups.length(); index++) {
            JSONArray members = groups.getJSONArray(index);
            List<Integer> cells = new ArrayList<>();
            for (int member = 0; member < members.length(); member++) cells.add((Integer) members.get(member));
            merged.add(cells);
        }
        result.restore(id, (String) object.get("signature"), keys, merged);
    }

    static boolean save(SharedPreferences settings, KeyLayout layout) {
        if (!layout.check().hard.isEmpty()) return false;
        SharedPreferences.Editor editor = settings.edit();
        try {
            for (String id : IDS) {
                KeyLayout.Page page = layout.custom(id);
                String name = InputSettings.LAYOUT + id;
                if (page == null) editor.remove(name);
                else {
                    JSONArray groups = new JSONArray();
                    for (List<Integer> group : page.groups) groups.put(new JSONArray(group));
                    JSONObject object = new JSONObject().put("version", VERSION).put("pageId", id)
                            .put("signature", signature(id)).put("keys", new JSONArray(Arrays.asList(page.keys)))
                            .put("groups", groups).put("orientationOverrides", new JSONObject());
                    editor.putString(name, object.toString());
                }
            }
        } catch (JSONException invalid) { return false; }
        editor.apply();
        return true;
    }
}
