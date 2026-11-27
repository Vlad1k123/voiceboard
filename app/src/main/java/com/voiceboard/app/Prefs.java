package com.voiceboard.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Все настройки клавиатуры в одном месте. */
final class Prefs {
    static final String GROQ = "groq";
    static final String OPENAI = "openai";

    static final String GROQ_URL = "https://api.groq.com/openai/v1";
    static final String GROQ_MODEL = "whisper-large-v3";
    static final String OPENAI_URL = "https://api.openai.com/v1";
    static final String OPENAI_MODEL = "gpt-4o-transcribe";
    static final String CLAUDE_MODEL = "claude-haiku-5-5";

    private final SharedPreferences sp;

    private Prefs(SharedPreferences sp) {
        this.sp = sp;
    }

    static Prefs get(Context c) {
        return new Prefs(c.getSharedPreferences("voiceboard", Context.MODE_PRIVATE));
    }

    String provider() { return sp.getString("provider", GROQ); }
    String sttKey() { return sp.getString("stt_key", "").trim(); }
    String baseUrl() {
        String def = OPENAI.equals(provider()) ? OPENAI_URL : GROQ_URL;
        String v = sp.getString("base_url", def).trim();
        if (v.isEmpty()) v = def;
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v;
    }
    String model() {
        String def = OPENAI.equals(provider()) ? OPENAI_MODEL : GROQ_MODEL;
        String v = sp.getString("model", def).trim();
        return v.isEmpty() ? def : v;
    }
    /** "" — автоопределение языка, иначе код ISO-639-1 (ru, uk, en…). */
    String language() { return sp.getString("language", "ru"); }
    boolean polish() { return sp.getBoolean("polish", false); }
    String claudeKey() { return sp.getString("claude_key", "").trim(); }
    String claudeModel() {
        String v = sp.getString("claude_model", CLAUDE_MODEL).trim();
        return v.isEmpty() ? CLAUDE_MODEL : v;
    }

    SharedPreferences.Editor edit() { return sp.edit(); }
}
