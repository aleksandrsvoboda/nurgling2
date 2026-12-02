package nurgling.widgets.storage;

import haven.*;
import haven.Label;
import nurgling.NCore;
import nurgling.NFlowerMenu;
import nurgling.NUtils;
import nurgling.db.dao.ItemRecordDao.Record;
import nurgling.db.dao.StorageItemDao;
import nurgling.db.service.ItemRecordService;
import nurgling.i18n.L10n;
import nurgling.iteminfo.NBestSeenInfo;

import java.awt.Color;
import java.util.*;

/**
 * The Storage window's "Best seen" view: the best quality ever seen of every item (item_records),
 * next to the best and count of what storage holds now. An item that is all used up, like seeds that
 * were planted, still shows here with "—" for storage.
 */
public class BestSeenView extends Widget {
    private static final Color HEAD = new Color(143, 163, 164);
    private static final Color RECORD = new Color(242, 197, 124);
    private static final Color BG = new Color(30, 40, 40, 160);

    private final int colQ = UI.scale(230), colBy = UI.scale(300), colWhen = UI.scale(390), colNow = UI.scale(460);

    enum Sort { NAME, QUALITY, BY, WHEN }

    /** One line: a record and what storage holds of it now. */
    static final class Line {
        final Record r;
        final double nowQ;
        final int nowCount;

        Line(Record r, double nowQ, int nowCount) {
            this.r = r;
            this.nowQ = nowQ;
            this.nowCount = nowCount;
        }
    }

    private volatile List<Record> records = null; // null: not loaded yet
    private volatile List<StorageItemDao.StorageItemData> stored = Collections.emptyList();
    private volatile boolean dirty = true;
    private volatile String unavailable = null;
    private String search = "";
    private double minQ = 0;
    private Sort sort = Sort.NAME;
    private boolean descending = false;
    private final List<Line> lines = new ArrayList<>();
    private final Label[] heads = new Label[Sort.values().length];
    private final Label status;
    private final RecordList list;
    private Runnable pendingMenu;

    public BestSeenView(Coord sz) {
        super(sz);
        int[] cols = {UI.scale(10), colQ, colBy, colWhen};
        for (Sort s : Sort.values()) {
            heads[s.ordinal()] = add(new Label("") {
                @Override
                public boolean mousedown(MouseDownEvent ev) {
                    if (ev.b != 1)
                        return super.mousedown(ev);
                    if (sort == s)
                        descending = !descending;
                    else {
                        sort = s;
                        descending = s != Sort.NAME;
                    }
                    dirty = true;
                    return true;
                }
            }, new Coord(cols[s.ordinal()], 0));
            heads[s.ordinal()].setcolor(HEAD);
        }
        add(new Label(L10n.get("records.col_now")), new Coord(colNow, 0)).setcolor(HEAD);
        int top = UI.scale(20);
        list = add(new RecordList(new Coord(sz.x, sz.y - top - UI.scale(20))), new Coord(0, top));
        status = add(new Label(""), new Coord(UI.scale(10), sz.y - UI.scale(16)));
        updateHeads();
    }

    /** The records, or null with the reason they can't be shown. */
    public void setRecords(List<Record> records, String unavailable) {
        this.records = records;
        this.unavailable = unavailable;
        dirty = true;
    }

    /** Storage rows, for the "in storage now" column; may run off the UI thread. */
    public void setStored(List<StorageItemDao.StorageItemData> stored) {
        this.stored = stored;
        dirty = true;
    }

    public void setSearch(String text) {
        search = text == null ? "" : text.toLowerCase(Locale.ROOT);
        dirty = true;
    }

    public void setMinQ(Double q) {
        minQ = q == null ? 0 : q;
        dirty = true;
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        if (pendingMenu != null) {
            Runnable r = pendingMenu;
            pendingMenu = null;
            r.run();
        }
        if (dirty) {
            dirty = false;
            rebuild();
        }
    }

    private void rebuild() {
        List<Record> recs = records;
        lines.clear();
        if (recs == null) {
            status.settext(unavailable != null ? unavailable : L10n.get("records.loading"));
            return;
        }
        Map<String, double[]> now = new HashMap<>(); // name -> {best q, count}
        for (StorageItemDao.StorageItemData d : stored) {
            if (d.isOnCharacter())
                continue;
            double[] n = now.computeIfAbsent(d.getName(), k -> new double[2]);
            n[0] = Math.max(n[0], d.getQuality());
            if (!d.isBulk())
                n[1]++;
        }
        for (Record r : recs) {
            if (!search.isEmpty() && !r.name.toLowerCase(Locale.ROOT).contains(search))
                continue;
            if (minQ > 0 && r.quality < minQ)
                continue;
            double[] n = now.get(r.name);
            lines.add(new Line(r, n == null ? 0 : n[0], n == null ? 0 : (int) n[1]));
        }
        Comparator<Line> c;
        switch (sort) {
            case QUALITY: c = Comparator.comparingDouble(l -> l.r.quality); break;
            case BY: c = Comparator.comparing(l -> NBestSeenInfo.who(l.r).toLowerCase(Locale.ROOT)); break;
            case WHEN: c = Comparator.comparingLong(l -> l.r.seenAt); break;
            default: c = Comparator.comparing(l -> l.r.name.toLowerCase(Locale.ROOT));
        }
        lines.sort(descending ? c.reversed() : c);
        status.settext(L10n.get("records.count", lines.size()));
        updateHeads();
    }

    private void updateHeads() {
        String[] keys = {"storage.col_name", "records.col_best", "records.col_by", "records.col_when"};
        for (Sort s : Sort.values())
            heads[s.ordinal()].settext(L10n.get(keys[s.ordinal()]) + (sort == s ? (descending ? " ▼" : " ▲") : ""));
    }

    private void details(Line l) {
        NUtils.getGameUI().msg(l.r.name + ": " + NBestSeenInfo.line(l.r)
                + (l.r.seenIn != null ? " - " + l.r.seenIn : ""));
    }

    private void menu(Line l) {
        String forget = L10n.get("records.forget");
        NFlowerMenu m = new NFlowerMenu(new String[] {forget}) {
            @Override
            public boolean mousedown(MouseDownEvent ev) {
                if (super.mousedown(ev))
                    nchoose(null);
                return true;
            }

            @Override
            public void nchoose(NPetal option) {
                if (option != null && option.name.equals(forget))
                    forget(l.r);
                destroy();
            }
        };
        NUtils.getGameUI().add(m, NUtils.getGameUI().ui.mc.sub(m.sz.div(2)));
    }

    private void forget(Record r) {
        ItemRecordService service = NCore.databaseManager == null ? null : NCore.databaseManager.getItemRecordService();
        if (service == null)
            return;
        service.forget(r.name);
        List<Record> recs = records;
        if (recs != null) {
            List<Record> left = new ArrayList<>(recs);
            left.remove(r);
            records = left;
            dirty = true;
        }
    }

    private class RecordList extends SListBox<Line, Widget> {
        RecordList(Coord sz) {
            super(sz, UI.scale(20));
        }

        @Override
        protected List<Line> items() {
            return lines;
        }

        @Override
        protected Widget makeitem(Line l, int idx, Coord sz) {
            return new ItemWidget<Line>(this, sz, l) {
                {
                    add(new Label(l.r.name.length() > 30 ? l.r.name.substring(0, 27) + "..." : l.r.name), new Coord(UI.scale(10), 0));
                    add(new Label(Utils.odformat2(l.r.quality, 2)), new Coord(colQ, 0)).setcolor(RECORD);
                    add(new Label(NBestSeenInfo.who(l.r)), new Coord(colBy, 0));
                    add(new Label(NBestSeenInfo.ago(l.r.seenAt)), new Coord(colWhen, 0));
                    add(new Label(l.nowQ > 0 || l.nowCount > 0
                            ? Utils.odformat2(l.nowQ, 2) + (l.nowCount > 0 ? " ×" + l.nowCount : "") : "—"), new Coord(colNow, 0));
                }

                @Override
                public boolean mousedown(MouseDownEvent ev) {
                    if (ev.b == 1) {
                        details(l);
                        return true;
                    }
                    if (ev.b == 3) {
                        // Next tick: the window raises itself after this click and would cover the menu
                        pendingMenu = () -> menu(l);
                        return true;
                    }
                    return super.mousedown(ev);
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
}
