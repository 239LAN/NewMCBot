package com.newmcbot.qq;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public final class Json {

    private Json() {
    }

    public static String str(JsonObject object, String key) {
        if (object == null || !object.has(key)) {
            return null;
        }
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        try {
            return element.getAsString();
        } catch (Exception e) {
            return null;
        }
    }

    public static long longValue(JsonObject object, String key, long def) {
        if (object == null || !object.has(key)) {
            return def;
        }
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return def;
        }
        try {
            return element.getAsLong();
        } catch (Exception e) {
            try {
                return Long.parseLong(element.getAsString());
            } catch (Exception ignored) {
                return def;
            }
        }
    }

    public static int intValue(JsonObject object, String key, int def) {
        return (int) longValue(object, key, def);
    }
}
