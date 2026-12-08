package com.dheeraj.murmur;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    // Filled in at deploy time; can also be changed in the app's server settings.
    private static final String DEFAULT_SERVER = "https://murmur.dheerajp45.workers.dev";

    private static final int REQ_MIC = 1;
    private static final String PREFS = "murmur";
    private static final int COLOR_RED = Color.parseColor("#E5484D");

    private SharedPreferences prefs;
    private boolean night;
    private int cBg, cText, cMuted, cFaint, cLine, cSurface, cSurface2;

    private TextView status;
    private TextView live;
    private EditText input;
    private ImageButton micBtn;
    private Button saveBtn;
    private SpeechRecognizer recognizer;
    private boolean listening = false;

    // auth screen
    private TextView authErr;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable startRunnable = this::beginSession;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        applyTheme();
        getWindow().setStatusBarColor(cBg);
        getWindow().setNavigationBarColor(cBg);
        int flags = 0;
        if (!night) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
        handleAuthLink(getIntent());
        buildUi();
        handleShareIntent(getIntent());
        flushQueue();
    }

    private void applyTheme() {
        int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        night = mode == Configuration.UI_MODE_NIGHT_YES;
        cBg = Color.parseColor(night ? "#0A0A0B" : "#FAFAF9");
        cText = Color.parseColor(night ? "#E8E8E8" : "#141415");
        cMuted = Color.parseColor(night ? "#8A8A8E" : "#6B6B70");
        cFaint = Color.parseColor(night ? "#55555C" : "#9A9AA0");
        cLine = Color.parseColor(night ? "#222226" : "#E4E4E2");
        cSurface = Color.parseColor(night ? "#121215" : "#FFFFFF");
        cSurface2 = Color.parseColor(night ? "#17171B" : "#F0F0EE");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        boolean changed = handleAuthLink(intent);
        handleShareIntent(intent);
        if (changed) buildUi();
    }

    @Override
    protected void onStop() {
        if (listening) stopListening();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        executor.shutdown();
        super.onDestroy();
    }

    private boolean handleAuthLink(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) {
            return false;
        }
        Uri data = intent.getData();
        if (!"murmur".equals(data.getScheme()) || !"auth".equals(data.getHost())) return false;
        String token = data.getQueryParameter("token");
        String user = data.getQueryParameter("username");
        if (token == null || token.isEmpty()) return false;
        prefs.edit()
                .putString("session", token)
                .putString("username", user == null ? "" : user)
                .apply();
        return true;
    }

    private void handleShareIntent(Intent intent) {
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())
                && "text/plain".equals(intent.getType()) && input != null) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && !shared.isEmpty()) {
                input.setText(shared);
                status.setText("shared text ready - tap save");
            }
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rect(int fill, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable rectStroke(int fill, int radiusDp, int strokeColor) {
        GradientDrawable d = rect(fill, radiusDp);
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private String session() {
        return prefs.getString("session", "");
    }

    private String username() {
        return prefs.getString("username", "");
    }

    private String server() {
        return prefs.getString("server", DEFAULT_SERVER);
    }

    // ---------- screens ----------

    private void buildUi() {
        if (session().isEmpty()) buildAuthUi();
        else buildNotesUi();
    }

    private LinearLayout newRoot(ScrollView scroll) {
        scroll.setBackgroundColor(cBg);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(28));
        scroll.addView(root);
        return root;
    }

    private void addHeader(LinearLayout root) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("MURMUR");
        title.setTextSize(15);
        title.setLetterSpacing(0.22f);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(cText);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button settingsBtn = new Button(this);
        settingsBtn.setText("⚙");
        settingsBtn.setTextSize(16);
        settingsBtn.setTextColor(cMuted);
        settingsBtn.setMinWidth(0);
        settingsBtn.setMinimumWidth(0);
        settingsBtn.setPadding(dp(10), 0, dp(10), 0);
        settingsBtn.setBackground(rect(Color.TRANSPARENT, 6));
        settingsBtn.setOnClickListener(v -> openSettings());
        header.addView(settingsBtn, new LinearLayout.LayoutParams(dp(44), dp(40)));
        root.addView(header);

        TextView subtitle = new TextView(this);
        subtitle.setText("speak on your phone - read here");
        subtitle.setTextSize(12);
        subtitle.setTextColor(cMuted);
        subtitle.setPadding(0, dp(4), 0, dp(20));
        root.addView(subtitle);
    }

    private void buildAuthUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = newRoot(scroll);
        addHeader(root);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(rectStroke(cSurface, 12, cLine));

        TextView title = new TextView(this);
        title.setText("welcome");
        title.setTextSize(15);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(cText);
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText("log in with google to see your notes");
        sub.setTextSize(11);
        sub.setTextColor(cMuted);
        sub.setPadding(0, dp(4), 0, dp(16));
        card.addView(sub);

        Button google = new Button(this);
        google.setText("continue with Google");
        google.setTextSize(13);
        google.setTypeface(Typeface.MONOSPACE);
        google.setTextColor(cBg);
        google.setAllCaps(false);
        google.setBackground(rect(cText, 6));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        google.setLayoutParams(blp);
        google.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(server().replaceAll("/+$", "") + "/auth/google/start?redirect=app")));
            } catch (Exception e) {
                authErr.setText("no browser found on this phone");
            }
        });
        card.addView(google);

        authErr = new TextView(this);
        authErr.setTextSize(11);
        authErr.setTextColor(COLOR_RED);
        authErr.setMinHeight(dp(18));
        authErr.setPadding(dp(2), dp(10), 0, 0);
        card.addView(authErr);

        root.addView(card);

        TextView hint = new TextView(this);
        hint.setText("after signing in, you'll come back to the app automatically");
        hint.setTextSize(10);
        hint.setTextColor(cFaint);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(16), 0, 0);
        root.addView(hint);

        setContentView(scroll);
    }

    private void buildNotesUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = newRoot(scroll);
        addHeader(root);

        // Mic button
        micBtn = new ImageButton(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(120), dp(120));
        mlp.gravity = Gravity.CENTER_HORIZONTAL;
        mlp.topMargin = dp(8);
        micBtn.setLayoutParams(mlp);
        micBtn.setPadding(dp(38), dp(38), dp(38), dp(38));
        micBtn.setScaleType(ImageButton.ScaleType.CENTER_INSIDE);
        micBtn.setOnClickListener(v -> {
            if (listening) stopListening(); else startListening();
        });
        root.addView(micBtn);
        updateMicUi();

        status = new TextView(this);
        status.setTextSize(11);
        status.setTypeface(Typeface.MONOSPACE);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(cMuted);
        status.setPadding(0, dp(14), 0, dp(2));
        status.setText("tap the mic and start speaking");
        root.addView(status);

        live = new TextView(this);
        live.setTextSize(12);
        live.setGravity(Gravity.CENTER);
        live.setTextColor(cMuted);
        live.setTypeface(Typeface.defaultFromStyle(Typeface.ITALIC));
        live.setPadding(dp(12), 0, dp(12), dp(10));
        root.addView(live);

        // Text area
        input = new EditText(this);
        input.setHint("your dictation appears here - edit before saving");
        input.setHintTextColor(cFaint);
        input.setTextColor(cText);
        input.setMinLines(5);
        input.setGravity(Gravity.TOP);
        input.setTextSize(15);
        input.setPadding(dp(12), dp(12), dp(12), dp(12));
        input.setBackground(rectStroke(cSurface, 6, cLine));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150));
        input.setLayoutParams(ilp);
        root.addView(input);

        // Save
        saveBtn = new Button(this);
        saveBtn.setText("save to laptop");
        saveBtn.setTextSize(13);
        saveBtn.setTypeface(Typeface.MONOSPACE);
        saveBtn.setTextColor(cBg);
        saveBtn.setAllCaps(false);
        saveBtn.setBackground(rect(cText, 6));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        slp.topMargin = dp(14);
        saveBtn.setLayoutParams(slp);
        saveBtn.setOnClickListener(v -> saveNote());
        root.addView(saveBtn);

        TextView footer = new TextView(this);
        footer.setText("signed in as " + username() + " - " + server().replace("https://", ""));
        footer.setTextSize(10);
        footer.setTypeface(Typeface.MONOSPACE);
        footer.setTextColor(cFaint);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(16), 0, 0);
        root.addView(footer);

        setContentView(scroll);
    }

    private void updateMicUi() {
        if (micBtn == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(listening ? COLOR_RED : cText);
        micBtn.setBackground(bg);
        micBtn.setImageResource(listening ? R.drawable.ic_stop : R.drawable.ic_mic);
        micBtn.setImageTintList(ColorStateList.valueOf(listening ? Color.WHITE : cBg));
    }

    // ---------- speech ----------

    private void startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.setText("no speech recognition service on this phone");
            return;
        }
        ensureRecognizer();
        listening = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateMicUi();
        beginSession();
    }

    private void stopListening() {
        listening = false;
        main.removeCallbacks(startRunnable);
        if (recognizer != null) recognizer.cancel();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateMicUi();
        live.setText("");
        status.setText("stopped - edit the text, then save");
    }

    private void scheduleRestart(int delayMs) {
        if (!listening) return;
        main.removeCallbacks(startRunnable);
        main.postDelayed(startRunnable, delayMs);
    }

    private void beginSession() {
        if (!listening || recognizer == null) return;
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            scheduleRestart(800);
        }
    }

    private void ensureRecognizer() {
        if (recognizer != null) return;
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                status.setText("● listening");
            }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onError(int error) {
                if (!listening) return;
                switch (error) {
                    case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                        status.setText("microphone permission needed");
                        stopListening();
                        break;
                    case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                        status.setText("restarting...");
                        scheduleRestart(1200);
                        break;
                    case SpeechRecognizer.ERROR_NETWORK:
                    case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                        status.setText("network issue - retrying");
                        scheduleRestart(2000);
                        break;
                    case SpeechRecognizer.ERROR_AUDIO:
                        status.setText("mic hiccup - retrying");
                        scheduleRestart(900);
                        break;
                    case SpeechRecognizer.ERROR_NO_MATCH:
                    case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    default:
                        status.setText("● listening");
                        scheduleRestart(500);
                        break;
                }
            }
            @Override public void onResults(Bundle results) {
                ArrayList<String> matches =
                        results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) commit(matches.get(0));
                live.setText("");
                if (listening) {
                    status.setText("● listening");
                    scheduleRestart(400);
                }
            }
            @Override public void onPartialResults(Bundle partialResults) {
                ArrayList<String> partial =
                        partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null && !partial.isEmpty()) {
                    live.setText(Romanizer.romanize(partial.get(0)));
                }
            }
            @Override public void onEvent(int eventType, Bundle params) {}
        });
    }

    private void commit(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String out = Romanizer.romanize(text.trim());
        String existing = input.getText().toString();
        String sep = existing.isEmpty() || existing.endsWith(" ") ? "" : " ";
        input.setText(existing + sep + out);
        input.setSelection(input.getText().length());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_MIC) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startListening();
            } else {
                status.setText("microphone permission is needed to dictate");
            }
        }
    }

    // ---------- sync ----------

    private void saveNote() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "Nothing to save", Toast.LENGTH_SHORT).show();
            return;
        }
        saveBtn.setEnabled(false);
        status.setText("saving...");
        executor.execute(() -> {
            int code = postNote(text);
            main.post(() -> {
                if (code == 401) {
                    Toast.makeText(this, "Session expired - log in again", Toast.LENGTH_LONG).show();
                    prefs.edit().remove("session").remove("username").apply();
                    buildUi();
                    return;
                }
                saveBtn.setEnabled(true);
                if (code >= 200 && code < 300) {
                    input.setText("");
                    status.setText("saved - check your laptop");
                    flushQueue();
                } else {
                    queueAdd(text);
                    input.setText("");
                    status.setText("offline - saved on phone, will retry");
                }
            });
        });
    }

    private int postNote(String text) {
        HttpURLConnection c = null;
        try {
            String base = server().replaceAll("/+$", "");
            URL url = new URL(base + "/notes");
            c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + session());
            JSONObject body = new JSONObject();
            body.put("text", text);
            body.put("device", Build.MODEL);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes("UTF-8"));
            }
            return c.getResponseCode();
        } catch (Exception e) {
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void queueAdd(String text) {
        try {
            JSONArray arr = new JSONArray(prefs.getString("queue", "[]"));
            arr.put(text);
            prefs.edit().putString("queue", arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void flushQueue() {
        if (session().isEmpty()) return;
        String raw = prefs.getString("queue", "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            if (arr.length() == 0) return;
            executor.execute(() -> {
                JSONArray left = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    String t = arr.optString(i);
                    if (t.isEmpty()) continue;
                    int code = postNote(t);
                    if (code == 401 || code == -1 || code >= 500) left.put(t);
                }
                prefs.edit().putString("queue", left.toString()).apply();
            });
        } catch (Exception ignored) {}
    }

    private void openSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);

        EditText serverInput = new EditText(this);
        serverInput.setHint("https://murmur.your-name.workers.dev");
        serverInput.setText(server());
        serverInput.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(serverInput);

        int dialogTheme = night
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;

        AlertDialog.Builder b = new AlertDialog.Builder(this, dialogTheme)
                .setTitle("Server settings")
                .setView(box)
                .setPositiveButton("Save", (d, w) ->
                        prefs.edit().putString("server", serverInput.getText().toString().trim()).apply())
                .setNegativeButton("Cancel", null);
        if (!session().isEmpty()) {
            b.setNeutralButton("Log out", (d, w) -> {
                prefs.edit().remove("session").remove("username").apply();
                buildUi();
            });
        }
        b.show();
    }
}
