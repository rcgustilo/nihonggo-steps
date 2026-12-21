package ph.nihongo.steps;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Saves the review schedule on the phone, and writes or reads the whole progress as a backup file. */
public final class SrsStore {

    private static final String P = "srs";
    private static Srs srs;

    private SrsStore() { }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(P, Context.MODE_PRIVATE);
    }

    static int today() { return (int) LocalDate.now().toEpochDay(); }

    static synchronized Srs get(Context c) {
        if (srs != null) return srs;
        SharedPreferences p = prefs(c);
        if (p.contains("words")) {
            srs = Srs.read(p.getString("words", ""), p.getInt("lessons", 0));
        } else {
            // First run of this version: words from lessons already finished join the schedule
            srs = new Srs();
            srs.lessons = Progress.doneCount(c);
            seedDone(c);
            save(c);
        }
        return srs;
    }

    private static void seedDone(Context c) {
        boolean[] d = Progress.done(c);
        int age = 0;
        for (int s = Data.SESSIONS; s >= 1; s--) {
            if (!d[s]) continue;
            age++;
            for (Data.Item it : Data.session(c, s)) srs.seed(it.key(), age, today());
        }
    }

    private static void save(Context c) {
        prefs(c).edit().putString("words", srs.write()).putInt("lessons", srs.lessons).apply();
    }

    static synchronized void record(Context c, Data.Item it, boolean right) {
        get(c).record(it.key(), right, today());
        save(c);
    }

    /** A word missed in a conversation check: comes back in the next lesson, if it is in the schedule. */
    static synchronized void miss(Context c, Data.Item it) {
        if (get(c).knows(it.key())) record(c, it, false);
    }

    /** Finishes a lesson: its words join (or move along) the schedule, and the lesson count goes up. */
    static synchronized void finishLesson(Context c, int session, Collection<String> missed) {
        Srs s = get(c);
        for (Data.Item it : Data.session(c, session)) s.record(it.key(), !missed.contains(it.key()), today());
        s.lessons++;
        save(c);
        Progress.finish(c, session);
        Progress.addPending(c, session);
        LearnWidget.updateAll(c);
    }

    /** Older words to bring back. session 0 = a review by itself, which counts days only. */
    static synchronized List<Data.Item> dueItems(Context c, int session, int max) {
        List<String> skip = new ArrayList<>();
        if (session > 0) for (Data.Item it : Data.session(c, session)) skip.add(it.key());
        Map<String, Data.Item> all = Data.byKey(c);
        List<Data.Item> out = new ArrayList<>();
        for (String k : get(c).dueWords(today(), session > 0, max, skip, new Random())) {
            Data.Item it = all.get(k);
            if (it != null) out.add(it);
        }
        return out;
    }

    static int box(Context c, Data.Item it) {
        Srs.Word w = get(c).words.get(it.key());
        return w == null ? 0 : w.box;
    }

    /** Marks sessions 1 to n as finished, for moving to a new phone or a fresh install. */
    static synchronized void markUpTo(Context c, int n) {
        Srs s = get(c);
        Progress.markUpTo(c, n);
        s.lessons = Math.max(s.lessons, Progress.doneCount(c));
        seedDone(c);
        save(c);
    }

    // ---- backup file ----

    static synchronized String backup(Context c) throws JSONException {
        get(c);
        JSONObject o = new JSONObject();
        o.put("app", "nihongo-steps");
        o.put("version", 1);
        o.put("words", srs.write());
        o.put("lessons", srs.lessons);
        JSONObject p = new JSONObject();
        for (Map.Entry<String, ?> e : Progress.prefs(c).getAll().entrySet()) {
            Object v = e.getValue();
            String t = v instanceof Integer ? "i" : v instanceof Float ? "f" : v instanceof Boolean ? "b" : v instanceof String ? "s" : null;
            if (t != null) p.put(e.getKey(), new JSONArray().put(t).put(String.valueOf(v)));
        }
        o.put("progress", p);
        return o.toString();
    }

    /** Replaces the progress with a backup. Throws, and changes nothing, if the file is not a valid backup. */
    static synchronized void restore(Context c, String text) throws JSONException {
        JSONObject o = new JSONObject(text);
        if (!"nihongo-steps".equals(o.optString("app"))) throw new JSONException("not a Nihongo Steps backup");
        Srs r = Srs.read(o.getString("words"), Math.max(0, o.getInt("lessons")));
        JSONObject p = o.getJSONObject("progress");
        SharedPreferences.Editor ed = Progress.prefs(c).edit().clear();
        try {
            for (Iterator<String> it = p.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONArray a = p.getJSONArray(k);
                String v = a.getString(1);
                switch (a.getString(0)) {
                    case "i": ed.putInt(k, Integer.parseInt(v)); break;
                    case "f": ed.putFloat(k, Float.parseFloat(v)); break;
                    case "b": ed.putBoolean(k, Boolean.parseBoolean(v)); break;
                    default: ed.putString(k, v);
                }
            }
        } catch (NumberFormatException e) {
            throw new JSONException("damaged backup");
        }
        ed.apply();
        srs = r;
        save(c);
        LearnWidget.updateAll(c);
    }
}
