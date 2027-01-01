package app.voicesender;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_AUDIO = 1;
    private static final int PICK_SESSION = 2;

    // One flat palette: warm paper, dark ink, a single deep green
    private static final int PAPER = 0xFFF7F5F0;
    private static final int SURFACE = 0xFFFFFFFF;
    private static final int INK = 0xFF1A1A18;
    private static final int MUTED = 0xFF6F6C64;
    private static final int LINE = 0xFFDEDAD0;
    private static final int ACCENT = 0xFF1F3D33;
    private static final int ERROR = 0xFF9B2C1F;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<View> controls = new ArrayList<>();
    private LinearLayout loginBox, sendBox, friendBox, groupBox, groupList;
    private EditText user, pass, code, friend;
    private TextView fileName, fileAction, status, logout, friendTab, groupTab, loadGroups, sendButton;
    private View friendLine, groupLine;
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

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        progress.setVisibility(View.INVISIBLE);
        add(page, progress, 20);
        status = text("", 14, MUTED);
        status.setGravity(Gravity.CENTER_HORIZONTAL);
        add(page, status, 4);

        // Keeps a comfortable reading width on tablets
        int width = Math.min(getResources().getDisplayMetrics().widthPixels, dp(520));
        FrameLayout frame = new FrameLayout(this);
        frame.addView(page, new FrameLayout.LayoutParams(width, -2, Gravity.CENTER_HORIZONTAL));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.addView(frame);
        root = new FrameLayout(this);
        root.addView(scroll);
        setContentView(root);

        showTab(false);
        refresh();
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
        TextView title = text("Voice Sender", 30, INK);
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        add(page, row, 0);
        add(page, text("Send an audio file as an Instagram voice message.", 14, MUTED), 4);
        add(page, divider(), 20);
    }

    private void buildLogin(LinearLayout page) {
        loginBox = column();
        loginBox.setVisibility(View.GONE);
        add(loginBox, primary("Continue with Instagram", v -> openWebLogin()), 24);
        add(loginBox, text("Opens Instagram's own sign-in page. This is an unofficial app, "
                + "so Instagram may restrict accounts that use it.", 13, MUTED), 10);
        add(loginBox, divider(), 20);
        add(loginBox, text("Or use your password", 14, INK), 16);
        add(loginBox, label("Username"), 16);
        user = input("Your Instagram username", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        add(loginBox, user, 8);
        add(loginBox, label("Password"), 16);
        pass = input("Your password", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        add(loginBox, pass, 8);
        add(loginBox, label("Two-factor code"), 16);
        code = input("Leave empty if you don't use one", InputType.TYPE_CLASS_NUMBER);
        add(loginBox, code, 8);
        add(loginBox, primary("Log in", v -> login()), 24);
        TextView saved = link("Use a saved Termux login", v -> pick("*/*", PICK_SESSION));
        saved.setGravity(Gravity.CENTER);
        add(loginBox, saved, 8);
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

        add(sendBox, label("Account"), 24);
        accountList = column();
        add(sendBox, accountList, 0);
        LinearLayout actions = row();
        actions.addView(link("Add another account", v -> {
            addingAccount = true;
            user.setText("");
            code.setText("");
            status.setText("");
            refresh();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        logout = link("Remove selected", v -> {
            clearGroups();
            run("Removing account", "logout");
        });
        actions.addView(logout);
        add(sendBox, actions, 0);

        add(sendBox, label("Audio"), 16);
        LinearLayout file = row();
        file.setBackground(box(SURFACE, LINE));
        file.setPadding(dp(16), dp(18), dp(16), dp(18));
        fileName = text("No file selected", 16, MUTED);
        fileName.setSingleLine(true);
        fileName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        file.addView(fileName, new LinearLayout.LayoutParams(0, -2, 1));
        fileAction = text("Browse", 14, ACCENT);
        fileAction.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        fileAction.setPadding(dp(12), 0, 0, 0);
        file.addView(fileAction);
        tappable(file, v -> pick("audio/*", PICK_AUDIO));
        add(sendBox, file, 8);

        add(sendBox, label("Send to"), 24);
        LinearLayout tabs = row();
        friendTab = text("Friend", 16, INK);
        groupTab = text("Group chat", 16, INK);
        friendLine = new View(this);
        groupLine = new View(this);
        tabs.addView(tab(friendTab, friendLine, false), new LinearLayout.LayoutParams(0, -2, 1));
        tabs.addView(tab(groupTab, groupLine, true), new LinearLayout.LayoutParams(0, -2, 1));
        add(sendBox, tabs, 0);

        friendBox = column();
        friend = input("Friend's username", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        add(friendBox, friend, 16);
        add(sendBox, friendBox, 0);

        groupBox = column();
        groupList = column();
        add(groupBox, groupList, 12);
        loadGroups = link("Show my group chats", v -> loadGroups());
        add(groupBox, loadGroups, 4);
        add(sendBox, groupBox, 0);

        sendButton = primary("Send voice message", v -> send());
        add(sendBox, sendButton, 24);
        add(page, sendBox, 0);
    }

    private View tab(TextView title, View line, boolean group) {
        LinearLayout box = column();
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(12), 0, dp(12));
        box.addView(title);
        box.addView(line, new LinearLayout.LayoutParams(-1, dp(2)));
        tappable(box, v -> showTab(group));
        return box;
    }

    private void showTab(boolean group) {
        toGroup = group;
        friendBox.setVisibility(group ? View.GONE : View.VISIBLE);
        groupBox.setVisibility(group ? View.VISIBLE : View.GONE);
        friendTab.setTextColor(group ? MUTED : INK);
        groupTab.setTextColor(group ? INK : MUTED);
        friendLine.setBackgroundColor(group ? LINE : ACCENT);
        groupLine.setBackgroundColor(group ? ACCENT : LINE);
        status.setText("");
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
            item.setBackground(box(0xFFE8EEEA, ACCENT));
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
        for (int i = 0; i < accountCount; i++) {
            JSONObject account = list.optJSONObject(i);
            String id = account.optString("id");
            boolean selected = id.equals(active);
            TextView item = text((selected ? "\u25CF   " : "\u25CB   ") + account.optString("name"),
                    16, selected ? INK : MUTED);
            item.setPadding(dp(16), dp(15), dp(16), dp(15));
            item.setBackground(box(selected ? 0xFFE8EEEA : SURFACE, selected ? ACCENT : LINE));
            tappable(item, v -> {
                if (selected) return;
                clearGroups();
                run("Switching account", "switch", id);
            });
            add(accountList, item, 8);
        }
        boolean signIn = accountCount == 0 || addingAccount;
        loginBox.setVisibility(signIn ? View.VISIBLE : View.GONE);
        sendBox.setVisibility(signIn ? View.GONE : View.VISIBLE);
        logout.setVisibility(signIn ? View.GONE : View.VISIBLE);
        cancelAdd.setVisibility(accountCount > 0 ? View.VISIBLE : View.GONE);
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
        if (request != PICK_AUDIO) return;
        audio = data.getData();
        try (Cursor c = getContentResolver().query(audio, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                fileName.setText(c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)));
                fileName.setTextColor(INK);
                fileAction.setText("Change");
                status.setText("");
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
        TextView t = text(value.toUpperCase(java.util.Locale.ROOT), 11, MUTED);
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
            v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x14000000), v.getBackground(), null));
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
        e.setHintTextColor(0xFF9B978D);
        e.setBackground(box(SURFACE, LINE));
        e.setPadding(dp(16), dp(16), dp(16), dp(16));
        e.setOnFocusChangeListener((v, focused) -> v.setBackground(box(SURFACE, focused ? ACCENT : LINE)));
        controls.add(e);
        return e;
    }

    private TextView primary(String value, View.OnClickListener action) {
        TextView b = text(value, 16, SURFACE);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(17), dp(16), dp(17));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), box(ACCENT, ACCENT), null));
        b.setOnClickListener(action);
        controls.add(b);
        return b;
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
