package com.requestahack.questpad;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;

/** The quests of ZQuest Classic's site to choose from: the page in assets/browse. */
public final class BrowseActivity extends Activity {
    /** One of the site's quests, and with several versions the file of one. */
    static final Pattern QUEST = Pattern.compile("quests/[a-z0-9]+/[0-9]+(/[^?#&]+\\.qst)?", Pattern.CASE_INSENSITIVE);
    private static final String HOST = "questpad.invalid"; // not a real one: only the app answers for it
    private WebView web;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xFF17233A);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Page(), "QuestPad");
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                Log.i("QuestPad", m.message());
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (!HOST.equals(r.getUrl().getHost())) return null;
                String path = r.getUrl().getPath();
                return path != null && path.startsWith("/kept/") ? kept(path.substring(6)) : own(r.getUrl().getLastPathSegment());
            }

            /** Unanswered, the phone would end the whole app. */
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                Log.w("QuestPad", "browse: the page's process ended, crashed " + d.didCrash());
                if (!isFinishing()) recreate();
                return true;
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri to = r.getUrl();
                if (HOST.equals(to.getHost())) return false;
                if ("https".equals(to.getScheme()) || "http".equals(to.getScheme())) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, to));
                    } catch (ActivityNotFoundException e) {
                        Log.w("QuestPad", "no browser");
                    }
                }
                return true;
            }
        });
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(0xFF17233A);
        frame.setFitsSystemWindows(true);
        frame.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);
        if (state == null || web.restoreState(state) == null) web.loadUrl("https://" + HOST + "/index.html");
    }

    private WebResourceResponse own(String name) {
        String type = name == null ? "" : name.endsWith(".html") ? "text/html" : name.endsWith(".js") ? "text/javascript"
                : name.endsWith(".css") ? "text/css" : name.endsWith(".woff2") ? "font/woff2" : "";
        try {
            if (!type.isEmpty()) return new WebResourceResponse(type, type.startsWith("text") ? "utf-8" : null, getAssets().open("browse/" + name));
        } catch (IOException e) {
            Log.w("QuestPad", "browse: no " + name);
        }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0]));
    }

    /** A picture of a downloaded quest. */
    private WebResourceResponse kept(String path) {
        File f = Downloads.file(this, path);
        String type = f == null ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(path.substring(path.lastIndexOf('.') + 1).toLowerCase());
        try {
            if (type != null && type.startsWith("image/")) return new WebResourceResponse(type, null, new FileInputStream(f));
        } catch (IOException e) {
            Log.w("QuestPad", "browse: no " + path);
        }
        return own(null);
    }

    private final class Page {
        @JavascriptInterface public String kept() {
            return Downloads.all(BrowseActivity.this, true).toString();
        }

        /** Whether the game's engine has been here: the site keeps that by itself once a game has run. */
        @JavascriptInterface public boolean engineKept() {
            return getSharedPreferences("offline", MODE_PRIVATE).getBoolean("engine", false);
        }

        @JavascriptInterface public void download(String quest) {
            try {
                Downloads.start(getApplicationContext(), new JSONObject(quest));
            } catch (JSONException e) {
                Log.w("QuestPad", "download: " + e);
            }
        }

        @JavascriptInterface public String progress(String id) {
            return Downloads.progress(id);
        }

        @JavascriptInterface public void cancel(String id) {
            Downloads.cancel(getApplicationContext(), id);
        }

        @JavascriptInterface public void remove(String id) {
            Downloads.remove(getApplicationContext(), id);
        }

        @JavascriptInterface public void play(String open, String name) {
            if (open == null || !QUEST.matcher(open).matches()) return;
            runOnUiThread(() -> startActivity(new Intent(BrowseActivity.this, GameActivity.class).putExtra("online", open).putExtra("name", name)));
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override protected void onDestroy() {
        ((FrameLayout) web.getParent()).removeView(web);
        web.destroy();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
