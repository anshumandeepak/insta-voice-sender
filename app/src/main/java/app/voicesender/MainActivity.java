package app.voicesender;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_AUDIO = 1;
    private static final int PICK_SESSION = 2;

    // Flat, warm dark palette: night green-black, ivory text, one brass accent
    private static final int PAPER = 0xFF121513;
    private static final int SURFACE = 0xFF1B201D;
    private static final int INK = 0xFFEFEAE0;
    private static final int MUTED = 0xFF929A91;
    private static final int LINE = 0xFF2C332E;
    private static final int ACCENT = 0xFFC8A96A;
    private static final int ON_ACCENT = 0xFF17150F;
    private static final int TINT = 0xFF25271F;
    private static final int ERROR = 0xFFE58B7B;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<View> controls = new ArrayList<>();
    private LinearLayout loginBox, sendBox, friendBox, groupBox, groupList;
    private EditText user, pass, code, friend;
    private TextView fileName, fileInfo, playButton, status, logout, friendTab, groupTab, loadGroups, sendButton, sendingAs;
    private LinearLayout emptyAudio, chosenAudio, passwordBox, sendBar;
    private WaveView wave;
    private MediaPlayer player;
    private String groupTitle;
    private ProgressBar progress;
    private Uri audio;
    private String groupId;
    private boolean toGroup;

    private LinearLayout accountList, webPane;
    private FrameLayout root;
    private WebView web;
    private TextView cancelAdd;
    private boolean addingAccount;
    private int accountCount;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = column();
        page.setPadding(dp(24), dp(28), dp(24), dp(32));

        buildHeader(page);
        buildLogin(page);
        buildSend(page);

        // The status line and Send button stay at the bottom of the screen
        LinearLayout bottom = column();
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        progress.setVisibility(View.INVISIBLE);
        add(bottom, progress, 0);
        status = text("", 14, MUTED);
        status.setGravity(Gravity.CENTER_HORIZONTAL);
        status.setPadding(dp(24), dp(4), dp(24), dp(4));
        status.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(Editable s) {
                status.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
            }
        });
        status.setVisibility(View.GONE);
        add(bottom, status, 0);
        sendBar = column();
        sendBar.setPadding(dp(24), dp(8), dp(24), dp(20));
        sendButton = primary("Send voice message", v -> send());
        add(sendBar, sendButton, 0);
        add(bottom, sendBar, 0);

        // Keeps a comfortable reading width on tablets
        int width = Math.min(getResources().getDisplayMetrics().widthPixels, dp(520));
        FrameLayout frame = new FrameLayout(this);
        frame.addView(page, new FrameLayout.LayoutParams(width, -2, Gravity.CENTER_HORIZONTAL));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(frame);
        LinearLayout screen = column();
        screen.setBackgroundColor(PAPER);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        screen.addView(bottom, new LinearLayout.LayoutParams(width, -2));
        screen.setGravity(Gravity.CENTER_HORIZONTAL);
        root = new FrameLayout(this);
        root.addView(screen);
        setContentView(root);

        showTab(false);
        refresh();
        takeShared(getIntent());
        worker.execute(() -> {
            try {
                Python.getInstance().getModule("sender").callAttr("self_check");
            } catch (Throwable e) {
                showError(e);
            }
        });
    }

    // ---------------------------------------------------------------- layout

    private void buildHeader(LinearLayout page) {
        LinearLayout row = row();
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.icon);
        row.addView(mark, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout titles = column();
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(serif("Voice Sender", 22, INK));
        sendingAs = text("Personal audio messenger", 12, MUTED);
        titles.addView(sendingAs);
        row.addView(titles);
        add(page, row, 0);
    }

    private void buildLogin(LinearLayout page) {
        loginBox = column();
        loginBox.setVisibility(View.GONE);
        TextView headline = serif("Your audio,\nas a voice note.", 34, INK);
        headline.setLineSpacing(0, 1.08f);
        add(loginBox, headline, 40);
        add(loginBox, text("Pick any recording on your device and send it on Instagram.", 15, MUTED), 12);
        add(loginBox, primary("Continue with Instagram", v -> openWebLogin()), 32);
        add(loginBox, text("Signs in on Instagram's own page. This app is unofficial, "
                + "so accounts that use it may be restricted.", 12, MUTED), 12);
        add(loginBox, divider(), 24);

        passwordBox = column();
        passwordBox.setVisibility(View.GONE);
        TextView toggle = link("Use username and password", v -> passwordBox.setVisibility(
                passwordBox.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        toggle.setGravity(Gravity.CENTER);
        add(loginBox, toggle, 4);
        user = input("Instagram username", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        add(passwordBox, user, 8);
        pass = input("Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        add(passwordBox, pass, 8);
        code = input("Two-factor code (if you use one)", InputType.TYPE_CLASS_NUMBER);
        add(passwordBox, code, 8);
        add(passwordBox, secondary("Log in", v -> login()), 12);
        add(loginBox, passwordBox, 0);

        TextView saved = link("Use a saved Termux login", v -> pick("*/*", PICK_SESSION));
        saved.setGravity(Gravity.CENTER);
        add(loginBox, saved, 0);
        cancelAdd = link("Cancel", v -> {
            addingAccount = false;
            refresh();
        });
        cancelAdd.setGravity(Gravity.CENTER);
        add(loginBox, cancelAdd, 0);
        add(page, loginBox, 0);
    }

    private void buildSend(LinearLayout page) {
        sendBox = column();
        sendBox.setVisibility(View.GONE);

        add(sendBox, label("Send from"), 28);
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        accountList = row();
        accountList.setGravity(Gravity.TOP);
        strip.addView(accountList);
        add(sendBox, strip, 12);

        add(sendBox, label("Recording"), 24);
        emptyAudio = column();
        emptyAudio.setGravity(Gravity.CENTER);
        emptyAudio.setPadding(dp(20), dp(30), dp(20), dp(30));
        GradientDrawable dashed = box(SURFACE, LINE);
        dashed.setStroke(dp(1), 0xFF6B6448, dp(6), dp(5));
        emptyAudio.setBackground(dashed);
        TextView choose = serif("Choose a recording", 19, INK);
        choose.setGravity(Gravity.CENTER);
        add(emptyAudio, choose, 0);
        TextView hint = text("MP3, M4A, WAV and other audio", 13, MUTED);
        hint.setGravity(Gravity.CENTER);
        add(emptyAudio, hint, 6);
        tappable(emptyAudio, v -> pick("audio/*", PICK_AUDIO));
        add(sendBox, emptyAudio, 12);

        chosenAudio = column();
        chosenAudio.setVisibility(View.GONE);
        chosenAudio.setPadding(dp(18), dp(18), dp(18), dp(10));
        chosenAudio.setBackground(box(SURFACE, LINE));
        fileName = serif("", 17, INK);
        fileName.setSingleLine(true);
        fileName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        add(chosenAudio, fileName, 0);
        LinearLayout playRow = row();
        playButton = text("\u25B6", 16, ON_ACCENT);
        playButton.setGravity(Gravity.CENTER);
        playButton.setBackground(circle(ACCENT, ACCENT));
        playButton.setContentDescription("Play or stop the recording");
        tappable(playButton, v -> togglePlay());
        playRow.addView(playButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        wave = new WaveView(this);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, dp(48), 1);
        wide.leftMargin = dp(14);
        playRow.addView(wave, wide);
        add(chosenAudio, playRow, 14);
        LinearLayout under = row();
        fileInfo = text("", 12, MUTED);
        under.addView(fileInfo, new LinearLayout.LayoutParams(0, -2, 1));
        under.addView(link("Replace", v -> pick("audio/*", PICK_AUDIO)));
        add(chosenAudio, under, 4);
        add(sendBox, chosenAudio, 12);

        add(sendBox, label("Send to"), 24);
        LinearLayout tabs = row();
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.setBackground(pill(SURFACE, LINE));
        friendTab = segment("Friend", false);
        groupTab = segment("Group chat", true);
        tabs.addView(friendTab, new LinearLayout.LayoutParams(0, -2, 1));
        tabs.addView(groupTab, new LinearLayout.LayoutParams(0, -2, 1));
        add(sendBox, tabs, 12);

        friendBox = column();
        friend = input("@ friend's username", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        add(friendBox, friend, 12);
        add(sendBox, friendBox, 0);

        groupBox = column();
        groupList = column();
        add(groupBox, groupList, 4);
        loadGroups = secondary("Show my group chats", v -> loadGroups());
        add(groupBox, loadGroups, 12);
        add(sendBox, groupBox, 0);

        logout = link("Remove this account from the app", v -> {
            clearGroups();
            run("Removing account", "logout");
        });
        logout.setTextColor(MUTED);
        logout.setGravity(Gravity.CENTER);
        add(sendBox, logout, 20);
        add(page, sendBox, 0);
    }

    private TextView segment(String title, boolean group) {
        TextView t = text(title, 15, INK);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(11), 0, dp(11));
        t.setOnClickListener(v -> showTab(group));
        controls.add(t);
        return t;
    }

    private void showTab(boolean group) {
        toGroup = group;
        friendBox.setVisibility(group ? View.GONE : View.VISIBLE);
        groupBox.setVisibility(group ? View.VISIBLE : View.GONE);
        friendTab.setTextColor(group ? MUTED : ON_ACCENT);
        groupTab.setTextColor(group ? ON_ACCENT : MUTED);
        friendTab.setBackground(group ? null : pill(ACCENT, ACCENT));
        groupTab.setBackground(group ? pill(ACCENT, ACCENT) : null);
        status.setText("");
    }

    // ---------------------------------------------------------------- audio

    private void useAudio(Uri uri) {
        stopPlaying();
        audio = uri;
        String name = uri.getLastPathSegment();
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                name = c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME));
            }
        } catch (Exception ignored) {
            // the file name is only cosmetic
        }
        fileName.setText(name);
        fileInfo.setText("Reading file");
        emptyAudio.setVisibility(View.GONE);
        chosenAudio.setVisibility(View.VISIBLE);
        wave.setLevels(new float[WaveView.BARS]);
        wave.setPlayed(0);
        status.setText("");
        new Thread(() -> {
            float[] levels = new float[WaveView.BARS];
            String info = "Audio file";
            try (MediaMetadataRetriever meta = new MediaMetadataRetriever()) {
                meta.setDataSource(this, uri);
                long seconds = Long.parseLong(meta.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000;
                info = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
                levels = WaveView.read(this, uri);
            } catch (Exception e) {
                android.util.Log.w("VoiceSender", "Could not preview", e);
            }
            float[] found = levels;
            String details = info;
            runOnUiThread(() -> {
                if (!uri.equals(audio)) return;
                wave.setLevels(found);
                fileInfo.setText(details);
                android.util.Log.i("VoiceSender", "preview ready " + details);
            });
        }).start();
    }

    private void togglePlay() {
        if (player != null) {
            stopPlaying();
            return;
        }
        try {
            player = new MediaPlayer();
            player.setDataSource(this, audio);
            player.setOnCompletionListener(p -> stopPlaying());
            player.prepare();
            player.start();
            playButton.setText("\u25A0");
            tick();
        } catch (Exception e) {
            stopPlaying();
            fail("This file can't be played.");
        }
    }

    private void tick() {
        if (player == null) return;
        wave.setPlayed((float) player.getCurrentPosition() / Math.max(1, player.getDuration()));
        wave.postDelayed(this::tick, 60);
    }

    private void stopPlaying() {
        if (player != null) {
            player.release();
            player = null;
        }
        playButton.setText("\u25B6");
        wave.setPlayed(0);
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopPlaying();
    }

    /** Takes a file that another app shared to this one. */
    private void takeShared(Intent intent) {
        if (!Intent.ACTION_SEND.equals(intent.getAction())) return;
        Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (uri == null) return;
        // Refuse paths into the app's own private files, where logins are kept
        File open = getExternalFilesDir(null);
        boolean safe = "content".equals(uri.getScheme()) || (open != null && uri.getPath() != null
                && !uri.getPath().contains("..") && uri.getPath().contains("/Android/data/" + getPackageName()));
        if (safe) useAudio(uri);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        takeShared(intent);
    }

    // ---------------------------------------------------------------- actions

    private void pick(String type, int request) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(type);
        startActivityForResult(intent, request);
    }

    private void login() {
        String u = user.getText().toString().trim();
        String p = pass.getText().toString();
        if (u.isEmpty() || p.isEmpty()) {
            fail("Enter your username and password.");
            return;
        }
        hideKeyboard();
        run("Logging in", "login", u, p, code.getText().toString().trim());
        pass.setText("");
    }

    private void send() {
        stopPlaying();
        hideKeyboard();
        String to = toGroup ? groupId : friend.getText().toString().trim();
        if (audio == null) {
            fail("Choose an audio file first.");
            return;
        }
        if (to == null || to.isEmpty()) {
            fail(toGroup ? "Choose a group chat first." : "Enter your friend's username.");
            return;
        }
        String function = toGroup ? "send_group" : "send";
        setBusy(true, "Preparing audio");
        File out = new File(getCacheDir(), "voice.m4a");
        out.delete();
        // Converts MP3 and other formats to the AAC audio Instagram expects
        Transformer transformer = new Transformer.Builder(this)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(new Transformer.Listener() {
                    @Override
                    public void onCompleted(Composition c, ExportResult r) {
                        run("Sending", function, out.getAbsolutePath(), to);
                    }

                    @Override
                    public void onError(Composition c, ExportResult r, ExportException e) {
                        setBusy(false, "");
                        fail("This file could not be converted: " + e.getMessage());
                    }
                })
                .build();
        EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(audio))
                .setRemoveVideo(true).build();
        transformer.start(item, out.getAbsolutePath());
    }

    private void loadGroups() {
        setBusy(true, "Loading your group chats");
        worker.execute(() -> {
            try {
                String json = Python.getInstance().getModule("sender")
                        .callAttr("groups", getFilesDir().getAbsolutePath()).toString();
                JSONArray list = new JSONArray(json);
                runOnUiThread(() -> {
                    clearGroups();
                    setBusy(false, list.length() == 0 ? "No group chats in your recent chats." : "");
                    for (int i = 0; i < list.length(); i++) addGroup(list.optJSONObject(i));
                    loadGroups.setText("Refresh list");
                });
            } catch (Throwable e) {
                showError(e);
            }
        });
    }

    private void addGroup(JSONObject group) {
        String id = group.optString("id");
        TextView item = text(group.optString("name"), 16, INK);
        item.setPadding(dp(16), dp(16), dp(16), dp(16));
        item.setBackground(box(SURFACE, LINE));
        item.setOnClickListener(v -> {
            groupId = id;
            for (int i = 0; i < groupList.getChildCount(); i++) {
                View other = groupList.getChildAt(i);
                other.setBackground(box(SURFACE, other == item ? ACCENT : LINE));
            }
            item.setBackground(box(TINT, ACCENT));
            status.setText("");
        });
        controls.add(item);
        add(groupList, item, 8);
    }

    private void clearGroups() {
        groupId = null;
        for (int i = 0; i < groupList.getChildCount(); i++) controls.remove(groupList.getChildAt(i));
        groupList.removeAllViews();
        loadGroups.setText("Show my group chats");
    }

    /** Runs a Python function off the screen thread and shows its result. */
    private void run(String waiting, String function, Object... args) {
        setBusy(true, waiting);
        Object[] all = new Object[args.length + 1];
        all[0] = getFilesDir().getAbsolutePath();
        System.arraycopy(args, 0, all, 1, args.length);
        worker.execute(() -> {
            try {
                PyObject module = Python.getInstance().getModule("sender");
                String result = module.callAttr(function, all).toString();
                runOnUiThread(() -> {
                    if (function.startsWith("login") || function.equals("import_session")) {
                        addingAccount = false;
                        clearGroups();
                    }
                    setBusy(false, result);
                    refresh();
                });
            } catch (Throwable e) {
                showError(e);
                refresh();
            }
        });
    }

    /** Redraws the account list and shows either the sign-in or the send screen. */
    private void refresh() {
        worker.execute(() -> {
            try {
                JSONObject data = new JSONObject(Python.getInstance().getModule("sender")
                        .callAttr("accounts", getFilesDir().getAbsolutePath()).toString());
                runOnUiThread(() -> showAccounts(data));
            } catch (Throwable e) {
                showError(e);
            }
        });
    }

    private void showAccounts(JSONObject data) {
        JSONArray list = data.optJSONArray("list");
        String active = data.optString("active");
        accountCount = list.length();
        for (int i = 0; i < accountList.getChildCount(); i++) controls.remove(accountList.getChildAt(i));
        accountList.removeAllViews();
        String activeName = null;
        for (int i = 0; i < accountCount; i++) {
            JSONObject account = list.optJSONObject(i);
            String id = account.optString("id");
            String name = account.optString("name");
            boolean selected = id.equals(active);
            if (selected) activeName = name;
            addAccountCircle(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT),
                    name, selected, v -> {
                        if (selected) return;
                        clearGroups();
                        run("Switching account", "switch", id);
                    });
        }
        addAccountCircle("+", "Add", false, v -> {
            addingAccount = true;
            user.setText("");
            code.setText("");
            status.setText("");
            refresh();
        });
        boolean signIn = accountCount == 0 || addingAccount;
        loginBox.setVisibility(signIn ? View.VISIBLE : View.GONE);
        sendBox.setVisibility(signIn ? View.GONE : View.VISIBLE);
        sendBar.setVisibility(signIn ? View.GONE : View.VISIBLE);
        sendingAs.setText(signIn || activeName == null ? "Personal audio messenger" : "Sending as " + activeName);
        cancelAdd.setVisibility(accountCount > 0 ? View.VISIBLE : View.GONE);
    }

    private void addAccountCircle(String letter, String name, boolean selected, View.OnClickListener action) {
        LinearLayout item = column();
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView disc = serif(letter, 22, selected ? ACCENT : MUTED);
        disc.setGravity(Gravity.CENTER);
        disc.setBackground(circle(selected ? TINT : SURFACE, selected ? ACCENT : LINE));
        item.addView(disc, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView caption = text(name, 12, selected ? INK : MUTED);
        caption.setGravity(Gravity.CENTER);
        caption.setSingleLine(true);
        caption.setEllipsize(TextUtils.TruncateAt.END);
        caption.setPadding(0, dp(6), 0, 0);
        item.addView(caption, new LinearLayout.LayoutParams(dp(76), -2));
        tappable(item, action);
        accountList.addView(item);
    }

    // ---------------------------------------------------------------- web sign-in

    /** Shows the real instagram.com sign-in page and keeps the session it creates. */
    private void openWebLogin() {
        hideKeyboard();
        CookieManager cookies = CookieManager.getInstance();
        cookies.removeAllCookies(null);  // so a second account can sign in

        webPane = column();
        webPane.setBackgroundColor(PAPER);
        webPane.setClickable(true);
        LinearLayout bar = row();
        bar.setPadding(dp(16), dp(8), dp(16), dp(8));
        bar.addView(text("instagram.com", 15, INK), new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = text("Close", 15, ACCENT);
        close.setPadding(dp(12), dp(10), dp(4), dp(10));
        close.setOnClickListener(v -> closeWebLogin());
        bar.addView(close);
        webPane.addView(bar);

        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // Stay on secure Instagram and Facebook pages
                Uri url = request.getUrl();
                String host = String.valueOf(url.getHost());
                boolean allowed = "https".equals(url.getScheme())
                        && (host.equals("instagram.com") || host.endsWith(".instagram.com")
                        || host.equals("facebook.com") || host.endsWith(".facebook.com"));
                return !allowed;
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
                checkSignedIn();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                checkSignedIn();
            }
        });
        webPane.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(webPane);
        web.loadUrl("https://www.instagram.com/accounts/login/");
    }

    private void checkSignedIn() {
        if (web == null) return;
        String all = CookieManager.getInstance().getCookie("https://www.instagram.com");
        if (all == null) return;
        for (String part : all.split(";")) {
            String cookie = part.trim();
            if (cookie.startsWith("sessionid=") && cookie.length() > 40) {
                closeWebLogin();
                addingAccount = false;
                clearGroups();
                run("Signing in", "login_session", cookie.substring("sessionid=".length()));
                return;
            }
        }
    }

    private void closeWebLogin() {
        if (webPane == null) return;
        WebView old = web;
        web = null;
        root.removeView(webPane);
        webPane = null;
        old.post(old::destroy);
        CookieManager.getInstance().removeAllCookies(null);
    }

    @Override
    public void onBackPressed() {
        if (web != null) {
            if (web.canGoBack()) web.goBack();
            else closeWebLogin();
        } else if (addingAccount && accountCount > 0) {
            addingAccount = false;
            refresh();
        } else {
            super.onBackPressed();
        }
    }

    private void showError(Throwable e) {
        android.util.Log.e("AndroidRuntime", "VoiceSender error", e);
        // Drops the Python class name, so only the readable sentence is shown
        String message = String.valueOf(e.getMessage()).replaceFirst("^(\\w+(Error|Exception): )+", "");
        runOnUiThread(() -> {
            setBusy(false, "");
            fail(message);
        });
    }

    private void fail(String message) {
        status.setTextColor(ERROR);
        status.setText(message);
    }

    private void setBusy(boolean busy, String message) {
        status.setTextColor(MUTED);
        status.setText(message);
        progress.setVisibility(busy ? View.VISIBLE : View.INVISIBLE);
        for (View v : controls) {
            v.setEnabled(!busy);
            v.setAlpha(busy ? 0.5f : 1f);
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
        if (request == PICK_AUDIO) useAudio(data.getData());
    }

    private void importSession(Uri source) {
        File copy = new File(getCacheDir(), "import.json");
        try (InputStream in = getContentResolver().openInputStream(source);
             OutputStream out = new FileOutputStream(copy)) {
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        } catch (Exception e) {
            fail("Could not read the file: " + e.getMessage());
            return;
        }
        run("Importing", "import_session", copy.getAbsolutePath());
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) return;
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(focus.getWindowToken(), 0);
        focus.clearFocus();
    }

    // ---------------------------------------------------------------- pieces

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private LinearLayout row() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }

    private void add(ViewGroup parent, View child, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,
                child.getLayoutParams() != null ? child.getLayoutParams().height : -2);
        p.topMargin = dp(top);
        parent.addView(child, p);
    }

    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private TextView label(String value) {
        TextView t = text(value.toUpperCase(Locale.ROOT), 11, MUTED);
        t.setLetterSpacing(0.14f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(1)));
        return v;
    }

    private GradientDrawable box(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();  // a flat fill and border, no gradient
        d.setColor(fill);
        d.setStroke(dp(1), stroke);
        d.setCornerRadius(dp(6));
        return d;
    }

    private void tappable(View v, View.OnClickListener action) {
        if (v.getBackground() != null) {
            v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), v.getBackground(), null));
        }
        v.setOnClickListener(action);
        controls.add(v);
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setTypeface(Typeface.SANS_SERIF);  // password fields default to monospace
        e.setTextSize(16);
        e.setTextColor(INK);
        e.setHintTextColor(0xFF6F776F);
        e.setBackground(box(SURFACE, LINE));
        e.setPadding(dp(16), dp(16), dp(16), dp(16));
        e.setOnFocusChangeListener((v, focused) -> v.setBackground(box(SURFACE, focused ? ACCENT : LINE)));
        controls.add(e);
        return e;
    }

    private TextView primary(String value, View.OnClickListener action) {
        TextView b = text(value, 16, ON_ACCENT);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(17), dp(16), dp(17));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), pill(ACCENT, ACCENT), null));
        b.setOnClickListener(action);
        controls.add(b);
        return b;
    }

    private TextView secondary(String value, View.OnClickListener action) {
        TextView b = primary(value, action);
        b.setTextColor(ACCENT);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), pill(PAPER, ACCENT), null));
        return b;
    }

    private TextView serif(String value, int size, int color) {
        TextView t = text(value, size, color);
        t.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        return t;
    }

    private GradientDrawable pill(int fill, int stroke) {
        GradientDrawable d = box(fill, stroke);
        d.setCornerRadius(dp(40));
        return d;
    }

    private GradientDrawable circle(int fill, int stroke) {
        GradientDrawable d = box(fill, stroke);
        d.setShape(GradientDrawable.OVAL);
        return d;
    }

    private TextView link(String value, View.OnClickListener action) {
        TextView t = text(value, 14, ACCENT);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(dp(4), dp(12), dp(4), dp(12));
        t.setOnClickListener(action);
        controls.add(t);
        return t;
    }
}
