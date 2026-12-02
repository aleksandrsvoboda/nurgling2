package nurgling.widgets.quest;

import java.util.*;
import java.util.function.Function;

/**
 * Where one quest giver stands, as drawn on the map: quests of theirs that are ready to hand in,
 * objectives to be done at them (possibly for somebody else's quest), and their quests still in
 * progress. Immutable; {@link #derive} builds the whole set on the UI thread, the map reads it.
 */
public final class GiverState
{
    /** Most urgent thing at this giver. Declared from least to most urgent. */
    public enum Level { NONE, PROGRESS, ERRAND, HAND_IN }

    /** A quest this giver handed out. */
    public static final class Own
    {
        public final String title;
        public final int done, total;
        public final boolean ready;

        Own(String title, int done, int total, boolean ready)
        {
            this.title = title;
            this.done = done;
            this.total = total;
            this.ready = ready;
        }
    }

    /** An unfinished objective to be done at this giver. */
    public static final class Errand
    {
        public final QCond cond;
        /** Giver of the quest this objective belongs to, or null if that quest has none. */
        public final String forGiver;

        Errand(QCond cond, String forGiver)
        {
            this.cond = cond;
            this.forGiver = forGiver;
        }
    }

    /** Badge shown for a quest that is ready to hand in; matches {@code NQuestGiver}'s tags. */
    public static final String HAND_IN_TAG = "tell";

    public final String name;
    public final List<Own> own;
    public final List<Errand> errands;

    private GiverState(String name, List<Own> own, List<Errand> errands)
    {
        this.name = name;
        this.own = Collections.unmodifiableList(own);
        this.errands = Collections.unmodifiableList(errands);
    }

    public Level level()
    {
        for(Own o : own) {
            if(o.ready)
                return Level.HAND_IN;
        }
        if(!errands.isEmpty())
            return Level.ERRAND;
        return own.isEmpty() ? Level.NONE : Level.PROGRESS;
    }

    /**
     * Badge tags in drawing order: hand-in first, then each distinct errand verb in the order
     * the objectives came. The same tags drive the in-world {@code NQuestGiver} overlay.
     */
    public List<String> badges()
    {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for(Own o : own) {
            if(o.ready)
                out.add(HAND_IN_TAG);
        }
        for(Errand e : errands)
            out.add(e.cond.markerTag());
        return new ArrayList<>(out);
    }

    /** Objectives done over objectives total, across this giver's quests not yet ready. */
    public double progress()
    {
        int done = 0, total = 0;
        for(Own o : own) {
            if(o.ready)
                continue;
            done += o.done;
            total += o.total;
        }
        return (total == 0) ? 0 : (double)done / total;
    }

    /**
     * Work out every giver's state from the current quest log.
     *
     * @param canon maps a giver name parsed from objective text onto the marker's name;
     *              {@link QuestModel.TQuest#giver} is already canonical.
     */
    public static Map<String, GiverState> derive(Collection<QuestModel.TQuest> quests, Function<String, String> canon)
    {
        Map<String, List<Own>> own = new LinkedHashMap<>();
        Map<String, List<Errand>> errands = new LinkedHashMap<>();
        for(QuestModel.TQuest q : quests) {
            if(q.giver != null) {
                int done = 0, total = 0;
                for(QCond c : q.conds) {
                    if(c.verb == QCond.Verb.TELL)
                        continue;
                    total++;
                    if(c.ready)
                        done++;
                }
                own.computeIfAbsent(q.giver, k -> new ArrayList<>())
                   .add(new Own(q.title(), done, total, q.readyToTurnIn()));
            }
            for(QCond c : q.conds) {
                if(c.ready || c.giver == null || c.markerTag() == null)
                    continue;
                errands.computeIfAbsent(canon.apply(c.giver), k -> new ArrayList<>())
                       .add(new Errand(c, q.giver));
            }
        }
        Set<String> names = new LinkedHashSet<>(own.keySet());
        names.addAll(errands.keySet());
        Map<String, GiverState> out = new HashMap<>();
        for(String n : names) {
            out.put(n, new GiverState(n,
                own.getOrDefault(n, Collections.emptyList()),
                errands.getOrDefault(n, Collections.emptyList())));
        }
        return Collections.unmodifiableMap(out);
    }
}
