package io.github.likehimmel.rotationbubble;

import android.content.SharedPreferences;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import android.util.MalformedJsonException;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class SettingsBackup {
    private static final String FORMAT = "io.github.likehimmel.rotationbubble.settings";
    private static final int VERSION = 1;
    private static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_PACKAGE_NAME_LENGTH = 255;
    private static final Pattern PACKAGE_NAME =
            Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)*");
    private static final Map<String, Predicate<Object>> RULES = createRules();

    private SettingsBackup() {}

    static void write(Map<String, ?> snapshot, OutputStream output) throws IOException {
        JsonWriter writer = new JsonWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        writer.setIndent("  ");
        writer.beginObject();
        writer.name("format").value(FORMAT);
        writer.name("version").value(VERSION);
        writer.name("settings").beginObject();
        for (Map.Entry<String, ?> entry : new TreeMap<>(snapshot).entrySet()) {
            Predicate<Object> rule = ruleFor(entry.getKey());
            if (rule == null || !rule.test(entry.getValue())) continue;
            writer.name(entry.getKey());
            Object value = entry.getValue();
            if (value instanceof Boolean) writer.value((Boolean) value);
            else if (value instanceof Integer) writer.value((Integer) value);
            else writer.value((String) value);
        }
        writer.endObject();
        writer.endObject();
        writer.flush();
    }

    static Map<String, Object> read(InputStream input) throws IOException, InvalidBackup {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int length;
        while ((length = input.read(buffer)) != -1) {
            if (length > MAX_BYTES - bytes.size()) throw new InvalidBackup();
            bytes.write(buffer, 0, length);
        }
        try (JsonReader reader = new JsonReader(new StringReader(bytes.toString("UTF-8")))) {
            String format = null;
            Integer version = null;
            Map<String, Object> settings = null;
            reader.beginObject();
            while (reader.hasNext()) {
                switch (reader.nextName()) {
                    case "format":
                        if (format != null || reader.peek() != JsonToken.STRING) throw new InvalidBackup();
                        format = reader.nextString();
                        break;
                    case "version":
                        if (version != null || reader.peek() != JsonToken.NUMBER) throw new InvalidBackup();
                        version = Integer.valueOf(reader.nextString());
                        break;
                    case "settings":
                        if (settings != null) throw new InvalidBackup();
                        settings = readSettings(reader);
                        break;
                    default: throw new InvalidBackup();
                }
            }
            reader.endObject();
            if (!FORMAT.equals(format) || version == null || version != VERSION || settings == null
                    || reader.peek() != JsonToken.END_DOCUMENT) throw new InvalidBackup();
            return settings;
        } catch (MalformedJsonException | EOFException | IllegalStateException | NumberFormatException invalid) {
            throw new InvalidBackup();
        }
    }

    private static Map<String, Object> readSettings(JsonReader reader) throws IOException, InvalidBackup {
        Map<String, Object> settings = new HashMap<>();
        reader.beginObject();
        while (reader.hasNext()) {
            String key = reader.nextName();
            Predicate<Object> rule = ruleFor(key);
            if (rule == null || settings.containsKey(key)) throw new InvalidBackup();
            Object value;
            switch (reader.peek()) {
                case BOOLEAN: value = reader.nextBoolean(); break;
                case NUMBER: value = Integer.valueOf(reader.nextString()); break;
                case STRING: value = reader.nextString(); break;
                default: throw new InvalidBackup();
            }
            if (!rule.test(value)) throw new InvalidBackup();
            settings.put(key, value);
        }
        reader.endObject();
        return settings;
    }

    static void restore(SharedPreferences preferences, Map<String, Object> settings) {
        SharedPreferences.Editor editor = preferences.edit();
        for (String key : preferences.getAll().keySet()) {
            if (ruleFor(key) != null && !settings.containsKey(key)) editor.remove(key);
        }
        for (Map.Entry<String, Object> entry : settings.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else editor.putString(key, (String) value);
        }
        editor.apply();
    }

    private static Predicate<Object> ruleFor(String key) {
        if (key.startsWith(APP_RULE_PREFIX) && key.length() <= APP_RULE_PREFIX.length() + MAX_PACKAGE_NAME_LENGTH
                && PACKAGE_NAME.matcher(key.substring(APP_RULE_PREFIX.length())).matches()) {
            return SettingsBackup::isRotationMode;
        }
        return RULES.get(key);
    }

    private static Map<String, Predicate<Object>> createRules() {
        Map<String, Predicate<Object>> rules = new HashMap<>();
        for (String key : new String[]{ENABLED, UPDATE_PROMPTS, PORTRAIT_AUTO, PORTRAIT_LOCK, HOLD_ORIENTATION, BUBBLE_SLIDE_OUT,
                SUGGEST_ON_APP_CHANGE, RESTORE_ROTATION_ON_APP_CHANGE, VIBRATE, BEHIND_KEYBOARD,
                START_AT_BOOT, NOTIFICATION_SHORTCUT, RULES_ENABLED}) {
            rules.put(key, Boolean.class::isInstance);
        }
        rules.put(BACKGROUND, Integer.class::isInstance);
        rules.put(FOREGROUND, Integer.class::isInstance);
        rules.put(ICON, integerRange(0, 2));
        rules.put(ICON_MOTION, integerRange(0, ROTATE_ICON));
        rules.put(BUBBLE_MOTION, integerRange(0, SLIDE_BUBBLE));
        rules.put(SLIDE_EDGE, integerRange(SLIDE_FROM_LEFT, SLIDE_AUTOMATIC));
        rules.put(THEME, integerRange(0, 1));
        rules.put(APP_THEME, integerRange(0, 2));
        rules.put(LANGUAGE, value -> "en".equals(value) || "id".equals(value));
        rules.put(GLASS_BLUR, integerRange(0, 40));
        rules.put(GLASS_DEPTH, integerRange(-100, 100));
        rules.put(GLASS_TINT, integerRange(0, 100));
        rules.put(SIZE, integerRange(36, 92));
        rules.put(POSITION, integerRange(0, ADAPTIVE_POSITION));
        rules.put(POSITION_X, integerRange(0, 100));
        rules.put(POSITION_Y, integerRange(0, 100));
        rules.put(SENSITIVITY, integerRange(0, 2));
        rules.put(DURATION, value -> {
            if (!(value instanceof Integer)) return false;
            for (int duration : DURATIONS_SECONDS) {
                if ((Integer) value == duration) return true;
            }
            return false;
        });
        Predicate<Object> corner = integerRange(0, 3);
        Predicate<Object> transition = integerRange(USE_DESTINATION_CORNER, 3);
        for (int from = 0; from < 4; from++) {
            rules.put(ADAPTIVE_CORNER_KEY + from, corner);
            for (int to = 0; to < 4; to++) {
                if (to != from) rules.put(adaptiveTransitionKey(from, to), transition);
            }
        }
        return rules;
    }

    private static Predicate<Object> integerRange(int minimum, int maximum) {
        return value -> value instanceof Integer && (Integer) value >= minimum && (Integer) value <= maximum;
    }

    private static boolean isRotationMode(Object value) {
        if (!(value instanceof String)) return false;
        try {
            Mode.valueOf((String) value);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static final class InvalidBackup extends Exception {}
}
