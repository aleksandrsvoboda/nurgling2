package nurgling.widgets.storage;

import haven.*;
import haven.Button;
import haven.Label;
import haven.Window;
import nurgling.NCore;
import nurgling.actions.PathFinder;
import nurgling.actions.Results;
import nurgling.actions.StorageNav;
import nurgling.db.dao.StationQualityDao.Station;
import nurgling.db.service.StationQualityService;
import nurgling.i18n.L10n;
import nurgling.iteminfo.NBestSeenInfo;
import nurgling.sessions.BotExecutor;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * Every recorded station of one type (say all ten ore smelters), best first, each with its area, who
 * inspected it and when, and buttons to walk to it or forget it. Opened from a Structures slot.
 */
public class StationListWindow extends Window {
    private static final int W = UI.scale(500);
    private static final int ROW = UI.scale(24);
    private static final int VISIBLE = 12;
    private static final Color HEAD = new Color(143, 163, 164);
    private static final Color QUAL = new Color(242, 197, 124);
    private static final Color BG = new Color(30, 40, 40, 160);

    private static final int COL_Q = UI.scale(8), COL_AREA = UI.scale(50), COL_BY = UI.scale(200),
            COL_WHEN = UI.scale(300), COL_WALK = UI.scale(370), COL_FORGET = UI.scale(435);

    /** Type name -> its stations now; the Structures tab's current data. */
    private final Function<String, List<Station>> source;
    private String type;
    private List<Station> shown = null;
    private final List<Station> rows = new ArrayList<>();
    private final Label count;

    public StationListWindow(String type, Function<String, List<Station>> source) {
        super(Coord.of(W, ROW * VISIBLE + UI.scale(40)), type);
        this.source = source;
        this.type = type;
        add(new Label(L10n.get("records.col_best")), Coord.of(COL_Q, 0)).setcolor(HEAD);
        add(new Label(L10n.get("storage.stash.col_area")), Coord.of(COL_AREA, 0)).setcolor(HEAD);
        add(new Label(L10n.get("storage.stash.col_inspected_by")), Coord.of(COL_BY, 0)).setcolor(HEAD);
        add(new Label(L10n.get("records.col_when")), Coord.of(COL_WHEN, 0)).setcolor(HEAD);
        add(new StationList(Coord.of(W, ROW * VISIBLE)), Coord.of(0, UI.scale(18)));
        count = add(new Label(""), Coord.of(COL_Q, UI.scale(22) + ROW * VISIBLE));
    }

    /** Show another type in the same window. */
    public void setType(String type) {
        this.type = type;
        chcap(type);
        shown = null;
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        List<Station> now = source.apply(type);
        if (now == null)
            now = Collections.emptyList();
        if (now != shown) {
            shown = now;
            rows.clear();
            rows.addAll(now);
            count.settext(L10n.get("storage.stash.stations_count", rows.size()));
        }
    }

    private void walkTo(Station st) {
        BotExecutor.runAsync("Walk to " + type, gui -> {
            Gob gob = StorageNav.reach(gui, st.hash, st.gridId, st.coord);
            if (gob == null)
                return Results.FAIL();
            new PathFinder(gob).run(gui);
            return Results.SUCCESS();
        });
    }

    private static void forget(Station st) {
        StationQualityService stations = NCore.databaseManager == null ? null : NCore.databaseManager.getStationQualityService();
        if (stations != null)
            stations.forget(st.hash);
    }

    private class StationList extends SListBox<Station, Widget> {
        StationList(Coord sz) {
            super(sz, ROW);
        }

        @Override
        protected List<Station> items() {
            return rows;
        }

        @Override
        protected Widget makeitem(Station st, int idx, Coord sz) {
            return new ItemWidget<Station>(this, sz, st) {
                {
                    int ty = (sz.y - UI.scale(14)) / 2;
                    add(new Label(String.valueOf(Math.round(st.quality))), Coord.of(COL_Q, ty)).setcolor(QUAL);
                    String area = StationAreas.name(st);
                    Label a = add(new Label(area != null ? area : L10n.get("storage.stash.no_area")), Coord.of(COL_AREA, ty));
                    if (area == null)
                        a.setcolor(HEAD);
                    add(new Label(st.inspectedBy != null ? st.inspectedBy : "?"), Coord.of(COL_BY, ty));
                    add(new Label(NBestSeenInfo.ago(st.inspectedAt)), Coord.of(COL_WHEN, ty));
                    add(new Button(UI.scale(60), L10n.get("storage.stash.walk_to"), false, () -> walkTo(st)), Coord.of(COL_WALK, UI.scale(1)));
                    add(new Button(UI.scale(60), L10n.get("records.forget_short"), false, () -> forget(st)), Coord.of(COL_FORGET, UI.scale(1)));
                }
            };
        }

        @Override
        public void draw(GOut g) {
            g.chcolor(BG);
            g.frect(Coord.z, g.sz());
            g.chcolor();
            super.draw(g);
        }
    }

    @Override
    public void wdgmsg(Widget sender, String msg, Object... args) {
        if (sender == this && msg.equals("close"))
            reqdestroy();
        else
            super.wdgmsg(sender, msg, args);
    }
}
