package com.requestahack.questpad;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;

/** The quest list. */
public final class MainActivity extends Activity {
    private static final int PICK = 1, BACK_UP = 2, BRING_IN = 3;
    private LinearLayout list;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        page.setPadding(pad, pad, pad, pad);
        TextView title = text("Quest Pad", 28);
        page.addView(title);
        page.addView(text("Plays ZQuest Classic / Zelda Classic quests. Unofficial; needs internet the first time.", 14));
        page.addView(button("Add a quest (.qst)", v -> pick()));
        page.addView(button("Browse quests online", v -> startActivity(new Intent(this, BrowseActivity.class))));
        page.addView(button("Back up or restore saves", v -> saves()));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        page.addView(list);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(page);
        setContentView(scroll);
        String open = getIntent().getStringExtra("online");
        if (state == null && open != null && open.matches("quests/[a-z0-9]+/[0-9]+")) play(null, open);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(0xFFFFFFFF);
        int p = (int) (6 * getResources().getDisplayMetrics().density);
        t.setPadding(0, p, 0, p);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setOnClickListener(l);
        return b;
    }

    private void refresh() {
        list.removeAllViews();
        List<File> quests = Quests.all(this);
        list.addView(text(quests.isEmpty() ? "No quests yet. Tap Add a quest and pick a .qst file."
                : "Your quests (hold one to remove it)", 16));
        for (File f : quests) {
            Button b = button(Quests.title(f), v -> open(f));
            b.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setMessage("Remove " + Quests.title(f) + " from this list? Its saved games stay.")
                        .setPositiveButton("Remove", (x, y) -> { f.delete(); refresh(); })
                        .setNegativeButton("Cancel", null).show();
                return true;
            });
            list.addView(b);
        }
    }

    /** A quest with saved games: go on, or begin a new one. The game's page counts them (GameActivity). */
    private void open(File f) {
        int saves = getSharedPreferences("saves", MODE_PRIVATE).getInt(f.getName(), 0);
        if (saves == 0) {
            play(f, null);
            return;
        }
        SavedGameDialog.show(this, Quests.title(f), saves == 1 ? "Continue your saved game" : "Choose from your " + saves + " saved games",
                () -> play(f, null, false),
                () -> new AlertDialog.Builder(this).setTitle("Start a new game?")
                        .setMessage(saves == 1 ? "Your saved game stays, and the new one is kept beside it." : "Your " + saves + " saved games stay, and the new one is kept beside them.")
                        .setPositiveButton("New Game", (d, w) -> play(f, null, true))
                        .setNegativeButton("Cancel", (d, w) -> open(f)).show());
    }

    private void play(File quest, String online) {
        play(quest, online, false);
    }

    private void play(File quest, String online, boolean anew) {
        Intent i = new Intent(this, GameActivity.class);
        if (quest != null) i.putExtra("quest", quest.getName());
        if (online != null) i.putExtra("online", online);
        i.putExtra("new", anew);
        startActivity(i);
    }

    private void saves() {
        new AlertDialog.Builder(this).setTitle("Your saves")
                .setItems(new String[] {"Back up saves to a file", "Restore a backup", "Import a .sav from the website or a PC"}, (d, i) -> {
                    if (i == 0) {
                        String day = java.time.LocalDate.now().toString();
                        ask(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                                .putExtra(Intent.EXTRA_TITLE, "Quest Pad backup " + day + ".zip"), BACK_UP);
                    } else ask(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), BRING_IN);
                }).setNegativeButton("Cancel", null).show();
    }

    private void pick() {
        ask(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK);
    }

    private void ask(Intent i, int what) {
        try {
            startActivityForResult(i, what);
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "No file picker on this phone", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == BACK_UP) SavesFile.backUp(this, uri, this::refresh);
        if (request == BRING_IN) SavesFile.bringIn(this, uri, this::refresh);
        if (request != PICK) return;
        new Thread(() -> {
            String error = null;
            try {
                add(uri);
            } catch (IOException | RuntimeException e) {
                error = e.getMessage();
            }
            String say = error;
            runOnUiThread(() -> {
                Toast.makeText(this, say == null ? "Quest added" : "Couldn't add it: " + say, Toast.LENGTH_LONG).show();
                refresh();
            });
        }).start();
    }

    private void add(Uri uri) throws IOException {
        String name = "quest.qst";
        try (Cursor c = getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
        }
        File tmp = File.createTempFile("add", ".tmp", getCacheDir());
        try {
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = Files.newOutputStream(tmp.toPath())) {
                if (in == null) throw new IOException("the file can't be read");
                in.transferTo(out);
            }
            byte[] head = new byte[24];
            try (InputStream in = Files.newInputStream(tmp.toPath())) {
                int n = in.readNBytes(head, 0, 24);
                String s = new String(head, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1);
                if (s.startsWith("PK")) throw new IOException("that's a .zip. Extract it first, then pick the .qst inside");
            }
            Files.copy(tmp.toPath(), new File(Quests.dir(this), Quests.clean(name)).toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            tmp.delete();
        }
    }
}
