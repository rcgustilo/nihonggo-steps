package ph.nihongo.steps;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One session: 5 words or phrases, each with Listen and Speak. Finish shows the progress tracker. */
public class MainActivity extends Activity {

    public static final String EXTRA_SESSION = "session";
    private static final int REQ_SPEAK = 100;
    private static final int M_GOTO = 1, M_SPEED = 2, M_ROMAJI = 3, M_PROGRESS = 4, M_ABOUT = 5, M_CHECK = 6, M_CHECK_EVERY = 7,
            M_REVIEW = 8, M_REVIEW_MAX = 9, M_SAVE = 10, M_LOAD = 11, M_MARK = 12, M_SKIP = 13;
    private static final int REQ_PRACTICE = 50, REQ_SAVE = 51, REQ_LOAD = 52;

    private Speaker speaker;
    private int session;
    private List<Data.Item> items;
    private final List<View> cards = new ArrayList<>();

    private TextView title, topic, stats;
    private ProgressBar overall;
    private LinearLayout list;
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        title = findViewById(R.id.title);
        topic = findViewById(R.id.topic);
        stats = findViewById(R.id.stats);
        overall = findViewById(R.id.overall);
        list = findViewById(R.id.list);
        scroll = findViewById(R.id.scroll);

        speaker = new Speaker(this, ok -> runOnUiThread(() -> {
            if (!ok) offerJapaneseVoice();
        }));
        speaker.setRate(Progress.rate(this));

        findViewById(R.id.btn_prev).setOnClickListener(v -> show(session - 1));
        findViewById(R.id.btn_next).setOnClickListener(v -> show(session + 1));
        findViewById(R.id.btn_play_all).setOnClickListener(v -> playAll());
        findViewById(R.id.btn_finish).setOnClickListener(v -> startPractice(session));

        int start = getIntent().getIntExtra(EXTRA_SESSION, Progress.current(this));
        show(start);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        show(intent.getIntExtra(EXTRA_SESSION, Progress.current(this)));
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig); // fold / unfold: the layout reflows by itself
    }

    @Override
    protected void onDestroy() {
        speaker.shutdown();
        super.onDestroy();
    }

    // ---------------- session screen ----------------

    private void show(int s) {
        if (s < 1 || s > Data.SESSIONS) return;
        speaker.stop();
        session = s;
        Progress.setCurrent(this, s);
        items = Data.session(this, s);
        LearnWidget.updateAll(this);

        boolean done = Progress.done(this)[s];
        title.setText(getString(R.string.session_of, s, Data.SESSIONS) + (done ? "  ✓" : ""));
        showTopic();
        refreshStats();

        list.removeAllViews();
        cards.clear();
        LayoutInflater inf = getLayoutInflater();
        boolean romaji = Progress.showRomaji(this);
        for (int i = 0; i < items.size(); i++) {
            Data.Item it = items.get(i);
            View card = inf.inflate(R.layout.item_card, list, false);
            ((TextView) card.findViewById(R.id.num)).setText(String.valueOf(i + 1));
            ((TextView) card.findViewById(R.id.jp)).setText(it.japanese);
            TextView reading = card.findViewById(R.id.reading);
            reading.setText(it.reading);
            reading.setVisibility(it.reading.isEmpty() ? View.GONE : View.VISIBLE);
            TextView rom = card.findViewById(R.id.romaji);
            rom.setText(it.romaji);
            rom.setVisibility(romaji ? View.VISIBLE : View.GONE);
            ((TextView) card.findViewById(R.id.meaning)).setText(it.meaning);
            final int idx = i;
            card.findViewById(R.id.btn_listen).setOnClickListener(v -> speaker.speak(it.speakText(), false));
            card.findViewById(R.id.btn_speak).setOnClickListener(v -> startSpeaking(idx));
            card.findViewById(R.id.btn_ok).setOnClickListener(v -> markSpoken(idx, true));
            list.addView(card);
            cards.add(card);
        }
        ((Button) findViewById(R.id.btn_finish)).setText(R.string.practice);
        scroll.post(() -> scroll.scrollTo(0, 0));
        findViewById(R.id.btn_prev).setEnabled(s > 1);
        findViewById(R.id.btn_next).setEnabled(s < Data.SESSIONS);
    }

    private void showTopic() {
        int old = SrsStore.dueItems(this, session, Progress.reviewMax(this)).size();
        topic.setText((items.isEmpty() ? "" : items.get(0).topic) + (old > 0 ? "  ·  🔁 + " + old + " old words in practice" : ""));
    }

    private void refreshStats() {
        int done = Progress.doneCount(this);
        overall.setMax(Data.SESSIONS);
        overall.setProgress(done);
        String line = getString(R.string.stats_line, done, Data.SESSIONS, Progress.streak(this));
        if (Progress.checkDue(this)) line += "  ·  🗣 check due";
        stats.setText(line);
    }

    private void playAll() {
        speaker.stop();
        for (Data.Item it : items) {
            speaker.speak(it.speakText(), true);
            speaker.pause(1500);
        }
    }

    // ---------------- speaking practice ----------------

    private void startSpeaking(int idx) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ja-JP");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.say_it, items.get(idx).japanese));
        try {
            startActivityForResult(i, REQ_SPEAK + idx);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_speech, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PRACTICE) {
            if (res == RESULT_OK) lessonFinished();
            return;
        }
        if (req == REQ_SAVE || req == REQ_LOAD) {
            if (res == RESULT_OK && data != null && data.getData() != null) backupFile(req == REQ_SAVE, data.getData());
            return;
        }
        int idx = req - REQ_SPEAK;
        if (idx < 0 || idx >= items.size() || res != RESULT_OK || data == null) return;
        ArrayList<String> heard = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (heard == null || heard.isEmpty()) return;
        View card = cards.get(idx);
        TextView fb = card.findViewById(R.id.feedback);
        Button ok = card.findViewById(R.id.btn_ok);
        if (Match.isCorrect(items.get(idx), heard)) {
            fb.setText(getString(R.string.great, heard.get(0)));
            fb.setTextColor(getColor(R.color.good));
            ok.setVisibility(View.GONE);
            markSpoken(idx, false);
        } else {
            // Recognizers often answer in kanji for a kana phrase: let the learner confirm
            fb.setText(getString(R.string.heard, heard.get(0)));
            fb.setTextColor(getColor(R.color.warn));
            ok.setVisibility(View.VISIBLE);
        }
        fb.setVisibility(View.VISIBLE);
    }

    private void markSpoken(int idx, boolean byHand) {
        View card = cards.get(idx);
        card.setActivated(true);
        if (byHand) {
            TextView fb = card.findViewById(R.id.feedback);
            fb.setText(R.string.marked_ok);
            fb.setTextColor(getColor(R.color.good));
            card.findViewById(R.id.btn_ok).setVisibility(View.GONE);
        }
    }

    // ---------------- finishing and progress ----------------

    /** Practice on a session (which finishes it), or on older words only when s is 0. */
    private void startPractice(int s) {
        speaker.stop();
        startActivityForResult(new Intent(this, PracticeActivity.class).putExtra(PracticeActivity.EXTRA_SESSION, s), REQ_PRACTICE);
    }

    private void lessonFinished() {
        show(session);   // refreshes the tick and the counts
        int next = Progress.nextUnfinished(this, Math.min(session + 1, Data.SESSIONS));
        showProgress(true, next);
    }

    private void showProgress(boolean justFinished, int next) {
        View v = getLayoutInflater().inflate(R.layout.dialog_progress, null);
        boolean[] done = Progress.done(this);
        int sessions = 0;
        for (boolean d : done) if (d) sessions++;
        int words = Data.itemsUpTo(this, done);
        int total = Data.totalItems(this);
        ((TextView) v.findViewById(R.id.p_title)).setText(justFinished
                ? getString(R.string.session_done, session) : getString(R.string.my_progress));
        ProgressBar bar = v.findViewById(R.id.p_bar);
        bar.setMax(Data.SESSIONS);
        bar.setProgress(sessions);
        ((TextView) v.findViewById(R.id.p_percent)).setText(String.format(Locale.US, "%.1f%%", sessions * 100.0 / Data.SESSIONS));
        ((TextView) v.findViewById(R.id.p_sessions)).setText(getString(R.string.p_sessions, sessions, Data.SESSIONS));
        ((TextView) v.findViewById(R.id.p_words)).setText(getString(R.string.p_words, words, total));
        ((TextView) v.findViewById(R.id.p_streak)).setText(getString(R.string.p_streak, Progress.streak(this), Progress.best(this)));
        StringBuilder today = new StringBuilder(getString(R.string.p_today, Progress.sessionsOn(this, Progress.today())));
        Srs srs = SrsStore.get(this);
        int strong = srs.strongCount();
        today.append("\n\nMemory: ").append(strong).append(" strong, ").append(srs.words.size() - strong).append(" still coming back");
        List<String> checks = Progress.checkLines(this, 3);
        if (!checks.isEmpty()) {
            today.append("\n\nConversation checks:");
            for (String l : checks) today.append("\n•  ").append(l);
        }
        int every = Progress.checkEvery(this), pending = Progress.pendingCheck(this).size();
        if (every > 0) today.append("\n\nNext check: after ").append(Math.max(0, every - pending)).append(" more session(s)");
        ((TextView) v.findViewById(R.id.p_today)).setText(today.toString());
        ((TextView) v.findViewById(R.id.p_level)).setText(levelText(session));

        AlertDialog.Builder b = new AlertDialog.Builder(this).setView(v);
        if (justFinished) {
            b.setPositiveButton(getString(R.string.go_next, next), (d, w) -> show(next));
            b.setNegativeButton(R.string.stay, null);
            if (Progress.checkDue(this)) {
                b.setNeutralButton("🗣 Conversation check", (d, w) -> startCheck());
                ((TextView) v.findViewById(R.id.p_title)).setText(getString(R.string.session_done, session)
                        + "\n🗣 Time for a conversation check on your last " + Progress.pendingCheck(this).size() + " sessions!");
            }
        } else {
            b.setPositiveButton(android.R.string.ok, null);
        }
        b.show();
    }

    private String levelText(int s) {
        if (s <= 14) return getString(R.string.lvl_basics);
        if (s <= 42) return getString(R.string.lvl_hiragana);
        if (s <= 70) return getString(R.string.lvl_sentences);
        if (s <= 84) return getString(R.string.lvl_katakana);
        List<Data.Item> it = Data.session(this, s);
        String t = it.isEmpty() ? "" : it.get(0).topic;
        return getString(R.string.lvl_jlpt, t.startsWith("JLPT") ? t : "JLPT vocabulary and review");
    }

    // ---------------- menu ----------------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, M_GOTO, 0, R.string.m_goto);
        menu.add(0, M_PROGRESS, 1, R.string.m_progress);
        menu.add(0, M_SPEED, 2, R.string.m_speed);
        menu.add(0, M_ROMAJI, 3, R.string.m_romaji);
        menu.add(0, M_CHECK, 1, "🗣 Conversation check");
        menu.add(0, M_CHECK_EVERY, 3, "Conversation check every…");
        menu.add(0, M_REVIEW, 1, "🔁 Review old words");
        menu.add(0, M_REVIEW_MAX, 3, "Old words per lesson…");
        menu.add(0, M_SKIP, 3, "Finish without practice");
        menu.add(0, M_SAVE, 4, "Save progress to a file");
        menu.add(0, M_LOAD, 4, "Load progress from a file");
        menu.add(0, M_MARK, 4, "I already finished up to…");
        menu.add(0, M_ABOUT, 5, R.string.m_about);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case M_GOTO: askSession(); return true;
            case M_PROGRESS: showProgress(false, session); return true;
            case M_SPEED: chooseSpeed(); return true;
            case M_CHECK: startCheck(); return true;
            case M_REVIEW: startPractice(0); return true;
            case M_REVIEW_MAX: chooseReviewMax(); return true;
            case M_SKIP:
                SrsStore.finishLesson(this, session, new ArrayList<>());
                lessonFinished();
                return true;
            case M_SAVE: pickFile(true); return true;
            case M_LOAD: pickFile(false); return true;
            case M_MARK: askFinishedUpTo(); return true;
            case M_CHECK_EVERY: chooseCheckEvery(); return true;
            case M_ROMAJI:
                Progress.setShowRomaji(this, !Progress.showRomaji(this));
                show(session);
                return true;
            case M_ABOUT:
                new AlertDialog.Builder(this).setTitle(R.string.app_name).setMessage(R.string.about_text)
                        .setPositiveButton(android.R.string.ok, null).show();
                return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void chooseReviewMax() {
        final int[] opts = {10, 20, 30, 40};
        String[] names = {"Up to 10 (short)", "Up to 20", "Up to 30 (default)", "Up to 40 (long)"};
        int cur = Progress.reviewMax(this), sel = 2;
        for (int i = 0; i < opts.length; i++) if (opts[i] == cur) sel = i;
        new AlertDialog.Builder(this).setTitle("Old words per lesson")
                .setSingleChoiceItems(names, sel, (d, w) -> {
                    Progress.setReviewMax(this, opts[w]);
                    showTopic();
                    d.dismiss();
                }).show();
    }

    private void pickFile(boolean save) {
        Intent i = new Intent(save ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(save ? "application/json" : "*/*");
        if (save) i.putExtra(Intent.EXTRA_TITLE, "nihongo-steps-" + Progress.today() + ".json");
        try {
            startActivityForResult(i, save ? REQ_SAVE : REQ_LOAD);
        } catch (ActivityNotFoundException e) {
            toast("No file app found on this phone.");
        }
    }

    private void backupFile(boolean save, Uri uri) {
        try {
            if (save) {
                try (OutputStream o = getContentResolver().openOutputStream(uri, "wt")) {
                    o.write(SrsStore.backup(this).getBytes(StandardCharsets.UTF_8));
                }
                toast("Progress saved.");
                return;
            }
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) {
                    all.write(buf, 0, n);
                    if (all.size() > 5_000_000) throw new java.io.IOException("too large");
                }
            }
            String text = new String(all.toByteArray(), StandardCharsets.UTF_8);
            new AlertDialog.Builder(this).setTitle("Load this progress?")
                    .setMessage("It replaces the progress in the app now.")
                    .setPositiveButton("Load", (d, w) -> {
                        try {
                            SrsStore.restore(this, text);
                            speaker.setRate(Progress.rate(this));
                            show(Progress.current(this));
                            toast("Progress loaded.");
                        } catch (Exception e) {
                            toast("That is not a Nihongo Steps progress file. Nothing was changed.");
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null).show();
        } catch (Exception e) {
            toast(save ? "Could not save the file." : "Could not read that file.");
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void askFinishedUpTo() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setHint("1 - " + Data.SESSIONS);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        e.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this).setTitle("I already finished up to session…")
                .setMessage("Marks every session up to this one as done and brings their words back for review.")
                .setView(e)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    try {
                        int n = Integer.parseInt(e.getText().toString().trim());
                        if (n < 1 || n > Data.SESSIONS) return;
                        SrsStore.markUpTo(this, n);
                        show(Progress.current(this));
                    } catch (NumberFormatException ignored) { }
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void askSession() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setHint("1 - " + Data.SESSIONS);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        e.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this).setTitle(R.string.m_goto).setView(e)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    try { show(Integer.parseInt(e.getText().toString().trim())); } catch (NumberFormatException ignored) { }
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    /** Opens a conversation check on the sessions finished since the last check (or the most recent ones). */
    private void startCheck() {
        List<Integer> pending = Progress.pendingCheck(this);
        boolean fromPending = pending.size() >= 3;
        List<Integer> list = new ArrayList<>();
        if (fromPending) list.addAll(pending);
        else {
            boolean[] d = Progress.done(this);
            for (int s = Data.SESSIONS; s >= 1 && list.size() < 10; s--) if (d[s] && s <= Math.max(session, 1) + 10) list.add(0, s);
        }
        if (list.isEmpty()) {
            Toast.makeText(this, "Finish a few sessions first, then try a conversation check.", Toast.LENGTH_LONG).show();
            return;
        }
        int[] arr = new int[list.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = list.get(i);
        Intent i = new Intent(this, ConversationActivity.class);
        i.putExtra(ConversationActivity.EXTRA_SESSIONS, arr);
        i.putExtra(ConversationActivity.EXTRA_FROM_PENDING, fromPending);
        startActivity(i);
    }

    private void chooseCheckEvery() {
        final int[] opts = {5, 10, 15, 20, 0};
        String[] names = {"Every 5 sessions", "Every 10 sessions (default)", "Every 15 sessions", "Every 20 sessions", "Never (only from the menu)"};
        int cur = Progress.checkEvery(this), sel = 1;
        for (int i = 0; i < opts.length; i++) if (opts[i] == cur) sel = i;
        new AlertDialog.Builder(this).setTitle("Conversation check")
                .setSingleChoiceItems(names, sel, (d, w) -> {
                    Progress.setCheckEvery(this, opts[w]);
                    refreshStats();
                    d.dismiss();
                }).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (overall != null) { refreshStats(); showTopic(); }
    }

    private void chooseSpeed() {
        final float[] rates = {0.6f, 0.75f, 1.0f};
        String[] names = getResources().getStringArray(R.array.speeds);
        float cur = Progress.rate(this);
        int sel = 1;
        for (int i = 0; i < rates.length; i++) if (Math.abs(rates[i] - cur) < 0.01) sel = i;
        new AlertDialog.Builder(this).setTitle(R.string.m_speed)
                .setSingleChoiceItems(names, sel, (d, w) -> {
                    Progress.setRate(this, rates[w]);
                    speaker.setRate(rates[w]);
                    d.dismiss();
                }).show();
    }

    private void offerJapaneseVoice() {
        new AlertDialog.Builder(this).setTitle(R.string.no_voice_title).setMessage(R.string.no_voice_msg)
                .setPositiveButton(R.string.install, (d, w) -> {
                    try {
                        startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA));
                    } catch (ActivityNotFoundException ignored) { }
                })
                .setNegativeButton(R.string.later, null).show();
    }
}
