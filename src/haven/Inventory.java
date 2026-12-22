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

import nurgling.NConfig;
import nurgling.NInventory;
import nurgling.NWItem;

import java.util.*;
import java.awt.image.WritableRaster;
import static haven.PType.*;

public class Inventory extends Widget implements DTarget {
    public static final Coord sqsz = UI.scale(new Coord(32, 32)).add(1, 1);
    public static final Tex invsq;
    /** Hotbar, belt and equipment slots: New UI draws these without an outline. */
    public static final Tex slotsq;
    public boolean dropul = true;
    public Coord isz;
    public boolean[] sqmask = null;
    Map<GItem, WItem> wmap = new HashMap<GItem, WItem>();
    List<Pair<String, String>> orders = null;

    /**
     * Returns all top-level WItems in this inventory (stacks as single units).
     * Unlike getItems() which recurses into stacks, this returns the grid-level items.
     */
    public java.util.ArrayList<WItem> getTopLevelItems() {
        return new java.util.ArrayList<>(wmap.values());
    }

    static {
	Coord sz = sqsz.add(1, 1);
	WritableRaster buf = PUtils.imgraster(sz);
	for(int i = 1, y = sz.y - 1; i < sz.x - 1; i++) {
	    buf.setSample(i, 0, 0, 20); buf.setSample(i, 0, 1, 28); buf.setSample(i, 0, 2, 21); buf.setSample(i, 0, 3, 167);
	    buf.setSample(i, y, 0, 20); buf.setSample(i, y, 1, 28); buf.setSample(i, y, 2, 21); buf.setSample(i, y, 3, 167);
	}
	for(int i = 1, x = sz.x - 1; i < sz.y - 1; i++) {
	    buf.setSample(0, i, 0, 20); buf.setSample(0, i, 1, 28); buf.setSample(0, i, 2, 21); buf.setSample(0, i, 3, 167);
	    buf.setSample(x, i, 0, 20); buf.setSample(x, i, 1, 28); buf.setSample(x, i, 2, 21); buf.setSample(x, i, 3, 167);
	}
	for(int y = 1; y < sz.y - 1; y++) {
	    for(int x = 1; x < sz.x - 1; x++) {
		buf.setSample(x, y, 0, 36); buf.setSample(x, y, 1, 52); buf.setSample(x, y, 2, 38); buf.setSample(x, y, 3, 125);
	    }
	}
	// New UI (decided at client start, like the other image swaps): flat plate cells.
	invsq = nurgling.styles.UIResources.active() ? new TexI(nurgling.styles.UITheme.cell(sz.x, sz.y))
	                                              : new TexI(PUtils.rasterimg(buf));
	slotsq = nurgling.styles.UIResources.active() ? new TexI(nurgling.styles.UITheme.slot(sz.x, sz.y)) : invsq;
    }

    @RName("inv")
    public static class $_ implements Factory {
	public Widget create(UI ui, Object[] args) {
//		return(new NInventory((Coord)args[0]));
		NInventory ni = new NInventory((Coord) args[0]);
		/* Prefer the gob the latest map right-click was on: bots that open containers with a raw
		 * click never update LastActions, which then names whatever was last clicked by hand. */
		Gob clicked = ui.core.takeClickedGob(g -> g.ngob != null && g.ngob.name != null
				&& (nurgling.areas.NContext.contcaps.containsKey(g.ngob.name)
				    || g.ngob.name.equals(nurgling.cheese.CheeseRackShelves.RACK_RES)));
		if(clicked != null || ui.core.getLastActions()!=null) {
			ni.parentGob = (clicked != null) ? clicked : ui.core.getLastActions().gob;
			if((Boolean) NConfig.get(NConfig.Key.ndbenable) && ui.core.databaseManager != null && ui.core.databaseManager.isReady()) {
				ui.core.writeContainerInfo(ni.parentGob);
				// Invalidate cached signature to force re-sync when container closes
				// This ensures items removed from container are deleted from DB
				if(ni.parentGob != null && ni.parentGob.ngob != null && ni.parentGob.ngob.storageHash() != null) {
					monitoring.ItemWatcher.invalidateContainerCache(ni.parentGob.ngob.storageHash());
				}
			}
		}
		return ni;
	}
    }

    public void draw(GOut g) {
	Coord c = new Coord();
	int mo = 0;
	for(c.y = 0; c.y < isz.y; c.y++) {
	    for(c.x = 0; c.x < isz.x; c.x++) {
		if((sqmask != null) && sqmask[mo++]) {
		    g.chcolor(64, 64, 64, 255);
		    g.image(invsq, c.mul(sqsz));
		    g.chcolor();
		} else {
		    g.image(invsq, c.mul(sqsz));
		}
	    }
	}
	super.draw(g);
    }
	
    public Inventory(Coord sz) {
	super(sqsz.mul(sz).add(1, 1));
	isz = sz;
    }
    
    private Coord ccc = null;
    private void compactmenu(Coord c) {
	if(!orders.isEmpty()) {
	    SListMenu.of(UI.scale(250, 120), orders, o -> o.b, o -> wdgmsg("compact", o.a))
		.addat(this, c.add(UI.scale(5, 5))).tick(0);
	}
    }

    public boolean mousedown(MouseDownEvent ev) {
	if((ev.b == 3) && ui.modshift) {
	    if(ev.propagate(this))
		return(true);
	    if(orders == null) {
		ccc = ev.c;
		wdgmsg("compact");
	    } else {
		compactmenu(ev.c);
	    }
	    return(true);
	}
	return(super.mousedown(ev));
    }

    public boolean mousewheel(MouseWheelEvent ev) {
	if(ui.modshift) {
	    Inventory minv = getparent(GameUI.class).maininv;
	    if(minv != this) {
		if(ev.a < 0)
		    wdgmsg("invxf", minv.wdgid(), 1);
		else if(ev.a > 0)
		    minv.wdgmsg("invxf", this.wdgid(), 1);
	    }
	}
	return(true);
    }
    
    public void addchild(Widget child, Object... args) {
	add(child);
	Coord c = (Coord)args[0];
	if(child instanceof GItem) {
	    GItem i = (GItem)child;
	    wmap.put(i, add(new NWItem(i), c.mul(sqsz).add(1, 1)));
	}
    }
    
    public void cdestroy(Widget w) {
	super.cdestroy(w);
	if(w instanceof GItem) {
	    GItem i = (GItem)w;
	    ui.destroy(wmap.remove(i));
	}
    }
    
    public boolean drop(Coord cc, Coord ul) {
	Coord dc;
	if(dropul)
	    dc = ul.add(sqsz.div(2)).div(sqsz);
	else
	    dc = cc.div(sqsz);
	wdgmsg("drop", dc);
	return(true);
    }
	
    public boolean iteminteract(Coord cc, Coord ul) {
	return(false);
    }
	
    public void uimsg(String msg, Object... args) {
	if(msg == "sz") {
	    isz = COORD.of(args[0]);
	    resize(invsq.sz().add(UI.scale(new Coord(-1, -1))).mul(isz).add(UI.scale(new Coord(1, 1))));
	    sqmask = null;
	} else if(msg == "mask") {
	    boolean[] nmask;
	    if(args[0] == null) {
		nmask = null;
	    } else {
		nmask = new boolean[isz.x * isz.y];
		byte[] raw = BYTES.of(args[0]);
		for(int i = 0; i < isz.x * isz.y; i++)
		    nmask[i] = (raw[i >> 3] & (1 << (i & 7))) != 0;
	    }
	    this.sqmask = nmask;
	} else if(msg == "mode") {
	    dropul = !BOOL.of(args[0]);
	} else if(msg == "orders") {
	    List<Pair<String, String>> orders = new ArrayList<>();
	    for(int i = 0; i < args.length; i += 2)
		orders.add(new Pair<>(STR.of(args[i + 0]), STR.of(args[i + 1])));
	    Collections.sort(orders, (a, b) -> a.b.compareTo(b.b));
	    this.orders = orders;
	    if(ccc != null) {
		compactmenu(ccc);
		ccc = null;
	    }
	} else {
	    super.uimsg(msg, args);
	}
    }
}
