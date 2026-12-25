package com.requestahack.questpad;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebExtension;

/** ZQuest Classic's web player with the pad over it. */
public final class GameActivity extends Activity implements PadView.Listener {
    private static final String TAG = "QuestPad";
    private static final String SITE = "https://web.zquestclassic.com/play/";
    private static GeckoRuntime runtime;

    private GeckoView view;
    private GeckoSession session;
    private PadView pad;
    private WebExtension.Port port;
    private String quest;
    private boolean bar;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (runtime == null) {
            runtime = GeckoRuntime.create(getApplicationContext(),
                    new GeckoRuntimeSettings.Builder().consoleOutput(true).aboutConfigEnabled(false).build());
        }
        view = new GeckoView(this);
        pad = new PadView(this);
        pad.listener = this;
        FrameLayout frame = new FrameLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                // Upright, the game has the top of the screen and the pad the rest.
                int sw = MeasureSpec.getSize(w), sh = MeasureSpec.getSize(h);
                view.getLayoutParams().height = sh > sw ? Math.round(sw * 0.75f) + (bar ? sw / 5 : 0) : ViewGroup.LayoutParams.MATCH_PARENT;
                super.onMeasure(w, h);
            }
        };
        frame.setBackgroundColor(0xFF000000);
        frame.addView(view, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(pad, new FrameLayout.LayoutParams(-1, -1));
        frame.setOnApplyWindowInsetsListener((v, in) -> {
            boolean tall = v.getHeight() >= v.getWidth();
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                v.setPadding(0, tall ? in.getInsets(WindowInsets.Type.displayCutout()).top : 0, 0, 0);
            }
            return in;
        });
        setContentView(frame);
        start(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        String q = i.getStringExtra("quest"), o = i.getStringExtra("online");
        if (q == null && o == null) return;
        start(i);
    }

    private void start(Intent i) {
        quest = i.getStringExtra("quest");
        String online = i.getStringExtra("online");
        bar = quest == null && online == null;
        if (session != null) {
            view.releaseSession();
            session.close();
        }
        port = null;
        session = new GeckoSession();
        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override public void onCrash(GeckoSession s) { died(); }
            @Override public void onKill(GeckoSession s) { died(); }
        });
        session.setPermissionDelegate(new GeckoSession.PermissionDelegate() {
            @Override public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s, ContentPermission p) {
                boolean ok = p.permission == PERMISSION_AUTOPLAY_AUDIBLE || p.permission == PERMISSION_AUTOPLAY_INAUDIBLE
                        || p.permission == PERMISSION_PERSISTENT_STORAGE;
                return GeckoResult.fromValue(ok ? ContentPermission.VALUE_ALLOW : ContentPermission.VALUE_DENY);
            }
        });
        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest r) {
                if (r.uri.startsWith("https://web.zquestclassic.com/")) return GeckoResult.allow();
                if (r.uri.startsWith("https://")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(r.uri)));
                    } catch (android.content.ActivityNotFoundException e) {
                        Log.w(TAG, "no browser");
                    }
                }
                return GeckoResult.deny();
            }
        });
        session.open(runtime);
        view.setSession(session);
        GeckoSession mine = session;
        runtime.getWebExtensionController()
                .ensureBuiltIn("resource://android/assets/ext/", "bridge@questpad.requestahack")
                .accept(ext -> {
                    if (mine != session || ext == null) return;
                    mine.getWebExtensionController().setMessageDelegate(ext, new WebExtension.MessageDelegate() {
                        @Override public void onConnect(WebExtension.Port p) { connected(p); }
                    }, "questpad");
                    String url = SITE;
                    if (quest != null) url += "?open=/questpad/" + Uri.encode(quest);
                    else if (online != null) url += "?open=" + online;
                    mine.loadUri(url);
                }, e -> Log.e(TAG, "bridge", e));
    }

    private void connected(WebExtension.Port p) {
        port = p;
        p.setDelegate(new WebExtension.PortDelegate() {
            @Override public void onDisconnect(WebExtension.Port gone) { if (port == gone) port = null; }
        });
        showBar();
        String name = quest;
        if (name == null) {
            send("t", "quest", "name", "");
            return;
        }
        new Thread(() -> {
            try {
                byte[] all = Files.readAllBytes(new File(Quests.dir(this), name).toPath());
                for (int at = 0; at < all.length; at += 393216) {
                    String part = Base64.encodeToString(all, at, Math.min(393216, all.length - at), Base64.NO_WRAP);
                    runOnUiThread(() -> { if (port == p) send("t", "chunk", "data", part); });
                }
                runOnUiThread(() -> { if (port == p) send("t", "quest", "name", name); });
            } catch (IOException e) {
                Log.e(TAG, "quest", e);
                runOnUiThread(() -> { if (port == p) send("t", "quest", "name", ""); });
            }
        }).start();
    }

    private void send(Object... kv) {
        if (port == null) return;
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        port.postMessage(o);
    }

    private void showBar() {
        send("t", "bar", "show", bar);
        view.requestLayout();
    }

    @Override public void onKey(String code, boolean down) { send("t", "key", "code", code, "down", down); }

    private void tap(String code) {
        onKey(code, true);
        pad.postDelayed(() -> onKey(code, false), 80);
    }

    @Override public void onMenu() {
        pad.release();
        String[] items = {"Resume", "Game settings menu", bar ? "Hide website bar" : "Show website bar (quests, files)", "Quit to quest list"};
        new AlertDialog.Builder(this).setTitle("Menu").setItems(items, (d, which) -> {
            if (which == 1) tap("Escape");
            if (which == 2) { bar = !bar; showBar(); }
            if (which == 3) quit();
        }).setOnDismissListener(d -> immersive()).show();
    }

    private void quit() {
        new AlertDialog.Builder(this).setMessage("Quit? Save in the game first, or progress since your last save is lost.")
                .setPositiveButton("Quit", (d, w) -> finish()).setNegativeButton("Cancel", null).show();
    }

    private void died() {
        if (isFinishing()) return;
        new AlertDialog.Builder(this).setMessage("The game stopped, most likely out of memory.")
                .setPositiveButton("Start again", (d, w) -> start(getIntent()))
                .setNegativeButton("Quest list", (d, w) -> finish()).show();
    }

    @Override public void onBackPressed() { onMenu(); }

    private void immersive() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        }
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) immersive(); else pad.release();
    }

    @Override protected void onResume() { super.onResume(); if (session != null) session.setActive(true); }

    @Override protected void onPause() {
        pad.release();
        if (session != null) session.setActive(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (session != null) session.close();
        super.onDestroy();
    }
}
