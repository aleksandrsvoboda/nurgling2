package monitoring;

import nurgling.db.dao.StorageItemDao.StorageItemData;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PileLedgerTest {
    private static PileLedger.Entry s(String n) { return new PileLedger.Entry(n, false); }
    private static PileLedger.Entry g(String n) { return new PileLedger.Entry(n, true); }

    private static List<PileLedger.Entry> stack(PileLedger.Entry... e) {
        return new ArrayList<>(List.of(e));
    }

    @Test
    void takingPopsTheTop() {
        List<PileLedger.Entry> st = stack(s("Fresh Bear Hide"), s("Fresh Boarhide"), s("Fresh Cattle Hide"));
        PileLedger.pop(st, 2);
        assertEquals(List.of(s("Fresh Bear Hide")), st);
        PileLedger.pop(st, 5);
        assertTrue(st.isEmpty());
    }

    @Test
    void windowShowingMoreAddsGeneralOnTop() {
        List<PileLedger.Entry> st = stack(s("Fresh Bear Hide"));
        PileLedger.reconcile(st, "Hide", 3);
        assertEquals(List.of(s("Fresh Bear Hide"), g("Hide"), g("Hide")), st);
    }

    @Test
    void windowShowingFewerDropsTheTop() {
        List<PileLedger.Entry> st = stack(s("Fresh Bear Hide"), s("Fresh Boarhide"), s("Fresh Cattle Hide"));
        PileLedger.reconcile(st, "Hide", 1);
        assertEquals(List.of(s("Fresh Bear Hide")), st);
    }

    @Test
    void rowsNamedLikeTheWindowAreGeneral() {
        // Rows written before the ledger carry the window's name; they are only the general kind.
        List<PileLedger.Entry> st = stack(s("Hide"), s("Hide"), s("Fresh Bear Hide"));
        PileLedger.reconcile(st, "Hide", 3);
        assertEquals(List.of(g("Hide"), g("Hide"), s("Fresh Bear Hide")), st);
    }

    @Test
    void emptiedPileHasNoRows() {
        List<PileLedger.Entry> st = stack(s("Granite"), s("Basalt"));
        PileLedger.reconcile(st, "Stone", 0);
        assertTrue(st.isEmpty());
    }

    @Test
    void rowsReadBackInHeightOrder() {
        List<StorageItemData> rows = List.of(
            new StorageItemData("a", "Fresh Boarhide", 0, "#pile:10", "c"),
            new StorageItemData("b", "Hide", 0, "#pile:2?", "c"),
            new StorageItemData("c", "Fresh Bear Hide", 0, "#pile:9", "c"),
            new StorageItemData("d", "Water", 0, "#bulk:10 l", "c"));
        assertEquals(List.of(g("Hide"), s("Fresh Bear Hide"), s("Fresh Boarhide")), PileLedger.fromRows(rows));
    }
}
