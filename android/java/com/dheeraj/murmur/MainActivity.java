package com.dheeraj.murmur;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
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
    private static final String DEFAULT_SERVER = "https://murmur.dheerajpanyam45.workers.dev";
    private static final String DEFAULT_TOKEN = "mr-1b3ba86640ed420f9884c115";

    private static final int REQ_MIC = 1;
    private static final String PREFS = "murmur";

    private static final int COLOR_BG = Color.parseColor("#0F1115");
    private static final int COLOR_CARD = Color.parseColor("#171A21");
    private static final int COLOR_STROKE = Color.parseColor("#262A33");
    private static final int COLOR_TEXT = Color.parseColor("#E7E9EE");
    private static final int COLOR_MUTED = Color.parseColor("#8A8F9C");
    private static final int COLOR_ACCENT = Color.parseColor("#5B5BD6");
    private static final int COLOR_RED = Color.parseColor("#E5484D");

    private static final String[][] LANGS = {
            {"en-IN", "English"},
            {"te-IN", "తెలుగు"},
            {"hi-IN", "हिन्दी"},
    };

    private SharedPreferences prefs;
    private TextView status;
    private TextView live;
    private EditText input;
    private Button micBtn;
    private Button saveBtn;
    private Switch romanizeSwitch;
    private final Button[] langBtns = new Button[LANGS.length];
    private SpeechRecognizer recognizer;
    private String lang = "en-IN";
    private boolean listening = false;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable startRunnable = this::beginSession;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        lang = prefs.getString("lang", "en-IN");
        getWindow().setStatusBarColor(COLOR_BG);
        getWindow().setNavigationBarColor(COLOR_BG);
        buildUi();
        handleShareIntent(getIntent());
        flushQueue();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShareIntent(intent);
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

    private void handleShareIntent(Intent intent) {
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())
                && "text/plain".equals(intent.getType())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && !shared.isEmpty()) {
                input.setText(shared);
                status.setText("Shared text ready - tap Save");
            }
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable roundedStroke(int color, int radiusDp, int strokeColor) {
        GradientDrawable d = rounded(color, radiusDp);
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(28));
        scroll.addView(root);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Murmur");
        title.setTextSize(28);
        title.setTextColor(COLOR_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleLp);
        Button settingsBtn = new Button(this);
        settingsBtn.setText("⚙");
        settingsBtn.setTextSize(18);
        settingsBtn.setTextColor(COLOR_MUTED);
        settingsBtn.setBackground(rounded(Color.TRANSPARENT, 20));
        settingsBtn.setOnClickListener(v -> openSettings());
        header.addView(settingsBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);

        TextView subtitle = new TextView(this);
        subtitle.setText("Speak on your phone, read it on your laptop.");
        subtitle.setTextSize(13);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setPadding(0, dp(2), 0, dp(18));
        root.addView(subtitle);

        // Language chips
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < LANGS.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(LANGS[i][1]);
            b.setTextSize(14);
            b.setAllCaps(false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
            lp.setMargins(dp(3), 0, dp(3), dp(16));
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                lang = LANGS[idx][0];
                prefs.edit().putString("lang", lang).apply();
                updateLangButtons();
            });
            langBtns[i] = b;
            langRow.addView(b);
        }
        root.addView(langRow);
        updateLangButtons();

        // Mic button
        micBtn = new Button(this);
        micBtn.setText("🎤");
        micBtn.setTextSize(42);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(140), dp(140));
        mlp.gravity = Gravity.CENTER_HORIZONTAL;
        micBtn.setLayoutParams(mlp);
        micBtn.setOnClickListener(v -> {
            if (listening) stopListening(); else startListening();
        });
        root.addView(micBtn);
        updateMicUi();

        status = new TextView(this);
        status.setTextSize(13);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(COLOR_MUTED);
        status.setPadding(0, dp(10), 0, dp(4));
        status.setText("Tap the mic and start speaking");
        root.addView(status);

        live = new TextView(this);
        live.setTextSize(13);
        live.setGravity(Gravity.CENTER);
        live.setTextColor(COLOR_MUTED);
        live.setTypeface(Typeface.defaultFromStyle(Typeface.ITALIC));
        live.setPadding(dp(12), 0, dp(12), dp(8));
        root.addView(live);

        // Text card
        input = new EditText(this);
        input.setHint("Your dictation appears here. You can edit it before saving.");
        input.setHintTextColor(COLOR_MUTED);
        input.setTextColor(COLOR_TEXT);
        input.setMinLines(5);
        input.setGravity(Gravity.TOP);
        input.setTextSize(16);
        input.setPadding(dp(14), dp(14), dp(14), dp(14));
        input.setBackground(roundedStroke(COLOR_CARD, 14, COLOR_STROKE));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150));
        input.setLayoutParams(ilp);
        root.addView(input);

        // Romanize toggle
        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setPadding(0, dp(14), 0, dp(6));
        LinearLayout toggleText = new LinearLayout(this);
        toggleText.setOrientation(LinearLayout.VERTICAL);
        TextView toggleTitle = new TextView(this);
        toggleTitle.setText("English letters");
        toggleTitle.setTextSize(14);
        toggleTitle.setTextColor(COLOR_TEXT);
        TextView toggleSub = new TextView(this);
        toggleSub.setText("Write Hindi/Telugu words in English letters");
        toggleSub.setTextSize(11);
        toggleSub.setTextColor(COLOR_MUTED);
        toggleText.addView(toggleTitle);
        toggleText.addView(toggleSub);
        toggleRow.addView(toggleText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        romanizeSwitch = new Switch(this);
        romanizeSwitch.setChecked(prefs.getBoolean("romanize", true));
        romanizeSwitch.setOnCheckedChangeListener((b, checked) ->
                prefs.edit().putBoolean("romanize", checked).apply());
        toggleRow.addView(romanizeSwitch);
        root.addView(toggleRow);

        // Save
        saveBtn = new Button(this);
        saveBtn.setText("Save to laptop");
        saveBtn.setTextSize(16);
        saveBtn.setTextColor(Color.WHITE);
        saveBtn.setAllCaps(false);
        saveBtn.setBackground(rounded(COLOR_ACCENT, 14));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        slp.topMargin = dp(10);
        saveBtn.setLayoutParams(slp);
        saveBtn.setOnClickListener(v -> saveNote());
        root.addView(saveBtn);

        TextView footer = new TextView(this);
        footer.setText("Syncs to " + DEFAULT_SERVER.replace("https://", ""));
        footer.setTextSize(11);
        footer.setTextColor(COLOR_MUTED);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(14), 0, 0);
        root.addView(footer);

        setContentView(scroll);
    }

    private void updateLangButtons() {
        for (int i = 0; i < LANGS.length; i++) {
            boolean selected = LANGS[i][0].equals(lang);
            langBtns[i].setBackground(rounded(selected ? COLOR_ACCENT : COLOR_CARD, 20));
            langBtns[i].setTextColor(selected ? Color.WHITE : COLOR_MUTED);
        }
    }

    private void updateMicUi() {
        if (micBtn == null) return;
        micBtn.setText(listening ? "■" : "🎤");
        micBtn.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(listening ? COLOR_RED : COLOR_ACCENT);
        micBtn.setBackground(bg);
    }

    private void startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.setText("No speech recognition service on this phone");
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
        status.setText("Stopped. Edit the text, then Save.");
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
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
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
                status.setText("● Listening...");
            }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onError(int error) {
                if (!listening) return;
                switch (error) {
                    case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                        status.setText("Microphone permission needed");
                        stopListening();
                        break;
                    case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                        status.setText("Restarting...");
                        scheduleRestart(1200);
                        break;
                    case SpeechRecognizer.ERROR_NETWORK:
                    case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                        status.setText("Network issue - retrying");
                        scheduleRestart(2000);
                        break;
                    case SpeechRecognizer.ERROR_AUDIO:
                        status.setText("Mic hiccup - retrying");
                        scheduleRestart(900);
                        break;
                    case SpeechRecognizer.ERROR_NO_MATCH:
                    case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    default:
                        status.setText("● Listening...");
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
                    status.setText("● Listening...");
                    scheduleRestart(400);
                }
            }
            @Override public void onPartialResults(Bundle partialResults) {
                ArrayList<String> partial =
                        partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null && !partial.isEmpty()) {
                    live.setText(display(partial.get(0)));
                }
            }
            @Override public void onEvent(int eventType, Bundle params) {}
        });
    }

    private boolean romanizeOn() {
        return romanizeSwitch == null || romanizeSwitch.isChecked();
    }

    private String display(String text) {
        return romanizeOn() ? Romanizer.romanize(text) : text;
    }

    private void commit(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String out = display(text.trim());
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
                status.setText("Microphone permission is needed to dictate");
            }
        }
    }

    private String server() {
        return prefs.getString("server", DEFAULT_SERVER);
    }

    private String token() {
        return prefs.getString("token", DEFAULT_TOKEN);
    }

    private void saveNote() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "Nothing to save", Toast.LENGTH_SHORT).show();
            return;
        }
        if (server().isEmpty()) {
            status.setText("Set your server URL first");
            openSettings();
            return;
        }
        saveBtn.setEnabled(false);
        status.setText("Saving...");
        executor.execute(() -> {
            boolean ok = postNote(text);
            main.post(() -> {
                saveBtn.setEnabled(true);
                if (ok) {
                    input.setText("");
                    status.setText("Saved - check your laptop");
                    flushQueue();
                } else {
                    queueAdd(text);
                    input.setText("");
                    status.setText("Offline - saved on phone, will retry");
                }
            });
        });
    }

    private boolean postNote(String text) {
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
            String t = token();
            if (!t.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + t);
            JSONObject body = new JSONObject();
            body.put("text", text);
            body.put("device", Build.MODEL);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes("UTF-8"));
            }
            int code = c.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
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
        String raw = prefs.getString("queue", "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            if (arr.length() == 0 || server().isEmpty()) return;
            executor.execute(() -> {
                JSONArray left = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    String t = arr.optString(i);
                    if (!t.isEmpty() && !postNote(t)) left.put(t);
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

        EditText tokenInput = new EditText(this);
        tokenInput.setHint("Secret token");
        tokenInput.setText(token());
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(tokenInput);

        new AlertDialog.Builder(this)
                .setTitle("Server settings")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    prefs.edit()
                            .putString("server", serverInput.getText().toString().trim())
                            .putString("token", tokenInput.getText().toString().trim())
                            .apply();
                    flushQueue();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
