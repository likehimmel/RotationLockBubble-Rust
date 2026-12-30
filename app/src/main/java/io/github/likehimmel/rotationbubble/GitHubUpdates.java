package io.github.likehimmel.rotationbubble;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

final class GitHubUpdates {
    private static final String REPO = "likehimmel/RotationLockBubble-Rust";
    static final String RELEASES_URL = "https://github.com/" + REPO + "/releases";
    private static final String API_URL = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final Pattern VERSION = Pattern.compile("[vV]?[0-9]{1,6}(\\.[0-9]{1,6}){1,2}");
    private static final int MAX_METADATA = 128 * 1024;

    private GitHubUpdates() {}

    static Release latest() throws IOException, JSONException {
        HttpsURLConnection request = (HttpsURLConnection) new URL(API_URL).openConnection();
        request.setConnectTimeout(5000);
        request.setReadTimeout(5000);
        request.setInstanceFollowRedirects(false);
        request.setRequestProperty("Accept", "application/vnd.github+json");
        request.setRequestProperty("User-Agent", "RotationLockBubbleRust/" + BuildConfig.VERSION_NAME);
        try {
            if (request.getResponseCode() != 200) throw new IOException("GitHub release request failed");
            StringBuilder response = new StringBuilder();
            char[] buffer = new char[4096];
            try (InputStreamReader reader = new InputStreamReader(request.getInputStream(), StandardCharsets.UTF_8)) {
                int count;
                while ((count = reader.read(buffer)) != -1) {
                    if (response.length() + count > MAX_METADATA) throw new IOException("Release metadata is too large");
                    response.append(buffer, 0, count);
                }
            }
            return parse(response.toString());
        } finally {
            request.disconnect();
        }
    }

    static Release parse(String metadata) throws IOException, JSONException {
        JSONObject json = new JSONObject(metadata);
        String tag = json.getString("tag_name");
        if (!VERSION.matcher(tag).matches() || json.optBoolean("draft") || json.optBoolean("prerelease")) {
            throw new IOException("Unsupported release tag");
        }
        JSONArray assets = json.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset != null && asset.optString("name").endsWith(".apk")
                        && "uploaded".equals(asset.optString("state")) && asset.optLong("size") > 0) {
                    String notes = json.isNull("body") ? "" : json.optString("body", "").trim();
                    return new Release(tag, notes);
                }
            }
        }
        throw new IOException("Release APK unavailable");
    }

    static boolean isNewer(String candidate, String installed) {
        if (!VERSION.matcher(candidate).matches() || !VERSION.matcher(installed).matches()) return false;
        String[] latestParts = candidate.replaceFirst("^[vV]", "").split("\\.");
        String[] installedParts = installed.replaceFirst("^[vV]", "").split("\\.");
        for (int i = 0; i < 3; i++) {
            int latest = i < latestParts.length ? Integer.parseInt(latestParts[i]) : 0;
            int current = i < installedParts.length ? Integer.parseInt(installedParts[i]) : 0;
            if (latest != current) return latest > current;
        }
        return false;
    }

    static final class Release {
        final String tag;
        final String notes;

        Release(String tag, String notes) {
            this.tag = tag;
            this.notes = notes;
        }

        String pageUrl() {
            return RELEASES_URL + "/tag/" + tag;
        }
    }
}
