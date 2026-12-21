package ph.nihongo.steps;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The practice that ends a lesson: its new words three times each, mixed with older words that are due. */
public class PracticeActivity extends Activity {

    /** The session to practise, or 0 to review older words only. */
    public static final String EXTRA_SESSION = "session";

    private int session;
    private Quiz quiz;
    private Speaker speaker;
    private final Random rnd = new Random();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout body;
    private ScrollView scroll;
    private ProgressBar bar;
    private TextView count;
    private float dp;
    private boolean answered, over;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        session = getIntent().getIntExtra(EXTRA_SESSION, 0);
        setTitle(session > 0 ? "Practice: session " + session : "Review old words");
        speaker = new Speaker(this, null);
        speaker.setRate(Progress.rate(this));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        count = text("", 14, R.color.ink_soft);
        count.setPadding(px(20), px(12), px(20), 0);
        root.addView(count);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setPadding(px(20), px(4), px(20), px(4));
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(px(20), px(8), px(20), px(24));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        List<Data.Item> lesson = session > 0 ? Data.session(this, session) : new ArrayList<>();
        List<Data.Item> old = SrsStore.dueItems(this, session, Progress.reviewMax(this));
        int[] boxes = new int[old.size()];
        for (int i = 0; i < boxes.length; i++) boxes[i] = SrsStore.box(this, old.get(i));
        quiz = new Quiz(lesson, old, boxes, rnd);
        ask();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (speaker != null) speaker.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (over || quiz.index == 0) { super.onBackPressed(); return; }
        new AlertDialog.Builder(this).setTitle("Stop practising?")
                .setMessage(session > 0 ? "The lesson is not finished yet. Older words you answered are saved."
                        : "The words you answered are saved.")
                .setPositiveButton("Stop", (d, w) -> finish())
                .setNegativeButton("Keep going", null).show();
    }

    /** The arrow at the top asks first too, like the back button. */
    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { onBackPressed(); return true; }
        return super.onOptionsItemSelected(item);
    }

    // ---------------- questions ----------------

    private void ask() {
        Quiz.Q q = quiz.now();
        if (q == null) { done(); return; }
        answered = false;
        speaker.stop();
        body.removeAllViews();
        scroll.scrollTo(0, 0);
        bar.setMax(quiz.queue.size());
        bar.setProgress(quiz.index);
        count.setText((quiz.index + 1) + " of " + quiz.queue.size()
                + (q.again ? "  ·  once more" : q.old ? "  ·  🔁 old word" : ""));

        Data.Item it = q.item;
        int type = q.type;
        if (type == Quiz.LISTEN && !speaker.isReady()) type = Quiz.MEANING;   // no Japanese voice

        if (type == Quiz.MEANING) {
            prompt(it.isSound() ? "How is this read?" : "What does this mean?");
            big(it.japanese, 36);
            if (!it.reading.isEmpty()) sub(it.reading);
            if (!it.isSound()) { listenButton(it); speaker.speak(it.speakText(), false); }
        } else if (type == Quiz.LISTEN) {
            prompt(it.isSound() ? "Listen. Which one is it?" : "Listen. What does it mean?");
            listenButton(it);
            speaker.speak(it.speakText(), false);
        } else {
            prompt(it.isSound() ? "Which one is read like this?"
                    : type == Quiz.RECALL ? "Say this in Japanese, then check" : "Which one is this in Japanese?");
            big(it.isSound() ? it.romaji : it.meaning, 24);
        }

        if (type == Quiz.RECALL) {
            Button show = option("Show the answer");
            show.setOnClickListener(v -> {
                body.removeView(show);
                reveal(it);
                Button knew = option("✓  I knew it"), forgot = option("✗  I forgot");
                knew.setOnClickListener(x -> grade(q, true, knew, knew, false));
                forgot.setOnClickListener(x -> grade(q, false, forgot, null, false));
                body.addView(knew);
                body.addView(forgot);
            });
            body.addView(show);
            return;
        }

        List<Data.Item> ch = Quiz.choices(it, Data.near(this, it.session), rnd);
        List<Button> buttons = new ArrayList<>();
        for (Data.Item c : ch) {
            String label;
            if (type == Quiz.JAPANESE || (type == Quiz.LISTEN && it.isSound())) {
                label = c.japanese + (c.reading.isEmpty() ? "" : "  (" + c.reading + ")");
            } else label = it.isSound() ? c.romaji : c.meaning;
            Button btn = option(label);
            buttons.add(btn);
            body.addView(btn);
        }
        Button correct = buttons.get(ch.indexOf(it));
        for (Button btn : buttons) btn.setOnClickListener(v -> grade(q, btn == correct, btn, correct, true));
    }

    private void grade(Quiz.Q q, boolean right, Button tapped, Button correct, boolean showAnswer) {
        if (answered) return;
        answered = true;
        if (q.old && !q.again) SrsStore.record(this, q.item, right);
        quiz.answer(right);
        bar.setMax(quiz.queue.size());
        bar.setProgress(quiz.index);
        if (correct != null) paint(correct, R.color.good);
        if (!right) paint(tapped, R.color.accent);
        if (showAnswer) reveal(q.item);
        if (right) {
            ui.postDelayed(this::ask, showAnswer ? 1700 : 500);
        } else {
            body.addView(text("This one will come back in a moment.", 14, R.color.ink_soft));
            Button next = option("Next ▸");
            next.setOnClickListener(v -> ask());
            body.addView(next);
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    /** Shows the whole word and says it. */
    private void reveal(Data.Item it) {
        TextView t = text(it.japanese + (it.reading.isEmpty() ? "" : "  (" + it.reading + ")") + "\n"
                + it.romaji + "\n" + it.meaning, 18, R.color.ink);
        t.setPadding(0, px(14), 0, px(8));
        body.addView(t);
        speaker.speak(it.speakText(), false);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    // ---------------- the end ----------------

    private void done() {
        over = true;
        body.removeAllViews();
        bar.setProgress(bar.getMax());
        count.setText("Done");
        if (session > 0) {
            SrsStore.finishLesson(this, session, quiz.missed.keySet());
            setResult(RESULT_OK);
        }
        if (quiz.firstAll == 0) {
            big("Nothing to review today 🎉", 24);
        } else {
            big("よくできました！", 30);
            sub("Right the first time: " + quiz.firstRight + " of " + quiz.firstAll);
        }
        if (!quiz.missed.isEmpty()) {
            prompt("These will come back soon (tap to hear):");
            for (Data.Item it : quiz.missed.values()) {
                Button b = option("🔊  " + it.japanese + "  " + it.romaji + "\n" + it.meaning);
                b.setOnClickListener(v -> speaker.speak(it.speakText(), false));
                body.addView(b);
            }
        }
        Button ok = option(session > 0 ? "Finish lesson ✓" : "Close");
        paint(ok, R.color.good);
        ok.setOnClickListener(v -> finish());
        body.addView(ok);
    }

    // ---------------- small views ----------------

    private int px(int d) { return Math.round(d * dp); }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        return t;
    }

    private void prompt(String s) {
        TextView t = text(s, 16, R.color.ink_soft);
        t.setPadding(0, px(10), 0, px(6));
        body.addView(t);
    }

    private void big(String s, int sp) {
        TextView t = text(s, sp, R.color.ink);
        t.setPadding(0, px(6), 0, px(6));
        body.addView(t);
    }

    private void sub(String s) { body.addView(text(s, 18, R.color.ink_soft)); }

    private void listenButton(Data.Item it) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(R.string.listen);
        b.setTextSize(18);
        b.setTextColor(getColor(R.color.accent));
        b.setOnClickListener(v -> speaker.speak(it.speakText(), false));
        body.addView(b, new LinearLayout.LayoutParams(-2, -2));
    }

    private Button option(String label) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(18);
        b.setTextColor(getColor(R.color.ink));
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(px(18), px(14), px(18), px(14));
        b.setMinHeight(px(56));
        b.setStateListAnimator(null);
        b.setBackground(box(getColor(R.color.card), 0x33000000));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = px(10);
        b.setLayoutParams(p);
        return b;
    }

    private void paint(Button b, int color) {
        b.setBackground(box(getColor(color), getColor(color)));
        b.setTextColor(0xFFFFFFFF);
    }

    private GradientDrawable box(int fill, int line) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setStroke(px(1), line);
        g.setCornerRadius(px(14));
        return g;
    }
}
