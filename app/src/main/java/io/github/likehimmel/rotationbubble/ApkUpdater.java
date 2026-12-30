package io.github.likehimmel.rotationbubble;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.HttpsURLConnection;

final class ApkUpdater {
    private ApkUpdater() {}

    static int prepare(Context context, GitHubUpdates.Release release, AtomicBoolean canceled) throws IOException {
        File apk = File.createTempFile("rotation-update-", ".apk", context.getCacheDir());
        try {
            download(release, apk, canceled);
            checkArchive(context, release, apk);
            PackageInstaller installer = context.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(context.getPackageName());
            params.setSize(release.bytes);
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
            int id = installer.createSession(params);
            try (PackageInstaller.Session session = installer.openSession(id);
                 InputStream source = new FileInputStream(apk);
                 OutputStream target = session.openWrite("base.apk", 0, release.bytes)) {
                copy(source, target, release.bytes, canceled, null);
                session.fsync(target);
            } catch (IOException | RuntimeException failed) {
                abandon(context, id);
                throw failed;
            }
            return id;
        } finally {
            if (!apk.delete()) android.util.Log.w("ApkUpdater", "Could not remove cached update");
        }
    }

    static void install(Context context, int id) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        Intent result = new Intent(context, UpdateInstallResult.class);
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            PendingIntent callback = PendingIntent.getBroadcast(context, id, result, flags);
            session.commit(callback.getIntentSender());
        }
    }

    static void abandon(Context context, int id) {
        try {
            context.getPackageManager().getPackageInstaller().abandonSession(id);
        } catch (IllegalArgumentException | SecurityException ignored) {
            // The system may already have closed this session.
        }
    }

    private static void download(GitHubUpdates.Release release, File apk, AtomicBoolean canceled) throws IOException {
        URL url = new URL(release.download);
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("SHA-256 unavailable", unavailable);
        }
        for (int hop = 0; hop <= 3; hop++) {
            String host = url.getHost();
            boolean expectedHost = hop == 0 ? "github.com".equals(host)
                    : "release-assets.githubusercontent.com".equals(host) || "objects.githubusercontent.com".equals(host);
            if (!"https".equals(url.getProtocol()) || !expectedHost || url.getUserInfo() != null
                    || (url.getPort() != -1 && url.getPort() != 443) || canceled.get()) {
                throw new IOException("Invalid APK download destination");
            }
            HttpsURLConnection request = (HttpsURLConnection) url.openConnection();
            try {
                request.setConnectTimeout(8000);
                request.setReadTimeout(8000);
                request.setInstanceFollowRedirects(false);
                request.setRequestProperty("Accept-Encoding", "identity");
                int status = request.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String redirect = request.getHeaderField("Location");
                    if (redirect == null) throw new IOException("Missing APK download redirect");
                    url = new URL(url, redirect);
                    continue;
                }
                if (status != 200) throw new IOException("APK download failed");
                try (InputStream source = request.getInputStream(); OutputStream target = new FileOutputStream(apk)) {
                    copy(source, target, release.bytes, canceled, digest);
                }
                StringBuilder hex = new StringBuilder(64);
                for (byte value : digest.digest()) {
                    hex.append(Character.forDigit((value & 255) >>> 4, 16));
                    hex.append(Character.forDigit(value & 15, 16));
                }
                if (!release.sha256.contentEquals(hex)) throw new IOException("APK checksum mismatch");
                return;
            } finally {
                request.disconnect();
            }
        }
        throw new IOException("Too many APK download redirects");
    }

    private static void copy(InputStream source, OutputStream target, long bytes, AtomicBoolean canceled,
                             MessageDigest digest) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        long deadline = SystemClock.elapsedRealtime() + 120_000;
        long size = 0;
        while (!canceled.get() && SystemClock.elapsedRealtime() < deadline) {
            int count = source.read(buffer);
            if (count == -1) {
                if (size != bytes) throw new IOException("Incomplete APK");
                return;
            }
            size += count;
            if (size > bytes) throw new IOException("Unexpected APK size");
            if (digest != null) digest.update(buffer, 0, count);
            target.write(buffer, 0, count);
        }
        throw new IOException("APK transfer canceled or timed out");
    }

    @SuppressWarnings("deprecation")
    private static void checkArchive(Context context, GitHubUpdates.Release release, File apk) throws IOException {
        PackageManager manager = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo archive = manager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (archive == null || !context.getPackageName().equals(archive.packageName)
                || !release.tag.replaceFirst("^[vV]", "").equals(archive.versionName)) {
            throw new IOException("Unexpected APK package or version");
        }
        try {
            PackageInfo installed = manager.getPackageInfo(context.getPackageName(), flags);
            long newVersion = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
            long oldVersion = Build.VERSION.SDK_INT >= 28 ? installed.getLongVersionCode() : installed.versionCode;
            Signature[] oldSigners = signers(installed);
            if (newVersion <= oldVersion || oldSigners == null || oldSigners.length == 0
                    || !Arrays.equals(oldSigners, signers(archive))) throw new IOException("Unexpected APK signer or version");
        } catch (PackageManager.NameNotFoundException missing) {
            throw new IOException("Installed app not found", missing);
        }
    }

    @SuppressWarnings("deprecation")
    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT < 28) return info.signatures;
        return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
    }
}
