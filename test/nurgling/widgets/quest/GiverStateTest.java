package nurgling.widgets.quest;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class GiverStateTest {
    private static final Function<String, String> SAME = n -> n;

    private static QuestModel.TQuest quest(int id, String title, String giver, QCond... conds) {
        QuestModel.TQuest q = new QuestModel.TQuest(id);
        q.stitle = title;
        q.giver = giver;
        q.conds = Arrays.asList(conds);
        q.condsLoaded = true;
        return q;
    }

    private static QCond c(int id, boolean ready, String desc) {
        return new QCond(id, ready, desc, null);
    }

    @Test
    void readyQuestIsHandIn() {
        Map<String, GiverState> s = GiverState.derive(Arrays.asList(
            quest(1, "Berries", "Jenny", c(1, true, "Pick a Blueberry"), c(1, false, "Tell Jenny about it"))), SAME);

        GiverState jenny = s.get("Jenny");
        assertEquals(GiverState.Level.HAND_IN, jenny.level());
        assertEquals(Arrays.asList("tell"), jenny.badges());
    }

    @Test
    void unfinishedQuestIsProgressWithFraction() {
        Map<String, GiverState> s = GiverState.derive(Arrays.asList(
            quest(1, "Hunt", "Ruth", c(1, true, "Kill a Fox"), c(1, false, "Kill a Badger"),
                  c(1, false, "Tell Ruth about it"))), SAME);

        GiverState ruth = s.get("Ruth");
        assertEquals(GiverState.Level.PROGRESS, ruth.level());
        assertTrue(ruth.badges().isEmpty());
        assertEquals(0.5, ruth.progress(), 1e-9);
        assertEquals(1, ruth.own.get(0).done);
        assertEquals(2, ruth.own.get(0).total);
    }

    @Test
    void errandForAnotherGiversQuestLandsOnTheTarget() {
        Map<String, GiverState> s = GiverState.derive(Arrays.asList(
            quest(1, "Errand", "Jenny", c(1, false, "Bring a Lingonberry to Olaf"), c(1, false, "Tell Jenny about it"))), SAME);

        assertEquals(GiverState.Level.PROGRESS, s.get("Jenny").level());
        GiverState olaf = s.get("Olaf");
        assertEquals(GiverState.Level.ERRAND, olaf.level());
        assertEquals(Arrays.asList("bring"), olaf.badges());
        assertEquals("Jenny", olaf.errands.get(0).forGiver);
        assertTrue(olaf.own.isEmpty());
    }

    @Test
    void finishedErrandDropsItsBadgeAndHandsIn() {
        Map<String, GiverState> s = GiverState.derive(Arrays.asList(
            quest(1, "Errand", "Jenny", c(1, true, "Bring a Lingonberry to Olaf"), c(1, false, "Tell Jenny about it"))), SAME);

        assertNull(s.get("Olaf"));
        assertEquals(GiverState.Level.HAND_IN, s.get("Jenny").level());
    }

    @Test
    void handInAndErrandAtTheSameGiverStackBadgesHandInFirst() {
        Map<String, GiverState> s = GiverState.derive(Arrays.asList(
            quest(1, "Done one", "Jenny", c(1, true, "Kill a Fox"), c(1, false, "Tell Jenny about it")),
            quest(2, "Other", "Ruth", c(2, false, "Greet Jenny"), c(2, false, "Bring a Board to Jenny"),
                  c(2, false, "Tell Ruth about it"))), SAME);

        GiverState jenny = s.get("Jenny");
        assertEquals(GiverState.Level.HAND_IN, jenny.level());
        assertEquals(Arrays.asList("tell", "greet", "bring"), jenny.badges());
        assertEquals(2, jenny.errands.size());
    }

    @Test
    void errandOutranksProgress() {
        Map<String, GiverState> s = GiverState.derive(Arrays.asList(
            quest(1, "Mine", "Jenny", c(1, false, "Kill a Fox"), c(1, false, "Tell Jenny about it")),
            quest(2, "Other", "Ruth", c(2, false, "Greet Jenny"), c(2, false, "Tell Ruth about it"))), SAME);

        assertEquals(GiverState.Level.ERRAND, s.get("Jenny").level());
    }

    @Test
    void errandNamesAreCanonicalisedToTheMarkerName() {
        QuestModel model = new QuestModel();
        model.noteGiverName("Jenny Smith");
        Map<String, GiverState> s = GiverState.derive(Arrays.asList(
            quest(1, "Other", "Ruth", c(1, false, "Greet Jenny"), c(1, false, "Tell Ruth about it"))), model::canonGiver);

        assertNotNull(s.get("Jenny Smith"));
        assertNull(s.get("Jenny"));
    }

    @Test
    void questWithoutGiverAddsNoOwnEntry() {
        Map<String, GiverState> s = GiverState.derive(Arrays.asList(
            quest(1, "Credo", null, c(1, false, "Kill a Fox"))), SAME);

        assertTrue(s.isEmpty());
    }
}
