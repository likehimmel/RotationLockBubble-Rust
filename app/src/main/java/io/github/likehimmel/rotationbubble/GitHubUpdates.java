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
    private static final String NOTES_URL = "https://raw.githubusercontent.com/" + REPO + "/refs/tags/";
    private static final Pattern VERSION = Pattern.compile("[vV]?[0-9]{1,6}(\\.[0-9]{1,6}){1,2}");
    private static final int MAX_METADATA = 128 * 1024;
    static final long MAX_APK_BYTES = 16 * 1024 * 1024;
    private static final Pattern DIGEST = Pattern.compile("sha256:[a-f0-9]{64}");

    private GitHubUpdates() {}

    static Release latest() throws IOException, JSONException {
        return parse(readJson(API_URL, false));
    }

    static String translatedNotes(Release release, String language) throws IOException, JSONException {
        if (!VERSION.matcher(release.tag).matches() || !AppConfiguration.supportsLanguage(language)
                || "en".equals(language) || release.notes.isEmpty()) return null;
        String document = readJson(NOTES_URL + release.tag + "/release-notes.json", true);
        return document == null ? null : parseTranslation(document, release, language);
    }

    static String parseTranslation(String document, Release release, String language) throws JSONException {
        JSONObject json = new JSONObject(document);
        String original = json.optString("en", "").replace("\r\n", "\n").trim();
        if (original.isEmpty() || !original.equals(release.notes.replace("\r\n", "\n").trim())) return null;
        Object value = json.opt(language);
        if (!(value instanceof String)) return null;
        String translation = ((String) value).trim();
        return translation.isEmpty() ? null : translation;
    }

    private static String readJson(String url, boolean allowMissing) throws IOException {
        HttpsURLConnection request = (HttpsURLConnection) new URL(url).openConnection();
        request.setConnectTimeout(5000);
        request.setReadTimeout(5000);
        request.setInstanceFollowRedirects(false);
        request.setRequestProperty("Accept", "application/vnd.github+json");
        request.setRequestProperty("User-Agent", "RotationLockBubbleRust/" + BuildConfig.VERSION_NAME);
        try {
            int status = request.getResponseCode();
            if (status == 404 && allowMissing) return null;
            if (status != 200) throw new IOException("GitHub release request failed");
            StringBuilder response = new StringBuilder();
            char[] buffer = new char[4096];
            try (InputStreamReader reader = new InputStreamReader(request.getInputStream(), StandardCharsets.UTF_8)) {
                int count;
                while ((count = reader.read(buffer)) != -1) {
                    if (response.length() + count > MAX_METADATA) throw new IOException("Release metadata is too large");
                    response.append(buffer, 0, count);
                }
            }
            return response.toString();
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
                if (asset != null && "uploaded".equals(asset.optString("state"))) {
                    String file = "RotationLockBubble-Rust-v" + tag.replaceFirst("^[vV]", "") + ".apk";
                    long bytes = asset.optLong("size");
                    String digest = asset.optString("digest");
                    String download = RELEASES_URL + "/download/" + tag + "/" + file;
                    if (!file.equals(asset.optString("name")) || !download.equals(asset.optString("browser_download_url"))
                            || bytes <= 0 || bytes > MAX_APK_BYTES || !DIGEST.matcher(digest).matches()) continue;
                    String notes = json.isNull("body") ? "" : json.optString("body", "").trim();
                    return new Release(tag, notes, download, digest.substring("sha256:".length()), bytes);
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
        final String download;
        final String sha256;
        final long bytes;

        Release(String tag, String notes, String download, String sha256, long bytes) {
            this.tag = tag;
            this.notes = notes;
            this.download = download;
            this.sha256 = sha256;
            this.bytes = bytes;
        }
    }
}
