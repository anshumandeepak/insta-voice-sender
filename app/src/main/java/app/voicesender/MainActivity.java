package app.voicesender;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;

import org.json.JSONArray;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_AUDIO = 1;
    private static final int PICK_SESSION = 2;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LinearLayout loginBox, sendBox;
    private EditText user, pass, code, friend;
    private TextView fileName, status;
    private Uri audio;
    private String groupId;
    private TextView groupName;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = column();
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        loginBox = column();
        user = field(loginBox, "Instagram username", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pass = field(loginBox, "Password", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code = field(loginBox, "2FA code (leave empty if none)", InputType.TYPE_CLASS_NUMBER);
        button(loginBox, "Log in", v -> login());
        button(loginBox, "Use Termux login (choose insta_session.json)", v -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            startActivityForResult(pick, PICK_SESSION);
        });

        sendBox = column();
        button(sendBox, "Choose audio file", v -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("audio/*");
            startActivityForResult(pick, PICK_AUDIO);
        });
        fileName = new TextView(this);
        fileName.setText("No file chosen");
        sendBox.addView(fileName);
        friend = field(sendBox, "Friend's username", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        button(sendBox, "Send to friend", v -> send(null));
        button(sendBox, "Choose group chat", v -> loadGroups());
        groupName = new TextView(this);
        groupName.setText("No group chosen");
        sendBox.addView(groupName);
        button(sendBox, "Send to group", v -> {
            if (groupId == null) status.setText("Choose a group chat first.");
            else send(groupId);
        });
        button(sendBox, "Log out", v -> {
            groupId = null;
            groupName.setText("No group chosen");
            run("Logging out...", "logout");
        });

        status = new TextView(this);
        status.setTextSize(16);
        root.addView(loginBox);
        root.addView(sendBox);
        root.addView(status);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        refresh();
        worker.execute(() -> {
            try {
                Python.getInstance().getModule("sender").callAttr("self_check");
            } catch (Throwable e) {
                showError(e);
            }
        });
    }

    private void login() {
        String u = user.getText().toString().trim();
        String p = pass.getText().toString();
        if (u.isEmpty() || p.isEmpty()) {
            status.setText("Enter your username and password.");
            return;
        }
        run("Logging in...", "login", u, p, code.getText().toString().trim());
        pass.setText("");
    }

    /** Sends to the group if an id is given, otherwise to the typed username. */
    private void send(String group) {
        if (audio == null || (group == null && friend.getText().toString().trim().isEmpty())) {
            status.setText(group == null ? "Choose a file and enter a username." : "Choose a file first.");
            return;
        }
        setBusy(true, "Preparing audio...");
        File out = new File(getCacheDir(), "voice.m4a");
        out.delete();
        String to = group != null ? group : friend.getText().toString();
        String function = group != null ? "send_group" : "send";
        // Converts MP3 and other formats to the AAC audio Instagram expects
        Transformer transformer = new Transformer.Builder(this)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(new Transformer.Listener() {
                    @Override
                    public void onCompleted(Composition c, ExportResult r) {
                        run("Sending...", function, out.getAbsolutePath(), to);
                    }

                    @Override
                    public void onError(Composition c, ExportResult r, ExportException e) {
                        setBusy(false, "Could not convert this file: " + e.getMessage());
                    }
                })
                .build();
        EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(audio))
                .setRemoveVideo(true).build();
        transformer.start(item, out.getAbsolutePath());
    }

    private void loadGroups() {
        setBusy(true, "Loading your group chats...");
        worker.execute(() -> {
            try {
                String json = Python.getInstance().getModule("sender")
                        .callAttr("groups", getFilesDir().getAbsolutePath()).toString();
                JSONArray list = new JSONArray(json);
                String[] names = new String[list.length()];
                String[] ids = new String[list.length()];
                for (int i = 0; i < names.length; i++) {
                    names[i] = list.getJSONObject(i).getString("name");
                    ids[i] = list.getJSONObject(i).getString("id");
                }
                runOnUiThread(() -> {
                    if (names.length == 0) {
                        setBusy(false, "No group chats found in your recent chats.");
                        return;
                    }
                    setBusy(false, "");
                    new AlertDialog.Builder(this)
                            .setTitle("Choose a group")
                            .setItems(names, (dialog, which) -> {
                                groupId = ids[which];
                                groupName.setText("Group: " + names[which]);
                            })
                            .show();
                });
            } catch (Throwable e) {
                runOnUiThread(() -> setBusy(false, "Error: " + e.getMessage()));
            }
        });
    }

    /** Runs a Python function off the screen thread and shows its result. */
    private void run(String waiting, String function, Object... args) {
        setBusy(true, waiting);
        Object[] all = new Object[args.length + 1];
        all[0] = getFilesDir().getAbsolutePath();
        System.arraycopy(args, 0, all, 1, args.length);
        worker.execute(() -> {
            String message;
            try {
                PyObject module = Python.getInstance().getModule("sender");
                message = module.callAttr(function, all).toString();
            } catch (Throwable e) {
                message = "Error: " + e.getMessage();
            }
            String result = message;
            runOnUiThread(() -> {
                setBusy(false, result);
                refresh();
            });
        });
    }

    private void refresh() {
        worker.execute(() -> {
            try {
                boolean in = Python.getInstance().getModule("sender")
                        .callAttr("is_logged_in", getFilesDir().getAbsolutePath()).toBoolean();
                runOnUiThread(() -> {
                    loginBox.setVisibility(in ? View.GONE : View.VISIBLE);
                    sendBox.setVisibility(in ? View.VISIBLE : View.GONE);
                });
            } catch (Throwable e) {
                showError(e);
            }
        });
    }

    private void showError(Throwable e) {
        android.util.Log.e("AndroidRuntime", "VoiceSender error", e);
        runOnUiThread(() -> status.setText("Error: " + e.getMessage()));
    }

    private void setBusy(boolean busy, String message) {
        status.setText(message);
        for (LinearLayout box : new LinearLayout[]{loginBox, sendBox}) {
            for (int i = 0; i < box.getChildCount(); i++) box.getChildAt(i).setEnabled(!busy);
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == PICK_SESSION) {
            importSession(data.getData());
            return;
        }
        if (request != PICK_AUDIO) return;
        audio = data.getData();
        try (Cursor c = getContentResolver().query(audio, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                fileName.setText(c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)));
            }
        }
    }

    private void importSession(Uri source) {
        File copy = new File(getCacheDir(), "import.json");
        try (InputStream in = getContentResolver().openInputStream(source);
             OutputStream out = new FileOutputStream(copy)) {
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        } catch (Exception e) {
            status.setText("Could not read the file: " + e.getMessage());
            return;
        }
        run("Importing...", "import_session", copy.getAbsolutePath());
    }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private EditText field(LinearLayout box, String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        box.addView(e);
        return e;
    }

    private void button(LinearLayout box, String text, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(action);
        box.addView(b);
    }
}
