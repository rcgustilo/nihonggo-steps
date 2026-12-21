package ph.nihongo.steps;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The questions of one practice: each lesson word three times (read it, hear it, find it in Japanese),
 * mixed with older words that are due. A missed word is asked again, up to 3 times in one practice.
 * No Android code here, so it can be tested on a computer.
 */
final class Quiz {

    static final int MEANING = 0, LISTEN = 1, JAPANESE = 2, RECALL = 3;

    static final class Q {
        final Data.Item item;
        final int type;
        final boolean old;      // an older word coming back
        final boolean again;    // asked again after a miss
        Q(Data.Item item, int type, boolean old, boolean again) {
            this.item = item; this.type = type; this.old = old; this.again = again;
        }
    }

    static final int MAX_REPEATS = 3;
    private final Map<String, Integer> repeats = new LinkedHashMap<>();

    final List<Q> queue = new ArrayList<>();
    int index = 0, firstRight = 0, firstAll = 0;
    /** Items missed at least once, in order. */
    final Map<String, Data.Item> missed = new LinkedHashMap<>();

    Quiz(List<Data.Item> lesson, List<Data.Item> old, int[] oldBoxes, Random rnd) {
        List<Q> olds = new ArrayList<>();
        for (int i = 0; i < old.size(); i++) olds.add(new Q(old.get(i), typeFor(old.get(i), oldBoxes[i]), true, false));
        Collections.shuffle(olds, rnd);
        if (lesson.isEmpty()) { queue.addAll(olds); return; }
        int[] rounds = {MEANING, LISTEN, JAPANESE};
        for (int r = 0; r < 3; r++) {
            List<Data.Item> words = new ArrayList<>(lesson);
            Collections.shuffle(words, rnd);
            List<Q> part = new ArrayList<>(olds.subList(olds.size() * r / 3, olds.size() * (r + 1) / 3));
            // spread the older words evenly between the lesson words
            int n = words.size(), used = 0;
            for (int i = 0; i < n; i++) {
                queue.add(new Q(words.get(i), rounds[r], false, false));
                int upTo = part.size() * (i + 1) / n;
                while (used < upTo) queue.add(part.get(used++));
            }
        }
    }

    /** Questions get harder as a word gets stronger. */
    static int typeFor(Data.Item it, int box) {
        if (box <= 0) return MEANING;
        if (box == 1) return LISTEN;
        if (box == 2 || it.isSound()) return JAPANESE;
        return RECALL;
    }

    Q now() { return index < queue.size() ? queue.get(index) : null; }

    void answer(boolean right) {
        Q q = queue.get(index);
        if (!q.again) { firstAll++; if (right) firstRight++; }
        if (!right) {
            missed.put(q.item.key(), q.item);
            int n = repeats.containsKey(q.item.key()) ? repeats.get(q.item.key()) : 0;
            if (n < MAX_REPEATS) {   // after that it waits for the next lesson
                repeats.put(q.item.key(), n + 1);
                // a word missed by ear is shown in writing the next time
                int type = q.type == LISTEN ? MEANING : q.type;
                queue.add(Math.min(index + 4, queue.size()), new Q(q.item, type, q.old, true));
            }
        }
        index++;
    }

    // ---------------- answer choices ----------------

    /** Up to 4 items, one of them the answer. None of the others could also be right. */
    static List<Data.Item> choices(Data.Item answer, List<Data.Item> pool, Random rnd) {
        List<Data.Item> p = new ArrayList<>(pool);
        Collections.shuffle(p, rnd);
        List<Data.Item> out = new ArrayList<>();
        out.add(answer);
        for (Data.Item c : p) {
            if (out.size() == 4) break;
            boolean ok = c.isSound() == answer.isSound();
            for (Data.Item o : out) if (ok && clash(o, c)) ok = false;
            if (ok) out.add(c);
        }
        Collections.shuffle(out, rnd);
        return out;
    }

    /** True if two items sound alike, look alike or mean nearly the same. */
    static boolean clash(Data.Item a, Data.Item b) {
        if (a.japanese.equals(b.japanese) || Match.norm(a.sound()).equals(Match.norm(b.sound()))) return true;
        if (a.isSound()) return a.romaji.equals(b.romaji);
        if (a.meaning.equalsIgnoreCase(b.meaning)) return true;
        Set<String> ta = tokens(a.meaning);
        ta.retainAll(tokens(b.meaning));
        return !ta.isEmpty();
    }

    private static final Set<String> COMMON = new HashSet<>(Arrays.asList("the", "and", "for", "with", "one", "something",
            "someone", "from", "used", "not", "etc", "polite", "casual", "said", "when", "who", "reference", "same", "more", "you", "your"));

    private static Set<String> tokens(String s) {
        Set<String> out = new HashSet<>();
        for (String t : s.toLowerCase(Locale.US).split("[^a-z0-9]+")) if (t.length() >= 3 && !COMMON.contains(t)) out.add(t);
        return out;
    }
}
