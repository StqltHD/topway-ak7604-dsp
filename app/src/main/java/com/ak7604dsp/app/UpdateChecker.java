package com.ak7604dsp.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Zero-dependency GitHub Releases updater using HttpURLConnection + org.json.JSONObject.
 * Checks StqltHD/topway-ak7604-dsp/releases/latest, downloads ak7604dsp.apk to cacheDir,
 * and launches system installer via ApkFileProvider.
 */
public final class UpdateChecker {
    private static final String TAG = "ak7604dsp";
    private static final String API_URL = "https://api.github.com/repos/StqltHD/topway-ak7604-dsp/releases/latest";
    private static final String USER_AGENT = "ak7604dsp-updater";
    private static final String TARGET_ASSET = "ak7604dsp.apk";
    private static final int TIMEOUT_MS = 6000;

    private static volatile boolean checkedThisSession = false;

    private UpdateChecker() {
    }

    public static String getCurrentVersionName(Activity activity) {
        try {
            PackageInfo pi = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            if (pi != null && pi.versionName != null) {
                return pi.versionName;
            }
        } catch (Throwable ignored) {
        }
        return "0.0.0";
    }

    public static void checkAutoOnce(Activity activity) {
        if (checkedThisSession) {
            return;
        }
        checkedThisSession = true;
        check(activity, false);
    }

    public static void checkManual(Activity activity) {
        check(activity, true);
    }

    private static void check(final Activity activity, final boolean manual) {
        final Handler ui = new Handler(Looper.getMainLooper());
        if (manual) {
            Toast.makeText(activity, "Güncelleme kontrol ediliyor...", Toast.LENGTH_SHORT).show();
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(API_URL).openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(TIMEOUT_MS);
                    conn.setReadTimeout(TIMEOUT_MS);
                    conn.setRequestProperty("User-Agent", USER_AGENT);
                    conn.setRequestProperty("Accept", "application/vnd.github+json");

                    int code = conn.getResponseCode();
                    if (code != 200) {
                        if (manual) {
                            postToast(ui, activity, "Güncelleme kontrolü başarısız (HTTP " + code + ")");
                        }
                        return;
                    }

                    StringBuilder sb = new StringBuilder();
                    BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                    br.close();

                    JSONObject json = new JSONObject(sb.toString());
                    final String tagName = json.optString("tag_name", "").trim();
                    final String releaseName = json.optString("name", tagName).trim();
                    final String body = json.optString("body", "").trim();

                    String downloadUrl = null;
                    JSONArray assets = json.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a != null && TARGET_ASSET.equals(a.optString("name", ""))) {
                                downloadUrl = a.optString("browser_download_url", "");
                                break;
                            }
                        }
                    }

                    final String localVer = getCurrentVersionName(activity);
                    if (isNewer(tagName, localVer) && downloadUrl != null && !downloadUrl.isEmpty()) {
                        final String finalUrl = downloadUrl;
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (!activity.isFinishing()) {
                                    showUpdateDialog(activity, tagName, releaseName, body, finalUrl);
                                }
                            }
                        });
                    } else if (manual) {
                        postToast(ui, activity, "Güncelsiniz (v" + localVer + ")");
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Update check failed: " + t.getMessage());
                    if (manual) {
                        postToast(ui, activity, "Güncelleme kontrol edilemedi: " + t.getClass().getSimpleName());
                    }
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
            }
        }).start();
    }

    public static boolean isNewer(String remoteTag, String localVer) {
        int[] r = parseSemVer(remoteTag);
        int[] l = parseSemVer(localVer);
        for (int i = 0; i < 3; i++) {
            if (r[i] > l[i]) return true;
            if (r[i] < l[i]) return false;
        }
        return false;
    }

    private static int[] parseSemVer(String raw) {
        int[] out = {0, 0, 0};
        if (raw == null) return out;
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int dash = s.indexOf('-');
        if (dash >= 0) {
            s = s.substring(0, dash);
        }
        String[] parts = s.split("\\.");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            try {
                out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", ""));
            } catch (NumberFormatException ignored) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static void showUpdateDialog(final Activity activity, final String tag,
                                         String title, String notes, final String downloadUrl) {
        String shortNotes = notes;
        if (shortNotes.length() > 420) {
            shortNotes = shortNotes.substring(0, 420).trim() + "...";
        }
        String msg = "Yeni sürüm hazır: " + tag + "\nMevcut sürüm: v" + getCurrentVersionName(activity);
        if (!shortNotes.isEmpty()) {
            msg += "\n\n" + shortNotes;
        }

        new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title.isEmpty() ? ("Yeni Güncelleme (" + tag + ")") : title)
                .setMessage(msg)
                .setPositiveButton("Güncelle", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startDownloadAndInstall(activity, tag, downloadUrl);
                    }
                })
                .setNegativeButton("Sonra", null)
                .show();
    }

    private static void startDownloadAndInstall(final Activity activity, final String tag, final String downloadUrl) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity,
                    "Kurulum için 'Bilinmeyen uygulamaları yükle' iznini açın, ardından tekrar Güncelle'ye basın.",
                    Toast.LENGTH_LONG).show();
            try {
                Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(permIntent);
            } catch (Throwable t) {
                Log.w(TAG, "Cannot open unknown sources settings", t);
            }
            return;
        }

        final Handler ui = new Handler(Looper.getMainLooper());
        float d = activity.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * d);
        box.setPadding(pad, pad, pad, pad);

        final TextView tvPct = new TextView(activity);
        tvPct.setText("İndiriliyor: %0");
        tvPct.setTextSize(15f);
        box.addView(tvPct);

        final ProgressBar pb = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = Math.round(12 * d);
        box.addView(pb, pbLp);

        final AlertDialog dlg = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("ak7604dsp " + tag + " İndiriliyor")
                .setView(box)
                .setCancelable(false)
                .create();
        dlg.show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                InputStream in = null;
                FileOutputStream out = null;
                try {
                    String currentUrl = downloadUrl;
                    for (int hop = 0; hop < 5; hop++) {
                        conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                        conn.setRequestMethod("GET");
                        conn.setConnectTimeout(10000);
                        conn.setReadTimeout(15000);
                        conn.setInstanceFollowRedirects(true);
                        conn.setRequestProperty("User-Agent", USER_AGENT);
                        int code = conn.getResponseCode();
                        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                            String loc = conn.getHeaderField("Location");
                            conn.disconnect();
                            if (loc == null || loc.isEmpty()) break;
                            currentUrl = loc;
                        } else {
                            break;
                        }
                    }

                    int code = conn.getResponseCode();
                    if (code != 200) {
                        throw new Exception("HTTP " + code);
                    }

                    long total = conn.getContentLength();
                    File apkFile = new File(activity.getCacheDir(), ApkFileProvider.APK_FILE_NAME);
                    in = conn.getInputStream();
                    out = new FileOutputStream(apkFile);
                    byte[] buf = new byte[8192];
                    long readSum = 0;
                    int n;
                    int lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        readSum += n;
                        final int pct = (total > 0) ? (int) Math.min(100, (readSum * 100L) / total) : -1;
                        if (pct != lastPct) {
                            lastPct = pct;
                            final long kb = readSum / 1024L;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (pct >= 0) {
                                        pb.setIndeterminate(false);
                                        pb.setProgress(pct);
                                        tvPct.setText("İndiriliyor: %" + pct + " (" + kb + " KB)");
                                    } else {
                                        pb.setIndeterminate(true);
                                        tvPct.setText("İndiriliyor: " + kb + " KB");
                                    }
                                }
                            });
                        }
                    }
                    out.flush();
                    out.close();
                    out = null;

                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (dlg.isShowing()) dlg.dismiss();
                            launchInstaller(activity);
                        }
                    });
                } catch (final Throwable t) {
                    Log.w(TAG, "APK download failed", t);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (dlg.isShowing()) dlg.dismiss();
                            Toast.makeText(activity, "İndirme hatası: " + t.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                } finally {
                    try { if (in != null) in.close(); } catch (Throwable ignored) {}
                    try { if (out != null) out.close(); } catch (Throwable ignored) {}
                    if (conn != null) conn.disconnect();
                }
            }
        }).start();
    }

    private static void launchInstaller(Activity activity) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(ApkFileProvider.CONTENT_URI, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "launchInstaller failed", t);
            Toast.makeText(activity, "Kurulum başlatılamadı: " + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static void postToast(Handler ui, final Activity activity, final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!activity.isFinishing()) {
                    Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }
}
