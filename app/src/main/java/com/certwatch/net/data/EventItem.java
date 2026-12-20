package com.certwatch.net.data;

import org.json.JSONException;
import org.json.JSONObject;

public class EventItem {
    public static final String INFO = "INFO";
    public static final String OK = "OK";
    public static final String WARN = "WARN";
    public static final String CRIT = "CRIT";

    public long time;
    public String level = INFO;
    public String site = "";
    public String message = "";

    public JSONObject toJson() throws JSONException {
        JSONObject j = new JSONObject();
        j.put("t", time); j.put("l", level); j.put("s", site); j.put("m", message);
        return j;
    }

    public static EventItem fromJson(JSONObject j) {
        EventItem e = new EventItem();
        e.time = j.optLong("t");
        e.level = j.optString("l", INFO);
        e.site = j.optString("s", "");
        e.message = j.optString("m", "");
        return e;
    }
}
