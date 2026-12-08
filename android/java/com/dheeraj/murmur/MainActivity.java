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
    private static final int COLOR_RED = Color.parseColor("#E5484D");

    private static final String[][] LANGS = {
            {"auto", "auto"},
            {"en-IN", "english"},
            {"te-IN", "తెలుగు"},
            {"hi-IN", "हिन्दी"},
    };

    private SharedPreferences prefs;
    private boolean night;
    private int cBg, cText, cMuted, cFaint, cLine;

    private TextView status;
    private TextView live;
    private EditText input;
    private ImageButton micBtn;
    private Button saveBtn;
    private Switch romanizeSwitch;
    private final Button[] langBtns = new Button[LANGS.length];
    private SpeechRecognizer recognizer;
    private String lang = "auto";
    private boolean listening = false;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable startRunnable = this::beginSession;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        lang = prefs.getString("lang", "auto");
        applyTheme();
        getWindow().setStatusBarColor(cBg);
        getWindow().setNavigationBarColor(cBg);
        int flags = 0;
        if (!night) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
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

    private void styleChip(Button b, boolean selected) {
        b.setBackground(selected ? rect(cText, 6) : rectStroke(Color.TRANSPARENT, 6, cLine));
        b.setTextColor(selected ? cBg : cMuted);
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cBg);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(28));
        scroll.addView(root);

        // Header: wordmark + settings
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

        // Language chips
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < LANGS.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(LANGS[i][1]);
            b.setTextSize(12);
            b.setAllCaps(false);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(0, 0, 0, 0);
            b.setTypeface(Typeface.MONOSPACE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            lp.setMargins(dp(2), 0, dp(2), dp(20));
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
        micBtn = new ImageButton(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(120), dp(120));
        mlp.gravity = Gravity.CENTER_HORIZONTAL;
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
        input.setBackground(rectStroke(Color.TRANSPARENT, 6, cLine));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150));
        input.setLayoutParams(ilp);
        root.addView(input);

        // Romanize toggle
        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setPadding(0, dp(16), 0, dp(8));
        LinearLayout toggleText = new LinearLayout(this);
        toggleText.setOrientation(LinearLayout.VERTICAL);
        TextView toggleTitle = new TextView(this);
        toggleTitle.setText("english letters");
        toggleTitle.setTextSize(12);
        toggleTitle.setTypeface(Typeface.MONOSPACE);
        toggleTitle.setTextColor(cText);
        TextView toggleSub = new TextView(this);
        toggleSub.setText("write hindi/telugu words in english letters");
        toggleSub.setTextSize(10);
        toggleSub.setTextColor(cFaint);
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
        saveBtn.setText("save to laptop");
        saveBtn.setTextSize(13);
        saveBtn.setTypeface(Typeface.MONOSPACE);
        saveBtn.setTextColor(cBg);
        saveBtn.setAllCaps(false);
        saveBtn.setBackground(rect(cText, 6));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        slp.topMargin = dp(12);
        saveBtn.setLayoutParams(slp);
        saveBtn.setOnClickListener(v -> saveNote());
        root.addView(saveBtn);

        TextView footer = new TextView(this);
        footer.setText("syncs to " + DEFAULT_SERVER.replace("https://", ""));
        footer.setTextSize(10);
        footer.setTypeface(Typeface.MONOSPACE);
        footer.setTextColor(cFaint);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(16), 0, 0);
        root.addView(footer);

        setContentView(scroll);
    }

    private void updateLangButtons() {
        for (int i = 0; i < LANGS.length; i++) {
            styleChip(langBtns[i], LANGS[i][0].equals(lang));
        }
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
        if ("auto".equals(lang)) {
            // Let the engine detect the language; en-IN is the starting point.
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
            if (Build.VERSION.SDK_INT >= 34) {
                intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                        new String[]{"en-IN", "hi-IN", "te-IN"});
            }
        } else {
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        }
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
                status.setText("microphone permission is needed to dictate");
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
            status.setText("set your server URL first");
            openSettings();
            return;
        }
        saveBtn.setEnabled(false);
        status.setText("saving...");
        executor.execute(() -> {
            boolean ok = postNote(text);
            main.post(() -> {
                saveBtn.setEnabled(true);
                if (ok) {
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
        tokenInput.setHint("secret token");
        tokenInput.setText(token());
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(tokenInput);

        int dialogTheme = night
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;

        new AlertDialog.Builder(this, dialogTheme)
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
