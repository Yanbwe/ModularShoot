package org.yanbwe.modularshoot.support;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Loads the shipped {@code zh_cn} and {@code en_us} language maps from the
 * test classpath so tests can assert that player-facing keys exist in both
 * languages.
 */
public final class LangFiles {

    private LangFiles() {
    }

    /** Returns the {@code zh_cn} map in file order. */
    public static Map<String, String> zh() {
        return load("zh_cn");
    }

    /** Returns the {@code en_us} map in file order. */
    public static Map<String, String> en() {
        return load("en_us");
    }

    private static Map<String, String> load(String lang) {
        String path = "assets/modularshoot/lang/" + lang + ".json";
        InputStream in = LangFiles.class.getClassLoader().getResourceAsStream(path);
        if (in == null) {
            throw new AssertionError("missing language resource: " + path);
        }
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            JsonObject object = JsonParser.parseReader(reader).getAsJsonObject();
            Map<String, String> map = new LinkedHashMap<>();
            object.entrySet().forEach(e -> map.put(e.getKey(), e.getValue().getAsString()));
            return map;
        } catch (Exception e) {
            throw new AssertionError("could not read " + path, e);
        }
    }
}

