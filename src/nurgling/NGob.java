package nurgling;

import haven.*;
import haven.Composite;
import haven.render.Location;
import haven.render.Pipe;
import haven.render.Transform;
import haven.res.gfx.fx.eq.Equed;
import haven.res.gfx.hud.mmap.plo.Player;
import haven.res.gfx.terobjs.consobj.Consobj;
import haven.res.lib.globfx.GlobEffector;
import haven.res.lib.tree.TreeScale;
import haven.res.lib.vmat.Mapping;
import haven.res.lib.vmat.Materials;
import haven.res.ui.obj.buddy.Buddy;
import haven.BuddyWnd;
import monitoring.NGlobalSearchItems;
import nurgling.gattrr.NCustomScale;
import nurgling.gattrr.NHideStockpileScale;
import nurgling.gattrr.NTreeDisplayScale;
import nurgling.overlays.*;
import nurgling.overlays.NSpeedometerOverlay;
import nurgling.pf.*;
import nurgling.sessions.SessionContext;
import nurgling.sessions.SessionManager;
import nurgling.tools.*;
import nurgling.widgets.NAlarmWdg;
import nurgling.widgets.NMiniMap;
import nurgling.widgets.NProspecting;
import nurgling.widgets.NQuestInfo;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.lang.reflect.Field;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static haven.MCache.cmaps;
import static haven.MCache.tilesz;
import static haven.OCache.posres;

public class NGob
{
    public boolean effector = false;
    /** Cached answer to "should this gob be hidden", refreshed when {@link GobHide#version()} moves. */
    public volatile boolean hidden = false;
    /** Whether {@link Gob#hide()} has actually been called, so the sweep never double-applies. */
    public volatile boolean hideApplied = false;
    /** Resolved once when the resource name becomes known; null for almost every gob. */
    public volatile GobHide.HideCategory hideCat = null;
    private volatile int hideVersion = 0;
    public NHitBox hitBox = null;
    /** The separately solid pieces of hitBox, for a gob walked through between them; null for the rest. */
    public NHitBox[] hitBoxParts = null;
    public String name = null;
    public boolean isQuested = true;
    public boolean customMask = false;
    public int mask = -1;
    private CellsArray ca = null;
    boolean isDynamic = false;
    private boolean isGate = false;
    protected long modelAttribute = -1;
    final Gob parent;
    public long seq;
    public int lastUpdate = 0;

    public String hash;
    /** When a barrel was first seen with its hash; see BulkStorageWindowExtension.observeBarrel. */
    public long bulkSeenAt = 0;
    /* The storage database keys a container by where it stands, but `hash` is fixed once computed
     * because bots use it as the gob's identity (barrel workstation bots find a carried barrel by
     * it). So a storage gob that is lifted and put down elsewhere gets a separate storage key for
     * its new spot, and what is stored for it moves along; see tick(). */
    private String storageHash = null;
    private long storageGridId;
    private Coord storageCoord;
    private Boolean liftableStorage = null;
    private boolean carried = false;
    private boolean liftNoted = false;
    private long restoreAt = 0;
    private static final long REHASH_SETTLE_MS = 500;

    /** The key the storage database files this gob under: its hash, unless it was moved. */
    public String storageHash() {
        return storageHash != null ? storageHash : hash;
    }

    public long storageGridId() {
        return storageHash != null ? storageGridId : grid_id;
    }

    public Coord storageCoord() {
        return storageHash != null ? storageCoord : gcoord;
    }
    public long grid_id;
    public Coord gcoord;
    /** Until when to keep asking whether this gob is a localized resource with a remembered quality; 0 = done. */
    private long localResUntil = -1;
    private static final long LOCAL_RES_WAIT_MS = 10_000;
    private final Queue<DelayedOverlayTask> delayedOverlayTasks = new ConcurrentLinkedQueue<>();

    // The HarvestSpec (if any) covering this gob's resource, cached here since resolving it
    // (HarvestSpecs.forResource's 4-way match scan) is only actually needed when the gob's
    // Drawable/name changes (see updateHarvestOverlay()) - both this class's own tick() and
    // NLPassistant's tick() check it every frame, so re-resolving it there too would repeat that
    // scan far more often than necessary.
    private HarvestSpec cachedHarvestSpec = null;

    public HarvestSpec harvestSpec() {
        return cachedHarvestSpec;
    }

    /**
     * Whether this gob should currently be hidden from the world view.
     *
     * <p>Called from {@link Gob#setattr} and {@link Gob#added}, two of the hottest paths in the
     * client, so the answer is cached against {@link GobHide#version()}: gobs with no category
     * (the vast majority) return immediately, and the rest only re-evaluate after a settings change.
     */
    public boolean isHidden() {
        if (hideCat == null)
            return false;
        int v = GobHide.version();
        if (v != hideVersion) {
            boolean h = GobHide.shouldHide(parent, hideCat);
            hidden = h;
            // Published last: a reader that sees this version must also see the decision above,
            // otherwise GobHide.apply() can conclude "already applied" from a stale answer.
            hideVersion = v;
            return h;
        }
        return hidden;
    }

    /** Drops the cached decision so the next {@link #isHidden()} re-evaluates from scratch. */
    public void invalidateHidden() {
        hideVersion = 0;
    }

    /**
     * Whether hiding this gob would leave a clickable box behind. Without one the object would be
     * both invisible and unreachable, so {@link GobHide} refuses to hide it.
     */
    public boolean hasClickBox() {
        return hitBox != null;
    }
    
    // Cached values for performance
    private static final Set<String> ANIMAL_NAMES = Set.of(
        "gfx/kritter/cattle/cattle", "gfx/kritter/boar/boar", "gfx/kritter/goat/wildgoat", 
        "gfx/kritter/reindeer/reindeer", "gfx/kritter/sheep/sheep"
    );
    private static final NAlias WALL_TRELLIS_ALIAS = new NAlias("wall", "trellis");
    public static final String HIDE_STOCKPILE_RES = "gfx/terobjs/stockpile-hide";
    private static final NAlias BORKA_ALIAS = new NAlias("borka");
    private static final NAlias PLANTS_ALIAS = new NAlias("plants");
    private static final NAlias GARDEN_POT_ALIAS = new NAlias("gardenpot");
    private static final NAlias MOUNDBED_ALIAS = new NAlias("gfx/terobjs/moundbed");
    private static final NAlias IGNORED_ARCH = new NAlias("-door", "arch/hwall");
    private static final NAlias KRITTER_ALIAS = new NAlias("kritter");
    private static final NAlias BORKA_ALIAS_SETDYNAMIC = new NAlias("borka");
    private static final NAlias VEHICLE_ALIAS = new NAlias("vehicle");
    private static final NAlias GATE_ALIAS = new NAlias("gate");
    private static final NAlias BADGER_WOLVERINE_WOLF_ALIAS = new NAlias("badger", "wolverine", "wolf");
    
    // Config cache to reduce NConfig.get calls
    private boolean cachedShowCropStage = false;
    private boolean cachedShortCupboards = false;
    private boolean cachedShortPalisades = false;
    private boolean cachedQuestNotified = false;
    private boolean cachedLpassistent = false;
    private int cachedTreeDisplayScale = 100;
    private int cachedHideStockpileScale = 100;
    private int configCacheCounter = 0;
    private static final int CONFIG_CACHE_INTERVAL = 30;
    
    // Flag to track if crop marker was already added
    private boolean cropMarkerAdded = false;
    private boolean storageIconAdded = false;
    // Flag to track if garden pot marker was already added
    private boolean gardenPotMarkerAdded = false;

    public void changedPose(String currentPose)
    {
        if (name != null)
        {
            if (currentPose.contains("fgtidle"))
            {
                if (ANIMAL_NAMES.contains(name))
                {
                    if (nurgling.NUtils.getGameUI() != null && NUtils.getGameUI().fv!=null)
                    {
                        for (Fightview.Relation rel : NUtils.getGameUI().fv.lsrel)
                        {
                            if (rel.gobid == parent.id)
                            {
                                return;
                            }
                        }
                    }
                    parent.addcustomol(new NTexMarker(parent, nurgling.overlays.MarkTex.marker("nurgling/hud/taiming"), () ->
                    {
                        if(NUtils.getGameUI().fv!=null)
                        {
                            for (Fightview.Relation rel : NUtils.getGameUI().fv.lsrel)
                            {
                                if (rel.gobid == parent.id)
                                {
                                    return true;
                                }
                            }
                        }
                        return false;
                    }));
                }
            }
        }
    }

    /**
     * The game UI of the session a gob actually belongs to.
     * Gob ticks run on pool threads that carry no session binding, so resolving through
     * NUtils.getGameUI() would silently target whichever session is currently rendered.
     */
    public static NGameUI ownerGui(Gob gob)
    {
        if (gob == null || gob.glob == null || gob.glob.sess == null)
            return null;
        SessionContext ctx = SessionManager.getInstance().findBySession(gob.glob.sess);
        return (ctx == null) ? null : ctx.getGameUI();
    }

    /** A localized resource's remembered quality goes back on it once its icon and grid are known. */
    private void restoreLocalResQuality()
    {
        long now = System.currentTimeMillis();
        if (localResUntil < 0)
            localResUntil = now + LOCAL_RES_WAIT_MS;
        NGameUI owner = ownerGui(parent);
        boolean settled = owner != null && (owner.localRes == null || owner.localRes.restore(parent));
        if (settled || now > localResUntil)
            localResUntil = 0;
    }

    private static class DelayedOverlayTask
    {
        final Predicate<Gob> condition;
        final Consumer<Gob> action;

        DelayedOverlayTask(Predicate<Gob> condition, Consumer<Gob> action)
        {
            this.condition = condition;
            this.action = action;
        }
    }

    public NGob(Gob parent)
    {
        this.parent = parent;
        updateConfigCache(); // Initialize config cache
    }
    
    /**
     * Updates cached configuration values to reduce NConfig.get calls.
     */
    public void updateConfigCache() {
        updateConfigCache(false);
    }
    
    /**
     * Updates cached configuration values.
     * @param force if true, forces cache update regardless of counter
     */
    public void updateConfigCache(boolean force) {
        if (force || configCacheCounter <= 0 || ++configCacheCounter >= CONFIG_CACHE_INTERVAL) {
            cachedShowCropStage = (Boolean) NConfig.get(NConfig.Key.showCropStage);
            cachedShortCupboards = (Boolean) NConfig.get(NConfig.Key.shortCupboards);
            cachedShortPalisades = (Boolean) NConfig.get(NConfig.Key.shortPalisades);
            cachedQuestNotified = (Boolean) NConfig.get(NConfig.Key.questNotified);
            cachedLpassistent = (Boolean) NConfig.get(NConfig.Key.lpassistent);
            cachedTreeDisplayScale = ((Number) NConfig.get(NConfig.Key.treeDisplayScale)).intValue();
            cachedHideStockpileScale = ((Number) NConfig.get(NConfig.Key.hideStockpileScale)).intValue();
            configCacheCounter = 1;
        }
    }

    public static Gob from(Clickable ci)
    {
        if (ci instanceof Gob.GobClick)
        {
            return ((Gob.GobClick) ci).gob;
        } else if (ci instanceof Composited.CompositeClick)
        {
            Gob.GobClick gi = ((Composited.CompositeClick) ci).gi;
            return gi != null ? gi.gob : null;
        }
        return null;
    }

    /**
     * Get the GameUI for this gob's own session (not the active session).
     * This ensures cross-session operations (like temp marks) go to the correct session.
     *
     * @return The GameUI for this gob's session, or null if not available
     */
    private NGameUI getSessionGameUI() {
        if (parent == null || parent.glob == null || parent.glob.sess == null) {
            return null;
        }
        SessionContext ctx = SessionManager.getInstance().findBySession(parent.glob.sess);
        if (ctx == null) {
            return null;
        }
        return ctx.getGameUI();
    }

    protected void updateMovingInfo(GAttrib a, GAttrib prev)
    {
        // Use the gob's own glob instead of active session's glob
        // This ensures paths are added to the correct session's visualizer
        if (parent.glob != null && parent.glob.oc != null)
        {
            if (prev instanceof Moving)
            {
                parent.glob.oc.paths.removePath((Moving) prev);
            }
            if (a instanceof LinMove || a instanceof Homing)
            {
                parent.glob.oc.paths.addPath((Moving) a);
            }
//            if (NUtils.getGameUI() != null && (me))
//                NUtils.getGameUI().pathQueue().ifPresent(pathQueue -> pathQueue.movementChange((Gob) this, prev, a));
        }
    }

    static BufferedImage setTex(GobIcon icon, NGameUI gui)
    {
        if (icon != null && gui != null && gui.mmap != null && gui.mmap.iconconf != null && icon.res.isReady() && icon.icon() != null)
        {
            if (icon.icon().image() != null)
            {
                GobIcon.Setting conf = gui.mmap.iconconf.get(icon.icon());
                if (conf != null && conf.show)
                {
                    return icon.icon().image();
                }
            }
        }
        return null;
    }
    
    /**
     * Try to create a temporary mark for the gob immediately.
     * This is called both immediately when GobIcon is set and from delayed tasks.
     * Will skip if mark already exists for this gob.
     */
    private void tryCreateTempMark(GobIcon icon, Gob gob)
    {
        try {
            // Use this gob's own session's GameUI, not the active session's
            NGameUI gui = getSessionGameUI();
            if (gui == null || gui.map == null || gui.mmap == null) {
                return;
            }
            if (gui.mmap.sessloc == null || gui.mmap.iconconf == null) {
                return;
            }
            if (!icon.res.isReady() || icon.icon() == null) {
                return;
            }

            // Skip player icons that don't have buddy info yet
            if (icon.icon() instanceof haven.res.gfx.hud.mmap.plo.Player) {
                if (gob.getattr(Buddy.class) != null && gob.getattr(Buddy.class).buddy() == null) {
                    return;
                }
            }

            BufferedImage iconres = setTex(icon, gui);
            if (iconres == null) {
                return;
            }

            // Get buddy color if available
            Color buddyColor = null;
            haven.res.ui.obj.buddy.Buddy buddy = gob.getattr(haven.res.ui.obj.buddy.Buddy.class);
            if (buddy != null && buddy.buddy() != null && buddy.buddy().group >= 0 && buddy.buddy().group < BuddyWnd.gc.length) {
                buddyColor = BuddyWnd.gc[buddy.buddy().group];
            }

            synchronized (((NMapView) gui.map).tempMarkList)
            {
                // Check if mark already exists
                if (((NMapView) gui.map).tempMarkList.stream().noneMatch(m -> m.id == gob.id))
                {
                    ((NMapView) gui.map).tempMarkList.add(
                        new NMiniMap.TempMark(name, gui.mmap.sessloc, gob.id,
                            gob.rc, gob.rc.floor(tilesz).add(gui.mmap.sessloc.tc),
                            iconres, buddyColor));
                }
            }
        } catch (Exception e) {
            // Silently ignore errors
        }
    }
    
    /**
     * Try to create a temporary mark when object is being removed.
     * This handles objects that appeared during loading when sessloc wasn't ready.
     * Only creates mark if object is outside inner zone (71 tiles) - meaning player moved away.
     */
    private void tryCreateTempMarkOnRemoval()
    {
        try {
            // Use this gob's own session's GameUI, not the active session's
            NGameUI gui = getSessionGameUI();
            if (gui == null || gui.map == null || gui.mmap == null) {
                return;
            }
            if (gui.mmap.sessloc == null || gui.mmap.iconconf == null) {
                return;
            }

            // Check if mark already exists
            synchronized (((NMapView) gui.map).tempMarkList) {
                if (((NMapView) gui.map).tempMarkList.stream().anyMatch(m -> m.id == parent.id)) {
                    return; // Mark already exists
                }
            }

            // Get GobIcon
            GobIcon icon = parent.getattr(GobIcon.class);
            if (icon == null || !icon.res.isReady() || icon.icon() == null) {
                return;
            }

            // Skip player icons
            if (icon.icon() instanceof haven.res.gfx.hud.mmap.plo.Player) {
                return;
            }

            BufferedImage iconres = setTex(icon, gui);
            if (iconres == null) {
                return; // Icon not enabled in settings
            }

            // Calculate object position in global tile coords
            Coord gc = parent.rc.floor(tilesz).add(gui.mmap.sessloc.tc);

            // Check if object is in inner zone (71 tiles) - if yes, it was collected, no mark needed
            if (((NMiniMap) gui.mmap).isInInnerZone(gc)) {
                return; // Object is close to player - was collected/killed
            }

            // Object is outside inner zone - player moved away, create mark
            // Get buddy color if available
            Color buddyColor = null;
            haven.res.ui.obj.buddy.Buddy buddy = parent.getattr(haven.res.ui.obj.buddy.Buddy.class);
            if (buddy != null && buddy.buddy() != null && buddy.buddy().group >= 0 && buddy.buddy().group < BuddyWnd.gc.length) {
                buddyColor = BuddyWnd.gc[buddy.buddy().group];
            }

            synchronized (((NMapView) gui.map).tempMarkList) {
                // Double-check mark doesn't exist
                if (((NMapView) gui.map).tempMarkList.stream().noneMatch(m -> m.id == parent.id)) {
                    NMiniMap.TempMark mark = new NMiniMap.TempMark(name, gui.mmap.sessloc, parent.id,
                            parent.rc, gc, iconres, buddyColor);
                    mark.objectExists = false; // Object is already gone
                    mark.disappearedAt = System.currentTimeMillis();
                    // Check if player is currently near the mark
                    Gob player = NUtils.player();
                    if(player!=null)
                    {
                        mark.wasInsideVisibleArea = ((NMiniMap) gui.mmap).checktemp(mark, player.rc);
                        ((NMapView) gui.map).tempMarkList.add(mark);
                    }
                }
            }
        } catch (Exception e) {
            // Silently ignore errors
        }
    }

    /**
     * Processes attribute changes for the gob. Optimized for performance when handling large batches.
     *
     * @param a    the new attribute
     * @param id   the gob id
     * @param prev the previous attribute
     */
    public void checkattr(GAttrib a, long id, GAttrib prev)
    {
        // When object is being removed (a == null), try to process pending GobIcon tasks
        // This ensures temp marks are created even for fast-disappearing objects
        if (a == null)
        {
            // Try to create temp mark NOW if it doesn't exist yet
            // This handles objects that appeared during loading (no sessloc at that time)
            tryCreateTempMarkOnRemoval();
            
            // Process any pending GobIcon-related delayed tasks before object disappears
            if (!delayedOverlayTasks.isEmpty()) {
                Iterator<DelayedOverlayTask> it = delayedOverlayTasks.iterator();
                while (it.hasNext()) {
                    DelayedOverlayTask task = it.next();
                    try {
                        if (task.condition.test(parent)) {
                            task.action.accept(parent);
                        }
                    } catch (Exception e) {
                        // Ignore errors during cleanup
                    }
                    it.remove();
                }
            }
            
            if (!(prev instanceof Moving)) {
                return;
            }
        }

        if(a instanceof GlobEffector)
        {
            effector = true;
            return;
        }

        // Fast path for common attribute types
        if (a instanceof ResDrawable)
        {
            modelAttribute = ((ResDrawable) a).calcMarker();
        }
        else if (a instanceof Following)
        {
            isDynamic = true;
            return; // Early exit, no further processing needed
        }
        else if (a instanceof TreeScale)
        {
            handleTreeScale();
            return;
        }
        else if(a instanceof Moving || prev instanceof Moving)
        {
            updateMovingInfo(a, prev);
            
            // Add speedometer overlay if not present (it handles its own visibility)
            if ((Boolean) NConfig.get(NConfig.Key.showSpeedometer) && parent.findol(NSpeedometerOverlay.class) == null)
            {
                parent.addcustomol(new NSpeedometerOverlay(parent));
            }
            return;
        }

        if (a instanceof GobIcon)
        {
            // Try to create temp mark immediately if conditions are met
            // This prevents marks from being lost when objects disappear quickly
            tryCreateTempMark((GobIcon) a, parent);
            
            // Also add to delayed tasks as backup (for ring overlay and retry if immediate creation failed)
            delayedOverlayTasks.add(new DelayedOverlayTask(
                    gob ->
                    {
                        return NUtils.getGameUI() != null && NUtils.getGameUI().mmap != null && NUtils.getGameUI().mmap.iconconf != null && ((GobIcon) a).res.isReady() && ((GobIcon) a).icon != null && (!(((GobIcon) a).icon instanceof Player) || (gob.getattr(Buddy.class) == null || gob.getattr(Buddy.class).buddy() != null));
                    },
                    gob ->
                    {
                        // Try creating temp mark again (will skip if already exists)
                        tryCreateTempMark((GobIcon) a, gob);

                        // Add ring overlay if enabled in settings
                        if (nurgling.overlays.NGobIconRing.shouldShowRing(gob))
                        {
                            if (gob.findol(nurgling.overlays.NGobIconRing.class) == null)
                            {
                                gob.addcustomol(nurgling.overlays.NGobIconRing.createAutoSize(gob));
                            }
                        }

                        // Icon settings resolve asynchronously, so the "don't hide objects with a
                        // map icon" exception cannot be answered when the gob first appears. Now
                        // that the icon is actually ready, re-decide.
                        if (hideCat != null && GobHide.respectMapIcons())
                        {
                            invalidateHidden();
                            GobHide.apply(gob);
                        }
                    }
            ));
        }

        if (a instanceof Drawable)
        {
            processDrawable((Drawable) a);
        }
    }

    /**
     * Handles TreeScale attributes.
     */
    private void handleTreeScale()
    {
        if (name != null && parent.getattr(TreeScale.class) != null)
        {
            parent.addcustomol(new NTreeScaleOl(parent));
        }
    }

    public void refreshHarvestOverlay() {
        if (parent.getattr(Drawable.class) != null) updateHarvestOverlay();
    }

    private void updateHarvestOverlay()
    {
        try
        {
            Gob.Overlay ol = parent.findol(nurgling.overlays.NObjHarvestOl.class);

            // computeLabel() re-derives the drawable/ResDrawable from the gob itself and already
            // checks the spec's master toggle, so a null spec here or a null label below are the
            // only two things this method needs to react to - no need to duplicate those checks.
            HarvestSpec spec = name == null ? null : HarvestSpecs.forResource(name);
            cachedHarvestSpec = spec;
            TexI label = null;
            boolean pending = false;
            try {
                label = spec == null ? null : nurgling.overlays.NObjHarvestOl.computeLabel(parent, spec);
            } catch (Loading l) {
                // Icons are loading in the background; attach the overlay anyway so its tick
                // picks them up, since nothing else re-runs this until the gob changes.
                pending = true;
            }
            if (label == null && !pending)
            {
                if (ol != null) ol.remove(true);
                return;
            }

            if (ol == null)
            {
                parent.addcustomol(new nurgling.overlays.NObjHarvestOl(parent, spec));
            }
            else if (ol.spr instanceof nurgling.overlays.NObjHarvestOl)
            {
                nurgling.overlays.NObjHarvestOl existing = (nurgling.overlays.NObjHarvestOl) ol.spr;
                if (existing.spec() == spec)
                {
                    existing.refresh();
                }
                else
                {
                    // The gob's type changed (e.g. a tree felled into a log) - the attached
                    // overlay was built for the old spec, so replace it rather than reuse it.
                    ol.remove(true);
                    parent.addcustomol(new nurgling.overlays.NObjHarvestOl(parent, spec));
                }
            }
        }
        catch (Loading l)
        {
            // Resources still loading, ignore
        }
        catch (Exception ignored)
        {
        }
    }

    private void updateTreeDisplayScale() {
        if (name == null || !name.startsWith("gfx/terobjs/trees"))
            return;
        if (name.endsWith("log") || name.endsWith("stump") || name.endsWith("oldtrunk"))
            return;
        if (cachedTreeDisplayScale < 100) {
            float s = cachedTreeDisplayScale / 100.0f;
            NTreeDisplayScale existing = parent.getattr(NTreeDisplayScale.class);
            if (existing == null || existing.scale != s)
                parent.setattr(new NTreeDisplayScale(parent, s));
        } else {
            if (parent.getattr(NTreeDisplayScale.class) != null)
                parent.delattr(NTreeDisplayScale.class);
        }
    }

    private void updateHideStockpileScale() {
        if (name == null || !name.equals(HIDE_STOCKPILE_RES))
            return;
        if (cachedHideStockpileScale < 100) {
            float s = cachedHideStockpileScale / 100.0f;
            NHideStockpileScale existing = parent.getattr(NHideStockpileScale.class);
            if (existing == null || existing.scale != s)
                parent.setattr(new NHideStockpileScale(parent, s));
        } else {
            if (parent.getattr(NHideStockpileScale.class) != null)
                parent.delattr(NHideStockpileScale.class);
        }
    }

    /**
     * Checks if temporary ring should be added (for objects without GobIcon)
     */
    private void checkTempRing()
    {
        if (name == null || NUtils.getGameUI() == null) return;
        
        // Skip if object has GobIcon (those use NGobIconRing instead)
        if (parent.getattr(GobIcon.class) != null) return;
        
        // Check if temp ring is enabled for this resource
        Boolean tempRingEnabled = NUtils.getGameUI().tempRingResources.get(name);
        if (tempRingEnabled != null && tempRingEnabled)
        {
            // Add temp ring if not already present
            if (parent.findol(nurgling.overlays.NGobTempRing.class) == null)
            {
                parent.addcustomol(nurgling.overlays.NGobTempRing.createAutoSize(parent));
            }
        }
    }

    /**
     * Processes Drawable attributes in a separate method for better organization.
     *
     * @param drawable the drawable attribute to process
     */
    private void processDrawable(Drawable drawable)
    {
        boolean explicitCustomHitBox = false;
        if (drawable.getres() != null)
        {
            name = drawable.getres().name;

            if (name != null)
            {
                // Set customMask for objects that need custom materials
                // NOTE: ttubs use message flags, not overlays
                if (name.contains("gfx/terobjs/barrel") || name.contains("gfx/terobjs/dframe")) {
                    customMask = true;
                }
                if (name.startsWith("gfx/terobjs/arch/cellardoor") || name.startsWith("gfx/terobjs/herbs/standinggrass"))
                {
                    return;
                }

                name = HarvestState.normalizeBumlingRes(name);

                // Resolved once per name change. The hide decision itself is deferred to the end of
                // this method, because it depends on hitBox, which is only worked out further down.
                GobHide.HideCategory cat = GobHide.categoryOf(name);
                if (cat != hideCat) {
                    hideCat = cat;
                    invalidateHidden();
                }

                if (name.contains("palisade") && cachedShortPalisades)
                {
                    if (parent.getattr(NCustomScale.class) == null)
                        parent.setattr(new NCustomScale(parent));
                }

                // Update config cache periodically
                updateConfigCache();
                
                if (name.contains("cupboard") && cachedShortCupboards)
                {
                    if (parent.getattr(NCustomScale.class) == null)
                        parent.setattr(new NCustomScale(parent));
                }
                
                // Check for temporary rings (session-only, for objects without GobIcon)
                checkTempRing();
                updateHarvestOverlay();
                updateTreeDisplayScale();
                updateHideStockpileScale();
                // Per-type size chosen through the gob context menu's Configure window.
                GobCustomize.apply(parent);
            }

            if (drawable.getres().getLayers() != null)
            {
                if (drawable instanceof ResDrawable && ((ResDrawable) drawable).spr instanceof Consobj)
                {
                    Consobj consobj = (Consobj) ((ResDrawable) drawable).spr;
                    if (consobj.built != null && (((Session.CachedRes.Ref) consobj.built.res).res) != null)
                    {
                        NHitBox custom = NHitBox.findCustom(((Session.CachedRes.Ref) consobj.built.res).res.name);
                        if (custom != null)
                        {
                            hitBox = custom;
                        } else
                        {
                            for (Resource.Layer lay : ((Session.CachedRes.Ref) consobj.built.res).res.getLayers())
                            {
                                if (lay instanceof Resource.Neg)
                                {
                                    if (name != null && NParser.checkName(name, WALL_TRELLIS_ALIAS))
                                    {
                                        hitBox = new NHitBox(((Resource.Neg) lay).ac, ((Resource.Neg) lay).bc, true);
                                    } else
                                    {
                                        hitBox = new NHitBox(((Resource.Neg) lay).ac, ((Resource.Neg) lay).bc);
                                    }
                                } else if (lay instanceof Resource.Obstacle)
                                {
                                    if (name != null && NParser.checkName(name, WALL_TRELLIS_ALIAS))
                                    {
                                        hitBox = NHitBox.fromObstacle(((Resource.Obstacle) lay).p, true);
                                    } else
                                    {
                                        hitBox = NHitBox.fromObstacle(((Resource.Obstacle) lay).p);
                                    }
                                }
                            }
                        }
                    } else
                    {
                        Coord2d ur = null;
                        Coord2d bl = null;
                        for (Location loc : consobj.poles)
                        {
                            if (bl == null)
                            {
                                bl = new Coord2d(((Matrix4f) (((Transform.ByMatrix) loc.xf).xf)).m[12], ((Matrix4f) (((Transform.ByMatrix) loc.xf).xf)).m[13]);
                            } else
                            {
                                bl = new Coord2d(Math.min(bl.x, ((Matrix4f) (((Transform.ByMatrix) loc.xf).xf)).m[12]), Math.min(bl.y, ((Matrix4f) (((Transform.ByMatrix) loc.xf).xf)).m[13]));
                            }
                            if (ur == null)
                            {
                                ur = new Coord2d(((Matrix4f) (((Transform.ByMatrix) loc.xf).xf)).m[12], ((Matrix4f) (((Transform.ByMatrix) loc.xf).xf)).m[13]);
                            } else
                            {
                                ur = new Coord2d(Math.max(ur.x, ((Matrix4f) (((Transform.ByMatrix) loc.xf).xf)).m[12]), Math.max(ur.y, ((Matrix4f) (((Transform.ByMatrix) loc.xf).xf)).m[13]));
                            }
                        }
                        if (bl != null && ur != null)
                        {
                            if (name != null && NParser.checkName(name, WALL_TRELLIS_ALIAS))
                            {
                                hitBox = new NHitBox(bl, ur, true);
                            } else
                            {
                                hitBox = new NHitBox(bl, ur);
                            }
                        }
                    }
                } else
                {
                    for (Resource.Layer lay : drawable.getres().getLayers())
                    {
                        if (lay instanceof Resource.Neg)
                        {
                            if (name != null && NParser.checkName(name, WALL_TRELLIS_ALIAS))
                            {
                                hitBox = new NHitBox(((Resource.Neg) lay).ac, ((Resource.Neg) lay).bc, true);
                            } else
                            {
                                hitBox = new NHitBox(((Resource.Neg) lay).ac, ((Resource.Neg) lay).bc);
                            }
                        } else if (lay instanceof Resource.Obstacle)
                        {
                            if (name != null && NParser.checkName(name, WALL_TRELLIS_ALIAS))
                            {
                                hitBox = NHitBox.fromObstacle(((Resource.Obstacle) lay).p, true);
                            } else
                            {
                                hitBox = NHitBox.fromObstacle(((Resource.Obstacle) lay).p);
                            }
                        }
                    }
                    hitBoxParts = NHitBox.passageParts(drawable.getres());
                }
                if (name != null)
                {
                    if (NStyle.iconMap.containsKey(name))
                    {
                        //TODO С‚СЂСЋС„РµР»СЊ
                        parent.setattr(new GobIcon(parent, NStyle.iconMap.get(name), new byte[0]));
                    }


                    if (NParser.checkName(name, BORKA_ALIAS))
                    {
                        // Add delayed check to ensure this is not a mannequin and not the player
                        // Also check that Composite is fully loaded (like Hurricane does)
                        delayedOverlayTasks.add(new DelayedOverlayTask(
                                gob -> {
                                    if (gob.pose() == null) return false;
                                    // Check that Composite attribute exists and is fully loaded
                                    Composite c = gob.getattr(Composite.class);
                                    return c != null && c.comp != null && !c.comp.cmod.isEmpty();
                                },
                                gob ->
                                {
                                    String posename = gob.pose();
                                    // Only add if not mannequin, not skeleton, and not the player
                                    if (posename.contains("manneq") || posename.contains("skel"))
                                        return;
                                    // Resolve the session that owns this gob. This runs from Gob.ctick(),
                                    // which for headless sessions executes on a pool thread with no UI
                                    // binding - NUtils would resolve to whichever session is on screen.
                                    NGameUI owner = ownerGui(gob);
                                    if (owner == null || owner.map == null || owner.alarmWdg == null)
                                        return;
                                    if (owner.map.plgob == gob.id)
                                        return;
                                    owner.alarmWdg.addBorka(gob.id);
                                }
                        ));
                    }

                    if (!storageIconAdded)
                    {
                        Float iconZ = NStorageIconOverlay.heightFor(name);
                        if (iconZ != null)
                        {
                            parent.addcustomol(new NStorageIconOverlay(parent, iconZ));
                            storageIconAdded = true;
                        }
                    }

                    if (NParser.checkName(name, PLANTS_ALIAS) && cachedShowCropStage && !cropMarkerAdded)
                    {
                        parent.addcustomol(new NCropMarker(parent));
                        cropMarkerAdded = true;
                    }

                    if (NParser.checkName(name, GARDEN_POT_ALIAS) && cachedShowCropStage && !gardenPotMarkerAdded)
                    {
                        parent.addcustomol(new NGardenPotMarker(parent));
                        gardenPotMarkerAdded = true;
                    }

                    NMiningSupport.Spec mineSpec = NMiningSupport.specFor(name);
                    if (mineSpec != null)
                    {
                        if (mineSpec.isRect())
                            parent.addcustomol(new NMiningSupport(parent, mineSpec.widthTiles, mineSpec.lengthTiles));
                        else
                        {
                            parent.addcustomol(new NMiningSupport(parent, mineSpec.circleRadius));
                            parent.addcustomol(new nurgling.overlays.NMineSupportRadius(parent, mineSpec.circleRadius));
                        }
                    }
                        if (name.contains("gfx/terobjs/dframe") || name.contains("gfx/terobjs/cheeserack"))
                        {
                            customMask = true;
                            if (name.equals(nurgling.cheese.CheeseRackShelves.RACK_RES))
                                parent.addcustomol(new nurgling.overlays.NCheeseRackOverlay(parent));
                        } else if (name.contains("gfx/terobjs/barrel"))
                        {
                            customMask = true;
                            parent.addcustomol(new NBarrelOverlay(parent));
                        } else if (name.contains("gfx/terobjs/items/gems/gemstone"))
                        {
                            parent.addcustomol(new NTexMarker(parent, nurgling.overlays.MarkTex.marker("marks/gem"), () -> false, true));
                        }

                        if (name.equals("gfx/borka/body"))
                        {
                            delayedOverlayTasks.add(new DelayedOverlayTask(
                                    gob -> gob.pose() != null,
                                    gob ->
                                    {
                                        String posename = gob.pose();
                                        if (!(posename.contains("knocked") || posename.contains("dead") || posename.contains("manneq") || posename.contains("skel")) || NUtils.playerID() == gob.id)
                                        {
                                            gob.addcustomol(new NKinRing(gob));
                                            gob.setattr(new NKinTex(gob));
                                        }
                                    }
                            ));
                        }

                        NHitBox custom = NHitBox.findCustom(name);
                        if (custom != null)
                        {
                            hitBox = custom;
                            explicitCustomHitBox = true;
                        }
                    }
                if (hitBox != null)
                {
                    if (!explicitCustomHitBox && (NParser.checkName(name, MOUNDBED_ALIAS) || NParser.checkName(name, IGNORED_ARCH)))
                    {
                        hitBox = null;
                    } else
                    {
                        if (ca == null)
                        {
                            setDynamic();
                            parent.addcustomol(new NModelBox(parent));
                            if (!isDynamic)
                                ca = new CellsArray(parent);
                        } else if (hitBoxParts != null)
                        {
                            // The cells may still be those of the construction site this frame was.
                            ca = new CellsArray(parent);
                        }
                    }
                }
                if (parent.getattr(TreeScale.class) != null)
                {
                    if (name != null)
                        parent.addcustomol(new NTreeScaleOl(parent));
                }
            }

            if (name != null && name.contains("kritter"))
            {
                delayedOverlayTasks.add(new DelayedOverlayTask(
                        gob ->
                        {
                            String pose = gob.pose();
                            boolean poseValid = (pose != null && !NParser.checkName(pose, "dead", "knock")) || (pose == null && NParser.checkName(name, BADGER_WOLVERINE_WOLF_ALIAS));
                            boolean overlayNotExists = gob.findol(NAreaRad.class) == null;
                            nurgling.conf.NAreaRad rad = nurgling.conf.NAreaRad.get(name);
                            boolean radValid = rad != null && rad.vis;

                            return poseValid && overlayNotExists && radValid;
                        },
                        gob ->
                        {
                            nurgling.conf.NAreaRad rad = nurgling.conf.NAreaRad.get(name);
                            gob.addcustomol(new NAreaRange(gob, rad));
                        }
                ));
            }

            // Add clickable circle under small critters for easier targeting
            if (NCritterCircle.isCritter(name))
            {
                delayedOverlayTasks.add(new DelayedOverlayTask(
                        gob ->
                        {
                            if (gob.findol(NCritterCircle.class) != null)
                                return false;
                            String pose = gob.pose();
                            // For composite critters, wait for pose and check alive
                            // For non-composite (insects), pose is null — show immediately
                            return pose == null || !NParser.checkName(pose, "dead", "knock");
                        },
                        gob -> gob.addcustomol(new NCritterCircle(gob, NCritterCircle.getColorForCritter(name), NCritterCircle.getRadiusForCritter(name), name))
                ));
            }
            
            // Add radius overlays for beehives and troughs
            // Overlays react to config changes automatically
            if (name != null)
            {
                if (name.contains("beehive"))
                {
                    parent.addcustomol(new nurgling.overlays.NBeehiveRadius(parent));
                }
                else if (name.contains("trough"))
                {
                    parent.addcustomol(new nurgling.overlays.NTroughRadius(parent));
                }
                else if (name.contains("moundbed"))
                {
                    parent.addcustomol(new nurgling.overlays.NMoundBedRadius(parent));
                }
            }

            // Now that name and hitBox are both settled, reconcile the gob's visibility. This also
            // covers drawable changes that move a gob between categories (a felled tree becoming a
            // log), where the render node was dropped under the old category's rules.
            if (hideCat != null || hideApplied)
                // Deferred onto the loader: this runs inside Gob.setattr on the session's message
                // thread, and GobHide.apply -> Gob.show() blocks in Loading.waitfor.
                parent.defer(() -> GobHide.apply(parent));
        }
    }


    private void setDynamic()
    {
        isDynamic = (NParser.checkName(name, KRITTER_ALIAS) || 
                     NParser.checkName(name, BORKA_ALIAS_SETDYNAMIC) || 
                     NParser.checkName(name, VEHICLE_ALIAS));
        isGate = (NParser.checkName(name, GATE_ALIAS));
    }

    public long getModelAttribute()
    {
        return modelAttribute;
    }

    /**
     * Check if container is visually empty using model attribute.
     * Works for: chest, largechest, cupboard, barrel, dframe, cheeserack, jotunclam
     * @return true if container is visually empty (FREE status)
     */
    public boolean isContainerEmpty()
    {
        if (name == null) return false;
        MaterialFactory.Status status = MaterialFactory.getStatus(name, (int) modelAttribute);
        return status == MaterialFactory.Status.FREE;
    }

    /**
     * Check if container is visually full using model attribute.
     * Works for: chest, largechest, cupboard, barrel, dframe, cheeserack, jotunclam
     * @return true if container is visually full (FULL status)
     */
    public boolean isContainerFull()
    {
        if (name == null) return false;
        MaterialFactory.Status status = MaterialFactory.getStatus(name, (int) modelAttribute);
        return status == MaterialFactory.Status.FULL;
    }

    public CellsArray getCA()
    {
        if (isDynamic)
        {
            NGameUI gui = NUtils.getGameUI();
            if (gui != null && gui.map != null)
            {
                if (gui.map.player() != null && parent.id == gui.map.player().id)
                    return null;
                else if (hitBox != null)
                {
                    return new CellsArray(parent);
                }
            }
        } else if (isGate)
        {
            if (modelAttribute != 2)
                return null;
        } else
        {
            if (ca == null && hitBox != null)
            {
                ca = new CellsArray(parent);
            }
        }
        return ca;
    }

    public CellsArray getTrueCA()
    {
        return ca;
    }

    public void markAsDynamic()
    {
        isDynamic = true;
    }

    /**
     * The position key of this gob where it stands now: {hash, grid id, in-grid coord}, or null while
     * its grid is not loaded. Uses the gob's OWN session map, not NUtils.getGameUI(): gobs are ticked
     * from OCache.ctick via parallelStream, so on those worker threads ThreadLocalUI is unset and
     * getGameUI() falls back to the *active* (foreground) session. For a background session that made
     * the hash/grid_id be computed against a foreign MCache, which broke portal identification
     * (ChunkPortal.gobHash) for bots.
     */
    private Object[] computePlace()
    {
        MCache map = (parent.glob != null) ? parent.glob.map : null;
        if (map == null)
            return null;
        Coord pltc = (new Coord2d(parent.rc.x / MCache.tilesz.x, parent.rc.y / MCache.tilesz.y)).floor();
        synchronized (map.grids)
        {
            if (!map.grids.containsKey(pltc.div(cmaps)))
                return null;
            MCache.Grid g = map.getgridt(pltc);
            Coord coord = (parent.rc.sub(g.ul.mul(Coord2d.of(11, 11)))).floor(posres);
            String h = NUtils.calculateSHA256(name + g.id + coord.toString());
            return new Object[]{h, g.id, coord};
        }
    }

    /**
     * Remembers what the player lifts, for the Carrier window's "Seen lifted" buttons: once per gob,
     * the first time it is seen following this session's player.
     */
    private void noteLiftedByPlayer()
    {
        if (liftNoted || name == null || !name.startsWith("gfx/terobjs/"))
            return;
        Following fl = parent.getattr(Following.class);
        if (fl == null || fl.tgt != NUtils.playerID() || parent.glob != NUtils.getGameUI().ui.sess.glob)
            return;
        liftNoted = true;
        nurgling.tools.LiftSeen.note(name);
    }

    public void tick(double dt)
    {
        if (NUtils.getGameUI() != null)
        {
            // Process delayed overlay tasks - limit to avoid performance issues
            if (!delayedOverlayTasks.isEmpty()) {
                Iterator<DelayedOverlayTask> it = delayedOverlayTasks.iterator();
                int processedTasks = 0;
                final int MAX_TASKS_PER_TICK = 5; // Limit processing to avoid lag
                
                while (it.hasNext() && processedTasks < MAX_TASKS_PER_TICK)
                {
                    DelayedOverlayTask task = it.next();
                    if (task.condition.test(parent))
                    {
                        task.action.accept(parent);
                        it.remove();
                    }
                    processedTasks++;
                }
            }


            noteLiftedByPlayer();

            if (hash == null)
            {
                Object[] place = computePlace();
                if (place != null) {
                    hash = (String) place[0];
                    grid_id = (Long) place[1];
                    gcoord = (Coord) place[2];
                    parent.setattr(new NGlobalSearch(parent));
                }
            }
            else
            {
                if (localResUntil != 0)
                    restoreLocalResQuality();
                if (liftableStorage == null && name != null)
                    liftableStorage = name.equals("gfx/terobjs/barrel")
                            || nurgling.areas.NContext.contcaps.containsKey(name);
                if (Boolean.TRUE.equals(liftableStorage))
                {
                    if (parent.getattr(Following.class) != null)
                    {
                        carried = true;
                        restoreAt = 0;
                    }
                    else if (carried)
                    {
                        // Put down: let the position settle, then re-key where it stands
                        carried = false;
                        restoreAt = System.currentTimeMillis() + REHASH_SETTLE_MS;
                    }
                    else if (restoreAt != 0 && System.currentTimeMillis() >= restoreAt)
                    {
                        Object[] place = computePlace();
                        if (place != null)
                        {
                            restoreAt = 0;
                            String oldKey = storageHash();
                            String newKey = (String) place[0];
                            if (!newKey.equals(oldKey))
                            {
                                storageGridId = (Long) place[1];
                                storageCoord = (Coord) place[2];
                                storageHash = newKey.equals(hash) ? null : newKey;
                                bulkSeenAt = 0;
                                NCore.moveStoredContainer(oldKey, newKey, storageGridId(), storageCoord().toString());
                            }
                        }
                    }
                }
                if (hash != null && "gfx/terobjs/barrel".equals(name))
                    nurgling.widgets.BulkStorageWindowExtension.observeBarrel(parent);
            }


//            Gob player = NUtils.player();
//            if(player!=null && parent.id == player.id) {
//                if ((Boolean) NConfig.get(NConfig.Key.player_box)) {//9*9 around player
//                        parent.addcustomol(new NPlayerBoxOverlay(parent));
//                } else {
//                    Gob.Overlay col = parent.findol(NPlayerBoxOverlay.class);
//                    if (col != null) col.remove();
//                }
//
//                if ((Boolean) NConfig.get(NConfig.Key.player_fov)) {//FOV render
//                    parent.addcustomol(new NRenderBoxOverlay(parent));
//                } else {
//                    Gob.Overlay col = parent.findol(NRenderBoxOverlay.class);
//                    if (col != null) col.remove();
//                }
//
//                if ((Boolean) NConfig.get(NConfig.Key.gridbox)) {//grid borders
//                    parent.addcustomol(new NGridBoxOverlay(parent));
//                } else {
//                    Gob.Overlay col = parent.findol(NGridBoxOverlay.class);
//                    if (col != null) col.remove();
//                }
//            }

            // Quest highlighting is per-session: resolve the gob's OWNING session rather than
            // NUtils.getGameUI() (the on-screen session), because gob ticks run on pool threads
            // with no UI binding. Reading a shared/active questinfo would highlight one character's
            // quest targets in every session.
            NGameUI questOwner = ownerGui(parent);
            if (questOwner != null && questOwner.questinfo != null)
            {
                NQuestInfo qi = questOwner.questinfo;
                int nlu = qi.lastUpdate.get();
                if (nlu > lastUpdate)
                {
                    NQuestInfo.MarkerInfo markerInfo;
                    if ((markerInfo = qi.getMarkerInfo(questOwner, parent)) != null)
                    {
                        parent.addcustomol(new NQuestGiver(parent, markerInfo));
                    }
                    if (cachedQuestNotified)
                    {
                        if (qi.isForageTarget(name))
                        {
                            parent.addcustomol(new NQuestTarget(parent, false, qi));
                        } else if (qi.isHuntingTarget(name))
                        {
                            parent.addcustomol(new NQuestTarget(parent, true, qi));
                        }
                    }
                    lastUpdate = nlu;
                }
            }
            if (cachedLpassistent)
            {
                // NObjHarvestOl handles display itself (tints its own icon(s)) once this gob
                // type's always-visible harvest overlay is on - don't show a second marker.
                boolean covered = cachedHarvestSpec != null && Boolean.TRUE.equals(NConfig.get(cachedHarvestSpec.masterToggle()));
                // Test for an existing marker before running the discovery scan, not after:
                // addcustomol() discards a duplicate, but only once we've already paid for the
                // scan and for constructing the marker (which resolves its icon). NLPassistant
                // takes itself off again from its own tick() once nothing is left to find.
                if (!covered && parent.findol(NLPassistant.class) == null)
                {
                    try
                    {
                        if (LpExplorer.hasUndiscoveredProduct(parent))
                        {
                            parent.addcustomol(new NLPassistant(parent));
                        }
                    }
                    catch (Loading l)
                    {
                        // Sprite still loading, try again next tick.
                    }
                }
            }
        }
    }

    public static Gob getDummy(Coord2d rc, double a, String resName)
    {
        Gob res = new Gob(null, rc, -1);
        if (resName != null)
            res.ngob.hitBox = NHitBox.findCustom(resName);
        res.a = a;
        return res;
    }

    public static Gob getDummy(Coord2d rc, double a, NHitBox hb)
    {
        Gob res = getDummy(rc, a, (String) null);
        res.ngob.hitBox = hb;
        res.ngob.isDynamic = true;
        return res;
    }

    public Materials mats(Mapping mapping)
    {
        // Skip material replacement for ghost gobs to prevent lag
        if (parent.getattr(GhostAlpha.class) != null) {
            return null;
        }
        
        Material mat = null;
        Materials originalMaterials = null;
        if (mapping instanceof Materials)
        {
            originalMaterials = (Materials) mapping;
            mat = originalMaterials.mats.get(0);
        }
        if (name != null)
        {
            int maskValue = customMask ? mask() : (int) getModelAttribute();
            MaterialFactory.Status status = MaterialFactory.getStatus(name, maskValue);

            if (status == MaterialFactory.Status.NOTDEFINED) {
                return null;
            }

            if (!altMats.containsKey(status))
            {
                Map<Integer, Material> mats = MaterialFactory.getMaterials(name, status, mat);
                if (mats != null) {
                    altMats.put(status, new Materials(parent, mats));
                }
            }

            Materials result = altMats.get(status);
            return result;
        }
        return null;
    }

    HashMap<MaterialFactory.Status, Materials> altMats = new HashMap<>();
    private Integer cachedMask = null; // Cache mask value for dframe/barrel to avoid race condition


    public void addol(Gob.Overlay ol)
    {
        if (name != null)
            if (name.equals("gfx/terobjs/dframe") || name.equals("gfx/terobjs/barrel"))
            {
                if (ol.spr != null && ol.spr.res != null)
                {
                    // Calculate and cache the mask value immediately
                    cachedMask = calculateMask();

                    altMats.clear();
                    customMask = true;
                    parent.delattr(Materials.class);
                    
                    // Try sync recreation first, defer if textures not ready
                    Drawable dr = parent.getattr(Drawable.class);
                    if (dr instanceof ResDrawable) {
                        ResDrawable rd = (ResDrawable) dr;
                        parent.delattr(Drawable.class);
                        
                        try {
                            // Try sync recreation
                            parent.setattr(new ResDrawable(parent, rd.res, rd.sdt, false));
                        } catch (Exception e) {
                            // Texture not ready, defer it
                            parent.glob.loader.defer(() -> {
                                parent.setattr(new ResDrawable(parent, rd.res, rd.sdt, false));
                            }, null);
                        }
                    }
                }
            }
        Sprite spr = ol.spr;
        if (spr != null)
        {
            Resource res = spr.res;
            if (res != null)
            {
                if (res.name.equals("gfx/fx/dowse"))
                {
                    NProspecting.overlay(parent, ol);
                    // Also add vectors directly (overlay only adds if QUALITIES not empty)
                    tryAddTrackingVectors(parent, ol);
                }
                // Also handle tracking overlays - check for any overlay with a1/a2 fields
                else if (res.name.contains("track"))
                {
                    // Try to extract a1/a2 and add vectors even without quality
                    tryAddTrackingVectors(parent, ol);
                }
            }
        }
    }

    /**
     * Attempts to add tracking vectors for any overlay that has a1/a2 angle fields.
     * Used for tracking effects that don't go through the NProspecting system.
     */
    private void tryAddTrackingVectors(Gob gob, Gob.Overlay ol) {
        try {
            double a1 = NProspecting.getFieldValueDouble(ol.spr, "a1");
            double a2 = NProspecting.getFieldValueDouble(ol.spr, "a2");

            // Only add if we got valid angles
            if (a1 != 0 || a2 != 0) {
                NProspecting.addConeVectors(gob, a1, a2);
            }
        } catch (Exception e) {
            // Silently ignore - overlay doesn't have the expected fields
        }
    }

    public void removeol(Gob.Overlay ol)
    {
        if (name != null)
            if (name.equals("gfx/terobjs/dframe") || name.equals("gfx/terobjs/barrel"))
            {
                if (ol.spr != null && ol.spr.res != null)
                {
                    // Check if there are other sprite overlays remaining
                    boolean hasOtherSpriteOverlays = false;
                    for (Gob.Overlay other : parent.ols) {
                        if (other != ol && other.spr != null && other.spr.res != null) {
                            hasOtherSpriteOverlays = true;
                            break;
                        }
                    }
                    
                    // Update cache based on remaining overlays
                    if (!hasOtherSpriteOverlays) {
                        cachedMask = 0; // Set to FREE
                    }
                    
                    altMats.clear();
                    customMask = true;
                    parent.delattr(Materials.class);
                    
                    // Try sync recreation first, defer if textures not ready
                    Drawable dr = parent.getattr(Drawable.class);
                    if (dr instanceof ResDrawable) {
                        ResDrawable rd = (ResDrawable) dr;
                        parent.delattr(Drawable.class);
                        
                        try {
                            // Try sync recreation
                            parent.setattr(new ResDrawable(parent, rd.res, rd.sdt, false));
                        } catch (Exception e) {
                            // Texture not ready, defer it
                            parent.glob.loader.defer(() -> {
                                parent.setattr(new ResDrawable(parent, rd.res, rd.sdt, false));
                            }, null);
                        }
                    }
                }
            }
    }

    private int calculateMask()
    {
        if (name.equals("gfx/terobjs/dframe"))
        {
            for (Gob.Overlay ol : parent.ols)
            {
                if (ol.spr != null && ol.spr.res != null)
                {
                    // Check if item is blood/fishraw/windweed (but not dry windweed)
                    if (NParser.isIt(ol, new NAlias("-blood", "-fishraw", "-windweed")) && !NParser.isIt(ol, new NAlias("-windweed-dry")))
                    {
                        return 1;
                    } else
                    {
                        return 2;
                    }
                }
            }
            return 0;
        } else if (name.equals("gfx/terobjs/barrel"))
        {
            for (Gob.Overlay ol : parent.ols)
            {
                if (ol.spr != null && ol.spr.res != null)
                {
                    return 4;
                }
            }
            return 0;
        } else if (name.equals("gfx/terobjs/cheeserack"))
        {
            int counter = 0;
            for (Gob.Overlay ol : parent.ols)
            {
                if (ol.spr instanceof Equed)
                {
                    counter++;
                }
            }
            if (counter == 3)
                return 2;
            else if (counter != 0)
                return 1;
            return 0;
        }
        return -1;
    }

    public int mask()
    {
        // Ensure customMask is set for barrel/dframe (ttubs use message flags)
        if (name != null && (name.contains("gfx/terobjs/barrel") || name.contains("gfx/terobjs/dframe"))) {
            if (!customMask) {
                customMask = true;
            }
        }
        if (name.equals("gfx/terobjs/dframe") || name.equals("gfx/terobjs/barrel"))
        {
            // Use cached mask if available to avoid race condition
            if (cachedMask != null) {
                return cachedMask;
            }
        }
        
        if (name.equals("gfx/terobjs/dframe"))
        {
            for (Gob.Overlay ol : parent.ols)
            {
                if (ol.spr != null && ol.spr.res != null)
                {
                    // Check if item is blood/fishraw/windweed (but not dry windweed)
                    if (NParser.isIt(ol, new NAlias("-blood", "-fishraw", "-windweed")) && !NParser.isIt(ol, new NAlias("-windweed-dry")))
                    {
                        return 1;
                    } else
                    {
                        return 2;
                    }
                }
            }
            return 0;
        } else if (name.equals("gfx/terobjs/barrel"))
        {
            for (Gob.Overlay ol : parent.ols)
            {
                if (ol.spr != null && ol.spr.res != null)
                {
                    return 4;
                }
            }
            return 0;
        } else if (name.equals("gfx/terobjs/cheeserack"))
        {
            int counter = 0;
            for (Gob.Overlay ol : parent.ols)
            {
                if (ol.spr instanceof Equed)
                {
                    counter++;
                }
            }
            if (counter == 3)
                return 2;
            else if (counter != 0)
                return 1;
            return 0;
        }
        return -1;
    }

    private String getEquedResource(Gob.Overlay ol)
    {
        if (ol.spr instanceof Equed)
        {
            try
            {
                Field esprField = Equed.class.getDeclaredField("espr");
                esprField.setAccessible(true);
                Sprite espr = (Sprite) esprField.get(ol.spr);
                if (espr != null && espr.res != null)
                {
                    return espr.res.name;
                }
            }
            catch (Exception e)
            {
                return "ERR:" + e.getMessage();
            }
        }
        return "N/A";
    }

    private String getEquedDetails(Gob.Overlay ol)
    {
        StringBuilder sb = new StringBuilder();
        // Extract raw sdt bytes from OlSprite
        if (ol.sm instanceof OCache.OlSprite)
        {
            OCache.OlSprite os = (OCache.OlSprite) ol.sm;
            sb.append("olSdt=[");
            for (int i = 0; i < os.sdt.length; i++)
            {
                if (i > 0) sb.append(",");
                sb.append(os.sdt[i] & 0xFF);
            }
            sb.append("]");
        }
        // Extract espr details
        if (ol.spr instanceof Equed)
        {
            try
            {
                Field esprField = Equed.class.getDeclaredField("espr");
                esprField.setAccessible(true);
                Sprite espr = (Sprite) esprField.get(ol.spr);
                if (espr != null)
                {
                    sb.append(" esprClass=").append(espr.getClass().getName());
                    sb.append(" esprRes=").append(espr.res != null ? espr.res.name : "null");
                    // Dump all fields on the espr
                    for (Field f : espr.getClass().getDeclaredFields())
                    {
                        f.setAccessible(true);
                        try
                        {
                            Object val = f.get(espr);
                            String valStr = (val != null) ? val.toString() : "null";
                            if (valStr.length() > 100) valStr = valStr.substring(0, 100) + "...";
                            sb.append(" espr.").append(f.getName()).append("=").append(valStr);
                        }
                        catch (Exception e)
                        {
                            sb.append(" espr.").append(f.getName()).append("=ERR");
                        }
                    }
                }
            }
            catch (Exception e)
            {
                sb.append(" esprERR=").append(e.getMessage());
            }
        }
        return sb.toString();
    }
}
