package nurgling.widgets;

import haven.*;
import nurgling.*;

import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import static haven.ItemInfo.catimgs;

public class NSearchWidget extends Widget {
    public CmdList cmdList;
    public TextEntry searchF = null;
    public static final Text.Foundry nfnd = new Text.Foundry(Text.dfont, 10);
    private static final Text.Foundry tipFnd = new Text.Foundry(nurgling.conf.FontSettings.getOpenSans(), 11, java.awt.Color.WHITE).aa(true);
    Window helpwnd;
    private static final BufferedImage[] searchbi = new BufferedImage[]{
            Resource.loadsimg("nurgling/hud/buttons/inv/question/u"),
            Resource.loadsimg("nurgling/hud/buttons/inv/question/d"),
            Resource.loadsimg("nurgling/hud/buttons/inv/question/h")};
    private static final BufferedImage[] ssearchbi = new BufferedImage[]{
            Resource.loadsimg("nurgling/hud/buttons/inv/star/u"),
            Resource.loadsimg("nurgling/hud/buttons/inv/star/d"),
            Resource.loadsimg("nurgling/hud/buttons/inv/star/h")};

    private static final Tex[] lsearchbi = new Tex[]{
            Resource.loadtex("nurgling/hud/buttons/inv/menu/u"),
            Resource.loadtex("nurgling/hud/buttons/inv/menu/d"),
            Resource.loadtex("nurgling/hud/buttons/inv/menu/h"),
            Resource.loadtex("nurgling/hud/buttons/inv/menu/dh")};

    public IButton help;
    public IButton save;
    public ICheckBox list;
    int tpos_y;

    // Embedded history list (replaces old floating popup)
    private Scrollport historyScroll;
    private boolean listShown = false;
    /** "On characters: Karasique ×1 · Zorbo ×2" under the field while the query matches carried items. */
    private Label charLine;
    private java.util.List<monitoring.NGlobalSearchItems.CharacterHit> shownCharHits = java.util.Collections.emptyList();
    private static final int MAX_CHARS_SHOWN = 4;
    private static final int LIST_HEIGHT = UI.scale(120);

    public Widget create(UI ui, Object[] args) {
        return (new NSearchWidget((Coord) args[0]));
    }

    public NSearchWidget(Coord sz) {
        this(sz, NUtils.getGameUI());
    }

    /* gui: the game UI this search bar's inventory belongs to. The help window goes into
     * it. NUtils.getGameUI() is the active session's, so with several sessions a new
     * character's help window landed in another session and kept the dead game UI alive. */
    public NSearchWidget(Coord sz, NGameUI gui) {
        super(sz);
        searchF = new TextEntry(sz.x, "") {
            @Override
            public boolean keydown(KeyDownEvent e) {
                boolean res = super.keydown(e);
                NUtils.getGameUI().itemsForSearch.install(text());
                return res;
            }
        };
        // Allow focus but disable automatic focus grabbing
        searchF.setcanfocus(true);
        searchF.autofocus = false;

        help = new IButton(searchbi[0], searchbi[1], searchbi[2]) {
            @Override
            public void click() {
                super.click();
                helpwnd.visible = !helpwnd.visible;
                if (helpwnd.visible) {
                    // Position to the left of the inventory window
                    Window invWnd = getparent(Window.class);
                    if (invWnd != null) {
                        int hx = invWnd.c.x - helpwnd.sz.x - UI.scale(5);
                        int hy = invWnd.c.y;
                        if (hx < 0) hx = 0;
                        helpwnd.c = new Coord(hx, hy);
                    }
                }
            }
            @Override
            public Object tooltip(Coord c, Widget prev) {
                return tipFnd.render(nurgling.i18n.L10n.get("inventory.tip.search_help")).tex();
            }
        };
        save = new IButton(ssearchbi[0], ssearchbi[1], ssearchbi[2])
        {
            @Override
            public void click() {
                if(!searchF.text().isEmpty()) {
                    createHistoryItem(searchF.text());
                    write();
                    super.click();
                }else {
                    NGameUI gui = NUtils.getGameUI();
                    if (gui != null) {
                        gui.error("Input field is empty");
                    }
                }
            }
            @Override
            public Object tooltip(Coord c, Widget prev) {
                return tipFnd.render(nurgling.i18n.L10n.get("inventory.tip.save_query")).tex();
            }
        };
        list = new ICheckBox(lsearchbi[0], lsearchbi[1], lsearchbi[2], lsearchbi[3])
        {
            @Override
            public void changed(boolean val) {
                super.changed(val);
                setListShown(val);
            }
            @Override
            public Object tooltip(Coord c, Widget prev) {
                return tipFnd.render(nurgling.i18n.L10n.get("inventory.tip.favorite_commands")).tex();
            }
        };
        tpos_y = searchF.sz.y / 2 - help.sz.y / 2;
        add(help, new Coord(0, tpos_y));
        add(save, new Coord(0, tpos_y));
        add(list, new Coord(0, tpos_y));
        add(searchF, new Coord(help.sz.x + UI.scale(5), 0));
        charLine = add(new Label("", nfnd), new Coord(help.sz.x + UI.scale(5), searchF.sz.y + UI.scale(2)));
        charLine.setcolor(new java.awt.Color(224, 168, 74));
        charLine.visible = false;
        helpwnd = new Window(new Coord(UI.scale(200), UI.scale(500)), "Help: search") {
            @Override
            public void draw(GOut g) {
                super.draw(g);
                if (helpLayer != null)
                    g.aimage(helpLayer, ca().ul, 0, 0);

            }

            @Override
            public void resize(Coord sz) {
                super.resize(sz);
                if (helpLayer != null)
                    sz = new Coord(helpLayer.sz().x, helpLayer.sz().y);
            }

            @Override
            public void wdgmsg(Widget sender, String msg, Object... args) {
                if (sender == helpwnd) {
                    helpwnd.hide();
                }
            }

        };
        if (gui != null) {
            gui.add(helpwnd);
            initHelp();
            helpwnd.hide();

            // Embedded history list below search bar
            int listY = listY();
            int listW = sz.x;
            historyScroll = add(new Scrollport(new Coord(listW, LIST_HEIGHT)), new Coord(0, listY));
            cmdList = historyScroll.cont.add(new CmdList(new Coord(listW, LIST_HEIGHT)), Coord.z);
            historyScroll.visible = false;

            read();
        } else {
            // Defer initialization - will be done later when GameUI is available
            initHelp();
        }
    }

    private void setListShown(boolean show) {
        listShown = show;
        if (historyScroll != null) {
            historyScroll.visible = show;
        }
        updateHeight();
        // Repack the parent window so it grows/shrinks
        if (parent != null) {
            parent.pack();
        }
    }

    /** Bottom of the search field, plus the character line when it shows. */
    private int barHeight() {
        return searchF.sz.y + (charLine != null && charLine.visible ? charLine.sz.y + UI.scale(2) : 0);
    }

    private int listY() {
        return barHeight() + UI.scale(8);
    }

    private void updateHeight() {
        if (historyScroll != null)
            historyScroll.move(new Coord(0, listY()));
        if (listShown && historyScroll != null) {
            this.sz = new Coord(this.sz.x, listY() + LIST_HEIGHT);
        } else {
            this.sz = new Coord(this.sz.x, barHeight());
        }
    }

    /** Shows which characters carry matches; they get no highlight on the map. */
    private void updateCharLine() {
        java.util.List<monitoring.NGlobalSearchItems.CharacterHit> hits = monitoring.NGlobalSearchItems.characterHits();
        if (hits == shownCharHits)
            return;
        shownCharHits = hits;
        boolean show = !hits.isEmpty() && !searchF.text().isEmpty();
        if (show) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < hits.size() && i < MAX_CHARS_SHOWN; i++) {
                if (i > 0)
                    sb.append(" \u00b7 ");
                sb.append(hits.get(i).character).append(" \u00d7").append(hits.get(i).count);
            }
            if (hits.size() > MAX_CHARS_SHOWN)
                sb.append(" +").append(hits.size() - MAX_CHARS_SHOWN);
            charLine.settext(nurgling.i18n.L10n.get("storage.on_characters", sb.toString()));
        }
        if (charLine.visible != show) {
            charLine.visible = show;
            updateHeight();
            if (parent != null)
                parent.pack();
        }
    }

    @Override
    public void resize(Coord sz) {
        searchF.resize(sz.x - UI.scale(5) * 3 - help.sz.x * 3);
        this.sz.x = sz.x;
        save.move(new Coord(sz.x - save.sz.x, tpos_y));
        list.move(new Coord(sz.x - save.sz.x - UI.scale(5) - list.sz.x, tpos_y));
        if (historyScroll != null) {
            historyScroll.resize(new Coord(sz.x, LIST_HEIGHT));
        }
        if (cmdList != null) {
            cmdList.resize(new Coord(0, LIST_HEIGHT));
        }
        updateHeight();
    }

    TexI helpLayer;

    void initHelp() {
        ArrayList<BufferedImage> imgs = new ArrayList<>();
        String[] src = Resource.remote().loadwait("nurgling/hud/wnd/search").flayer(Resource.tooltip).text().split("\\|");
        for (String s : src)
            if (s.contains("$") && !s.contains("$col")) {
                imgs.add(nfnd.render(s).img);
            } else {
                imgs.add(RichText.render(s, 0).img);
            }

        helpLayer = new TexI(catimgs(5, imgs.toArray(new BufferedImage[0])));
        helpwnd.resize(new Coord(helpLayer.sz()));
    }

    private double searchTickAccum = 0;
    private static final double SEARCH_TICK_INTERVAL = 1.0; // Only check once per second

    @Override
    public void tick(double dt) {
        super.tick(dt);
        updateCharLine();

        // Throttle search refresh to once per second instead of every frame
        searchTickAccum += dt;
        if (searchTickAccum >= SEARCH_TICK_INTERVAL) {
            searchTickAccum = 0;
            // Periodically refresh global search results
            if (NUtils.getGameUI() != null && NUtils.getGameUI().itemsForSearch != null) {
                NUtils.getGameUI().itemsForSearch.tick();
            }
        }
    }
    String path = NUtils.getDataFile("searchcmd.dat");
    void read() {

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(path), StandardCharsets.UTF_8))) {
            while (reader.ready()) {
                String line = reader.readLine();
                createHistoryItem(line);
            }
            reader.close();
        } catch (IOException ignored) {
        }
    }

    void write() {
        try (OutputStreamWriter file = new OutputStreamWriter(Files.newOutputStream(Paths.get(path)), StandardCharsets.UTF_8)) {
            for(String key : cmdHistory.keySet())
                file.write(key+"\n");
            file.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private ConcurrentHashMap<String,CmdItem> cmdHistory = new ConcurrentHashMap<>();
    private int cmdHistoryId = 0;
    public void createHistoryItem(String text)
    {
        CmdItem l = new CmdItem(text);
        cmdHistory.put(text,l);
        cmdList.makeitem(l, cmdHistoryId++, new Coord(40, 20));
    }
    private static final Text.Foundry elf = CharWnd.attrf;
    private static final int elh = elf.height() + UI.scale(2);



    public class CmdItem extends Widget{
        Label text;
        IButton remove;

        @Override
        public void resize(Coord sz) {
            remove.move(new Coord(sz.x - Utils.imgsz(NStyle.cbtni[0]).x - UI.scale(5),  remove.c.y));
            super.resize(sz);
        }

        public CmdItem(String text){
            this.text = add(new Label(text));
            remove = add(new IButton(NStyle.cbtni[0],NStyle.cbtni[1],NStyle.cbtni[2]){
                @Override
                public void click() {
                    cmdHistory.remove(text);
                    write();
                }
                @Override
                public boolean checkhit(Coord c) {
                    return c.isect(Coord.z, sz);
                }
            },this.text.pos("ur").add(UI.scale(5),UI.scale(1) ));
            remove.settip(Resource.remote().loadwait("nurgling/hud/buttons/removeItem/u").flayer(Resource.tooltip).text());

            pack();
        }
    }


    public class CmdList extends SListBox<CmdItem, Widget> {
        CmdList(Coord sz) {
            super(sz, elh);
        }

        protected List<CmdItem> items() {return(new ArrayList<>(cmdHistory.values()));}


        @Override
        public void resize(Coord sz) {
            super.resize(new Coord(NSearchWidget.this.sz.x - UI.scale(6), sz.y));
        }

        protected Widget makeitem(CmdItem item, int idx, Coord sz) {
            return(new ItemWidget<CmdItem>(this, sz, item) {
                {
                    item.resize(new Coord(NSearchWidget.this.sz.x - Utils.imgsz(NStyle.cbtni[0]).x - UI.scale(10), item.sz.y));
                    add(item, new Coord(0, (sz.y - item.sz.y) / 2));
                }

                @Override
                public boolean mousedown(MouseDownEvent ev) {
                    boolean psel = sel == item;
                    super.mousedown(ev);
                    if(!psel) {
                        String value = item.text.text();
                        searchF.settext(value);
                        NUtils.getGameUI().itemsForSearch.install(value);
                    }
                    return(true);
                }
            });
        }
    }
}
