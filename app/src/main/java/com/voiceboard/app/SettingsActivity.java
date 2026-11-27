package com.voiceboard.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Экран настроек: разрешения, ключи API, язык. */
public class SettingsActivity extends Activity {

    private static final String[] LANG_CODES = {"ru", "uk", "en", ""};
    private static final String[] LANG_NAMES = {"Русский", "Українська", "English", "Автоопределение (смесь языков)"};

    private TextView setupStatus, keyHint;
    private RadioGroup rgProvider;
    private EditText sttKey, model, baseUrl, claudeKey, claudeModel;
    private Spinner language;
    private Switch swPolish;
    private boolean loading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        setupStatus = findViewById(R.id.setupStatus);
        keyHint = findViewById(R.id.keyHint);
        rgProvider = findViewById(R.id.rgProvider);
        sttKey = findViewById(R.id.sttKey);
        model = findViewById(R.id.model);
        baseUrl = findViewById(R.id.baseUrl);
        claudeKey = findViewById(R.id.claudeKey);
        claudeModel = findViewById(R.id.claudeModel);
        language = findViewById(R.id.language);
        swPolish = findViewById(R.id.swPolish);

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, LANG_NAMES);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        language.setAdapter(adapter);

        findViewById(R.id.btnMic).setOnClickListener(v ->
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1));
        findViewById(R.id.btnEnable).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        findViewById(R.id.btnPick).setOnClickListener(v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        findViewById(R.id.btnSave).setOnClickListener(v -> {
            save();
            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
        });

        rgProvider.setOnCheckedChangeListener((g, id) -> {
            updateKeyHint();
            if (loading) return;
            boolean openai = id == R.id.rbOpenAI;
            model.setText(openai ? Prefs.OPENAI_MODEL : Prefs.GROQ_MODEL);
            baseUrl.setText(openai ? Prefs.OPENAI_URL : Prefs.GROQ_URL);
        });

        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateSetupStatus();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // после выбора клавиатуры в системном окне фокус возвращается сюда
        if (hasFocus) updateSetupStatus();
    }

    @Override
    protected void onPause() {
        save();
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        updateSetupStatus();
        if (results.length > 0 && results[0] != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            Toast.makeText(this, "Разрешите микрофон в настройках приложения", Toast.LENGTH_LONG).show();
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", getPackageName(), null));
            startActivity(i);
        }
    }

    private void load() {
        loading = true;
        Prefs p = Prefs.get(this);
        rgProvider.check(Prefs.OPENAI.equals(p.provider()) ? R.id.rbOpenAI : R.id.rbGroq);
        sttKey.setText(p.sttKey());
        model.setText(p.model());
        baseUrl.setText(p.baseUrl());
        int li = 0;
        for (int i = 0; i < LANG_CODES.length; i++) if (LANG_CODES[i].equals(p.language())) li = i;
        language.setSelection(li);
        swPolish.setChecked(p.polish());
        claudeKey.setText(p.claudeKey());
        claudeModel.setText(p.claudeModel());
        updateKeyHint();
        loading = false;
    }

    private void save() {
        boolean openai = rgProvider.getCheckedRadioButtonId() == R.id.rbOpenAI;
        Prefs.get(this).edit()
                .putString("provider", openai ? Prefs.OPENAI : Prefs.GROQ)
                .putString("stt_key", sttKey.getText().toString().trim())
                .putString("model", model.getText().toString().trim())
                .putString("base_url", baseUrl.getText().toString().trim())
                .putString("language", LANG_CODES[Math.max(0, language.getSelectedItemPosition())])
                .putBoolean("polish", swPolish.isChecked())
                .putString("claude_key", claudeKey.getText().toString().trim())
                .putString("claude_model", claudeModel.getText().toString().trim())
                .apply();
    }

    private void updateKeyHint() {
        boolean openai = rgProvider.getCheckedRadioButtonId() == R.id.rbOpenAI;
        keyHint.setText(openai
                ? "Ключ: platform.openai.com → API keys"
                : "Ключ: console.groq.com → API Keys → Create API Key");
    }

    private void updateSetupStatus() {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean enabled = false;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                if (getPackageName().equals(info.getPackageName())) enabled = true;
            }
        }
        String current = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean selected = current != null && current.startsWith(getPackageName() + "/");

        setupStatus.setText(
                (mic ? "✅" : "❌") + " Микрофон разрешён\n"
                + (enabled ? "✅" : "❌") + " Клавиатура включена\n"
                + (selected ? "✅ Клавиатура выбрана" : "▫️ Клавиатура сейчас не выбрана (можно переключиться в любом поле)"));
    }
}
