package com.hero.fixhimo;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.CancellationSignal;
import androidx.credentials.*;
import androidx.credentials.exceptions.*;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import android.os.Bundle;
import android.webkit.*;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;
import android.content.SharedPreferences;
import android.content.Context;
import android.content.ComponentName;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.pm.PackageManager;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;

public class MainActivity extends Activity {
  private static final String HOST = "appassets.androidplatform.net";
  private WebView web;
  private ValueCallback<Uri[]> picker;
  private boolean fromPush;
  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    web = new WebView(this);
    setContentView(web);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    web.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl();
        if (HOST.equals(u.getHost()) && "/index.html".equals(u.getPath())) {
          try {
            File f = page();
            InputStream in = f.exists() ? new FileInputStream(f) : getAssets().open("index.html");
            return new WebResourceResponse("text/html", "utf-8", in);
          }
          catch (IOException e) { return null; }
        }
        return null;
      }
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        if (HOST.equals(r.getUrl().getHost())) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception e) { }
        return true;
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (picker != null) picker.onReceiveValue(null);
        picker = cb;
        try { startActivityForResult(p.createIntent(), 1); }
        catch (Exception e) { picker = null; return false; }
        return true;
      }
    });
    web.addJavascriptInterface(new Bridge(), "FxNative");
    checkDownloaded();
    fromPush = isPush(getIntent());
    try { channel(this); schedule(); } catch (Throwable e) { android.util.Log.e("FIXHIMO", "notif", e); }
    startPush();
    if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 2);
    if (state == null || web.restoreState(state) == null) web.loadUrl("https://" + HOST + "/index.html");
  }

  private static final String CLIENT_ID = "129096687314-ut24r9bk0hgd5n1lgrmb7i88cmvhm4e9.apps.googleusercontent.com";

  private class Bridge {
    @JavascriptInterface public void pushStatus() { runOnUiThread(() -> status()); }
    @JavascriptInterface public void testNotification() { notifyUser(MainActivity.this, "FIXHIMO test", "Gumagana ang notification sa phone na ito."); }
    @JavascriptInterface public void signIn() { runOnUiThread(() -> chooseAccount()); }
    @JavascriptInterface public void ready() {
      prefs().edit().putBoolean("ok", true).apply();
      if (fromPush) { fromPush = false; js("fxOpenUpdate", ""); }
    }
    @JavascriptInterface public void update(String ver) { new Thread(() -> download(ver)).start(); }
  }
  /* in-app update: bagong index.html mula sa GitHub Releases */
  private static final String REL = "https://github.com/HeroXAnnie/fixhimo/releases/download/v";
  private File page() { return new File(getFilesDir(), "index.html"); }
  private SharedPreferences prefs() { return getSharedPreferences("update", MODE_PRIVATE); }
  private static boolean newer(String a, String b) {
    String[] x = a.split("\\."), y = b.split("\\.");
    for (int i = 0; i < Math.max(x.length, y.length); i++) {
      int n = (i < x.length ? Integer.parseInt(x[i]) : 0) - (i < y.length ? Integer.parseInt(y[i]) : 0);
      if (n != 0) return n > 0;
    }
    return false;
  }
  /* Burahin ang download kapag luma na sa APK o hindi bumukas nang maayos. */
  private void checkDownloaded() {
    if (!page().exists()) return;
    boolean stale;
    try { stale = !newer(prefs().getString("ver", "0"), getPackageManager().getPackageInfo(getPackageName(), 0).versionName); }
    catch (Exception e) { stale = true; }
    if (stale || (!prefs().getBoolean("ok", false) && prefs().getBoolean("tried", false))) { page().delete(); return; }
    if (!prefs().getBoolean("ok", false)) watch();
  }
  private void watch() {
    prefs().edit().putBoolean("tried", true).apply();
    web.postDelayed(() -> {
      if (!prefs().getBoolean("ok", false) && page().delete()) web.reload();
    }, 20000);
  }
  private void download(String ver) {
    File tmp = new File(getFilesDir(), "index.tmp");
    try {
      if (!ver.matches("\\d{1,4}(\\.\\d{1,4}){0,3}")) throw new IOException("version");
      HttpURLConnection c = (HttpURLConnection) new URL(REL + ver + "/index.html").openConnection();
      c.setConnectTimeout(15000);
      c.setReadTimeout(30000);
      c.setUseCaches(false);
      if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (InputStream in = c.getInputStream()) {
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) {
          out.write(b, 0, n);
          if (out.size() > 5000000) throw new IOException("size");
        }
      }
      String html = new String(out.toByteArray(), StandardCharsets.UTF_8);
      if (!html.trim().endsWith("</html>") || !html.contains("const VER='" + ver + "'")) throw new IOException("sira ang file");
      Matcher m = Pattern.compile("name=\"fx-min-apk\" content=\"(\\d+)\"").matcher(html);
      int apk = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
      if (m.find() && Integer.parseInt(m.group(1)) > apk) { js("fxUpdateFailed", "apk"); return; }
      try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(out.toByteArray()); }
      runOnUiThread(() -> {
        if (!tmp.renameTo(page())) { js("fxUpdateFailed", "save"); return; }
        prefs().edit().putString("ver", ver).putBoolean("ok", false).apply();
        watch();
        web.reload();
      });
    } catch (Exception e) { tmp.delete(); js("fxUpdateFailed", String.valueOf(e.getMessage())); }
  }

  private void js(String fn, String arg) {
    runOnUiThread(() -> web.evaluateJavascript("window." + fn + "&&" + fn + "(" + JSONObject.quote(arg) + ")", null));
  }
  private void chooseAccount() {
    signInWith(new GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(false)
        .setServerClientId(CLIENT_ID)
        .build(), true);
  }
  private void signInWith(CredentialOption option, boolean canRetry) {
    GetCredentialRequest req = new GetCredentialRequest.Builder()
        .addCredentialOption(option)
        .build();
    CredentialManager.create(this).getCredentialAsync(this, req, new CancellationSignal(), this::runOnUiThread,
        new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
          @Override public void onResult(GetCredentialResponse res) {
            try {
              js("fxToken", GoogleIdTokenCredential.createFrom(res.getCredential().getData()).getIdToken());
            } catch (Exception e) { js("fxError", String.valueOf(e.getMessage())); }
          }
          @Override public void onError(GetCredentialException e) {
            if (canRetry && e instanceof NoCredentialException) signInWith(new GetSignInWithGoogleOption.Builder(CLIENT_ID).build(), false);
            else if (!(e instanceof GetCredentialCancellationException)) js("fxError", e.getClass().getSimpleName() + " " + e.getMessage());
          }
        });
  }
  /* Hindi dapat mag-crash ang app kahit pumalya ang Firebase. */
  private void startPush() {
    try {
      if (FirebaseApp.getApps(this).isEmpty()) FirebaseApp.initializeApp(this, new FirebaseOptions.Builder()
          .setApplicationId("1:129096687314:android:98c80410119ec5be4a970b")
          .setApiKey("AIzaSyA980Uw2ot6PntVmVH6VjpWZC2onfevmCI")
          .setProjectId("ac-quiz")
          .setGcmSenderId("129096687314")
          .build());
      FirebaseMessaging.getInstance().subscribeToTopic("updates");
    } catch (Throwable e) { android.util.Log.e("FIXHIMO", "push", e); }
  }
  /* Sariling notification: gumagana kahit walang Google Play services. */
  private static void channel(Context c) {
    if (android.os.Build.VERSION.SDK_INT >= 26)
      c.getSystemService(NotificationManager.class).createNotificationChannel(
          new NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_HIGH));
  }
  @SuppressWarnings("deprecation")
  private static void notifyUser(Context c, String title, String text) {
    channel(c);
    Intent open = new Intent(c, MainActivity.class).putExtra("google.message_id", "local");
    PendingIntent p = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "updates") : new Notification.Builder(c);
    b.setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text).setContentIntent(p).setAutoCancel(true);
    ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(1, b.build());
  }
  private void schedule() {
    JobScheduler s = (JobScheduler) getSystemService(Context.JOB_SCHEDULER_SERVICE);
    for (JobInfo j : s.getAllPendingJobs()) if (j.getId() == 7) return;
    s.schedule(new JobInfo.Builder(7, new ComponentName(this, UpdateJob.class))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setPeriodic(15 * 60 * 1000L)
        .setPersisted(true)
        .build());
  }
  public static class UpdateJob extends JobService {
    @Override public boolean onStartJob(JobParameters params) {
      new Thread(() -> {
        try {
          HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/HeroXAnnie/fixhimo/releases/latest").openConnection();
          c.setConnectTimeout(15000);
          c.setReadTimeout(15000);
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
          }
          String latest = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8)).getString("tag_name").replace("v", "");
          SharedPreferences p = getSharedPreferences("update", MODE_PRIVATE);
          String mine = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
          String web = p.getString("ver", "0");
          if (new File(getFilesDir(), "index.html").exists() && newer(web, mine)) mine = web;
          if (newer(latest, mine) && !latest.equals(p.getString("notified", ""))) {
            notifyUser(this, "New FIXHIMO update available", "Tap to update to " + latest + ".");
            p.edit().putString("notified", latest).apply();
          }
        } catch (Exception e) { android.util.Log.e("FIXHIMO", "job", e); }
        jobFinished(params, false);
      }).start();
      return true;
    }
    @Override public boolean onStopJob(JobParameters params) { return true; }
  }
  private void status() {
    boolean on = android.os.Build.VERSION.SDK_INT < 24 || getSystemService(NotificationManager.class).areNotificationsEnabled();
    String base = "Phone: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
        + "\nAndroid: " + android.os.Build.VERSION.RELEASE + "\nPermission: " + (on ? "ON" : "OFF");
    try {
      FirebaseMessaging.getInstance().getToken().addOnCompleteListener(t -> js("fxPush", base + (t.isSuccessful()
          ? "\nFirebase: OK\nToken: " + t.getResult()
          : "\nFirebase: HINDI (" + (t.getException() == null ? "?" : t.getException().getMessage()) + ")")));
    } catch (Throwable e) { js("fxPush", base + "\nFirebase: HINDI (" + e.getMessage() + ")"); }
  }
  private static boolean isPush(Intent i) { return i != null && i.hasExtra("google.message_id"); }
  @Override protected void onNewIntent(Intent i) {
    super.onNewIntent(i);
    if (isPush(i)) js("fxOpenUpdate", "");
  }
  @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }
  @Override protected void onActivityResult(int req, int res, Intent data) {
    if (req == 1 && picker != null) {
      picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
      picker = null;
    }
  }
  @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
