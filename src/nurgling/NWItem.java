package nurgling;

import haven.*;
import haven.res.lib.itemtex.*;
import haven.res.ui.stackinv.ItemStack;
import nurgling.i18n.L10n;
import nurgling.iteminfo.NSearchable;
import nurgling.styles.TooltipStyle;
import nurgling.tools.KeptItems;
import nurgling.tools.NSearchItem;
import nurgling.widgets.DropContainer;
import org.json.*;

import java.util.ArrayList;
import java.util.HashMap;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;

public class NWItem extends WItem
{
    public NWItem(GItem item)
    {
        super(item);
    }

    /**
     * Calculate actual padding needed.
     * GLPanel.drawtooltip adds GLPANEL_MARGIN background margin around the image,
     * so we subtract that to achieve the target total padding.
     * Both values are scaled to maintain proper proportions at any UI scale.
     */
    private static int getTooltipPadding() {
        return Math.max(0, UI.scale(TooltipStyle.OUTER_PADDING) - UI.scale(TooltipStyle.GLPANEL_MARGIN));
    }

    private static int getTooltipPaddingBottom() {
        return Math.max(0, UI.scale(TooltipStyle.OUTER_PADDING_BOTTOM) - UI.scale(TooltipStyle.GLPANEL_MARGIN));
    }

    /**
     * Custom tooltip class that wraps the image with padding
     */
    public class PaddedTip implements Indir<Tex>, ItemInfo.InfoTip {
        private final List<ItemInfo> info;
        private final TexI tex;

        public PaddedTip(List<ItemInfo> info, BufferedImage img) {
            this.info = info;
            if (img == null)
                throw new Loading();
            // Add padding around the tooltip
            BufferedImage padded = addPadding(img);
            tex = new TexI(padded);
        }

        public GItem item() { return item; }
        public List<ItemInfo> info() { return info; }
        public Tex get() { return tex; }

        private BufferedImage addPadding(BufferedImage img) {
            int padding = getTooltipPadding();
            int paddingBottom = getTooltipPaddingBottom();
            int newWidth = img.getWidth() + padding * 2;
            int newHeight = img.getHeight() + padding + paddingBottom;
            BufferedImage result = TexI.mkbuf(new Coord(newWidth, newHeight));
            Graphics g = result.getGraphics();
            g.drawImage(img, padding, padding, null);
            g.dispose();
            return result;
        }
    }

    private PaddedTip nlongtip = null;
    private List<ItemInfo> nttinfo = null;
    private boolean nlastModshift = false;
    private boolean nlastKept = false;
    private double nlastLongtipBuild = 0;
    private static final double NLONGTIP_REBUILD_INTERVAL = 0.5;

    @Override
    public Object tooltip(Coord c, Widget prev) {
        List<ItemInfo> info = item.info();
        if (info.size() < 1)
            return null;
        // Reset tooltip cache if Shift state changed
        if (ui.modshift != nlastModshift) {
            nlongtip = null;
            nlastModshift = ui.modshift;
        }
        if (info != nttinfo) {
            nlongtip = null;
            nttinfo = info;
        }
        boolean kept = ((NGItem) item).kept;
        if (kept != nlastKept) {
            nlongtip = null;
            nlastKept = kept;
        }
        double now = Utils.rtime();
        boolean wantRebuild = (nlongtip == null) || ((NGItem) item).needlongtip();
        boolean throttled = (nlongtip != null) && (now - nlastLongtipBuild < NLONGTIP_REBUILD_INTERVAL);
        if (wantRebuild && !throttled) {
            BufferedImage img = NTooltip.build(info);
            if (img != null && kept)
                img = ItemInfo.catimgs(UI.scale(4), img, Text.render(L10n.get("item.kept.tip"), KEPT_COLOR).img);
            if (img != null) {
                nlongtip = new PaddedTip(info, img);
                ((NGItem) item).consumedLongtip();
                nlastLongtipBuild = now;
            }
        }
        return nlongtip;
    }

    /** What this item is for the arrow count, decided once its resource has loaded. */
    private enum AmmoKind { UNKNOWN, NONE, BOW, QUIVER }
    private AmmoKind ammoKind = AmmoKind.UNKNOWN;
    private int ammoShown = -1;
    private Tex ammoTex = null;

    /**
     * Arrows to show on this item: an equipped bow shows all the character carries, a quiver
     * what it holds; -1 for anything else. Read in draw, which the quick-equip bar also calls.
     */
    private int ammo()
    {
        if (ammoKind == AmmoKind.UNKNOWN) {
            String res = nurgling.equipment.AmmoCounter.resname(item);
            if (res == null)
                return -1;
            ammoKind = nurgling.equipment.AmmoCounter.isBow(res) ? AmmoKind.BOW
                    : nurgling.equipment.AmmoCounter.isQuiver(res) ? AmmoKind.QUIVER : AmmoKind.NONE;
        }
        switch (ammoKind) {
            case BOW:
                if (!(parent instanceof nurgling.widgets.NEquipory) || ui == null || ui.gui == null || ui.gui.ammo == null)
                    return -1;
                return ui.gui.ammo.count();
            case QUIVER:
                return nurgling.equipment.AmmoCounter.arrowsIn(item);
            default:
                return -1;
        }
    }

    private static final Color KEPT_COLOR = new Color(201, 162, 39);
    private static Tex keptLock = null;

    private static Tex keptLock()
    {
        if (keptLock == null) {
            int s = UI.scale(12);
            keptLock = new TexI(PUtils.convolvedown(Resource.loadsimg("nurgling/hud/buttons/lock/u"), Coord.of(s, s), CharWnd.iconfilter));
        }
        return keptLock;
    }

    /** A kept item: a gold frame (four clipped edges, see GOut.rect) and a small lock in the corner. */
    private void drawKept(GOut g)
    {
        int t = Math.max(1, UI.scale(1));
        g.chcolor(KEPT_COLOR);
        g.frect(Coord.z, Coord.of(sz.x, t));
        g.frect(Coord.of(0, sz.y - t), Coord.of(sz.x, t));
        g.frect(Coord.z, Coord.of(t, sz.y));
        g.frect(Coord.of(sz.x - t, 0), Coord.of(t, sz.y));
        g.chcolor();
        g.image(keptLock(), Coord.of(t, t));
    }

    @Override
    public void draw(GOut g)
    {
        super.draw(g);
        if (((NGItem) item).kept)
            drawKept(g);
        int n = ammo();
        if (n != ammoShown) {
            if (ammoTex != null)
                ammoTex.dispose();
            ammoTex = (n < 0) ? null : nurgling.equipment.AmmoCounter.render(n);
            ammoShown = n;
        }
        if (ammoTex != null)
            g.aimage(ammoTex, Coord.z, 0, 0);
    }

    @Override
    public void destroy()
    {
        if (ammoTex != null) {
            ammoTex.dispose();
            ammoTex = null;
        }
        super.destroy();
    }

    @Override
    public void tick(double dt)
    {
        super.tick(dt);
        // Update overlays only when their tick() method indicates a change is needed
        GItem.InfoOverlay<Tex>[] ols = (GItem.InfoOverlay<Tex>[]) getItemols().get();
        if(ols != null) {
            for(GItem.InfoOverlay<Tex> ol : ols) {
                // tick() returns false when overlay needs to be updated
                // Only recreate texture when actually needed
                if (!ol.inf.tick(dt)) {
                    ol.data = ol.inf.overlay();
                }
            }
        }
        
        search();
        
        if((Boolean)NConfig.get(NConfig.Key.autoDropper)) {
            if(parent instanceof NInventory && NUtils.getGameUI() != null && NUtils.getGameUI().maininv == parent) {
                autoDrop();
            }
        }
    }

    // Server flood protection: dropping many items in the same instant (after
    // picking up a big batch, or trimming a large stack) sends a burst of
    // "drop" messages that trips the server's spam protection and disconnects
    // the client. The budget lives in NUtils so that it is shared with the bots
    // that drop on their own -- the COMBINED rate is what the server sees.
    private static boolean autodropAllowed()
    {
        return NUtils.dropSlotReady();
    }

    private void autoDrop()
    {
        NGItem ngitem = (NGItem) item;
        if (ngitem.kept) return;                     // the player marked it to keep
        String name = ngitem.name();
        if (name == null) return;
        HashMap<String, Integer> props = DropContainer.getDropProps();
        if (!props.containsKey(name)) return;
        int threshold = props.get(name);

        // No threshold configured -> the user wants every item of this name
        // gone, whatever its quality. Drop it as a whole, which also covers a
        // stack container (dropping the container drops the whole stack, which
        // is exactly what "drop all of these" means) and items whose quality
        // never resolves. No quality is needed, so nothing can stall here.
        if (threshold == DropContainer.ALWAYS) {
            // A stack holding a kept item: drop the others one by one instead of the whole stack
            if (KeptItems.keptInStack(ngitem) > 0) {
                for (GItem gi : new ArrayList<>(((ItemStack) ngitem.contents).order)) {
                    if (!(gi instanceof NGItem)) continue;
                    NGItem child = (NGItem) gi;
                    if (child.kept || child.autodropRequested) continue;
                    if (!autodropAllowed()) return;
                    child.autodropRequested = true;
                    gi.wdgmsg("drop", Coord.z, 1);
                    return;
                }
                return;
            }
            if (ngitem.autodropRequested) return;
            if (!autodropAllowed()) return;
            ngitem.autodropRequested = true;
            NUtils.drop(this);
            return;
        }

        // Stack container: trim only the sub-threshold items out of the stack
        // instead of dropping the whole thing. The container itself carries no
        // quality (quality lives on each stacked child), so dropping it would
        // discard everything regardless of the threshold. Each child is an
        // independent GItem, so dropping it is the same hand-free "drop"
        // message used for loose items.
        //
        // NOTE: the container's tooltip (which is what makes its quality
        // resolve to null) and its contents widget arrive in separate server
        // messages, in no guaranteed order. Until contents has attached we must
        // NOT fall through to the loose branch below -- that would drop the
        // whole stack. The loose branch only drops items with a concrete
        // quality, and a stack container's quality is always null, so a stack
        // is safe in either branch; it simply gets trimmed on a later tick once
        // contents is present.
        if (ngitem.contents instanceof ItemStack) {
            ItemStack stack = (ItemStack) ngitem.contents;
            // Snapshot the order so the live list isn't touched while drops fire.
            for (GItem gi : new ArrayList<>(stack.order)) {
                if (!(gi instanceof NGItem)) continue;
                NGItem child = (NGItem) gi;
                Float q = child.quality;
                if (q == null) continue;             // quality not loaded yet -> re-check next tick
                if (q >= threshold) continue;        // keep items at/above the threshold
                if (child.autodropRequested) continue; // already asked to drop -> no duplicate messages
                if (child.kept) continue;            // the player marked it to keep
                if (!autodropAllowed()) return;      // throttled -> drop it on a later tick
                child.autodropRequested = true;
                // Drop exactly this one item to the ground -- the same hand-free
                // message the client sends when you ctrl-click a single item in
                // a stack (WItem.mousedown: wdgmsg("drop", coord, count)).
                gi.wdgmsg("drop", Coord.z, 1);
                return;                              // one drop per throttle slot
            }
            return;
        }

        // Loose item: drop only when it has a concrete quality below the
        // threshold. A null quality is NEVER dropped here -- it may be an item
        // whose tooltip has not loaded yet, or a stack container whose contents
        // widget has not attached yet (the container carries no quality of its
        // own). Dropping on a null quality is exactly what caused whole stacks
        // to be discarded, so it is deliberately not done.
        if (ngitem.autodropRequested) return;        // already asked to drop -> no repeated messages
        Float q = ngitem.quality;
        if (q == null || q >= threshold) return;     // keep: unknown quality, or at/above threshold
        if (!autodropAllowed()) return;              // throttled -> drop it on a later tick
        ngitem.autodropRequested = true;
        NUtils.drop(this);
    }

    private void search()
    {
        if(NUtils.getGameUI()!=null) {
            if (NUtils.getGameUI().itemsForSearch != null && !NUtils.getGameUI().itemsForSearch.isEmpty()) {
                String name = ((NGItem) item).name();
                if (name != null) {
                    if (NUtils.getGameUI().itemsForSearch.onlyName()) {
                        if (name.toLowerCase().contains(NUtils.getGameUI().itemsForSearch.name)) {
                            if (!((NGItem) item).isSearched) {
                                ((NGItem) item).isSearched = true;
                            }
                            return;
                        }
                    }
                }
                if (item.spr != null) {
                    if (item.info != null) {
                        for (ItemInfo inf : item.info) {
                            if (inf instanceof NSearchable) {
                                if (((NSearchable) inf).search()) {
                                    if (!((NGItem) item).isSearched) {
                                        if (!NUtils.getGameUI().itemsForSearch.q.isEmpty() && !searchQuality()) return;
                                        ((NGItem) item).isSearched = true;
                                    }
                                    return;
                                }
                            }
                        }
                        if (!NUtils.getGameUI().itemsForSearch.q.isEmpty() && searchQuality()) {
                            if (!((NGItem) item).isSearched) {
                                ((NGItem) item).isSearched = true;
                            }
                        }
                    }
                }
            }

            if (((NGItem) item).isSearched) {
                if (NUtils.getGameUI().itemsForSearch != null && !NUtils.getGameUI().itemsForSearch.q.isEmpty() && searchQuality())
                    return;
                ((NGItem) item).isSearched = false;
            }
        }
    }

    private boolean searchQuality() {
        for(NSearchItem.Quality q : NUtils.getGameUI().itemsForSearch.q)
        {
            if(((NGItem) item).quality!=null)
            {
                switch (q.type)
                {
                    case MORE:
                        if (((NGItem) item).quality <= q.val) return false;
                        break;
                    case LOW:
                        if (((NGItem) item).quality >= q.val) return false;
                        break;
                    case EQ:
                        if (((NGItem) item).quality != q.val) return false;
                }
            }
            else
            {
                return false;
            }
        }

        if (!NUtils.getGameUI().itemsForSearch.name.isEmpty()) {
            String name = ((NGItem) item).name();
            if(name!=null) {
                return name.toLowerCase().contains(NUtils.getGameUI().itemsForSearch.name);
            }
            else
            {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean mousedown(MouseDownEvent ev)
    {
        // Alt+middle-click in the main inventory: mark the item to keep, or release it
        if (ev.b == 2 && ui.modmeta && !ui.modshift && !ui.modctrl && ui.gui instanceof NGameUI) {
            if (((NGameUI) ui.gui).keptItems.toggle((NGItem) item))
                return true;
        }
        // Alt+Shift+Click: transfer all same items sorted by quality
        // Right-click (button 3): ascending order (lowest quality first)
        // Left-click (button 1): descending order (highest quality first)
        if(ui.modshift)
        {
            if (ui.modmeta)
            {
                if (parent instanceof NInventory)
                {
                    wdgmsg("transfer-same", item, ev.b == 3);
                    return true;
                }
            }
        }
        // Alt+Ctrl+Click: drop all same items sorted by quality
        // Right-click (button 3): ascending order (lowest quality first)
        // Left-click (button 1): descending order (highest quality first)
        else if(ui.modctrl)
        {
            if (ui.modmeta)
            {
                if (parent instanceof NInventory)
                {
                    wdgmsg("drop-same", item, ev.b == 3);
                    return true;
                }
            }
        }
        return super.mousedown(ev);
    }
}
