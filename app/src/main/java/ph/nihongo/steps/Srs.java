package ph.nihongo.steps;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Spaced repetition: every word met comes back after about 1, 3, 7, 16, 35, 90 and then 180
 * lessons or days, whichever comes first. A missed word starts again from 1.
 * No Android code here, so the schedule can be tested on a computer. {@link SrsStore} saves it.
 */
public final class Srs {

    static final int[] GAP = {1, 3, 7, 16, 35, 90, 180};
    /** From this box on (a gap of 35 or more) a word counts as strong. */
    static final int STRONG = 4;

    static final class Word {
        int box, day, lesson;
        Word(int box, int day, int lesson) { this.box = box; this.day = day; this.lesson = lesson; }
    }

    final Map<String, Word> words = new LinkedHashMap<>();
    /** Lessons finished so far. The lesson being studied now is lessons + 1. */
    int lessons;

    int current() { return lessons + 1; }

    boolean knows(String key) { return words.containsKey(key); }

    /** 1 or more means the word is due; larger is more overdue. */
    double overdue(Word w, int today, boolean byLesson) {
        double gap = GAP[w.box];
        double r = (today - w.day) / gap;
        return byLesson ? Math.max(r, (current() - w.lesson) / gap) : r;
    }

    boolean due(String key, int today, boolean byLesson) {
        Word w = words.get(key);
        return w != null && overdue(w, today, byLesson) >= 1;
    }

    /** Due words, new and missed ones first and then the most overdue, leaving out `skip`; at most `max`. */
    List<String> dueWords(int today, boolean byLesson, int max, Collection<String> skip, Random rnd) {
        Set<String> no = new HashSet<>(skip);
        List<String> keys = new ArrayList<>();
        Map<String, Double> score = new LinkedHashMap<>();
        for (Map.Entry<String, Word> e : words.entrySet()) {
            if (no.contains(e.getKey())) continue;
            double o = overdue(e.getValue(), today, byLesson);
            if (o < 1) continue;
            keys.add(e.getKey());
            // new and missed words are the easiest to lose, so they always go first
            score.put(e.getKey(), e.getValue().box <= 1 ? 10000 - e.getValue().box + Math.min(o, 1000) / 10000 : o);
        }
        Collections.shuffle(keys, rnd);
        keys.sort((a, b) -> Double.compare(score.get(b), score.get(a)));
        return new ArrayList<>(keys.subList(0, Math.min(max, keys.size())));
    }

    /** Records an answer. A right answer moves a word up only when it was due. */
    void record(String key, boolean right, int today) {
        Word w = words.get(key);
        if (w == null) { words.put(key, new Word(0, today, current())); return; }
        if (!right) w.box = 0;
        else if (overdue(w, today, true) >= 1) w.box = Math.min(w.box + 1, GAP.length - 1);
        else return;
        w.day = today;
        w.lesson = current();
    }

    /** Adds a word finished `age` lessons ago, before this schedule existed. */
    void seed(String key, int age, int today) {
        if (words.containsKey(key)) return;
        age = Math.max(1, Math.min(age, 360));
        int box = 0;
        while (box + 1 < GAP.length && age >= GAP[box + 1]) box++;
        words.put(key, new Word(box, today, current() - age));
    }

    int strongCount() {
        int n = 0;
        for (Word w : words.values()) if (w.box >= STRONG) n++;
        return n;
    }

    String write() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Word> e : words.entrySet()) {
            Word w = e.getValue();
            b.append(e.getKey()).append('\t').append(w.box).append('\t').append(w.day).append('\t').append(w.lesson).append('\n');
        }
        return b.toString();
    }

    static Srs read(String s, int lessons) {
        Srs r = new Srs();
        r.lessons = lessons;
        for (String line : s.split("\n")) {
            String[] f = line.split("\t");
            if (f.length < 4) continue;
            try {
                int box = Math.max(0, Math.min(GAP.length - 1, Integer.parseInt(f[1])));
                r.words.put(f[0], new Word(box, Integer.parseInt(f[2]), Integer.parseInt(f[3])));
            } catch (NumberFormatException ignored) { }
        }
        return r;
    }
}
