/*
 *  This file is part of the Haven & Hearth game client.
 *  Copyright (C) 2009 Fredrik Tolf <fredrik@dolda2000.com>, and
 *                     Björn Johannessen <johannessen.bjorn@gmail.com>
 *
 *  Redistribution and/or modification of this file is subject to the
 *  terms of the GNU Lesser General Public License, version 3, as
 *  published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  Other parts of this source tree adhere to other copying
 *  rights. Please see the file `COPYING' in the root directory of the
 *  source tree for details.
 *
 *  A copy the GNU Lesser General Public License is distributed along
 *  with the source tree of which this file is a part in the file
 *  `doc/LPGL-3'. If it is missing for any reason, please see the Free
 *  Software Foundation's website at <http://www.fsf.org/>, or write
 *  to the Free Software Foundation, Inc., 59 Temple Place, Suite 330,
 *  Boston, MA 02111-1307 USA
 */

package haven;

import java.util.*;
import java.awt.Color;
import java.awt.event.KeyEvent;
import java.awt.image.WritableRaster;
import haven.render.Location;
import static haven.Inventory.invsq;
import static haven.PType.*;

import nurgling.*;
import nurgling.actions.SortInventory;
import nurgling.i18n.L10n;
import nurgling.widgets.*;

public class GameUI extends ConsoleHost implements Console.Directory, UI.Notice.Handler {
    private static final int blpw = UI.scale(142), brpw = UI.scale(142);
    public final String chrid, genus;
    public final long plid;
    public Widget portrait;
    public MenuGrid menu;
    public MapView map;
    public GobIcon.Settings iconconf;
    public MiniMap mmap;
    public Fightview fv;
    public NFightsess fsess;
    private NDraggableWidget fightBuffsInfoWdg;
    private NDraggableWidget fightActionsWdg;
    final protected List<Widget> meters = new LinkedList<Widget>();
	public Speedget speedget = null;
    private Text lastmsg;
    private double msgtime;
    private Window invwnd;
    public Window equwnd;
    private Window makewnd;
    private MenuSearch srchwnd;
    public Window iconwnd;
    private Coord makewndc = Utils.getprefc("makewndc", new Coord(400, 200));
    public Inventory maininv;
    public CharWnd chrwdg;
    public NMapWnd mapfile;
    private Widget qqview;
    public BuddyWnd buddies;
    public final NZergwnd zerg;
    public NAreasWidget areas;
	public SearchWidget searchWidget;
    public NCookBook cookBook;
	public NStorageItemsWidget storageItemsWidget;
	public EncyclopediaWindow encyclopediaWindow;
	public BlueprintWidget blueprintWidget;
	public nurgling.widgets.NBasePlannerWidget basePlanner;
    public nurgling.widgets.todo.TodoWindow todoWnd;
    public HelpWnd help;
    public OptWnd opts;
    public Collection<DraggedItem> hand = new LinkedList<DraggedItem>();
    public WItem vhand;
    public ChatUI chat;
    public ChatUI.Channel syslog;
	public Cal calendar;
    public Progress prog = null;
    private boolean afk = false;
    public BeltSlot[] belt = new BeltSlot[144];
    public final Map<Integer, String> polowners = new HashMap<Integer, String>();
    public Bufflist buffs;
	public NMiniMapWnd mmapw = null;
    public static abstract class BeltSlot {
	public final int idx;


	public BeltSlot(int idx) {
	    this.idx = idx;
	}

	public abstract void draw(GOut g);
	public abstract void use(MenuGrid.Interaction iact);
    }

    private static final OwnerContext.ClassResolver<ResBeltSlot> beltctxr = new OwnerContext.ClassResolver<ResBeltSlot>()
	.add(GameUI.class, slot -> slot.wdg())
	.add(Glob.class, slot -> slot.wdg().ui.sess.glob)
	.add(Session.class, slot -> slot.wdg().ui.sess);
    public class ResBeltSlot extends BeltSlot implements GSprite.Owner, RandomSource {
	public final ResData rdt;

	public ResBeltSlot(int idx, ResData rdt) {
	    super(idx);
	    this.rdt = rdt;
	}

	private GSprite spr = null;
	public GSprite spr() {
	    GSprite ret = this.spr;
	    if(ret == null)
		ret = this.spr = GSprite.create(this, rdt.res.get(), new MessageBuf(rdt.sdt));
	    return(ret);
	}

	public void draw(GOut g) {
	    try {
		spr().draw(g);
	    } catch(Loading l) {}
	}

	public void use(MenuGrid.Interaction iact) {
	    Object[] args = {idx, iact.btn, iact.modflags};
	    if(iact.mc != null) {
		args = Utils.extend(args, iact.mc.floor(OCache.posres));
		if(iact.click != null)
		    args = Utils.extend(args, iact.click.clickargs());
	    }
	    GameUI.this.wdgmsg("belt", args);
	}

	public Resource getres() {return(rdt.res.get());}
	public Random mkrandoom() {return(new Random(System.identityHashCode(this)));}
	public <T> T context(Class<T> cl) {return(beltctxr.context(cl, this));}
	private GameUI wdg() {return(GameUI.this);}
    }

    public static class PagBeltSlot extends BeltSlot {
	public final MenuGrid.Pagina pag;

	public PagBeltSlot(int idx, MenuGrid.Pagina pag) {
	    super(idx);
	    this.pag = pag;
	}

	public void draw(GOut g) {
	    try {
		MenuGrid.PagButton btn = pag.button();
		btn.draw(g, btn.spr());
	    } catch(Loading l) {
	    }
	}

	public void use(MenuGrid.Interaction iact) {
	    try {
		pag.scm.use(pag.button(), iact, false);
	    } catch(Loading l) {
	    }
	}

	public static MenuGrid.Pagina resolve(MenuGrid scm, Indir<Resource> resid) {
	    Resource res = resid.get();
	    Resource.AButton act = res.layer(Resource.action);
	    /* XXX: This is quite a hack. Is there a better way? */
	    if((act != null) && (act.ad.length == 0))
		return(scm.paginafor(res.indir()));
	    return(scm.paginafor(resid));
	}
    }

    /* XXX: Remove me */
    public BeltSlot mkbeltslot(int idx, ResData rdt) {
	Resource res = rdt.res.get();
	Resource.AButton act = res.layer(Resource.action);
	if(act != null) {
	    if(act.ad.length == 0)
		return(new PagBeltSlot(idx, menu.paginafor(res.indir())));
	    return(new PagBeltSlot(idx, menu.paginafor(rdt.res)));
	}
	return(new ResBeltSlot(idx, rdt));
    }

    public abstract class Belt extends Widget implements DTarget, DropTarget {
	public Belt(Coord sz) {
	    super(sz);
	}

	public void act(int idx, MenuGrid.Interaction iact) {
	    if(belt[idx] != null)
		belt[idx].use(iact);
	}

	public void keyact(int slot) {
	    if(map != null) {
		BeltSlot si = belt[slot];
		Coord mvc = map.rootxlate(ui.mc);
		if(mvc.isect(Coord.z, map.sz)) {
		    map.new Hittest(mvc) {
			    protected void hit(Coord pc, Coord2d mc, ClickData inf) {
				act(slot, new MenuGrid.Interaction(1, ui.modflags(), mc, inf));
			    }

			    protected void nohit(Coord pc) {
				act(slot, new MenuGrid.Interaction(1, ui.modflags()));
			    }
			}.run();
		}
	    }
	}

	public abstract int beltslot(Coord c);

	public boolean mousedown(MouseDownEvent ev) {
	    int slot = beltslot(ev.c);
	    if(slot != -1) {
		if(ev.b == 1)
		    act(slot, new MenuGrid.Interaction(1, ui.modflags()));
		if(ev.b == 3)
		    GameUI.this.wdgmsg("setbelt", slot, null);
		return(true);
	    }
	    return(super.mousedown(ev));
	}

	public boolean drop(Coord c, Coord ul) {
	    int slot = beltslot(c);
	    if(slot != -1) {
		GameUI.this.wdgmsg("setbelt", slot, 0);
		return(true);
	    }
	    return(false);
	}

	public boolean iteminteract(Coord c, Coord ul) {return(false);}

	public boolean dropthing(Coord c, Object thing) {
	    int slot = beltslot(c);
	    if(slot != -1) {
		if(thing instanceof nurgling.craft.RecipeTransfer)
		    thing = ((nurgling.craft.RecipeTransfer)thing).page();
		if(thing instanceof MenuGrid.Pagina) {
		    MenuGrid.Pagina pag = (MenuGrid.Pagina)thing;
		    try {
			if(pag.id instanceof Indir)
			    GameUI.this.wdgmsg("setbelt", slot, "res", pag.res().name);
			else
			    GameUI.this.wdgmsg("setbelt", slot, "pag", pag.id);
		    } catch(Loading l) {
		    }
		    return(true);
		}
	    }
	    return(false);
	}
    }

    @RName("gameui")
    public static class $_ implements Factory {
	public Widget create(UI ui, Object[] args) {
	    String chrid = (String)args[0];
	    long plid = Utils.uiv(args[1]);
	    String genus = "";
	    if(args.length > 2)
		genus = (String)args[2];
	    return(new NGameUI(chrid, plid, genus, (NUI)ui));
	}
    }
	NResizableWidget chatwdg;
    private final Coord minimapc;
    private final Coord menugridc;
    public GameUI(String chrid, long plid, String genus, NUI nui) {
	this.chrid = chrid;
	this.plid = plid;
	this.genus = genus;
	if(nui.sessInfo!=null)
	    nui.sessInfo.characterInfo = add(new NCharacterInfo(chrid, nui, genus));
	setcanfocus(true);
	setfocusctl(true);

	chat = new nurgling.NChatUI();
	chatwdg = new NResizableWidget(chat,"ChatUI",new Coord(918,175));
	add(chatwdg);
	add(new MapMenu(), 0, 0);
	minimapc = new Coord(UI.scale(4), UI.scale(34));
	Tex rbtnbg = Resource.loadtex("gfx/hud/csearch-bg");
	Img brframe = add(new Img(Resource.loadtex("gfx/hud/brframe")), rbtnbg.sz().x - UI.scale(22), 0);
	brframe.hide();
	menugridc = brframe.c.add(UI.scale(20), UI.scale(34));
	Img rbtnimg =add(new Img(rbtnbg), 0, sz.y - rbtnbg.sz().y);
	rbtnimg.hide();
	add(new NDraggableWidget(new MainMenu(), "mainmenu", UI.scale(270,109)));
	menubuttons(rbtnimg);
	Avaview ava = new Avaview(Avaview.dasz, plid, "avacam");
	Frame portraitFrame = new Frame(ava.sz, true) {
	    public void drawframe(GOut g) {
		if(nurgling.styles.UITheme.on()) {
		    // New UI: a flat accent line hugging the avatar instead of the ornate inset frame.
		    Coord inset = UI.scale(1, 1);
		    nurgling.styles.UITheme.panel(g, ava.c.add(box.btloff()).sub(inset), ava.sz.add(inset.mul(2)), null, nurgling.styles.UITheme.ACCENT);
		} else {
		    super.drawframe(g);
		}
	    }
	};
	portraitFrame.add(ava, 0, 0);
	portrait = add(new NDraggableWidget(portraitFrame,"portrait", UI.scale(120, 108)));
	add(new NDraggableWidget(buffs = new Bufflist(),"bufflist",Coord.z));
	add(new NDraggableWidget(calendar = new Cal(),"Calendar",UI.scale(240,90)));
	syslog = chat.add(new ChatUI.Log("System"));
	opts = add(new OptWnd());
	opts.hide();
	zerg = add(new NZergwnd(), Utils.getprefc("wndc-zerg", UI.scale(new Coord(187, 50))));
	zerg.hide();
    }

    private void initHeavyWidgets() {
	// Heavy custom widgets - created in attached() to avoid multiple initialization
	add(areas = new NAreasWidget(),new Coord(sz.x/2 - NGUIInfo.xs/2,sz.y/5 ));
	areas.hide();
	add(cookBook = new NCookBook(),new Coord(sz.x/2 - NGUIInfo.xs/2,sz.y/5 ));
	cookBook.hide();
	add(storageItemsWidget = new NStorageItemsWidget(),new Coord(sz.x/2 - NGUIInfo.xs/2,sz.y/5 ));
	storageItemsWidget.hide();
	add(encyclopediaWindow = new EncyclopediaWindow(),new Coord(sz.x/2 - 400,sz.y/2 - 300 ));
	encyclopediaWindow.hide();
	add(blueprintWidget = new BlueprintWidget(), new Coord(sz.x/2 - NGUIInfo.xs/2,sz.y/5 ));
	blueprintWidget.hide();
	add(basePlanner = new nurgling.widgets.NBasePlannerWidget(), new Coord(sz.x/2 - NGUIInfo.xs/2, sz.y/5));
	basePlanner.hide();
    }

    protected void attached() {
	iconconf = loadiconconf();
	super.attached();
	initHeavyWidgets();
    }

    public static final KeyBinding kb_srch = KeyBinding.get("scm-srch", KeyMatch.forchar('Z', KeyMatch.C));
    private void menubuttons(Widget bg) {
	add(new MenuButton("csearch", kb_srch, "Search actions...") {
		public void click() {
		    if(srchwnd == null)
			return;
		    if(srchwnd.visible() && !srchwnd.hasfocus)
			this.setfocus(srchwnd);
		    else
			togglewnd(srchwnd);
		    if(srchwnd.visible())
			srchwnd.focussbox();
		}
	    }, bg.c);
    }

    protected void added() {
	resize(parent.sz);
	ui.cons.out = new java.io.PrintWriter(new java.io.Writer() {
		StringBuilder buf = new StringBuilder();

		public void write(char[] src, int off, int len) {
		    List<String> lines = new ArrayList<String>();
		    synchronized(this) {
			buf.append(src, off, len);
			int p;
			while((p = buf.indexOf("\n")) >= 0) {
			    String ln = buf.substring(0, p).replace("\t", "        ");
			    lines.add(ln);
			    buf.delete(0, p + 1);
			}
		    }
		    for(String ln : lines) {
			syslog.append(ln, Color.WHITE);
		    }
		}

		public void close() {}
		public void flush() {}
	    });
	Debug.log = ui.cons.out;
	opts.c = sz.sub(opts.sz).div(2);
    }

    public void dispose() {
	savewndpos();
	Debug.log = new java.io.PrintWriter(System.err);
	ui.cons.clearout();
	super.dispose();
    }

    public static class Hidewnd extends Window {
	public Hidewnd(Coord sz, String cap, boolean lg) {
	    super(sz, cap, lg);
	}

	public Hidewnd(Coord sz, String cap) {
	    super(sz, cap);
	}

	public void reqclose() {
	    hide();
	}
    }

    public static class Zergwnd extends Hidewnd {
	public final Tabs tabs = new Tabs(Coord.z, Coord.z, this);
	public final TButton kin;
	public final Collection<PTab<Category>> types = new ArrayList<>();

	public static class Category extends Widget {
	    public final String id;
	    public final List<Polity> pols = new ArrayList<>();
	    public final Widget cap;
	    public Widget sel = null;
	    private Coord polc = Coord.z;

	    public Category(String id, String name) {
		this.id = id;
		cap = add(new Img(CharWnd.catf.render(name).tex()));
	    }

	    public class Selector extends SDropBox<Polity, Widget> {
		public Selector() {
		    super(BuddyWnd.width, UI.scale(75), Polity.nmf.height());
		    for(Widget ch : Category.this.children()) {
			if((ch instanceof Polity) && ch.visible()) {
			    super.change((Polity)ch);
			    break;
			}
		    }
		}

		protected List<Polity> items() {return(pols);}
		protected Widget makeitem(Polity pol, int idx, Coord sz) {
		    return(TextItem.of(sz, Polity.nmf, () -> pol.name));
		}

		public void change(Polity pol) {
		    super.change(pol);
		    select(pol);
		}
	    }

	    private void updsel() {
		if(sel != null)
		    sel.destroy();
		if(pols.isEmpty()) {
		    sel = null;
		} else if(pols.size() == 1) {
		    sel = new Label(pols.get(0).name, Polity.nmf);
		} else {
		    sel = new Selector();
		}
		Coord c = cap.pos("bl").adds(0, 2);
		if(sel != null)
		    c = add(sel, c).pos("bl").adds(0, 5);
		if(!Utils.eq(c, polc)) {
		    polc = c;
		    for(Polity pol : pols)
			pol.move(polc);
		    pack();
		}
	    }

	    public void select(Polity sel) {
		for(Polity pol : pols)
		    pol.show(pol == sel);
		pack();
	    }

	    public void cresize(Widget ch) {
		pack();
	    }

	    public void addpol(Polity p) {
		pols.add(add(p));
		if(sel != null)
		    p.move(polc);
		select(p);
		updsel();
	    }

	    public void cdestroy(Widget w) {
		if(pols.contains(w)) {
		    pols.remove(w);
		    updsel();
		    if(pols.isEmpty()) {
			destroy();
		    } else {
			if(w.visible) {
			    if(pols.size() > 1)
				((Selector)sel).change(pols.get(0));
			    else
				pols.get(0).show(true);
			}
		    }
		}
	    }
	}

	class PTab<W extends Widget> extends Tabs.Tab {
	    public final W main;
	    public final TButton tb;

	    public PTab(W main, TButton tb) {
		tabs.super();
		this.main = main;
		this.tb = tb;
	    }

	    public void cdestroy(Widget w) {
		if(w == main) {
		    destroy();
		    tb.destroy();
		    Zergwnd.this.types.remove(this);
		    repack();
		    if(tabs.curtab == this) {
			tabs.showtab(kin.tab);
			repack();
		    }
		}
	    }

	    public void cresize(Widget ch) {
		repack();
	    }
	}

	class TButton extends IButton {
	    public final Resource.Image upimg;
	    public PTab tab = null;

	    TButton(String nm) {
		super("gfx/hud/buttons/" + nm, "u", "d", null);
		upimg = Resource.loadrimg("gfx/hud/buttons/" + nm + "u");
		Resource.Tooltip tt = upimg.getres().layer(Resource.tooltip);
		if(tt != null)
		    settip(tt.t);
	    }

	    public void click() {
		if(tab != null) {
		    tabs.showtab(tab);
		    repack();
		}
	    }

	    protected void depress() {
		ui.sfx(Button.clbtdown.stream());
	    }

	    protected void unpress() {
		ui.sfx(Button.clbtup.stream());
	    }
	}

	Zergwnd() {
	    super(Coord.z, "Kith & Kin", true);
	    kin = add(new TButton("kin"));
	    kin.tooltip = Text.render("Kin");
	}

	private void repack() {
	    tabs.indpack();
	    kin.move(Coord.of(0, tabs.curtab.contentsz().y + UI.scale(20)));
	    List<TButton> pbtns = new ArrayList<>();
	    for(Widget ch : children()) {
		if((ch instanceof TButton) && (ch != kin))
		    pbtns.add((TButton)ch);
	    }
	    pbtns.sort((a, b) -> a.upimg.z - b.upimg.z);
	    Widget lf = kin, prev = lf;
	    int x = 1;
	    for(TButton pbtn : pbtns) {
		if(x < 3) {
		    pbtn.move(prev.pos("ur").adds(10, 0));
		    prev = pbtn;
		    x++;
		} else {
		    pbtn.move(lf.pos("bl").adds(0, 10));
		    lf = prev = pbtn;
		    x = 0;
		}
	    }
	    this.pack();
	}

	public <W extends Widget> PTab<W> ntab(W ch, TButton tb) {
	    PTab<W> tab = add(new PTab<>(ch, tb), tabs.c);
	    tab.add(ch, Coord.z);
	    tb.tab = tab;
	    repack();
	    return(tab);
	}

	private PTab<Category> getptab(String name) {
	    PTab<Category> tab = null;
	    for(PTab<Category> cur : types) {
		if(Utils.eq(cur.main.id, name)) {
		    tab = cur;
		    break;
		}
	    }
	    if(tab == null) {
		TButton tb = add(new TButton(name));
		tab = ntab(new Category(name, tb.upimg.getres().flayer(Resource.tooltip).t), tb);
		types.add(tab);
	    }
	    return(tab);
	}

	public void addpol(Polity p) {
	    getptab(p.type()).main.addpol(p);
	}
    }

    static class DraggedItem {
	final GItem item;
	final Coord dc;

	DraggedItem(GItem item, Coord dc) {
	    this.item = item; this.dc = dc;
	}
    }

    private void updhand() {
	if((hand.isEmpty() && (vhand != null)) || ((vhand != null) && !hand.contains(vhand.item))) {
	    ui.destroy(vhand);
	    vhand = null;
	}
	if(!hand.isEmpty() && (vhand == null)) {
	    DraggedItem fi = hand.iterator().next();
	    vhand = add(new ItemDrag(fi.dc, fi.item));
	}
    }

    private String mapfilename() {
	StringBuilder buf = new StringBuilder();
	buf.append(genus);
	String chrid = Utils.getpref("mapfile/" + this.chrid, "");
	if(!chrid.equals("")) {
	    if(buf.length() > 0) buf.append('/');
	    buf.append(chrid);
	}
	return(buf.toString());
    }

    public Coord optplacement(Widget child, Coord org) {
	Set<Window> closed = new HashSet<>();
	Set<Coord> open = new HashSet<>();
	open.add(org);
	Coord opt = null;
	double optscore = Double.NEGATIVE_INFINITY;
	Coord plc = null;
	{
	    Gob pl = map.player();
	    if(pl != null) {
		Coord3f raw = pl.placed.getc();
		if(raw != null)
		    plc = map.screenxf(raw).round2();
	    }
	}
	Area parea = Area.sized(Coord.z, sz);
	while(!open.isEmpty()) {
	    Coord cur = Utils.take(open);
	    double score = 0;
	    Area tarea = Area.sized(cur, child.sz);
	    if(parea.isects(tarea)) {
		double outside = 1.0 - (((double)parea.overlap(tarea).area()) / ((double)tarea.area()));
		if((outside > 0.75) && !cur.equals(org))
		    continue;
		score -= Math.pow(outside, 2) * 100;
	    } else {
		if(!cur.equals(org))
		    continue;
		score -= 100;
	    }
	    {
		boolean any = false;
		for(Widget wdg = this.child; wdg != null; wdg = wdg.next) {
		    if(!(wdg instanceof Window))
			continue;
		    Window wnd = (Window)wdg;
		    if(!wnd.visible())
			continue;
		    Area warea = wnd.parentarea(this);
		    if(warea.isects(tarea)) {
			any = true;
			score -= ((double)warea.overlap(tarea).area()) / ((double)tarea.area());
			if(!closed.contains(wnd)) {
			    open.add(new Coord(wnd.c.x - child.sz.x, cur.y));
			    open.add(new Coord(cur.x, wnd.c.y - child.sz.y));
			    open.add(new Coord(wnd.c.x + wnd.sz.x, cur.y));
			    open.add(new Coord(cur.x, wnd.c.y + wnd.sz.y));
			    closed.add(wnd);
			}
		    }
		}
		if(!any)
		    score += 10;
	    }
	    if(plc != null) {
		if(tarea.contains(plc))
		    score -= 100;
		else
		    score -= (1 - Math.pow(tarea.closest(plc).dist(plc) / sz.dist(Coord.z), 0.5)) * 1.5;
	    }
	    score -= (cur.dist(org) / sz.dist(Coord.z)) * 0.75;
	    if(score > optscore) {
		optscore = score;
		opt = cur;
	    }
	}
	return(opt);
    }

    private void savewndpos() {
	if(invwnd != null)
	    Utils.setprefc("wndc-inv", invwnd.c);
	if(equwnd != null)
	    Utils.setprefc("wndc-equ", equwnd.c);
	if(chrwdg != null)
	    Utils.setprefc("wndc-chr", chrwdg.c);
	if(zerg != null)
	    Utils.setprefc("wndc-zerg", zerg.c);
	if(mapfile != null) {
	    /* nurgling: its place in this window, also while it is popped out. */
	    Utils.setprefc("wndc-map", mapfile.dockedc());
	    Utils.setprefc("wndsz-map", mapfile.dockedcsz());
	}
    }

    private final BMap<String, Window> wndids = new HashBMap<String, Window>();

    public void addchild(Widget child, Object... args) {
	String place = ((String)args[0]).intern();
	if(place == "mapview") {
	    child.resize(sz);
	    map = add((MapView)child, Coord.z);
	    map.lower();
	    placemap();
	    if(mmap != null)
		ui.destroy(mmap);
	    if(mapfile != null) {
		ui.destroy(mapfile);
		mapfile = null;
	    }
	    ResCache mapstore = ResCache.global;
	    if(MapFile.mapbase.get() != null)
		mapstore = HashDirCache.get(MapFile.mapbase.get());
	    if(mapstore != null) {
		MapFile file;
		try {
		    file = MapFile.load(mapstore, mapfilename());
			if((Boolean) NConfig.get(NConfig.Key.autoMapper)) {
				NUtils.getUI().core.mappingClient.requestor.processMap(file, mapv4.Requestor::uploadable);
			}
		} catch(java.io.IOException e) {
		    /* XXX: Not quite sure what to do here. It's
		     * certainly not obvious that overwriting the
		     * existing mapfile with a new one is better. */
		    throw(new RuntimeException("failed to load mapfile", e));
		}
		add(new NResizableWidget((mmapw = new NMiniMapWnd("MiniMap", (NMapView) map, file)), "minimap", new Coord(250, 250)));
		mmap = mmapw.miniMap;
		mmap.lower();
		mapfile = new NMapWnd(file, map, Utils.getprefc("wndsz-map", UI.scale(new Coord(700, 500))), "Map");
		mapfile.reqclose(() -> {
		    Utils.setprefb("wndvis-map", false);
		    mapfile.hide();
		});
		mapfile.show(Utils.getprefb("wndvis-map", false));
		add(mapfile, Utils.getprefc("wndc-map", new Coord(50, 50)));
	    }
	} else if(place == "menu") {
	    NMenuGridWdg mwdg = new NMenuGridWdg();
		menu = mwdg.setMenuGrid((MenuGrid)child);
		add(new NDraggableWidget(mwdg,"menugrid",new Coord(mwdg.sz).add(NDraggableWidget.delta)));
	    MenuSearch.Main srch = new MenuSearch.Main(menu);
	    srch.posmem("srch");
	    fitwdg(srchwnd = GameUI.this.add(srch, srch.restorepos(UI.scale(200, 200))));
	    srchwnd.reqclose(srchwnd::hide).hide();
	} else if(place == "fight") {
	   add(new NDraggableWidget( fv = (Fightview)child,"Fightview",UI.scale(230,380)));
	} else if(place == "fsess") {
	    NFightsess fsess = (NFightsess)child;
	    this.fsess = fsess;
	    add(fsess);
	    // Destroy old widgets if they exist to ensure only one instance
	    if(fightBuffsInfoWdg != null) {
	        fightBuffsInfoWdg.destroy();
	        fightBuffsInfoWdg = null;
	    }
	    if(fightActionsWdg != null) {
	        fightActionsWdg.destroy();
	        fightActionsWdg = null;
	    }
	    fightBuffsInfoWdg = add(new NDraggableWidget(fsess.buffsAndInfo, "FightBuffsInfo", fsess.buffsAndInfo.sz.add(NDraggableWidget.delta)));
	    fightActionsWdg = add(new NDraggableWidget(fsess.actionsWidget, "FightActions", fsess.actionsWidget.sz.add(NDraggableWidget.delta)));
	} else if(place == "inv") {
	    invwnd = new Hidewnd(Coord.z, L10n.get("inventory.window_title")) {
		    public void cresize(Widget ch) {
			pack();
		    }

			@Override
			public boolean keydown(KeyDownEvent ev) {
				if(ev.code == KeyEvent.VK_TAB)
				{
						return false;
				}
				else {
					return super.keydown(ev);
				}
			}

			@Override
			public void hide() {
				super.hide();
				if(maininv instanceof nurgling.NInventory)
					((nurgling.NInventory)maininv).wipeSearch();
			}
		};
	    invwnd.add(maininv = (Inventory)child, Coord.z);
	    invwnd.pack();
	    invwnd.hide();
	    add(invwnd, Utils.getprefc("wndc-inv", new Coord(100, 100)));
	} else if(place == "equ") {
	    equwnd = new Hidewnd(Coord.z, L10n.get("equipment.window_title"));
	    equwnd.add(child, Coord.z);
	    equwnd.pack();
	    equwnd.hide();
	    add(equwnd, Utils.getprefc("wndc-equ", new Coord(400, 10)));
	} else if(place == "hand") {
	    GItem g = add((GItem)child);
	    Coord lc = (Coord)args[1];
	    hand.add(new DraggedItem(g, lc));
	    updhand();
	} else if(place == "chr") {
	    chrwdg = add((CharWnd)child, Utils.getprefc("wndc-chr", new Coord(300, 50)));
	    chrwdg.reqclose(chrwdg::hide).hide();
	} else if(place == "craft") {
	    String cap = "";
	    Widget mkwdg = child;
	    if(mkwdg instanceof Makewindow)
		cap = ((Makewindow)mkwdg).rcpnm;
	    if(cap.equals(""))
		cap = "Crafting";
	    makewnd = new Window(Coord.z, cap, true) {
		    public void wdgmsg(Widget sender, String msg, Object... args) {
			if((sender == this) && msg.equals("close")) {
			    mkwdg.wdgmsg("close");
			    return;
			}
			super.wdgmsg(sender, msg, args);
		    }
		    public void cdestroy(Widget w) {
			if(w == mkwdg) {
			    ui.destroy(this);
			    makewnd = null;
			}
		    }
		    public void destroy() {
			Utils.setprefc("makewndc", makewndc = this.c);
			super.destroy();
		    }
		};
	    makewnd.add(mkwdg, Coord.z);
	    makewnd.pack();
	    fitwdg(add(makewnd, makewndc));
	} else if(place == "buddy") {
	    zerg.ntab(buddies = (BuddyWnd)child, zerg.kin);
	} else if(place == "pol") {
	    zerg.addpol((Polity)child);
	} else if(place == "chat") {
	    chat.addchild(child);
	} else if(place == "party") {
	    add(new NDraggableWidget(child,"party",child.sz.add(NDraggableWidget.delta)), portrait.pos("bl").adds(0, 10));
	} else if(place == "meter") {
		if(child instanceof IMeter)
	    	add(new NDraggableWidget(child, "meter" + ((IMeter)child).name,IMeter.fsz));
		else if(child instanceof Speedget) {
			speedget = (Speedget)child;
			add(new NDraggableWidget(child, "speedmeter", IMeter.ssz));
		}
	    meters.add(child);
	} else if(place == "buff") {
	    buffs.addchild(child);
	} else if(place == "qq") {
	    if(qqview != null)
		qqview.reqdestroy();
	    final Widget cref = qqview = child;
	} else if(place == "misc") {
	    Coord c;
	    int a = 1;
	    if(args[a] instanceof Coord) {
		c = (Coord)args[a++];
	    } else if(args[a] instanceof Coord2d) {
		c = ((Coord2d)args[a++]).mul(new Coord2d(this.sz.sub(child.sz))).round();
		c = optplacement(child, c);
	    } else if(args[a] instanceof String) {
		c = relpos((String)args[a++], child, (args.length > a) ? ((Object[])args[a++]) : new Object[] {}, 0);
	    } else {
		throw(new UI.UIException("Illegal gameui child", place, args));
	    }
	    while(a < args.length) {
		Object opt = args[a++];
		if(opt instanceof Object[]) {
		    Object[] opta = (Object[])opt;
		    switch((String)opta[0]) {
		    case "id":
			String wndid = (String)opta[1];
			if(child instanceof Window) {
			    c = Utils.getprefc(String.format("wndc-misc/%s", (String)opta[1]), c);
			    if(!wndids.containsKey(wndid)) {
				c = fitwdg(child, c);
				wndids.put(wndid, (Window)child);
			    } else {
				c = optplacement(child, c);
			    }
			}
			break;
		    case "obj":
			if(child instanceof Window) {
			    ((Window)child).settrans(new GobTrans(map, Utils.uiv(opta[1])));
			}
			break;
		    }
		}
	    }
	    add(child, c);
	} else if(place == "abt") {
	    add(child, Coord.z);
	} else {
	    throw(new UI.UIException("Illegal gameui child", place, args));
	}
    }

    public static class GobTrans implements Window.Transition<GobTrans.Anim, GobTrans.Anim> {
	public static final double time = 0.1;
	public final MapView map;
	public final long gobid;

	public GobTrans(MapView map, long gobid) {
	    this.map = map;
	    this.gobid = gobid;
	}

	private Coord oc() {
	    Gob gob = map.ui.sess.glob.oc.getgob(gobid);
	    if(gob == null)
		return(null);
	    Location.Chain loc = Utils.el(gob.getloc());
	    if(loc == null)
		return(null);
	    return(map.screenxf(loc.fin(Matrix4f.id).mul4(Coord3f.o).invy()).round2());
	}

	public class Anim extends Window.NormAnim {
	    public final Window wnd;
	    private Coord oc;

	    public Anim(Window wnd, boolean hide, Anim from) {
		super(time, from, hide);
		this.wnd = wnd;
		this.oc = wnd.c.add(wnd.sz.div(2));
	    }

	    public void draw(GOut g, Tex tex) {
		GOut pg = g.reclipl(wnd.c.inv(), wnd.parent.sz);
		Coord cur = oc();
		if(cur != null)
		    this.oc = cur;
		Coord sz = tex.sz();
		double na = Utils.smoothstep(this.na);
		pg.chcolor(255, 255, 255, (int)(na * 255));
		double fac = 1.0 - na;
		Coord c = this.oc.sub(sz.div(2)).mul(1.0 - na).add(wnd.c.mul(na));
		pg.image(tex, c.add((int)(sz.x * fac * 0.5), (int)(sz.y * fac * 0.5)),
			 Coord.of((int)(sz.x * (1.0 - fac)), (int)(sz.y * (1.0 - fac))));
	    }
	}

	public Anim show(Window wnd, Anim hide) {return(new Anim(wnd, false, hide));}
	public Anim hide(Window wnd, Anim show) {return(new Anim(wnd, true,  show));}
    }

    public void cdestroy(Widget w) {
	if(w instanceof Window) {
	    String wndid = wndids.reverse().get((Window)w);
	    if(wndid != null) {
		wndids.remove(wndid);
		Utils.setprefc(String.format("wndc-misc/%s", wndid), w.c);
	    }
	}
	if(w instanceof GItem) {
	    for(Iterator<DraggedItem> i = hand.iterator(); i.hasNext();) {
		DraggedItem di = i.next();
		if(di.item == w) {
		    i.remove();
		    updhand();
		}
	    }
	} else if(w == chrwdg) {
	    chrwdg = null;
	}
	meters.remove(w);
    }

    public static class Progress extends Widget {
	private static final Resource.Anim progt = Resource.local().loadwait("gfx/hud/prog").layer(Resource.animc);
	/* New UI: a ring with the percentage inside and the time left in a caption below. */
	private static final int RING = UI.scale(48), RINGW = UI.scale(5), GAP = UI.scale(3);
	public static final Coord flatsz = Coord.of(UI.scale(76), RING + GAP + UI.scale(16));
	private static final Text.Foundry pctf = new Text.Foundry(Text.sans.deriveFont(java.awt.Font.BOLD), 12, nurgling.styles.UITheme.TEXT).aa(true);
	private static final Text.Foundry etaf = new Text.Foundry(Text.sans, 11, nurgling.styles.UITheme.MUTED).aa(true);
	public double prog;
	private TexI curi;
	private final boolean flat = nurgling.styles.UITheme.on();
	private final nurgling.tools.ProgressRate rate = new nurgling.tools.ProgressRate();
	/* Rendered when their value changes, not every frame. */
	private Text label, pct, eta;
	private int pctv = -1;
	private String etav;

	public Progress(double prog) {
	    super(nurgling.styles.UITheme.on() ? flatsz : progt.f[0][0].ssz);
	    set(prog);
	}

	public void set(double prog) {
	    int fr = Utils.clip((int)Math.floor(prog * progt.f.length), 0, progt.f.length - 2);
	    int bf = Utils.clip((int)(((prog * progt.f.length) - fr) * 255), 0, 255);
	    WritableRaster buf = PUtils.imgraster(progt.f[fr][0].ssz);
	    PUtils.blit(buf, progt.f[fr][0].scaled().getRaster(), Coord.z);
	    PUtils.blendblit(buf, progt.f[fr + 1][0].scaled().getRaster(), Coord.z, bf);
	    if(this.curi != null)
		this.curi.dispose();
	    this.curi = new TexI(PUtils.rasterimg(buf));

	    double d = Math.abs(prog - this.prog);
	    int dec = Math.max(0, (int)Math.round(-Math.log10(d)) - 2);
	    this.tooltip = String.format("%." + dec + "f%%", prog * 100);
	    this.prog = prog;
	    rate.add(Utils.rtime(), prog);
	    if(!flat) {
		if(label != null)
		    label.dispose();
		label = NStyle.openings.render(String.format("%.0f %%", prog * 100));
	    }
	}

	public void draw(GOut g) {
	    if(flat) {
		drawring(g);
		return;
	    }
	    g.image(curi, Coord.z);
	    Tex t = label.tex();
	    g.aimage(t, new Coord(curi.sz.x / 2 - t.sz().x / 2, 0), 0, 0);
	}

	private void drawring(GOut g) {
	    double now = Utils.rtime();
	    double p = Utils.clip(rate.shown(now), 0.0, 1.0);
	    int r = RING / 2;
	    Coord c = Coord.of(sz.x / 2, r);
	    g.chcolor(nurgling.styles.UITheme.INPUT);
	    g.fellipse(c, Coord.of(r, r));
	    if(p > 0) {
		// Clockwise from the top.
		g.chcolor(nurgling.styles.UITheme.ACCENT);
		g.fellipse(c, Coord.of(r, r), (Math.PI / 2) - (2 * Math.PI * p), Math.PI / 2);
	    }
	    g.chcolor(nurgling.styles.UITheme.PANEL);
	    g.fellipse(c, Coord.of(r - RINGW, r - RINGW));
	    g.chcolor();
	    int v = (int)Math.floor(p * 100);
	    if(v != pctv) {
		if(pct != null)
		    pct.dispose();
		pct = pctf.render(v + "%");
		pctv = v;
	    }
	    g.aimage(pct.tex(), c, 0.5, 0.5);
	    double left = rate.left(now);
	    String e = (left < 0) ? null : nurgling.tools.ProgressRate.format(left);
	    if(!Utils.eq(e, etav)) {
		if(eta != null)
		    eta.dispose();
		eta = (e == null) ? null : etaf.render(e);
		etav = e;
	    }
	    if(eta != null) {
		Coord es = eta.sz().add(UI.scale(12), UI.scale(2));
		Coord eu = Coord.of((sz.x - es.x) / 2, RING + GAP);
		nurgling.styles.UITheme.panel(g, eu, es, nurgling.styles.UITheme.PANEL, nurgling.styles.UITheme.LINE);
		g.aimage(eta.tex(), eu.add(es.div(2)), 0.5, 0.5);
	    }
	}

	public boolean checkhit(Coord c) {
	    if(flat)
		return(c.isect(Coord.z, sz));
	    return(Utils.checkhit(curi.back, c, 10));
	}

	public void dispose() {
	    for(Text t : new Text[] {label, pct, eta})
		if(t != null)
		    t.dispose();
	    if(curi != null)
		curi.dispose();
	    super.dispose();
	}
    }

	public static final Tex cells = Resource.loadtex("nurgling/hud/cell");

    public void draw(GOut g) {
	Widget next;
	boolean mapViewReady = false;
	for(Widget wdg = child; wdg != null; wdg = next) {
		next = wdg.next;
		if(wdg instanceof MapView)
		{
			mapViewReady = true;
		}
		/* nurgling: a detached widget (the pop-out map) is drawn in its own window. */
		if(!wdg.visible || wdg.detached)
			continue;
		Coord cc = xlate(wdg.c, true);
		GOut g2 = g.reclip(cc, wdg.sz);
		wdg.draw(g2);
		if(mapViewReady)
		{
			if(ui.core.mode== NCore.Mode.DRAG && ui.core.enablegrid && nurgling.styles.UITheme.on())
			{
				nurgling.styles.DragGrid.draw(g, sz);
			}
			else if(ui.core.mode== NCore.Mode.DRAG && ui.core.enablegrid)
			{
				// Calculate center of screen
				int centerX = sz.x / 2;
				int centerY = sz.y / 2;
				
				// Calculate offset so that center of screen becomes coordinate origin
				// For center textures, this will be their corner
				int cellSizeX = cells.sz().x;
				int cellSizeY = cells.sz().y;
				
				// Calculate starting position so grid aligns with center
				int startX = centerX % cellSizeX;
				int startY = centerY % cellSizeY;
				
				// Draw grid with adjusted positioning
				for (int x = -cellSizeX + startX; x < sz.x; x += cellSizeX)
				{
					for (int y = -cellSizeY + startY; y < sz.y; y += cellSizeY)
					{
						if(x >= 0 && y >= 0)
						{
							g.image(cells, new Coord(x, y));
						}
					}
				}
				
				// Draw center crosshair lines (red)
				g.chcolor(255, 0, 0, 255);
				// Vertical center line
				g.line(new Coord(centerX, 0), new Coord(centerX, sz.y), 2.0);
				// Horizontal center line
				g.line(new Coord(0, centerY), new Coord(sz.x, centerY), 2.0);
				g.chcolor();
			}
			mapViewReady = false;
		}
	}


	int by = sz.y;
	if(chat.visible())
	    by = Math.min(by, chat.c.y);
	if(cmdline != null) {
	    drawcmd(g, new Coord(blpw + UI.scale(10), by -= UI.scale(20)));
	} else if(lastmsg != null) {
	    if((Utils.rtime() - msgtime) > 3.0) {
		lastmsg = null;
	    } else {
		g.chcolor(0, 0, 0, 192);
		Coord pos = chatwdg.c.sub(UI.scale(-20,lastmsg.tex().sz().y + 5));
		g.frect(new Coord(pos.x + UI.scale(8), pos.y), lastmsg.sz().add(UI.scale(4), UI.scale(4)));
		g.chcolor();
		g.image(lastmsg.tex(), new Coord(pos.x + UI.scale(10), pos.y));
	    }
	}
    }

    private String iconconfname() {
	StringBuilder buf = new StringBuilder();
	buf.append("data/mm-icons-2");
	if(genus != null)
	    buf.append("/" + genus);
	if(ui.sess != null)
	    buf.append("/" + ui.sess.user.prsname());
	return(buf.toString());
    }

    private GobIcon.Settings loadiconconf() {
	String nm = iconconfname();
	GobIcon.Settings ret = null;
	try {
	    ret = GobIcon.Settings.load(ui, nm);
	} catch(Exception e) {
	    new Warning(e, "could not load icon-conf").issue();
	}
	if(ret == null)
	    ret = new GobIcon.Settings(ui, nm);
	nurgling.conf.NGlobalIconSettings.apply(ret);
	return(ret);
    }

    public class CornerMap extends MiniMap implements Console.Directory {
	public CornerMap(Coord sz, MapFile file) {
	    super(sz, file);
	    follow(new MapLocator(map));
	}

	public boolean dragp(int button) {
	    return(false);
	}

	public boolean clickmarker(DisplayMarker mark, Location loc, int button, boolean press) {
	    if(mark.m instanceof MapFile.SMarker) {
		Gob gob = MarkerID.find(ui.sess.glob.oc, (MapFile.SMarker)mark.m);
		if(gob != null)
		    mvclick(map, null, loc, gob, button);
	    }
	    return(false);
	}

	public boolean clickicon(DisplayIcon icon, Location loc, int button, boolean press) {
	    if(press) {
		mvclick(map, null, loc, icon.gob, button);
		return(true);
	    }
	    return(false);
	}

	public boolean clickloc(Location loc, int button, boolean press) {
	    if(press) {
		mvclick(map, null, loc, null, button);
		return(true);
	    }
	    return(false);
	}

	public void draw(GOut g) {
		// TODO подложка для карты
	    //g.image(bg, Coord.z, UI.scale(bg.sz()));
	    super.draw(g);
	}

	protected boolean allowzoomout() {
	    /* XXX? The corner-map has the property that its size
	     * makes it so that the one center grid will very commonly
	     * touch at least one border, making indefinite zoom-out
	     * possible. That will likely cause more problems than
	     * it's worth given the resulting workload in generating
	     * zoomgrids for very high zoom levels, especially when
	     * done by mistake, so lock to an arbitrary five levels of
	     * zoom, at least for now. */
	    if(zoomlevel >= 5)
		return(false);
	    return(super.allowzoomout());
	}
	private Map<String, Console.Command> cmdmap = new TreeMap<String, Console.Command>();
	{
	    cmdmap.put("rmseg", (cons, args) -> {
		MiniMap.Location loc = curloc;
		if(loc != null) {
		    try(Locked lk = new Locked(file.lock.writeLock())) {
			file.segments.remove(loc.seg.id);
		    }
		}
	    });
	}
	public Map<String, Console.Command> findcmds() {
	    return(cmdmap);
	}
    }

    private Coord lastsavegrid = null;
    private int lastsaveseq = -1;
    private void mapfiletick() {
	MapView map = this.map;
	MiniMap mmap = this.mmap;
	if((map == null) || (mmap == null))
	    return;
	Gob pl = ui.sess.glob.oc.getgob(map.plgob);
	Coord gc;
	if(pl == null)
	    gc = map.cc.floor(MCache.tilesz).div(MCache.cmaps);
	else
	    gc = pl.rc.floor(MCache.tilesz).div(MCache.cmaps);
	try {
	    MCache.Grid grid = ui.sess.glob.map.getgrid(gc);
	    if((grid != null) && (!Utils.eq(gc, lastsavegrid) || (lastsaveseq != grid.seq))) {
		mmap.file.update(ui.sess.glob.map, gc);
		lastsavegrid = gc;
		lastsaveseq = grid.seq;
	    }
	} catch(Loading l) {
	}
    }

    private double lastwndsave = 0;
    public void tick(double dt) {
	super.tick(dt);
	double now = Utils.rtime();
	if(now - lastwndsave > 60) {
	    savewndpos();
	    lastwndsave = now;
	}
	double idle = now - ui.lastevent;
	if(!afk && (idle > 300)) {
	    afk = true;
	    wdgmsg("afk");
	} else if(afk && (idle <= 300)) {
	    afk = false;
	}
	mapfiletick();
    }

    public void uimsg(String msg, Object... args) {
	if(msg == "err") {
	    String err = (String)args[0];
	    ui.error(err);
	} else if(msg == "msg") {
	    String text = (String)args[0];
	    ui.msg(text);
	} else if(msg == "prog") {
	    if(args.length > 0) {
		double p = Utils.dv(args[0]) / 100.0;
		if(prog == null) {
		    Widget slot = progslot();
		    if(slot != null)
			prog = slot.add(new Progress(p), nurgling.widgets.NDraggableWidget.off);
		    else
			prog = adda(new Progress(p), 0.5, 0.35);
		}
		else
		    prog.set(p);
	    } else {
		if(prog != null) {
		    prog.reqdestroy();
		    prog = null;
		}
	    }
	} else if(msg == "setbelt") {
	    int slot = Utils.iv(args[0]);
	    if(args.length < 2) {
		belt[slot] = null;
	    } else {
		Indir<Resource> res = ui.sess.getresv(args[1]);
		Message sdt = Message.nil;
		if(args.length > 2)
		    sdt = new MessageBuf((byte[])args[2]);
		ResData rdt = new ResData(res, sdt);
		ui.sess.glob.loader.defer(() -> {
			belt[slot] = mkbeltslot(slot, rdt);
		    }, null);
	    }
	} else if(msg == "setbelt2") {
	    int slot = Utils.iv(args[0]);
	    if(args.length < 2) {
		belt[slot] = null;
	    } else {
		switch((String)args[1]) {
		case "p": {
		    Object id = args[2];
		    belt[slot] = new PagBeltSlot(slot, menu.paginafor(id, null));
		    break;
		}
		case "r": {
		    Indir<Resource> res = ui.sess.getresv(args[2]);
		    ui.sess.glob.loader.defer(() -> {
			    belt[slot] = new PagBeltSlot(slot, PagBeltSlot.resolve(menu, res));
			}, null);
		    break;
		}
		case "d": {
		    Indir<Resource> res = ui.sess.getresv(args[2]);
		    Message sdt = Message.nil;
		    if(args.length > 2)
			sdt = new MessageBuf((byte[])args[3]);
		    belt[slot] = new ResBeltSlot(slot, new ResData(res, sdt));
		    break;
		}
		}
	    }
	} else if(msg == "polowner") {
	    int id = Utils.iv(args[0]);
	    String o = (String)args[1];
	    boolean n = Utils.bv(args[2]);
	    if(o != null)
		o = o.intern();
	    String cur = polowners.get(id);
	    if(map != null) {
		if((o != null) && (cur == null)) {
		    if(n)
			map.setpoltext(id, "Entering " + o);
		} else if((o == null) && (cur != null)) {
		    map.setpoltext(id, "Leaving " + cur);
		}
	    }
	    polowners.put(id, o);
	} else if(msg == "showhelp") {
	    Indir<Resource> res = ui.sess.getresv(args[0]);
	    if(help == null) {
		(help = adda(new HelpWnd(res), 0.5, 0.25)).reqclose(() -> {
		    if(help != null)
		        help.reqdestroy();
		    help = null;
		});
	    } else {
		help.set(res);
	    }
	} else if(msg == "map-mark") {
	    long gobid = UINT.of(args[0]);
	    UID oid = UNIQID.of(args[1]);
	    Indir<Resource> res = ui.sess.getresv(args[2]);
	    String nm = STR.of(args[3]);
	    byte[] data = BYTES.opt(args, 4).or(new byte[0]);
	    if(mapfile != null)
		mapfile.markobj(gobid, oid, res, data, nm);
	} else if(msg == "map-icons") {
	    GobIcon.Settings conf = this.iconconf;
	    int tag = Utils.iv(args[0]);
	    if(args.length < 2) {
		if(conf.tag != tag)
		    wdgmsg("map-icons", conf.tag);
	    } else {
		conf.receive(args);
	    }
	} else {
	    super.uimsg(msg, args);
	}
    }

    private static final int fitmarg = UI.scale(100);
    private Coord fitwdg(Widget wdg, Coord c) {
	Coord ret = new Coord(c);
	ret.x = Math.max(ret.x, Math.min(0, fitmarg - wdg.sz.x));
	ret.y = Math.max(ret.y, Math.min(0, fitmarg - wdg.sz.y));
	ret.x = Math.min(ret.x, sz.x - Math.min(fitmarg, wdg.sz.x));
	ret.y = Math.min(ret.y, sz.y - Math.min(fitmarg, wdg.sz.y));
	return(ret);
    }

    public void fitwdg(Widget wdg) {
	wdg.c = fitwdg(wdg, wdg.c);
    }

    public boolean wndstate(Window wnd) {
	if(wnd == null)
	    return(false);
	return(wnd.visible());
    }

    /** Opens or closes the To-Do window, building it on first use. */
    public void toggleTodo() {
	if(todoWnd == null) {
	    if(!(this instanceof nurgling.NGameUI) || ((nurgling.NGameUI)this).todoStore == null)
		return;
	    todoWnd = add(new nurgling.widgets.todo.TodoWindow((nurgling.NGameUI)this),
			  new Coord(sz.x / 2 - UI.scale(210), sz.y / 6));
	    todoWnd.hide();
	}
	togglewnd(todoWnd);
    }

    public void togglewnd(Window wnd) {
	if(wnd != null) {
	    if(wnd.show(!wnd.visible())) {
		wnd.raise();
		fitwdg(wnd);
		setfocus(wnd);
	    }
	}
    }

    public static class MenuButton extends IButton {
	MenuButton(String base, KeyBinding gkey, String tooltip) {
	    super("gfx/hud/" + base, "", "-d", "-h");
	    setgkey(gkey);
	    settip(tooltip);
	}
    }

    public static class MenuCheckBox extends ICheckBox {
	MenuCheckBox(String base, KeyBinding gkey, String tooltip) {
	    super("nurgling/hud/buttons/" + base, "u", "d", "h", "dh");
	    setgkey(gkey);
	    settip(tooltip);
	    menu = base.startsWith("rbtn/");
	    res = "nurgling/hud/buttons/" + base + "u";
	}

	private final boolean menu;
	private final String res;
	private Tex glyph;

	/* New UI: the coloured glyph without its brown matte, on the shared plate. */
	public void draw(GOut g) {
	    if(!menu || !nurgling.styles.UITheme.on() || !(up instanceof TexI)) {
		super.draw(g);
		return;
	    }
	    if(glyph == null) {
		if(res.equals("nurgling/hud/buttons/rbtn/storage/u")) {
		    // The storage art is a copy of the cookbook's; New UI has a storage icon of its own.
		    Coord isz = up.sz();
		    int side = Math.min(isz.x, isz.y);
		    side -= 2 * Math.max(1, side / 10);
		    java.awt.image.BufferedImage img = TexI.mkbuf(isz);
		    java.awt.Graphics g2 = img.getGraphics();
		    g2.drawImage(nurgling.styles.GeneratedButtons.iconImage("storage-items", side), (isz.x - side) / 2, (isz.y - side) / 2, null);
		    g2.dispose();
		    glyph = new TexI(img);
		} else {
		    // Strip the matte from the original art: scaling blends its exact colour away.
		    java.awt.image.BufferedImage raw = nurgling.styles.MenuIcons.stripMatte(Resource.loadimg(res));
		    glyph = new TexI(PUtils.uiscale(raw, up.sz()));
		}
	    }
	    int inset = Math.max(1, sz.y / 12);
	    nurgling.styles.GeneratedButtons.plate(g, Coord.z, sz, nurgling.styles.GeneratedButtons.state(h, false, state(), false));
	    g.image(glyph, Coord.z, Coord.of(inset, inset), sz.sub(inset, inset));
	}

	public boolean checkhit(Coord c) {
	    if(menu && nurgling.styles.UITheme.on())
		return(c.isect(Coord.z, sz));
	    return(super.checkhit(c));
	}
    }

    public static final KeyBinding kb_inv = KeyBinding.get("inv", KeyMatch.forcode(KeyEvent.VK_TAB, 0));
    public static final KeyBinding kb_equ = KeyBinding.get("equ", KeyMatch.forchar('E', KeyMatch.C));
    public static final KeyBinding kb_chr = KeyBinding.get("chr", KeyMatch.forchar('T', KeyMatch.C));
    public static final KeyBinding kb_bud = KeyBinding.get("bud", KeyMatch.forchar('B', KeyMatch.C));
    public static final KeyBinding kb_areas = KeyBinding.get("areas", KeyMatch.forchar('L', KeyMatch.C));
    public static final KeyBinding kb_cookbook = KeyBinding.get("cookbook", KeyMatch.forchar('K', KeyMatch.C));
	public static final KeyBinding kb_searchWidget = KeyBinding.get("searchWidget", KeyMatch.forchar('F', KeyMatch.C));
	public static final KeyBinding kb_blueprints = KeyBinding.get("treegarden", KeyMatch.forchar('P', KeyMatch.C));
	public static final KeyBinding kb_baseplanner = KeyBinding.get("baseplanner", KeyMatch.nil);
	public static final KeyBinding kb_storage = KeyBinding.get("storage", KeyMatch.forchar('I', KeyMatch.C));
	public static final KeyBinding kb_todo = KeyBinding.get("todo", KeyMatch.forchar('J', KeyMatch.C));
	public static final KeyBinding kb_opt = KeyBinding.get("opt", KeyMatch.forchar('O', KeyMatch.C));
    public class MainMenu extends Widget {
	public MainMenu() {
	    super(Coord.z);
	    // Top row: Inventory, Equipment, Character Sheet, Kith & Kin, Atlas, Options.
	    Widget firstButton = prev = add(new MenuCheckBox("rbtn/inv/", kb_inv, L10n.get("inventory.window_title")), 0, 0).state(() -> wndstate(invwnd)).click(() -> togglewnd(invwnd));
	    prev = add(new MenuCheckBox("rbtn/equ/", kb_equ, L10n.get("equipment.window_title")), prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(equwnd)).click(() -> togglewnd(equwnd));
	    prev = add(new MenuCheckBox("rbtn/chr/", kb_chr, L10n.get("opt.keybind.character")), prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(chrwdg)).click(() -> togglewnd(chrwdg));
	    prev = add(new MenuCheckBox("rbtn/bud/", kb_bud, L10n.get("opt.keybind.kith_kin")), prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(zerg)).click(() -> togglewnd(zerg));
            prev = add(new nurgling.widgets.NAtlasToggle(firstButton.sz), prev.pos("ur").add(UI.scale(10), 0))
                .state(() -> GameUI.this instanceof NGameUI && wndstate(((NGameUI)GameUI.this).atlasWindow))
                .click(() -> { if(GameUI.this instanceof NGameUI) ((NGameUI)GameUI.this).toggleCraftAtlas(); });
            prev.setgkey(NGameUI.kb_atlas);
            prev.settip(L10n.get("atlas.title"));
	    prev = add(new MenuCheckBox("rbtn/opt/", kb_opt, L10n.get("opt.keybind.options")), prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(opts)).click(() -> togglewnd(opts));

		// Bottom row - buttons: Areas, Cook Book, Blueprints, Base Planner, Storage
		int secondRowY = firstButton.sz.y + UI.scale(5);
		prev = add(new MenuCheckBox("rbtn/areas/", kb_areas, L10n.get("area.title")), 0, secondRowY).state(() -> wndstate(areas)).click(() -> togglewnd(areas));
		prev = add(new MenuCheckBox("rbtn/cookbook/", kb_cookbook, L10n.get("cookbook.window_title")), prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(cookBook)).click(() -> togglewnd(cookBook));
		prev = add(new MenuCheckBox("rbtn/blueprints/", kb_blueprints, L10n.get("blueprint.manager_title")), prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(blueprintWidget)).click(() -> togglewnd(blueprintWidget));
		prev = add(new MenuCheckBox("rbtn/baseplanner/", kb_baseplanner, "Base planner"), prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(basePlanner)).click(() -> togglewnd(basePlanner));
		prev = add(new MenuCheckBox("rbtn/storage/", kb_storage, L10n.get("storage.window_title")), prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(storageItemsWidget)).click(() -> togglewnd(storageItemsWidget));
		prev = add(new MenuCheckBox("rbtn/todo/", kb_todo, "To-Do") {
			public void draw(GOut g) {
			    super.draw(g);
			    if(GameUI.this instanceof nurgling.NGameUI && ((nurgling.NGameUI)GameUI.this).todoStore != null)
				nurgling.widgets.todo.TodoWindow.drawBadge(g, sz, ((nurgling.NGameUI)GameUI.this).todoStore.openAssignedToMe());
			}
		    }, prev.pos("ur").add(UI.scale(10),0)).state(() -> wndstate(todoWnd)).click(GameUI.this::toggleTodo);
		pack();
	}

	public void draw(GOut g) {
	    super.draw(g);
	}
    }

    public static final KeyBinding kb_map = KeyBinding.get("map", KeyMatch.forchar('A', KeyMatch.C));
    public static final KeyBinding kb_claim = KeyBinding.get("ol-claim", KeyMatch.nil);
    public static final KeyBinding kb_vil = KeyBinding.get("ol-vil", KeyMatch.nil);
    public static final KeyBinding kb_rlm = KeyBinding.get("ol-rlm", KeyMatch.nil);
    public static final KeyBinding kb_ico = KeyBinding.get("map-icons", KeyMatch.nil);
    private static final Tex mapmenubg = Resource.loadtex("gfx/hud/lbtn-bg");
    public class MapMenu extends Widget {
	private void toggleol(String tag, boolean a) {
	    if(map != null) {
		if(a)
		    map.enol(tag);
		else
		    map.disol(tag);
	    }
	}

	public MapMenu() {
	    super(mapmenubg.sz());
//	    add(new MenuCheckBox("lbtn-claim", kb_claim, "Display personal claims"), 0, 0).changed(a -> toggleol("cplot", a));
//	    add(new MenuCheckBox("lbtn-vil", kb_vil, "Display village claims"), 0, 0).changed(a -> toggleol("vlg", a));
//	    add(new MenuCheckBox("lbtn-rlm", kb_rlm, "Display provinces"), 0, 0).changed(a -> toggleol("prov", a));
//	    add(new MenuCheckBox("lbtn-map", kb_map, "Map")).state(() -> wndstate(mapfile)).click(() -> {
//		    togglewnd(mapfile);
//		    if(mapfile != null)
//			Utils.setprefb("wndvis-map", mapfile.visible());
//		});
//	    add(new MenuCheckBox("lbtn-ico", kb_ico, "Icon settings"), 0, 0).state(() -> wndstate(iconwnd)).click(() -> {
//		    if(iconconf == null)
//			return;
//		    if(iconwnd == null) {
//			iconwnd = new GobIcon.SettingsWindow(iconconf, () -> Utils.defer(GameUI.this::saveiconconf));
//			fitwdg(GameUI.this.add(iconwnd, Utils.getprefc("wndc-icon", new Coord(200, 200))));
//		    } else {
//			ui.destroy(iconwnd);
//			iconwnd = null;
//		    }
//		});
	}

	public void draw(GOut g) {
	    super.draw(g);
	}
    }

    public static final KeyBinding kb_shoot = KeyBinding.get("screenshot", KeyMatch.forchar('S', KeyMatch.M));
    public static final KeyBinding kb_hide = KeyBinding.get("ui-toggle", KeyMatch.nil);
    public static final KeyBinding kb_logout = KeyBinding.get("logout", KeyMatch.nil);
    public static final KeyBinding kb_switchchr = KeyBinding.get("logout-cs", KeyMatch.nil);
    public static final KeyBinding kb_instantLogout = KeyBinding.get("instantLogoutKB", KeyMatch.forchar('L', KeyMatch.C));
    public static final KeyBinding kb_sort = KeyBinding.get("sort-inv", KeyMatch.nil);
    public boolean globtype(GlobKeyEvent ev) {
	if(ev.c == ':') {
	    entercmd();
	    return(true);
	} else if(kb_shoot.key().match(ev) && (Screenshooter.screenurl.get() != null)) {
	    Screenshooter.take(this, Screenshooter.screenurl.get());
	    return(true);
	} else if(kb_hide.key().match(ev)) {
	    toggleui();
	    return(true);
	} else if(kb_logout.key().match(ev)) {
	    act("lo");
	    return(true);
	} else if(kb_switchchr.key().match(ev)) {
	    act("lo", "cs");
	    return(true);
	} else if(kb_instantLogout.key().match(ev)) {
	    ui.sess.close();
	    return(true);
	} else if((ev.c == 27) && (map != null) && !map.hasfocus) {
	    setfocus(map);
	    return(true);
	} else if(kb_searchWidget.key().match(ev)) {
		openSearchWidget();
		return true;
	} else if(kb_sort.key().match(ev)) {
		for(Widget w = lchild; w != null; w = w.prev) {
		    if(w instanceof Window && w.visible) {
			NInventory inv = w.getchild(NInventory.class);
			if(inv != null) {
			    SortInventory.sort(inv);
			    break;
			}
		    }
		}
		return true;
	}
	return(super.globtype(ev));
    }

    private int uimode = 1;
    public void toggleui(int mode) {

    }

    public void resetui() {
	uimode = 1;
    }

    public void toggleui() {
	toggleui((uimode + 1) % 3);
    }

	public static final Coord margin = UI.scale(new Coord(10,10));
    public void resize(Coord sz) {
	super.resize(sz);
	Widget next;
	for (Widget wdg = child; wdg != null; wdg = next)
	{
		next = wdg.next;
//		if (wdg instanceof NDraggableWidget)
//		{
//			if(wdg.c.x+wdg.sz.x>sz.x - margin.x)
//				wdg.c.x = sz.x - wdg.sz.x - margin.x;
//			else
//				wdg.c.x = ((NDraggableWidget) wdg).target_c.x;
//			if(wdg.c.y+wdg.sz.y>sz.y - margin.y)
//				wdg.c.y = sz.y - wdg.sz.y - margin.y;
//			else
//				wdg.c.y = ((NDraggableWidget) wdg).target_c.y;
//		}
	}

	if(map != null)
	    placemap();
	if((prog != null) && (prog.parent == this))
	    prog.move(sz.sub(prog.sz).mul(0.5, 0.35));
    }

    /* nurgling: through the frame bridge, the map reaches past the
     * window by the scene's margin on every side, so the presenter can
     * shift its picture without an edge showing. */
    private void placemap() {
	int m = (haven.iosys.tk.BridgeToolkit.of(ui) != null) ? haven.iosys.tk.BridgeToolkit.MARGIN : 0;
	map.move(Coord.of(-m, -m));
	map.resize(sz.add(m * 2, m * 2));
    }

    /** Where a new action progress widget goes, or null for the classic screen spot. */
    protected Widget progslot() {
	return(null);
    }

	private void openSearchWidget() {
		if (searchWidget == null) {
			searchWidget = new SearchWidget("Find Object");
			add(searchWidget, sz.div(2).sub(searchWidget.sz.div(2)));
			setfocus(searchWidget);
		} else if (searchWidget.visible()) {
			searchWidget.cleanupAndHide();
		} else {
			searchWidget.show(true);
			fitwdg(searchWidget);
			setfocus(searchWidget);
		}
	}

    public void presize() {
	resize(parent.sz);
    }

    public static interface LogMessage extends UI.Notice {
	public ChatUI.Channel.Message logmessage();
    }

    public boolean msg(UI.Notice msg) {
	if(msg.handler(this))
	    return(true);
	ChatUI.Channel.Message logged;
	if(msg instanceof LogMessage)
	    logged = ((LogMessage)msg).logmessage();
	else
	    logged = new ChatUI.Channel.SimpleMessage(msg.message(), msg.color());
	msgtime = Utils.rtime();
	lastmsg = RootWidget.msgfoundry.render(msg.message(), msg.color());
	syslog.append(logged);
	ui.sfxrl(msg.sfx());
	return(true);
    }

    public void msg(String msg, Color color) {
    msgtime = Utils.rtime();
    lastmsg = RootWidget.msgfoundry.render(msg, color);
    syslog.append(new ChatUI.Channel.SimpleMessage(msg, color));
    }

    public void msg(String msg) {
        msg(msg, new Color(255,255,255));
    }




    public void error(String msg) {
	ui.error(msg);
    }

    public void act(String... args) {
	wdgmsg("act", (Object[])args);
    }

    public void act(int mods, Coord mc, Gob gob, String... args) {
	int n = args.length;
	Object[] al = new Object[n];
	System.arraycopy(args, 0, al, 0, n);
	if(mc != null) {
	    al = Utils.extend(al, al.length + 2);
	    al[n++] = mods;
	    al[n++] = mc;
	    if(gob != null) {
		al = Utils.extend(al, al.length + 2);
		al[n++] = (int)gob.id;
		al[n++] = gob.rc;
	    }
	}
	wdgmsg("act", al);
    }

    public class FKeyBelt extends Belt implements DTarget, DropTarget {
	public final int beltkeys[] = {KeyEvent.VK_F1, KeyEvent.VK_F2, KeyEvent.VK_F3, KeyEvent.VK_F4,
				       KeyEvent.VK_F5, KeyEvent.VK_F6, KeyEvent.VK_F7, KeyEvent.VK_F8,
				       KeyEvent.VK_F9, KeyEvent.VK_F10, KeyEvent.VK_F11, KeyEvent.VK_F12};
	public int curbelt = 0;

	public FKeyBelt() {
	    super(UI.scale(new Coord(450, 34)));
	}

	private Coord beltc(int i) {
	    return(new Coord((((invsq.sz().x + UI.scale(2)) * i) + (10 * (i / 4))), 0));
	}

	public int beltslot(Coord c) {
	    for(int i = 0; i < 12; i++) {
		if(c.isect(beltc(i), invsq.sz()))
		    return(i + (curbelt * 12));
	    }
	    return(-1);
	}

	public void draw(GOut g) {
	    for(int i = 0; i < 12; i++) {
		int slot = i + (curbelt * 12);
		Coord c = beltc(i);
		g.image(Inventory.slotsq, beltc(i));
		try {
		    if(belt[slot] != null)
			belt[slot].draw(g.reclip(c.add(UI.scale(1), UI.scale(1)), invsq.sz().sub(UI.scale(2), UI.scale(2))));
		} catch(Loading e) {}
		g.chcolor(156, 180, 158, 255);
		FastText.aprintf(g, c.add(invsq.sz().sub(UI.scale(2), 0)), 1, 1, "F%d", i + 1);
		g.chcolor();
	    }
	}

	public boolean globtype(GlobKeyEvent ev) {
	    boolean M = (ev.mods & KeyMatch.M) != 0;
	    for(int i = 0; i < beltkeys.length; i++) {
		if(ev.code == beltkeys[i]) {
		    if(M) {
			curbelt = i;
			return(true);
		    } else {
			keyact(i + (curbelt * 12));
			return(true);
		    }
		}
	    }
	    return(super.globtype(ev));
	}
    }

    private static final Tex nkeybg = Resource.loadtex("gfx/hud/hb-main");
    public class NKeyBelt extends Belt {
	public int curbelt = 0;
	final Coord pagoff = UI.scale(new Coord(5, 25));

	public NKeyBelt() {
	    super(nkeybg.sz());
	}

	private Coord beltc(int i) {
	    return(pagoff.add(UI.scale((36 * i) + (10 * (i / 5))), 0));
	}

	public int beltslot(Coord c) {
	    for(int i = 0; i < 10; i++) {
		if(c.isect(beltc(i), invsq.sz()))
		    return(i + (curbelt * 12));
	    }
	    return(-1);
	}

	public void draw(GOut g) {
	    g.image(nkeybg, Coord.z);
	    for(int i = 0; i < 10; i++) {
		int slot = i + (curbelt * 12);
		Coord c = beltc(i);
		g.image(Inventory.slotsq, beltc(i));
		try {
		    if(belt[slot] != null) {
			belt[slot].draw(g.reclip(c.add(UI.scale(1), UI.scale(1)), invsq.sz().sub(UI.scale(2), UI.scale(2))));
		    }
		} catch(Loading e) {}
		g.chcolor(156, 180, 158, 255);
		FastText.aprintf(g, c.add(invsq.sz().sub(UI.scale(2), 0)), 1, 1, "%d", (i + 1) % 10);
		g.chcolor();
	    }
	    super.draw(g);
	}

	public boolean globtype(GlobKeyEvent ev) {
	    if((ev.code < KeyEvent.VK_0) || (ev.code > KeyEvent.VK_9))
		return(super.globtype(ev));
	    int i = Utils.floormod(ev.code - KeyEvent.VK_0 - 1, 10);
	    boolean M = (ev.mods & KeyMatch.M) != 0;
	    if(M) {
		curbelt = i;
	    } else {
		keyact(i + (curbelt * 12));
	    }
	    return(true);
	}
    }

    private Map<String, Console.Command> cmdmap = new TreeMap<String, Console.Command>();
    {
	cmdmap.put("afk", (cons, args) -> {
	    afk = true;
	    wdgmsg("afk");
	});
	cmdmap.put("act", (cons, args) -> {
		Object[] ad = new Object[args.length - 1];
		System.arraycopy(args, 1, ad, 0, ad.length);
		wdgmsg("act", ad);
	});
	/* nurgling: hafen's "belt" console command is omitted -- nurgling replaces
	 * the belt widget with its own and has no `beltwdg' field. */
	cmdmap.put("chrmap", (cons, args) -> {
	    Utils.setpref("mapfile/" + GameUI.this.chrid, args[1]);
	});
	cmdmap.put("tool", (cons, args) -> {
	    try {
		Object[] wargs = new Object[args.length - 2];
		for(int i = 0; i < wargs.length; i++)
		    wargs[i] = args[i + 2];
		add(gettype(args[1]).create(ui, wargs), 200, 200);
	    } catch(RuntimeException e) {
		e.printStackTrace(Debug.log);
	    }
	});
    }
    public Map<String, Console.Command> findcmds() {
	return(cmdmap);
    }
}
