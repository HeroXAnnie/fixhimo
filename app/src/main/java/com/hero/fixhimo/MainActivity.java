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
import java.io.IOException;

public class MainActivity extends Activity {
  private static final String HOST = "appassets.androidplatform.net";
  private WebView web;
  private ValueCallback<Uri[]> picker;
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
          try { return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html")); }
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
    if (state == null || web.restoreState(state) == null) web.loadUrl("https://" + HOST + "/index.html");
  }

  private static final String CLIENT_ID = "129096687314-ut24r9bk0hgd5n1lgrmb7i88cmvhm4e9.apps.googleusercontent.com";

  private class Bridge {
    @JavascriptInterface public void signIn() { runOnUiThread(() -> chooseAccount()); }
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
  @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }
  @Override protected void onActivityResult(int req, int res, Intent data) {
    if (req == 1 && picker != null) {
      picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
      picker = null;
    }
  }
  @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
