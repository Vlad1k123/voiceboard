package com.voiceboard.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageButton;
import android.widget.TextView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Клавиатура: большой микрофон + несколько служебных клавиш. */
public class VoiceIME extends InputMethodService {

    private enum State { IDLE, RECORDING, WORKING }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private State state = State.IDLE;
    private MediaRecorder recorder;
    private File audioFile;
    private long recordStart;
    /** Номер текущей диктовки — чтобы не вставить устаревший результат. */
    private int session;

    private TextView status;
    private ImageButton mic;

    // ------------------------------------------------------------------ view

    @Override
    public View onCreateInputView() {
        View v = getLayoutInflater().inflate(R.layout.keyboard, null);
        status = v.findViewById(R.id.status);
        mic = v.findViewById(R.id.mic);

        mic.setOnClickListener(x -> { tap(x); onMic(); });
        mic.setOnLongClickListener(x -> {
            if (state != State.RECORDING) return false;
            cancelRecording();
            setStatus(getString(R.string.hint_cancelled));
            return true;
        });

        v.findViewById(R.id.settings).setOnClickListener(x -> { tap(x); openSettings(); });
        v.findViewById(R.id.space).setOnClickListener(x -> { tap(x); commit(" "); });
        v.findViewById(R.id.comma).setOnClickListener(x -> { tap(x); commitPunct(","); });
        v.findViewById(R.id.period).setOnClickListener(x -> { tap(x); commitPunct("."); });
        v.findViewById(R.id.question).setOnClickListener(x -> { tap(x); commitPunct("?"); });
        v.findViewById(R.id.enter).setOnClickListener(x -> { tap(x); enter(); });

        View globe = v.findViewById(R.id.globe);
        globe.setOnClickListener(x -> { tap(x); nextKeyboard(); });
        globe.setOnLongClickListener(x -> { picker(); return true; });

        View del = v.findViewById(R.id.del);
        del.setOnTouchListener(new View.OnTouchListener() {
            final Runnable repeat = new Runnable() {
                @Override public void run() {
                    deleteOne();
                    main.postDelayed(this, 60);
                }
            };

            @Override public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.setPressed(true);
                        tap(view);
                        deleteOne();
                        main.postDelayed(repeat, 450);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.setPressed(false);
                        main.removeCallbacks(repeat);
                        return true;
                    default:
                        return false;
                }
            }
        });

        render();
        return v;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (state == State.IDLE) setStatus(getString(R.string.hint_idle));
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        if (state == State.RECORDING) cancelRecording();
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onDestroy() {
        cancelRecording();
        session++;
        worker.shutdownNow();
        super.onDestroy();
    }

    // ------------------------------------------------------------- dictation

    private void onMic() {
        switch (state) {
            case IDLE: startRecording(); break;
            case RECORDING: stopAndSend(); break;
            case WORKING: break;
        }
    }

    private void startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setStatus(getString(R.string.hint_no_mic));
            openSettings();
            return;
        }
        if (Prefs.get(this).sttKey().isEmpty()) {
            setStatus(getString(R.string.hint_no_key));
            openSettings();
            return;
        }
        try {
            audioFile = new File(getCacheDir(), "dictation.m4a");
            recorder = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioChannels(1);
            recorder.setAudioSamplingRate(16000);
            recorder.setAudioEncodingBitRate(48000);
            recorder.setOutputFile(audioFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recordStart = System.currentTimeMillis();
            state = State.RECORDING;
            render();
        } catch (Exception e) {
            releaseRecorder();
            state = State.IDLE;
            render();
            setStatus(getString(R.string.hint_mic_error, String.valueOf(e.getMessage())));
        }
    }

    private void stopAndSend() {
        long duration = System.currentTimeMillis() - recordStart;
        boolean ok = true;
        try {
            recorder.stop();
        } catch (RuntimeException e) {
            ok = false; // запись была слишком короткой
        }
        releaseRecorder();
        if (!ok || duration < 600) {
            state = State.IDLE;
            render();
            setStatus(getString(R.string.hint_too_short));
            return;
        }

        state = State.WORKING;
        render();

        final int my = ++session;
        final File file = audioFile;
        final Prefs prefs = Prefs.get(this);
        final String context = textBeforeCursor(300);

        worker.execute(() -> {
            String text;
            String polishError = null;
            try {
                text = Api.transcribe(file, prefs, context);
                if (!text.isEmpty() && prefs.polish() && !prefs.claudeKey().isEmpty()) {
                    main.post(() -> { if (my == session) setStatus(getString(R.string.hint_polishing)); });
                    try {
                        text = Api.polish(text, context, prefs);
                    } catch (Exception e) {
                        polishError = e.getMessage();
                    }
                }
            } catch (Exception e) {
                final String err = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                main.post(() -> {
                    if (my != session) return;
                    state = State.IDLE;
                    render();
                    setStatus(getString(R.string.hint_error, err));
                });
                return;
            } finally {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }

            final String result = text;
            final String pe = polishError;
            main.post(() -> {
                if (my != session) return;
                state = State.IDLE;
                render();
                if (result.isEmpty()) {
                    setStatus(getString(R.string.hint_nothing));
                } else {
                    insertDictation(result);
                    setStatus(pe == null ? getString(R.string.hint_done)
                            : getString(R.string.hint_polish_failed, pe));
                }
            });
        });
    }

    private void cancelRecording() {
        if (recorder != null) {
            try { recorder.stop(); } catch (RuntimeException ignored) { }
            releaseRecorder();
        }
        if (audioFile != null) {
            //noinspection ResultOfMethodCallIgnored
            audioFile.delete();
        }
        if (state == State.RECORDING) {
            state = State.IDLE;
            render();
        }
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try { recorder.release(); } catch (RuntimeException ignored) { }
            recorder = null;
        }
    }

    // ------------------------------------------------------------ text input

    private void insertDictation(String text) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        String t = text;
        if (before != null && before.length() > 0) {
            char last = before.charAt(0);
            char first = t.charAt(0);
            boolean punct = ",.!?;:…)".indexOf(first) >= 0;
            if (!Character.isWhitespace(last) && !punct) t = " " + t;
        }
        ic.commitText(t, 1);
    }

    private String textBeforeCursor(int n) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence cs = ic.getTextBeforeCursor(n, 0);
        return cs == null ? "" : cs.toString();
    }

    private void commit(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
    }

    /** Знак препинания: убираем пробел перед ним, если он там есть. */
    private void commitPunct(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        ic.beginBatchEdit();
        if (before != null && " ".contentEquals(before)) ic.deleteSurroundingText(1, 0);
        ic.commitText(s + " ", 1);
        ic.endBatchEdit();
    }

    private void deleteOne() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) {
            ic.commitText("", 1);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }
    }

    private void enter() {
        EditorInfo info = getCurrentInputEditorInfo();
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (info != null) {
            int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
            boolean noEnterAction = (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
            boolean multiLine = (info.inputType & android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
            if (!noEnterAction && !multiLine
                    && action != EditorInfo.IME_ACTION_NONE
                    && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                ic.performEditorAction(action);
                return;
            }
        }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
    }

    // ------------------------------------------------------------------ misc

    private void nextKeyboard() {
        boolean switched = false;
        if (Build.VERSION.SDK_INT >= 28) switched = switchToPreviousInputMethod();
        if (!switched) picker();
    }

    private void picker() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    private void openSettings() {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private void tap(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void setStatus(String s) {
        if (status != null) status.setText(s);
    }

    private void render() {
        if (mic == null) return;
        switch (state) {
            case IDLE:
                mic.setBackgroundResource(R.drawable.mic_idle);
                mic.setImageResource(R.drawable.ic_mic);
                mic.setAlpha(1f);
                break;
            case RECORDING:
                mic.setBackgroundResource(R.drawable.mic_rec);
                mic.setImageResource(R.drawable.ic_stop);
                mic.setAlpha(1f);
                setStatus(getString(R.string.hint_recording));
                break;
            case WORKING:
                mic.setBackgroundResource(R.drawable.mic_busy);
                mic.setImageResource(R.drawable.ic_mic);
                mic.setAlpha(0.6f);
                setStatus(getString(R.string.hint_transcribing));
                break;
        }
    }
}
