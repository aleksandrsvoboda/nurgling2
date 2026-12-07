package nurgling;

import haven.*;
import haven.render.RenderTree;

import static haven.MCache.cmaps;
import static haven.MCache.tilesz;

import haven.Composite;
import haven.res.ui.gobcp.Gobcopy;
import haven.BuddyWnd;
import nurgling.actions.QuickActionBot;
import nurgling.actions.bots.ScenarioRunner;
import nurgling.contextmenu.GobContextAction;
import nurgling.contextmenu.GobContextRegistry;
import nurgling.contextmenu.NTileContextMenu;
import nurgling.contextmenu.TileContextAction;
import nurgling.contextmenu.TileContextRegistry;
import nurgling.areas.*;
import nurgling.conf.QuickActionPreset;
import nurgling.sessions.ThreadLocalUI;
import nurgling.contextmenu.NGobContextMenu;
import nurgling.widgets.options.QuickActions;
import nurgling.overlays.*;
import nurgling.overlays.map.*;
import nurgling.navigation.NavChunk;
import nurgling.navigation.ChunkNavManager;
import nurgling.navigation.ChunkPortal;
import nurgling.navigation.MilestoneTracker;
import nurgling.scenarios.Scenario;
import nurgling.headless.Headless;
import nurgling.tasks.WaitForMapGridLoad;
import nurgling.tasks.WaitForMapLoadNoCoord;
import nurgling.tools.*;
import nurgling.widgets.NAreasWidget;
import nurgling.widgets.NMiniMap;
import nurgling.widgets.NZoneMeasureTool;
import nurgling.NConfig;
import nurgling.styles.TooltipStyle;

import java.awt.Color;
import java.awt.event.KeyEvent;
import java.awt.image.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;

public class NMapView extends MapView implements Widget.CursorQuery.Handler
{
    public static final KeyBinding kb_quickaction = KeyBinding.get("quickaction", KeyMatch.forcode(KeyEvent.VK_Q, 0));
    public static final KeyBinding kb_quickignaction = KeyBinding.get("quickignaction", KeyMatch.forcode(KeyEvent.VK_Q, 1));
    public static final KeyBinding kb_mousequickaction = KeyBinding.get("mousequickaction", KeyMatch.forcode(KeyEvent.VK_Q, KeyMatch.M));
    public static final KeyBinding kb_displaypbox = KeyBinding.get("pgridbox",  KeyMatch.nil);
    public static final KeyBinding kb_displayfov = KeyBinding.get("pfovbox",  KeyMatch.nil);
    public static final KeyBinding kb_displaygrid = KeyBinding.get("gridbox",  KeyMatch.nil);
    public static final KeyBinding kb_togglebb = KeyBinding.get("togglebb",  KeyMatch.forcode(KeyEvent.VK_N, KeyMatch.C));
    public static final KeyBinding kb_cyclebbmode = KeyBinding.get("cyclebbmode",  KeyMatch.forcode(KeyEvent.VK_N, KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_togglenature = togglenatureBinding();

    /**
     * The minimap panel used to carry its own "mwnd_nature" binding for the same action. That id is
     * gone, so move whatever the user had bound to it across once rather than silently discarding
     * their customisation.
     */
    private static KeyBinding togglenatureBinding() {
        String legacy = Utils.getpref("keybind/mwnd_nature", "");
        if(!legacy.isEmpty() && Utils.getpref("keybind/togglenature", "").isEmpty()) {
            Utils.setpref("keybind/togglenature", legacy);
            Utils.setpref("keybind/mwnd_nature", "");
        }
        return KeyBinding.get("togglenature", KeyMatch.forcode(KeyEvent.VK_H, KeyMatch.C));
    }
    public static final KeyBinding kb_cleardmg = KeyBinding.get("cleardmg", KeyMatch.forcode(KeyEvent.VK_D, KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_flatworld = KeyBinding.get("flatworld", KeyMatch.forcode(KeyEvent.VK_F, KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_beehiveradius = KeyBinding.get("beehiveradius", KeyMatch.nil);
    public static final KeyBinding kb_troughradius = KeyBinding.get("troughradius", KeyMatch.nil);
    public static final KeyBinding kb_moundbedradius = KeyBinding.get("moundbedradius", KeyMatch.nil);
    public static final KeyBinding kb_minesupportradius = KeyBinding.get("minesupportradius", KeyMatch.nil);
    public static final KeyBinding kb_storageicons = KeyBinding.get("storageicons", KeyMatch.nil);
    public static final int MINING_OVERLAY = - 1;
    public NGlobalCoord lastGC = null;

    public final List<NMiniMap.TempMark> tempMarkList = new ArrayList<NMiniMap.TempMark>();

    // Route point dragging state
    private UI.Grab dragGrab = null;
    // Chunk navigation manager - owned by NMapView, not a singleton
    private ChunkNavManager chunkNavManager;
    // Milestone travel recorder - always ticking; recording itself is armed explicitly via RecordMilestoneAction.
    private final MilestoneTracker milestoneTracker = new MilestoneTracker();

    public MilestoneTracker getMilestoneTracker() {
        return milestoneTracker;
    }

    // Track areas that were deleted locally to prevent restoration during sync
    private final Set<Integer> locallyDeletedAreas = new HashSet<>();

    // Grid wall overlay: a single combined-mesh overlay covering all loaded grids
    private NGridWallOverlay gridWallOverlay = null;
    private RenderTree.Slot gridWallSlot = null;
    private Set<Coord> gridWallLastCoords = null;
    private Color gridWallLastColor = null;
    private Color gridDiagonalLastColor = null;
    private static final Color GRID_WALL_DEFAULT_COLOR = new Color(255, 140, 0, 217);
    private static final Color GRID_DIAGONAL_DEFAULT_COLOR = new Color(0, 190, 255, 217);

    /** Base planner wall mode: draws walls when the planner is open and a wall's cornerpost is being placed. */
    public final nurgling.planning.walls.WallDrawTool wallTool = new nurgling.planning.walls.WallDrawTool(this);
    /** Squad selection, rings and Commander-mode input for this view; acts only while this is the viewpoint. */
    public final nurgling.sessions.squad.SquadView squadView = new nurgling.sessions.squad.SquadView(this);
    /** The commander camera, ghost markers and keep-visible brush for this view; acts only while this is on screen. */
    public final nurgling.sessions.commander.CommanderView commanderView = new nurgling.sessions.commander.CommanderView(this);

    /** Drop the current placement as a ghost in the commander's planner layer (made when there is none). */
    private boolean commanderGhost() {
        Loader.Future<Plob> pl = this.placing;
        if (pl == null || !pl.done())
            return false;
        Plob plob = pl.get();
        ResDrawable rd = plob.getattr(ResDrawable.class);
        if (rd == null || rd.res == null)
            return false;
        try {
            nurgling.planning.PlanningLayerManager plm = NUtils.getUI().core.planningLayer;
            nurgling.sessions.commander.CommanderActions.ensureGhostLayer(plm);
            String resName = rd.res.get().name;
            byte[] sdtBytes = (rd.sdt != null) ? rd.sdt.clone().bytes() : null;
            plm.addGhost(resName, sdtBytes, plob.rc, plob.a);
            /* Keep placing more of the same, like the planner: right-click or Esc ends. */
            return true;
        } catch (Loading l) {
            return true;
        }
    }

    /** Cancel what is being placed (a right-click does the same). True when something was. */
    public boolean cancelPlacing() {
        Loader.Future<Plob> pl = this.placing;
        if (pl == null)
            return false;
        if (pl.done()) {
            Plob p = pl.get();
            wdgmsg("place", p.rc.floor(OCache.posres), (int) Math.round(p.a * 32768 / Math.PI), 3, 0);
        }
        uimsg("unplace");
        return true;
    }

    public NMapView(Coord sz, Glob glob, Coord2d cc, long plgob)
    {
        super(sz, glob, cc, plgob);
        for(int i = 0 ; i < MCache.customolssize; i++)
        toggleol("hareas", true);
        toggleol("minesup", true);
        basic.add(glob.oc.paths);
    }

    /**
     * Initialize profile-aware components with genus
     */
    public void initializeWithGenus(String genus) {
        // Initialize ChunkNav system for this world
        try {
            if (chunkNavManager == null) {
                chunkNavManager = new ChunkNavManager();
            }
            chunkNavManager.initialize(genus, (NUI) ui);
        } catch(Exception e) {
            System.err.println("NMapView: Error initializing ChunkNavManager: " + e.getMessage());
        }
    }

    /**
     * Get the chunk navigation manager for this map view.
     * @return The ChunkNavManager instance, or null if not initialized
     */
    public ChunkNavManager getChunkNavManager() {
        return chunkNavManager;
    }

    final HashMap<String, String> ttip = new HashMap<>();
    final ArrayList<String> tlays = new ArrayList<>();
    final HashMap<String, BufferedImage> cachedImages = new HashMap<>();
    long lastTooltipUpdate = 0;
    final long tooltipThrottleTime = 100; // milliseconds for throttling
    TexI oldttip = null;
    /** Lays out and draws the cheese rack panels so they don't cover each other; also their hover tooltips. */
    public final nurgling.overlays.NCheeseRackPanels cheeseRackPanels = new nurgling.overlays.NCheeseRackPanels();

    // Cached foundries for inspect tooltip
    private static Text.Foundry inspectLabelFoundry = null;
    private static Text.Foundry inspectValueFoundry = null;
    public AtomicBoolean isAreaSelectionMode = new AtomicBoolean(false);
    /** An area or Base planner preset being placed, which takes the map's clicks and keys until it is done. */
    public PresetPlacer presetPlacer = null;
    public AtomicBoolean isGobSelectionMode = new AtomicBoolean(false);
    public AtomicBoolean isChatAreaSharingMode = new AtomicBoolean(false); // For Alt+Ctrl+LMB chat sharing
    public NArea.Space areaSpace = null;
    public Pair<Coord, Coord> currentSelectionCoords = null;  // Current selection coords during dragging
    public boolean rotationRequested = false;  // Flag to request rotation during area selection
    public Gob selectedGob = null;

    // Zone measure tool state
    public boolean zoneMeasureMode = false;
    public boolean zoneClearMode = false;
    public NZoneMeasureTool zoneMeasureTool = null;
    public static boolean isRecordingRoutePoint = false;

    public HashMap<Long, Gob> dummys = new HashMap<>();
    public HashMap<Long, Gob> routeDummys = new HashMap<>();
    public HashMap<Long, Gob> portalDummys = new HashMap<>();
    private MinesweeperOverlay minesweeperOverlay;

    /**
     * Ask the minesweeper overlay to re-read its memory and redraw, rather than waiting for
     * the next periodic pass. Called when something starts that the player wants the mine
     * state for. Safe from a bot thread; the redraw happens on the next tick.
     */
    public void restoreMinesweeperOverlay() {
        if (minesweeperOverlay == null) {
            minesweeperOverlay = new MinesweeperOverlay();
        }
        minesweeperOverlay.requestRestore();
    }


    // Destination point for path line (set by click)
    public Coord3f clickDestination = null;
    // Counter for frames when player stopped moving (for delayed line clearing)
    private int pathLineStoppedFrames = 0;
    
    // Track if overlays have been initialized to avoid repeated initialization checks
    private boolean overlaysInitialized = false;

    // Directional vectors for triangulation (fixed position, not following player)
    // Using CopyOnWriteArrayList for thread safety - render thread iterates while game thread modifies
    public java.util.List<nurgling.tools.DirectionalVector> directionalVectors = new java.util.concurrent.CopyOnWriteArrayList<>();

    // Marker line system (lines to selected marker icon - follows player)
    public MiniMap.DisplayMarker selectedMarker = null;
    public Coord selectedMarkerTileCoords = null;
    public NMarkerLineOverlay markerLineOverlay = null;
    private RenderTree.Slot markerLineSlot = null;

    public static boolean hitNWidgetsInfo(Coord pc, int button) {
        boolean isFound = false;
        NMapView mapView = (NMapView)NUtils.getGameUI().map;
        synchronized (mapView.dummys) {
        for(Long gobid: mapView.dummys.keySet())
        {
            Gob gob = Finder.findGob(gobid);
            Gob.Overlay ol;
            if(gob!=null && (ol = gob.findol(NAreaLabel.class))!=null)
            {
                NAreaLabel al = (NAreaLabel) ol.spr;
                if(al.isect(pc)) {
                    isFound = true;
                    for (NArea area : ((NMapView) NUtils.getGameUI().map).glob.map.areas.values()) {
                        if(area.gid == gobid)
                        {
                            NUtils.getGameUI().areas.showPath(area.path);

                            for(NAreasWidget.AreaItem ai: NUtils.getGameUI().areas.al.items())
                            {
                                if(ai.area!=null && ai.area.gid == gobid) {
                                    NUtils.getGameUI().areas.al.sel = ai;
                                    NUtils.getGameUI().areas.al.display(ai);
                                    NUtils.getGameUI().areas.select(area.id);
                                    // Right-click on the world label opens the same
                                    // context menu as right-clicking the list row.
                                    if(button == 3) {
                                        ai.optsAt(NUtils.getUI().mc);
                                    }
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        }
        } // synchronized (mapView.dummys)
        return isFound;
    }

    private nurgling.render.NPostFX.Manager postfx = null;
    private volatile nurgling.render.PointShadows pshadows = null;

    /* Photo mode: focus on the clicked point of the map. */
    private void photofocus(Coord2d mc) {
        try {
            float z = (float) glob.map.getcz(mc);
            haven.render.Camera cam = basic.state().get(haven.render.Homo3D.cam);
            if (cam == null)
                return;
            float[] e = cam.fin(Matrix4f.id).mul4(new float[] {(float) mc.x, (float) -mc.y, z, 1});
            nurgling.render.Photo.focus = Math.max(1, -e[2]);
        } catch (Loading l) {
        }
    }

    private Tex photohint = null;

    /* Photo mode's hint, fading out after a few seconds. */
    private void drawphoto(GOut g) {
        if (!nurgling.render.Photo.on)
            return;
        double t = Utils.rtime() - nurgling.render.Photo.since;
        if (t > 6)
            return;
        if (photohint == null)
            photohint = new Text.Foundry(Text.sans, 14).aa(true).renderstroked(nurgling.i18n.L10n.get("photo.hint"), java.awt.Color.WHITE, java.awt.Color.BLACK).tex();
        float a = (float) Math.min(1, (6 - t) / 1.5);
        g.chcolor(255, 255, 255, (int) (a * 255));
        g.aimage(photohint, new Coord(sz.x / 2, UI.scale(40)), 0.5, 0);
        g.chcolor();
    }

    @Override
    public boolean mousewheel(MouseWheelEvent ev) {
        /* Photo mode: shift and the wheel set how soft the blur is. */
        if (nurgling.render.Photo.on && ui.modshift) {
            float a = nurgling.render.Photo.aperture * (float) Math.pow(1.15, -ev.a);
            nurgling.render.Photo.aperture = Math.max(0.15f, Math.min(4f, a));
            return (true);
        }
        return (super.mousewheel(ev));
    }

    /* Graphics options: shadows from torches, fires and other point lights. */
    private void updpshadows() {
        nurgling.render.NGfx.Settings graphics = nurgling.render.NGfx.effective(ui.getenv());
        int n = graphics.bettershadows ? 2 : 0;
        if ((n <= 0) || (instancer == null)) {
            if (pshadows != null) {
                basic(nurgling.render.PointShadows.class, null);
                retire(pshadows);
                pshadows = null;
            }
            return;
        }
        if ((pshadows == null) || (pshadows.master() != instancer)) {
            retire(pshadows);
            pshadows = new nurgling.render.PointShadows(instancer);
        }
        Coord3f cc;
        try {
            cc = getcc().invy();
        } catch (Loading l) {
            return;
        }
        basic(nurgling.render.PointShadows.class, pshadows.update(lights, cc, n, 512, null));
    }

    @Override
    protected void maindraw(haven.render.Render out) {
        nurgling.render.PointShadows ps = pshadows;
        if (ps != null)
            ps.draw(out);
        super.maindraw(out);
    }

    @Override
    public void draw(GOut g) {
        g = bridgescene(g);
        // Initialize overlays only once on first draw (when GameUI is ready)
        if (!overlaysInitialized) {
            getRockTileOverlay(); // Initialize rock tile highlighting overlay
            // getShortWallCapOverlay(); // No longer needed - NCaveTile renders caps directly
            overlaysInitialized = true;
        }

        // Graphics options: keep the post-processing chain in sync with the settings.
        if (postfx == null)
            postfx = new nurgling.render.NPostFX.Manager(this, this::basic, () -> {
                haven.render.DrawList list = haven.render.DeferredDrawList.unwrap(back);
                if (list instanceof haven.render.vk.VkDrawList)
                    ((haven.render.vk.VkDrawList) list).refresh();
            });
        postfx.sync(g.out.env());
        // Use this view's effective settings and one immutable camera per draw.
        // UI ticks do not advance the temporal sampling sequence.
        camstate(nurgling.render.Temporal.cameraFrame(this, rendersz(), camera,
                nurgling.render.NGfx.effective(g.out.env()).taa));
        updpshadows();
        postfx.tick(this, (amblight == null) ? -1 : lights.index(amblight));


        super.draw(g);
        cheeseRackPanels.draw(g);
        drawphoto(g);
        synchronized (dummys) {
            for (Gob dummy : dummys.values()) {
                dummy.gtick(g.out);
            }
        }
        
        // Draw path line from player to click destination
        if((Boolean)NConfig.get(NConfig.Key.showPathLine)) {
            try {
                Gob player = player();
                if (player != null && clickDestination != null) {
                    // Check if player is actually moving (not just has Moving attribute)
                    Moving m = player.getattr(Moving.class);
                    boolean isMoving = false;
                    if (m != null && (m instanceof LinMove || m instanceof Following)) {
                        // Check actual movement speed
                        double speed = m.getv();
                        isMoving = speed > 0.01; // Consider moving if speed > threshold
                    }
                    
                    if (isMoving) {
                        // Player is moving - draw line to click destination and reset counter
                        pathLineStoppedFrames = 0;
                        Coord playerc = screenxf(player.getc()).round2();
                        Coord destc = screenxf(clickDestination).round2();
                        if (playerc != null && destc != null) {
                            // Get line settings from config
                            Object widthObj = NConfig.get(NConfig.Key.pathLineWidth);
                            int lineWidth = (widthObj instanceof Number) ? ((Number) widthObj).intValue() : 4;
                            java.awt.Color lineColor = NConfig.getColor(NConfig.Key.pathLineColor, java.awt.Color.YELLOW);
                            // Draw black outline
                            g.chcolor(java.awt.Color.BLACK);
                            g.line(playerc, destc, lineWidth + 2);
                            // Draw colored core
                            g.chcolor(lineColor);
                            g.line(playerc, destc, lineWidth);
                            // Reset color
                            g.chcolor();
                        }
                    } else {
                        // Player not moving - count frames (delay for direction changes)
                        pathLineStoppedFrames++;
                        if (pathLineStoppedFrames > 10) {
                            // Player stopped for more than 10 frames - clear destination
                            clickDestination = null;
                            pathLineStoppedFrames = 0;
                        }
                    }
                }
            } catch (Exception e) {
                // Silently ignore errors
            }
        }

        // Route waypoints and Forager's detour trail are now drawn by NWaypointOverlay instead.

        commanderView.draw(g);
        squadView.draw(g);
    }



    /* ---- Movement waypoints on the ground --------------------------------
     * The alt+click waypoint queue is drawn by NWaypointOverlay, which lives in the
     * render tree so the path and its rings are real 3D geometry (occluded by hills
     * and buildings, with a faint always-visible ghost pass). This class keeps the
     * pointer state - what is hovered, what is being dragged and where the drag
     * started - and feeds it to the overlay. */

    private nurgling.overlays.NWaypointOverlay wpOverlay = null;
    private RenderTree.Slot wpOverlaySlot = null;
    private UI.Grab wpGrab = null;
    private long wpDragId = -1;
    private long wpHoverId = -1;
    private Coord2d wpDragOrigin = null;
    private volatile boolean wpDragPending = false;

    public long wpDragId() {return(wpDragId);}
    public long wpHoverId() {return(wpHoverId);}
    public Coord2d wpDragOrigin() {return(wpDragOrigin);}

    /* ---- Press-and-hold steering ------------------------------------------
     * With the hold-to-move setting on, keeping the left button down re-sends the
     * ground under the pointer as a move command, so the character follows the
     * cursor instead of stopping at the one spot that was clicked. The press itself
     * stays the ordinary click it has always been - this only adds what happens
     * while the button is still down. */

    private final nurgling.HoldToMove holdMove = new nurgling.HoldToMove();
    private UI.Grab holdGrab = null;

    /** Can a plain left press start hold-to-move right now? Everything else owns the button first. */
    private boolean canHoldSteer() {
        return(nurgling.HoldToMove.enabled() && (holdGrab == null) && (wpGrab == null)
               && (placing == null) && (selection == null)
               && !isAreaSelectionMode.get() && !isGobSelectionMode.get()
               && !zoneMeasureMode && !zoneClearMode && !isRecordingRoutePoint);
    }

    private void armHoldSteer(Coord c) {
        // Until the click test comes back, assume the press landed on an object: re-sampling
        // would cancel the interaction it just started. Bare ground clears the flag, which is
        // what lets the character keep walking while the pointer is held still.
        holdMove.arm(c, true);
        holdGrab = ui.grabmouse(this);
        new Hittest(c) {
            protected void hit(Coord pc, Coord2d mc, ClickData inf) {
                if(inf == null)
                    holdMove.allowIdleSteer();
            }
        }.run();
    }

    /**
     * Re-target the character at the ground under the given screen point. The map hit test
     * is asynchronous, so only one sample is in flight at a time; the rest of the pacing
     * (rate limit, minimum distance) lives in HoldToMove.
     */
    private void steerHold(Coord c) {
        if((ui.modflags() != 0) || !holdMove.due())
            return;
        // The grab keeps delivering pointer positions after the cursor has left the view;
        // clamping keeps steering towards that edge instead of hit-testing off-screen.
        Coord cc = new Coord(Utils.clip(c.x, 0, sz.x - 1), Utils.clip(c.y, 0, sz.y - 1));
        holdMove.begin();
        new Maptest(cc) {
            public void hit(Coord pc, Coord2d mc) {
                holdMove.done();
                if((holdGrab == null) || !holdMove.steering())
                    return;
                if(!holdMove.accept(mc, MCache.tilesz.x / 2))
                    return;
                NGameUI gui = NUtils.getGameUI();
                if((gui != null) && (gui.waypointMovementService != null))
                    gui.waypointMovementService.setSteerPaused(true);
                try {
                    clickDestination = new Coord3f((float)mc.x, (float)mc.y, glob.map.getzp(mc).z);
                } catch(Loading l) {
                    // Height not loaded yet - the path line just skips this sample.
                }
                wdgmsg("click", pc, mc.floor(OCache.posres), 1, 0);
            }

            public void nohit(Coord pc) {
                holdMove.done();
            }
        }.run();
    }

    /**
     * Keep steering while the button is held even when the pointer stays put: the camera
     * follows the character, so the ground under a still cursor keeps moving.
     */
    private void tickHoldSteer() {
        if((holdGrab == null) || !holdMove.steering())
            return;
        steerHold(ui.mc.sub(rootpos()));
    }

    private void endHoldSteer() {
        boolean steered = holdMove.steered();
        if(holdGrab != null) {
            holdGrab.remove();
            holdGrab = null;
        }
        holdMove.disarm();
        if(steered) {
            NGameUI gui = NUtils.getGameUI();
            if((gui != null) && (gui.waypointMovementService != null))
                gui.waypointMovementService.setSteerPaused(false);
        }
    }

    /** Draws chat map pings (@Point): ground glow in the render tree, rings in the 2D pass. */
    private nurgling.overlays.NPointPingOverlay pingOverlay = null;
    private RenderTree.Slot pingOverlaySlot = null;

    /** Saved fish locations' icons over their tiles (the "Show fish icons in the world" option). */
    private nurgling.overlays.NFishWorldIcons fishIcons = null;

    /* ---- Trail to searched-for storage -----------------------------------
     * The item search knows which containers hold what, and the containers table stores
     * the grid and in-grid offset of each one, so a match can be routed to even when its
     * gob is nowhere near loaded. The service owns the routing and caching; the overlay
     * just draws what it resolves. */
    private nurgling.navigation.StorageTrailService storageTrail = null;
    private nurgling.overlays.NStorageTrailOverlay storageTrailOverlay = null;
    private RenderTree.Slot storageTrailSlot = null;
    /**
     * Set once this view has been disposed. On logout, character switch or session close an
     * ancestor is destroy()ed, which rdispose()s its children without unlinking them, so this
     * widget can still be ticked after its services are gone. Volatile because in multi-session
     * the tick and the teardown need not be on the same thread.
     */
    private volatile boolean disposed = false;

    public nurgling.navigation.StorageTrailService getStorageTrailService() {
        return(storageTrail);
    }

    @Override
    public void dispose() {
        disposed = true;
        if(postfx != null) {postfx.dispose();postfx = null;}
        if(holdGrab != null) {
            holdGrab.remove();
            holdGrab = null;
            holdMove.disarm();
        }
        // The trail service owns a planning thread; without this it would outlive the
        // session that bound it and keep planning against a UI nobody is looking at.
        if(storageTrail != null) {
            storageTrail.shutdown();
            storageTrail = null;
        }
        super.dispose();
    }

    /** Create the overlays once the render tree is up, then let them refresh their geometry. */
    private void tickWorldOverlays() {
        /* Never rebuild the overlays after disposal: the trail service owns a planning thread, so
         * recreating it here would leak one per logout on top of the NPE it used to throw. */
        if(disposed || (basic == null))
            return;
        if(wpOverlay == null) {
            wpOverlay = new nurgling.overlays.NWaypointOverlay(this);
            wpOverlaySlot = basic.add(wpOverlay);
        }
        if(pingOverlay == null) {
            pingOverlay = new nurgling.overlays.NPointPingOverlay(this);
            pingOverlaySlot = basic.add(pingOverlay);
        }
        if(fishIcons == null) {
            fishIcons = new nurgling.overlays.NFishWorldIcons(this);
            basic.add(fishIcons);
        }
        if(storageTrailOverlay == null) {
            storageTrail = new nurgling.navigation.StorageTrailService(this);
            storageTrailOverlay = new nurgling.overlays.NStorageTrailOverlay(this, storageTrail);
            storageTrailSlot = basic.add(storageTrailOverlay);
        }
        wpOverlay.update();
        pingOverlay.update();
        fishIcons.update();
        storageTrail.tick();
        storageTrailOverlay.update();
    }

    /** True if wpid is a Forager milestone-anchor waypoint in the active route editor - those are static, not user-repositionable. */
    private boolean isForagerMilestoneAnchor(long wpid) {
        NGameUI gui = NUtils.getGameUI();
        if(gui == null || gui.activeRouteEditor == null)
            return false;
        nurgling.routes.ForagerPath route = gui.activeRouteEditor.getRoute();
        return route != null && wpid >= 0 && (int) wpid < route.waypoints.size()
                && route.waypoints.get((int) wpid).milestoneHash != null;
    }

    /** Id of the waypoint whose ground node contains the given screen point, or -1. */
    private long worldWaypointAt(Coord c) {
        if(wpOverlay == null)
            return(-1);
        long best = -1;
        double bestDist = UI.scale(14);
        for(nurgling.overlays.NWaypointOverlay.WNode node : wpOverlay.screenNodes()) {
            if(node.sc == null)
                continue;
            double d = node.sc.dist(c);
            if(d <= bestDist) {
                bestDist = d;
                best = node.id;
            }
        }
        return(best);
    }

    /** World position of a queued waypoint, or null if it is not currently resolvable. */
    private Coord2d waypointWorldPos(long id) {
        if(wpOverlay == null)
            return(null);
        for(nurgling.overlays.NWaypointOverlay.WNode node : wpOverlay.screenNodes()) {
            if(node.id == id)
                return(node.wc);
        }
        return(null);
    }

    /**
     * Move the dragged waypoint to whatever ground the cursor is over. The map hit
     * test is asynchronous, so intermediate drag samples are skipped while one is
     * still in flight; commit=true (mouse release) always issues a fresh one.
     */
    private void dragWorldWaypoint(Coord c, boolean commit) {
        final long id = wpDragId;
        if(id < 0)
            return;
        if(wpDragPending && !commit)
            return;
        wpDragPending = true;
        new Maptest(c) {
            public void hit(Coord pc, Coord2d mc) {
                wpDragPending = false;
                NGameUI gui = NUtils.getGameUI();
                if(gui == null)
                    return;
                haven.MiniMap.Location sessloc = (gui.mmap != null) ? gui.mmap.sessloc : null;
                if(sessloc == null)
                    return;
                Coord tc = mc.floor(MCache.tilesz).add(sessloc.tc);
                haven.MiniMap.Location loc = new haven.MiniMap.Location(sessloc.seg, tc);
                if(gui.activeRouteEditor != null) {
                    gui.activeRouteEditor.moveWaypointFromWorld((int)id, loc, commit);
                } else {
                    if(gui.waypointMovementService == null)
                        return;
                    gui.waypointMovementService.setWaypoint(id, loc, sessloc, commit);
                }
            }

            public void nohit(Coord pc) {
                wpDragPending = false;
            }
        }.run();
    }

    private void endWorldWaypointDrag() {
        if(wpGrab != null) {
            wpGrab.remove();
            wpGrab = null;
        }
        wpDragId = -1;
        wpDragOrigin = null;
        wpDragPending = false;
    }

    /** Hand cursor over a draggable waypoint node, and while one is being dragged. */
    public boolean getcurs(Widget.CursorQuery ev) {
        if(squadView.getcurs(ev))
            return(true);
        if((wpGrab != null) || (worldWaypointAt(ev.c) >= 0))
            return(ev.set(wpcurs));
        return(false);
    }

    private static final Resource wpcurs = Resource.local().loadwait("gfx/hud/curs/hand");

    public void initDummys()
    {
        for(Integer id : glob.map.areas.keySet())
        {
            createAreaLabel(id);
        }
    }

    private long lastAreasReloadCheck = 0;

    /**
     * File mode only: if another in-process session wrote area edits to the
     * shared per-genus areas file, reload this session's in-memory map + labels
     * so the change propagates. No-op in DB mode (the sync worker handles that)
     * and throttled to once per second. Called from NCore.tick per session.
     */
    public void reloadAreasFromFileIfChanged()
    {
        if ((Boolean) NConfig.get(NConfig.Key.ndbenable)) return;

        long now = System.currentTimeMillis();
        if (now - lastAreasReloadCheck < 1000) return;
        lastAreasReloadCheck = now;

        String path = glob.map.getAreasPath();
        if (path == null) return;
        long mtime;
        try { mtime = new java.io.File(path).lastModified(); }
        catch (Exception e) { return; }
        if (mtime == glob.map.areasFileMtime) return; // unchanged since our last load/save

        // Another session changed the shared file - rebuild our map and labels.
        synchronized (glob.map.areas) {
            destroyDummys();
            glob.map.areas.clear();
            glob.map.areasLoaded = false;
            glob.map.loadAreasIfNeeded();
            initDummys();
        }
        glob.map.areasFileMtime = mtime;

        // Refresh region overlays + the areas widget (mirrors DatabaseSettings.refreshAreasUI).
        if (nols != null) {
            for (NOverlay o : nols.values()) {
                if (o != null) o.requpdate2 = true;
            }
        }
        try {
            if (NUtils.getGameUI() != null && NUtils.getGameUI().areas != null
                && NUtils.getGameUI().areas.al != null) {
                NUtils.getGameUI().areas.showPath(NUtils.getGameUI().areas.currentPath);
            }
        } catch (Exception ignore) {}
        System.out.println("Areas reloaded from file (changed by another session)");
    }

    public void initRouteDummys(int id) {
        destroyRouteDummys();
    }

    public void createAreaLabel(Integer id) {
        NArea area = glob.map.areas.get(id);
        Pair<Coord2d,Coord2d> space = area.getRCArea(false);

        if(space!=null)
        {
            Coord2d pos = (space.a.add(space.b)).div(2);

            OCache.Virtual dummy = glob.oc.new Virtual(pos, 0);
            dummy.virtual = true;
            area.gid = dummy.id;
            dummy.addcustomol(new NAreaLabel(dummy, area));
            dummy.addcustomol(new nurgling.overlays.NAreaDirectionArrow(dummy, area));
            synchronized (dummys) {
                dummys.put(dummy.id, dummy);
            }
            glob.oc.add(dummy);
        }
    }

    public void destroyDummys()
    {
        synchronized (dummys) {
            for(Gob d: dummys.values())
            {
                if(glob.oc.getgob(d.id)!=null)
                    glob.oc.remove(d);
            }
            dummys.clear();
        }
    }

    public void destroyRouteDummys()
    {
        for(Gob d: routeDummys.values())
        {
            if(glob.oc.getgob(d.id)!=null)
                glob.oc.remove(d);
        }
        routeDummys.clear();
    }

    public void destroyPortalDummys()
    {
        for(Gob d: portalDummys.values())
        {
            if(glob.oc.getgob(d.id)!=null)
                glob.oc.remove(d);
        }
        portalDummys.clear();
    }

    /**
     * Create portal labels for all portals in all visible chunks.
     * Only creates labels if chunkNavOverlay config is enabled.
     */
    public void createPortalLabels() {
        destroyPortalDummys();

        // Check if ChunkNav overlay is enabled
        Object val = NConfig.get(NConfig.Key.chunkNavOverlay);
        if (!(val instanceof Boolean) || !(Boolean) val) {
            return; // Don't show portal dots if overlay is disabled
        }

        ChunkNavManager manager = getChunkNavManager();
        if (manager == null || !manager.isInitialized()) return;

        MCache mcache = glob.map;
        if (mcache == null) return;

        synchronized (mcache.grids) {
            for (MCache.Grid grid : mcache.grids.values()) {
                if (grid == null || grid.ul == null) continue;

                NavChunk chunk = manager.getGraph().getChunk(grid.id);
                if (chunk == null) continue;

                for (ChunkPortal portal : chunk.portals()) {
                    if (portal.localCoord == null) continue;

                    // Convert local tile coord to world coord
                    Coord worldTile = grid.ul.add(portal.localCoord);
                    Coord2d absCoord = worldTile.mul(MCache.tilesz).add(MCache.tilesz.div(2));

                    OCache.Virtual dummy = glob.oc.new Virtual(absCoord, 0);
                    dummy.virtual = true;
                    dummy.addcustomol(new PortalLabel(dummy, chunk, portal));
                    portalDummys.put(dummy.id, dummy);
                    glob.oc.add(dummy);
                }
            }
        }
    }

    public static NMiningOverlay getMiningOl()
    {
        if(NUtils.getGameUI()!=null && NUtils.getGameUI().map!=null)
        {
            synchronized (NUtils.getGameUI().map)
            {
                NMiningOverlay mo = (NMiningOverlay) NUtils.getGameUI().map.nols.get(MINING_OVERLAY);
                if (mo == null)
                {
                    NUtils.getGameUI().map.addCustomOverlay(MINING_OVERLAY, new NMiningOverlay());
                }
                mo = (NMiningOverlay) NUtils.getGameUI().map.nols.get(MINING_OVERLAY);
                return mo;
            }
        }
        return null;
    }

    public static NRockTileHighlightOverlay getRockTileOverlay()
    {
        if(NUtils.getGameUI()!=null && NUtils.getGameUI().map!=null)
        {
            synchronized (NUtils.getGameUI().map)
            {
                NRockTileHighlightOverlay overlay = (NRockTileHighlightOverlay) NUtils.getGameUI().map.nols.get(NRockTileHighlightOverlay.ROCK_TILE_OVERLAY);
                if (overlay == null)
                {
                    NUtils.getGameUI().map.addCustomOverlay(NRockTileHighlightOverlay.ROCK_TILE_OVERLAY, new NRockTileHighlightOverlay());
                }
                overlay = (NRockTileHighlightOverlay) NUtils.getGameUI().map.nols.get(NRockTileHighlightOverlay.ROCK_TILE_OVERLAY);
                return overlay;
            }
        }
        return null;
    }

    /** The ground border of leveling plans; added once this world has a plan, so it costs nothing before. */
    private void ensureLevelPlanOverlay()
    {
        if(nols.containsKey(nurgling.overlays.map.NLevelPlanOverlay.LEVEL_PLAN_OVERLAY))
            return;
        NGameUI gui = getparent(NGameUI.class);
        if((gui == null) || (gui.levelPlans == null) || gui.levelPlans.plans().isEmpty())
            return;
        addCustomOverlay(nurgling.overlays.map.NLevelPlanOverlay.LEVEL_PLAN_OVERLAY,
                         new nurgling.overlays.map.NLevelPlanOverlay(this, gui.levelPlans));
    }

    public static boolean isCustom(Integer id)
    {
        if(id == MINING_OVERLAY)
        {
            return NUtils.getGameUI().map.nols.get(MINING_OVERLAY)!=null;
        }
        if(id == NRockTileHighlightOverlay.ROCK_TILE_OVERLAY)
        {
            return NUtils.getGameUI().map.nols.get(NRockTileHighlightOverlay.ROCK_TILE_OVERLAY)!=null;
        }
        return false;
    }

    private static Text.Foundry getInspectLabelFoundry() {
        if (inspectLabelFoundry == null) {
            inspectLabelFoundry = TooltipStyle.createFoundry(true, 11, Color.WHITE);  // Semibold 11px
        }
        return inspectLabelFoundry;
    }

    private static Text.Foundry getInspectValueFoundry() {
        if (inspectValueFoundry == null) {
            inspectValueFoundry = TooltipStyle.createFoundry(false, 11, Color.WHITE);  // Regular 11px
        }
        return inspectValueFoundry;
    }

    /**
     * Render a label:value pair for inspect tooltip with custom fonts.
     * Label uses colored text, value uses white text.
     */
    private static BufferedImage[] renderInspectField(String label, String value, Color labelColor) {
        // Render label with color
        BufferedImage labelImg = getInspectLabelFoundry().render(label + ":", labelColor).img;
        // Render value in white
        BufferedImage valueImg = getInspectValueFoundry().render(value, Color.WHITE).img;
        return new BufferedImage[]{labelImg, valueImg};
    }

    public Object tooltip(Coord c, Widget prev) {
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastTooltipUpdate < tooltipThrottleTime) {
            if(oldttip!=null)
                return oldttip;
            else
                return (super.tooltip(c, prev));
        }
        lastTooltipUpdate = currentTime;

        // Check if any inspect mode is active
        boolean debugMode = NUtils.getGameUI() != null && NUtils.getGameUI().ui.core.debug && NUtils.getGameUI().ui.core.isinspect;
        boolean simpleInspect = NUtils.getGameUI() != null && NUtils.getGameUI().ui.core.isinspect && (Boolean) NConfig.get(NConfig.Key.simpleInspect);
        boolean isInspecting = debugMode || simpleInspect;
        
        if (NUtils.getGameUI()!=null && !ttip.isEmpty() && isInspecting) {

            Collection<BufferedImage> imgs = new LinkedList<>();

            // For simple inspect, only show gob and tile
            if (simpleInspect && !debugMode) {
                String gobValue = ttip.get("gob");
                if (gobValue != null && !gobValue.isEmpty()) {
                    BufferedImage[] parts = renderInspectField("Gob", gobValue, new Color(128, 128, 255));
                    imgs.add(parts[0]);
                    imgs.add(parts[1]);
                }
                String tileValue = ttip.get("tile");
                if (tileValue != null && !tileValue.isEmpty()) {
                    BufferedImage[] parts = renderInspectField("Tile", tileValue, new Color(128, 128, 255));
                    imgs.add(parts[0]);
                    imgs.add(parts[1]);
                }
            } else {
                // Debug mode - show all info
                for (String key : ttip.keySet()) {
                    String value = ttip.get(key);
                    if (value == null) continue;

                    BufferedImage[] parts = renderInspectField(key, value, new Color(128, 128, 255));
                    imgs.add(parts[0]);
                    imgs.add(parts[1]);
                }
                BufferedImage[] mcParts = renderInspectField("MouseCoord", getLCoord().toString(), new Color(128, 128, 255));
                imgs.add(mcParts[0]);
                imgs.add(mcParts[1]);
                String rcValue = ttip.get("rc");
                if (rcValue != null && !rcValue.isEmpty()) {
                    BufferedImage[] parts = renderInspectField("Coord", rcValue, new Color(128, 128, 128));
                    imgs.add(parts[0]);
                    imgs.add(parts[1]);
                }
                String idValue = ttip.get("id");
                if (idValue != null && !idValue.isEmpty()) {
                    BufferedImage[] parts = renderInspectField("id", idValue, new Color(255, 128, 255));
                    imgs.add(parts[0]);
                    imgs.add(parts[1]);
                }
            }
            String tagsValue = ttip.get("tags");
            if (tagsValue != null && !tagsValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("Tags", tagsValue, new Color(255, 128, 128));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String statusValue = ttip.get("status");
            if (statusValue != null && !statusValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("Status", statusValue, new Color(255, 128, 128));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String hitBoxValue = ttip.get("HitBox");
            if (hitBoxValue != null && !hitBoxValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("HitBox", hitBoxValue, new Color(255, 128, 255));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String distValue = ttip.get("dist");
            if (distValue != null && !distValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("dist", distValue, new Color(255, 128, 105));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String isDynamicValue = ttip.get("isDynamic");
            if (isDynamicValue != null && !isDynamicValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("isDynamic", isDynamicValue, new Color(255, 83, 83));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String markerValue = ttip.get("marker");
            if (markerValue != null && !markerValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("Marker", markerValue, new Color(255, 83, 83));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String contValue = ttip.get("cont");
            if (contValue != null && !contValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("Container", contValue, new Color(83, 255, 83));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String olsValue = ttip.get("ols");
            if (olsValue != null && !olsValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("Overlays", olsValue, new Color(83, 255, 155));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String poseValue = ttip.get("pose");
            if (poseValue != null && !poseValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("Pose", poseValue, new Color(255, 145, 200));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            String attrValue = ttip.get("attr");
            if (attrValue != null && !attrValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("Attr", attrValue, new Color(155, 255, 83));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            if (!tlays.isEmpty() && false) {
                BufferedImage layerLabel = getInspectLabelFoundry().render("Layers:", new Color(155, 32, 176)).img;
                imgs.add(layerLabel);
                for(String s: tlays)
                {
                    if (s != null && !s.isEmpty()) {
                        imgs.add(getInspectValueFoundry().render(s, Color.WHITE).img);
                    }
                }
            }
            String posesValue = ttip.get("poses");
            if (posesValue != null && !posesValue.isEmpty()) {
                BufferedImage[] parts = renderInspectField("Poses", posesValue, new Color(255, 128, 128));
                imgs.add(parts[0]);
                imgs.add(parts[1]);
            }
            return (oldttip = new TexI((ItemInfo.catimgs(0, imgs.toArray(new BufferedImage[0])))));
        }
        TexI rack = cheeseRackPanels.tooltipAt(c);
        if (rack != null)
            return (oldttip = rack);
        oldttip = null;
        return (super.tooltip(c, prev));
    }

    public static Collection<String> camlist(){
        return camtypes.keySet();
    }
    static {camtypes.put("northo", NOrthoCam.class);}

    public static String defcam(){
        return Utils.getpref("defcam", "ortho");
    }
    public static void defcam(String name) {
        Utils.setpref("defcam", name);
    }

    void inspectSimple(Coord c) {
        new Hittest(c) {
            @Override
            protected void hit(Coord pc, Coord2d mc, ClickData inf) {
                ttip.clear();
                tlays.clear();
                // Show resource name if gob exists
                if (inf != null) {
                    Gob gob = Gob.from(inf.ci);
                    if (gob != null && gob.ngob.name != null) {
                        ttip.put("gob", gob.ngob.name);
                    }
                }
                
                // Show tile resource
                MCache mCache = ui.sess.glob.map;
                try {
                    int tile = mCache.gettile(mc.div(tilesz).floor());
                    Resource res = mCache.tilesetr(tile);
                    if (res != null && res.name != null) {
                        ttip.put("tile", res.name);
                    }
                }
                catch (Exception e) {
                    e.printStackTrace();
                }
            }

            @Override
            protected void nohit(Coord pc) {
                ttip.clear();
            }
        }.run();
    }

    void inspect(Coord c) {
        new Hittest(c) {
            @Override
            protected void hit(Coord pc, Coord2d mc, ClickData inf) {
                ttip.clear();
                tlays.clear();
                if (inf != null) {
                    Gob gob = Gob.from(inf.ci);
                    Gob player = NUtils.player();
                    if (gob != null) {
                        if (gob.ngob.name != null) {
                            ttip.put("gob", gob.ngob.name);
                        }
                        if(gob.ngob.hitBox!=null) {
                            ttip.put("HitBox", gob.ngob.hitBox.toString());
                            ttip.put("isDynamic", String.valueOf(gob.ngob.isDynamic));
                        }
                        if(player!=null)
                            ttip.put("dist", String.valueOf(gob.rc.dist(player.rc)));
                        ttip.put("Seg", String.valueOf(gob.ngob.seq));
                        ttip.put("rc" , gob.rc.toString());
                        if(!gob.ols.isEmpty()) {
                            StringBuilder ols = new StringBuilder();
                            boolean isPrinted = false;
                            for (Gob.Overlay ol : gob.ols) {
//                                if (ol.spr != null) {
                                    isPrinted = true;
                                    String res = ol.spr.getClass().toString();
                                    if(!res.contains("$"))
                                        ols.append(res + " ");
//                                }
                            }
                            if(isPrinted)
                                ttip.put("ols", ols.toString());
                        }
                        if(!gob.attr.isEmpty()) {
                            StringBuilder attrs = new StringBuilder();
                            boolean isPrinted = false;
                            for (GAttrib attr : gob.attr.values()) {

                                if (attr instanceof Drawable) {
                                    if (((Drawable) attr).getres() != null) {
                                        Drawable drawable = ((Drawable) attr);
                                        if(drawable instanceof Composite)
                                        {
                                            String currentPose = ((Composite) drawable).current_pose;
                                            if (currentPose != null) {
                                                ttip.put("pose", currentPose);
                                            }
                                        }
                                        if (((Drawable) attr).getres().getLayers() != null) {
                                            isPrinted = true;
                                            for (Resource.Layer lay : ((Drawable) attr).getres().getLayers()) {
                                                String res = lay.getClass().toString();
                                                tlays.add(res.replace("$","_") + " ");
                                            }
                                        }
                                    }
                                }

//                                if (ol.spr != null) {
                                isPrinted = true;
                                String res = attr.getClass().toString();
                                if(!res.contains("$"))
                                    attrs.append(res + " ");
//                                }
                            }
                            if(isPrinted)
                                ttip.put("attr", attrs.toString());
                        }

                        ttip.put("id", String.valueOf(gob.id));

                        if (gob.ngob.getModelAttribute()!=-1) {
                            ttip.put("marker", String.valueOf(gob.ngob.getModelAttribute()));
                        }

//                        if(gob.getattr(Drawable.class)!=null && gob.getattr(Drawable.class) instanceof Composite && ((Composite)gob.getattr(Drawable.class)).oldposes!=null)
//                        {
//                            StringBuilder poses = new StringBuilder();
//                            Iterator<ResData> pose = ((Composite)gob.getattr(Drawable.class)).oldposes.iterator();
//                            while (pose.hasNext()) {
//                                poses.append(pose.next().res.get().name);
//                                if (pose.hasNext())
//                                    poses.append(", ");
//                            }
//                            ttip.put("poses", poses.toString());
//                        }

                    }
                }
                MCache mCache = ui.sess.glob.map;
                try {
                    int tile = mCache.gettile(mc.div(tilesz).floor());
                    Resource res = mCache.tilesetr(tile);
                    if (res != null && res.name != null) {
                        ttip.put("tile", res.name);
                    }
                }
                catch (Exception e) {
                    e.printStackTrace();
                }
            }

            @Override
            protected void nohit(Coord pc) {
                ttip.clear();
            }
        }.run();
    }


    /**
     * Highest area id the DB has handed out for this profile, tombstones
     * included, or 0 when the DB is off / not yet polled.
     */
    public static int maxKnownDbAreaId()
    {
        try
        {
            if(nurgling.NCore.databaseManager == null || !nurgling.NCore.databaseManager.isReady())
                return 0;
            String profile = NUtils.getGameUI().getGenus();
            if(profile == null || profile.isEmpty())
                profile = "global";
            return nurgling.NCore.databaseManager.getAreaService().getMaxKnownAreaId(profile);
        }
        catch(Exception e)
        {
            return 0;
        }
    }

    public String addArea(NArea.Space result)
    {
        return addArea(result, null, NUtils.getGameUI().areas.currentPath).name;
    }

    /**
     * Makes a new area over {@code result}, in folder {@code path}. A null name gets the usual
     * "New Area" one; a given name is used as it is.
     */
    public NArea addArea(NArea.Space result, String name, String path)
    {
        NArea newArea;
        synchronized (glob.map.areas)
        {
            HashSet<String> names = new HashSet<String>();
            int id = 1;
            for(NArea area : glob.map.areas.values())
            {
                if(area.id >= id)
                {
                    id = area.id + 1;
                }
                names.add(area.name);
            }
            // Deleted areas leave a tombstone row in the DB under their old id.
            // Numbering only from the live areas hands a new area the id of a
            // deleted one, and the sync poll then sees it as tombstoned and
            // removes it again - so skip past every id the DB has ever used.
            int dbId = maxKnownDbAreaId();
            if(dbId >= id)
            {
                id = dbId + 1;
            }
            String key = name;
            if(key == null)
            {
                key = ("New Area" + String.valueOf(glob.map.areas.size()));
                while(names.contains(key))
                {
                    key = key+"(1)";
                }
            }
            newArea = new NArea(key);
            newArea.id = id;
            newArea.uuid = java.util.UUID.randomUUID().toString();
            newArea.space = result;
            newArea.grids_id.addAll(newArea.space.space.keySet());
            newArea.path = path;
            // Brand new area: baseline is empty so every group is "dirty" on first save.
            newArea.baselineVersion = 0;
            newArea.baselineSnapshot = null;
            newArea.markDirty(nurgling.areas.AreaFieldGroup.GEOMETRY);
            newArea.markDirty(nurgling.areas.AreaFieldGroup.IDENTITY);
            newArea.markDirty(nurgling.areas.AreaFieldGroup.COSMETIC);
            newArea.markDirty(nurgling.areas.AreaFieldGroup.ROUTING);
            
            // Apply random color if setting is enabled
            Object randomColorSetting = NConfig.get(NConfig.Key.randomAreaColor);
            if(randomColorSetting instanceof Boolean && (Boolean)randomColorSetting) {
                java.util.Random rand = new java.util.Random();
                int r = rand.nextInt(256);
                int g = rand.nextInt(256);
                int b = rand.nextInt(256);
                int a = 80 + rand.nextInt(176); // Alpha from 80 to 255
                newArea.color = new java.awt.Color(r, g, b, a);
            }
            
            glob.map.areas.put(id, newArea);

            createAreaLabel(id);
        }
        return newArea;
    }

    boolean botsInit = false;
    private static final long BOT_DELAY_MS = 15 * 1000;

    @Override
    public void tick(double dt)
    {
        squadView.tick();
        commanderView.tick(dt);
        try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "area-overlays")) {
            checkTempMarks();
            synchronized (glob.map.areas)
            {
                for (NArea area : glob.map.areas.values())
                {
                    area.tick(dt);
                }
            }
        }

        // Update marker line overlay (follows player)
        if(markerLineOverlay != null) {
            markerLineOverlay.tick();
        }

        // Fish nodes from the jumping-fish splashes
        try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "fish-nodes")) {
            Gob pl = player();
            glob.map.fishNodes.tick(pl == null ? null : pl.rc);
        }

        // Refresh the movement-waypoint geometry
        try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "waypoint-overlays")) {
            tickWorldOverlays();
        }


        // Keep following the pointer while the left button is held
        try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "hold-steering")) {
            tickHoldSteer();
        }


        // Reconcile per-grid wall overlays against currently loaded grids
        try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "grid-walls")) {
            updateGridWalls();
        }


        // Tick chunk navigation system for recording
        try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "navigation-trackers")) {
            if (chunkNavManager != null) {
                chunkNavManager.uiTick(ui != null && ui.gui instanceof NGameUI ? (NGameUI) ui.gui : null);
            }
            milestoneTracker.tick();
        }


        try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "minesweeper")) {
            if (minesweeperOverlay == null) {
                minesweeperOverlay = new MinesweeperOverlay();
            }
            minesweeperOverlay.tick(dt);
        }


        ArrayList<Long> forRemove = new ArrayList<>();
//        for(Gob dummy : dummys.values())
//        {
//            if(NUtils.findGob(dummy.id)==null)
//            {
//                forRemove.add(dummy.id);
//                for (NArea area : glob.map.areas.values())
//                {
//                    if(area.gid == dummy.id)
//                        createAreaLabel(area.id);
//                }
//
//            }
//        }
//        for(Long id : forRemove)
//            dummys.remove(id);
        super.tick(dt);

        if(NConfig.botmod != null && !botsInit) {
            System.out.println("[NMapView] botmod check: scenarioId=" + NConfig.botmod.scenarioId + ", gui=" + (NUtils.getGameUI() != null));
            Scenario scenario = NUtils.getUI().core.scenarioManager.getScenarios().getOrDefault(NConfig.botmod.scenarioId, null);
            System.out.println("[NMapView] Scenario lookup: " + (scenario != null ? scenario.getName() : "null") + ", available scenarios: " + NUtils.getUI().core.scenarioManager.getScenarios().keySet());
            if (scenario != null || !(NUtils.getGameUI() == null)) {
                System.out.println("[NMapView] Starting bot thread, scenario=" + (scenario != null));
                botsInit = true;

                // Capture UI reference for thread-local binding
                final NUI boundUI = NUtils.getUI();
                final NGameUI boundGui = (boundUI != null) ? boundUI.gui : null;
                if (boundGui == null) return;
                final NCore.BotmodSettings botSettings = NConfig.botmod;

                Thread t;
                t = new Thread(() -> {
                    ThreadLocalUI.set(boundUI);
                    try {
                        System.out.println("[NMapView] Bot thread started, waiting " + BOT_DELAY_MS + "ms...");
                        Thread.sleep(BOT_DELAY_MS);
                        System.out.println("[NMapView] Wait complete, starting bot initialization...");
                        NConfig.botmod = null;
                        // In headless mode, use grid-only wait (no mesh/fog rendering checks)
                        if (Headless.isHeadless()) {
                            System.out.println("[NMapView] Headless mode - waiting for map grid data only...");
                            boundUI.core.addTask(new WaitForMapGridLoad(boundGui));
                            System.out.println("[NMapView] Map grid data loaded");
                        } else {
                            System.out.println("[NMapView] Adding WaitForMapLoadNoCoord task...");
                            boundUI.core.addTask(new WaitForMapLoadNoCoord(boundGui));
                            System.out.println("[NMapView] WaitForMapLoadNoCoord completed");
                        }

                        // Switch to System chat for autorunner
                        System.out.println("[NMapView] Looking for system chat...");
                        ChatUI.Channel systemChat = boundGui.chat.findSystemChat();
                        if (systemChat != null) {
                            boundGui.chat.select(systemChat, false);
                            System.out.println("[NMapView] System chat selected");
                        } else {
                            System.out.println("[NMapView] No system chat found");
                        }

                        if (scenario == null && botSettings.cartTest) {
                            nurgling.diagnostics.CartNavTest cartTest = new nurgling.diagnostics.CartNavTest(botSettings.cartTestFrom,
                                    botSettings.cartTestTo, botSettings.cartTestLaps, botSettings.cartTestRandom, botSettings.cartTestMinutes,
                                    botSettings.cartTestMaxHops, botSettings.cartTestSeed, botSettings.cartTestMounted);
                            cartTest.openPiles = botSettings.cartTestOpenPiles;
                            cartTest.houseTrip = botSettings.cartTestHouseTrip;
                            cartTest.dumpPortals = botSettings.cartTestDumpPortals;
                            cartTest.run(boundGui);
                            if (botSettings.cartTestStayOpen) {
                                System.out.println("[CartTest] staying logged in (stayOpen)");
                                return;
                            }
                            boundGui.act("lo");
                            System.exit(0);
                        }
                        if (scenario == null) {
                            System.err.println("[NMapView] ERROR: Scenario is null! Cannot run bot.");
                            return;
                        }
                        System.out.println("[NMapView] Running scenario: " + scenario.getName());
                        ScenarioRunner runner = new ScenarioRunner(scenario);
                        runner.run(boundGui);
                        System.out.println("[NMapView] Scenario completed, logging out...");

                        boundGui.act("lo");
                        System.exit(0);
                    } catch (InterruptedException e) {
                        System.out.println("[NMapView] Bot interrupted");
                    } catch (Exception e) {
                        System.err.println("[NMapView] ERROR in bot thread: " + e.getMessage());
                        e.printStackTrace();
                    } finally {
                        ThreadLocalUI.clear();
                    }
                });
                boundGui.biw.addObserve(t);
                t.start();
            }
        }
    }

    @Override
    protected void oltick()
    {
        super.oltick();
        ensureLevelPlanOverlay();
        java.util.Map<Long, MCache.Grid> grids = glob.map.gridsById();
        for(NOverlay ol : nols.values()) {
            ol.gridsById = grids;
            ol.tick();
        }
    }

    /**
     * Reconciles the combined grid-wall overlay against currently loaded grids
     * and the configured wall and diagonal colors. Builds one combined mesh, one
     * draw call, dedupes shared edges between adjacent grids; rebuilds only when
     * the grid set, a color, or which layers are shown changes.
     */
    private void updateGridWalls()
    {
        boolean walls = (Boolean) NConfig.get(NConfig.Key.gridbox);
        boolean diagonals = (Boolean) NConfig.get(NConfig.Key.gridDiagonals);
        if (!walls && !diagonals) {
            if (gridWallSlot != null) {
                clearGridWalls();
            }
            return;
        }

        Set<Coord> currentGridCoords;
        synchronized (glob.map.grids) {
            currentGridCoords = new HashSet<>(glob.map.grids.keySet());
        }
        Color currentColor = walls ? NConfig.getColor(NConfig.Key.gridWallColor, GRID_WALL_DEFAULT_COLOR) : null;
        Color currentDiagonalColor = diagonals ? NConfig.getColor(NConfig.Key.gridDiagonalColor, GRID_DIAGONAL_DEFAULT_COLOR) : null;

        // Only include grids whose corners have loaded terrain; the rest are
        // retried on later ticks as their data arrives.
        Set<Coord> readyCoords = new HashSet<>(currentGridCoords.size());
        for (Coord gc : currentGridCoords) {
            if (NGridWallOverlay.isReady(glob.map, gc)) {
                readyCoords.add(gc);
            }
        }

        boolean needRebuild = (gridWallOverlay == null)
                || gridWallLastCoords == null
                || !readyCoords.equals(gridWallLastCoords)
                || !Objects.equals(currentColor, gridWallLastColor)
                || !Objects.equals(currentDiagonalColor, gridDiagonalLastColor);

        if (!needRebuild) return;

        if (gridWallOverlay == null) {
            gridWallOverlay = new NGridWallOverlay();
        }
        gridWallOverlay.rebuild(glob.map, readyCoords, currentColor, currentDiagonalColor);
        gridWallLastCoords = readyCoords;
        gridWallLastColor = currentColor;
        gridDiagonalLastColor = currentDiagonalColor;

        if (gridWallSlot == null) {
            try {
                gridWallSlot = basic.add(gridWallOverlay);
            } catch (Exception ignored) {
            }
        }
    }

    private void clearGridWalls()
    {
        if (gridWallSlot != null) {
            try {
                gridWallSlot.remove();
            } catch (Exception ignored) {
            }
            gridWallSlot = null;
        }
        gridWallOverlay = null;
        gridWallLastCoords = null;
        gridWallLastColor = null;
        gridDiagonalLastColor = null;
    }

    public void toggleol(String tag, boolean a)
    {
        if (a)
            enol(tag);
        else
            disol(tag);
    }

    /**
     * Every click on the world reaches the server through here - the player's own, the Q quick action and
     * every bot helper alike - so this is where the forage recorder learns which gob a flower menu is for.
     */
    @Override
    public void wdgmsg(String msg, Object... args) {
        if("place".equals(msg) && ui != null && ui.core != null)
            ui.core.notePlace(args);
        if(ui != null && ui.gui instanceof NGameUI && ((NGameUI) ui.gui).pileLedger != null)
            ((NGameUI) ui.gui).pileLedger.noteMapMsg(msg, args);
        if("click".equals(msg) && ui != null) {
            if(ui.core != null)
                ui.core.noteMapClick(args);
            if(ui.gui != null && ui.gui.forageRecorder != null)
                ui.gui.forageRecorder.noteMapClick(args);
            if(ui.gui != null && ui.gui.pileWatch != null)
                ui.gui.pileWatch.noteMapClick(args);
            if(chunkNavManager != null && ui.gui instanceof NGameUI)
                chunkNavManager.noteMapClick((NGameUI) ui.gui, args);
        }
        super.wdgmsg(msg, args);
    }

    @Override
    public boolean mousedown(MouseDownEvent ev)
    {
        /* Photo mode: a left click sets the focus; the camera's own
         * (middle) button still works; nothing else reaches the game. */
        if (nurgling.render.Photo.on) {
            if (ev.b == 1) {
                new Hittest(ev.c) {
                    protected void hit(Coord pc, Coord2d mc, ClickData inf) {
                        photofocus(mc);
                    }
                }.run();
                return (true);
            }
            if (ev.b != 2)
                return (true);
        }
        // Block all clicks in DRAG mode to prevent character movement during UI adjustment
        if(ui.core.mode == NCore.Mode.DRAG) {
            return true;
        }

        /* Commander mode owns the left and right buttons: select and command the squad. */
        if(squadView.mousedown(ev))
            return true;

        /* Placing a preset: left places, right cancels; the camera button still works. */
        if(presetPlacer != null && ev.b != 2) {
            return presetPlacer.mmousedown(ev.c, ev.b);
        }

        /* Grab a movement waypoint drawn on the ground instead of walking there.
         *
         * Plain left button only. Alt+LMB means "queue a waypoint here" and alt+shift+LMB is the
         * map ping; both are decided much further down, in MapView.Click.hit. Grabbing here on a
         * modified click steals them whenever the cursor happens to be within a node's grab radius
         * - which, while laying a path out, it very often is, because the node you just placed is
         * right where you are still clicking. Same rule as the minimap (NMiniMap.mousedown). */
        if(ev.b == 1 && wpGrab == null && !ui.modmeta && !ui.modshift && !ui.modctrl) {
            long wpid = worldWaypointAt(ev.c);
            if(wpid >= 0 && !isForagerMilestoneAnchor(wpid) && (wpOverlay == null || wpOverlay.draggable())) {
                wpDragOrigin = waypointWorldPos(wpid);
                wpDragId = wpid;
                wpDragPending = false;
                wpGrab = ui.grabmouse(this);
                return true;
            }
        }

        /* Commander mode: a building chosen from the action menu is placed as a planner ghost (left button), for
         * the squad to build with the Build order; the right button cancels as usual. */
        if (ev.b == 1 && placing != null && nurgling.sessions.commander.CommanderActions.commanding(ui)
            && commanderGhost())
            return true;

        // Base planner interactions — only active while the window is open.
        nurgling.widgets.NBasePlannerWidget planner =
                (NUtils.getGameUI() != null) ? NUtils.getGameUI().basePlanner : null;
        if (planner != null && planner.visible()) {
            // CLEAR-IN-AREA armed: LMB starts a one-shot rectangle selector that
            // deletes ghosts in the active layer on mmouseup, then disarms.
            if (planner.isClearInAreaArmed() && ev.b == 1) {
                if (selection == null) {
                    selection = new PlanningDeleteSelector();
                }
                return super.mousedown(ev);
            }
            // SAVE REGION armed: same one-shot rectangle, saved as a preset on release.
            if (planner.isSavePresetRegionArmed() && ev.b == 1) {
                if (selection == null) {
                    selection = new PlanningPresetSelector(false);
                }
                return super.mousedown(ev);
            }
            // FROM WORLD armed: same rectangle, saving what is built there.
            if (planner.isSaveWorldRegionArmed() && ev.b == 1) {
                if (selection == null) {
                    selection = new PlanningPresetSelector(true);
                }
                return super.mousedown(ev);
            }
            // BUILD REGION armed: same one-shot rectangle, handed to the Blueprint Builder on release.
            if (planner.isBuildRegionArmed() && ev.b == 1) {
                if (selection == null) {
                    selection = new PlanningBuildSelector();
                }
                return super.mousedown(ev);
            }
            // RMB while drawing a wall ends the chain; the cursor stays for the next one.
            if (ev.b == 3 && !ui.modshift && !ui.modctrl && !ui.modmeta && wallTool.active() && wallTool.endChain())
                return true;
            // LMB during placement: capture as ghost instead of committing to server.
            if (ev.b == 1 && !ui.modctrl && !ui.modshift && !ui.modmeta) {
                Loader.Future<Plob> placing_l = this.placing;
                if (placing_l != null && placing_l.done()) {
                    Plob plob = placing_l.get();
                    ResDrawable rd = plob.getattr(ResDrawable.class);
                    if (rd != null && rd.res != null) {
                        try {
                            if (NUtils.getUI().core.planningLayer.getActiveLayer() == null) {
                                NUtils.getGameUI().msg("Base planner: select a layer first");
                                return true;
                            }
                            String resName = rd.res.get().name;
                            // A wall's cornerpost cursor draws whole walls (posts, segments, gates).
                            if (wallTool.attach(plob, resName)) {
                                wallTool.click();
                                return true;
                            }
                            byte[] sdtBytes = (rd.sdt != null) ? rd.sdt.clone().bytes() : null;
                            NUtils.getUI().core.planningLayer.addGhost(resName, sdtBytes, plob.rc, plob.a);
                            uimsg("unplace");
                            planner.refresh();
                            return true;
                        } catch (Exception ignore) {
                            // Fall through to normal handling.
                        }
                    }
                }
            }
            // Shift+RMB removes the planning ghost under cursor.
            if (ev.b == 3 && ui.modshift && !ui.modctrl && !ui.modmeta) {
                final boolean[] consumed = {false};
                new Maptest(ev.c) {
                    @Override public void hit(Coord pc, Coord2d worldPos) {
                        if (NUtils.getUI().core.planningLayer.removeGhostAt(worldPos, MCache.tilesz.x * 1.5)) {
                            consumed[0] = true;
                            planner.refresh();
                        }
                    }
                }.run();
                if (consumed[0]) return true;
            }
            // MMB on a ghost: re-enter placement with that resource (clone-pick).
            if (ev.b == 2 && !ui.modctrl && !ui.modshift && !ui.modmeta) {
                final boolean[] consumed = {false};
                new Maptest(ev.c) {
                    @Override public void hit(Coord pc, Coord2d worldPos) {
                        nurgling.planning.PlanningGhost target =
                                NUtils.getUI().core.planningLayer.getGhostAt(worldPos, MCache.tilesz.x * 1.5);
                        if (target == null) return;
                        if (startLocalPlacement(target.resName, target.sdt)) {
                            consumed[0] = true;
                        }
                    }
                }.run();
                if (consumed[0]) return true;
            }
        }

        // Alt+Ctrl+LMB activates area selection for chat sharing
        if(ev.b == 1 && ui.modmeta && ui.modctrl) {
            if(!isAreaSelectionMode.get()) {
                isAreaSelectionMode.set(true);
                isChatAreaSharingMode.set(true); // Mark this as chat sharing mode
            }
            // Don't consume the event, let it pass through to start selection
            // return true;
        }

        
        // Handle zone measure mode
        if (zoneMeasureMode && ev.b == 1) {
            if (selection == null) {
                selection = new ZoneMeasureSelector();
            }
        }

        // Handle zone clear mode
        if (zoneClearMode && ev.b == 1) {
            new Maptest(ev.c) {
                public void hit(Coord pc, Coord2d mc) {
                    Coord tileCoord = mc.div(MCache.tilesz).floor();
                    if (zoneMeasureTool != null) {
                        zoneMeasureTool.onZoneClicked(tileCoord);
                    }
                    zoneClearMode = false;
                }
            }.run();
            return true;
        }

        if ( isAreaSelectionMode.get() )
        {
            if (selection == null)
            {
                selection = new NSelector(null);
            }
        }
        if ( isGobSelectionMode.get() )
        {
            getGob(ev.c);
            return false;
        }
        
        // Alt+MMB drops a map marker at the clicked spot, named after the gob under
        // the cursor (if any).
        if (ev.b == 2 && ui.modmeta && !ui.modctrl && !ui.modshift) {
            NGameUI gui = NUtils.getGameUI();
            if ((gui != null) && (gui.mapfile != null))
                gui.mapfile.quickmark(ev.c);
            return true;
        }

        // Ctrl+MMB to toggle ring setting for clicked object
        if (ev.b == 2 && ui.modctrl) { // Middle mouse button + Ctrl
            new Click(ev.c, ev.b) {
                @Override
                protected void hit(Coord pc, Coord2d mc, ClickData inf) {
                    if (inf != null && inf.ci instanceof Gob.GobClick) {
                        Gob clickedGob = ((Gob.GobClick) inf.ci).gob;
                        if (clickedGob != null) {
                            toggleRingForGob(clickedGob);
                        }
                    }
                }
            }.run();
            return true;
        }

        // Plain LMB/RMB on a gem's floating icon: redirect the click to the gem gob
        // so the small ground item is easy to hit. Only fires without modifiers; all
        // modifier combos keep their existing behavior.
        if ((ev.b == 1 || ev.b == 3) && !ui.modctrl && !ui.modshift && !ui.modmeta) {
            Gob iconTarget = findClickThroughIconGob(ev.c);
            if (iconTarget != null) {
                Coord2d gc = iconTarget.rc;
                Coord pres = gc.floor(OCache.posres);
                wdgmsg("click", Coord.z, pres, ev.b, ui.modflags(),
                        0, (int) iconTarget.id, pres, 0, -1);
                clickedGob = new ClickedGob(iconTarget, ev.b);
                if (ev.b == 3) {
                    NUtils.getUI().core.setLastAction(iconTarget);
                }
                return true;
            }
        }

        // Ctrl+RMB (without Shift) opens custom gob context menu
        if (ev.b == 3 && ui.modctrl && !ui.modshift) {
            new Click(ev.c, ev.b) {
                @Override
                protected void hit(Coord pc, Coord2d mc, ClickData inf) {
                    Gob target = null;
                    if (inf != null) {
                        if (inf.ci instanceof Gob.GobClick)
                            target = ((Gob.GobClick) inf.ci).gob;
                        else if (inf.ci instanceof Composited.CompositeClick)
                            target = ((Composited.CompositeClick) inf.ci).gi.gob;
                    }
                    // Claim boundary gobs: always forward Ctrl+RMB to the server so
                    // the built-in "Memorize owner" flow keeps working.
                    if (target != null && target.ngob != null && target.ngob.name != null
                            && target.ngob.name.startsWith("gfx/terobjs/bounds/")) {
                        super.hit(pc, mc, inf);
                        return;
                    }
                    boolean handled = false;
                    if (target != null) {
                        java.util.List<GobContextAction> actions = GobContextRegistry.getActionsFor(target);
                        if (!actions.isEmpty()) {
                            Gob finalTarget = target;
                            NUtils.getGameUI().add(new NGobContextMenu(finalTarget, actions), new Coord(-1, -1));
                            handled = true;
                        }
                    }
                    if (!handled) {
                        java.util.List<TileContextAction> tileActions = TileContextRegistry.getActionsFor(mc);
                        if (!tileActions.isEmpty()) {
                            NUtils.getGameUI().add(new NTileContextMenu(mc, tileActions), new Coord(-1, -1));
                            handled = true;
                        }
                    }
                    if (!handled) {
                        // Nothing registered for this gob or tile — forward the click to the
                        // server so Ctrl+RMB retains its original Haven behavior (e.g. claim
                        // owner lookup, pointer/beam, etc.).
                        super.hit(pc, mc, inf);
                    }
                }
            }.run();
            return true;
        }

        // Press-and-hold steering arms last, so every other meaning of the left button
        // keeps priority. The event is not consumed - the press stays a normal click.
        if(ev.b == 1 && (ui.modflags() == 0) && canHoldSteer())
            armHoldSteer(ev.c);

        return super.mousedown(ev);
    }

    // Finds a gob whose NTexMarker icon (drawn in screen space above the gob) was
    // last rendered with its 48x48 rect containing the given screen position. Used
    // to redirect clicks on the icon to the underlying gob (e.g. tiny gems on the
    // ground). Picks the icon whose center is closest to the cursor when multiple
    // overlap. Returns null if no fresh icon hit.
    private Gob findClickThroughIconGob(Coord screenPos) {
        if (glob == null || glob.oc == null) return null;
        final long now = System.currentTimeMillis();
        final int half = UI.scale(24);
        Gob best = null;
        int bestDist = Integer.MAX_VALUE;
        synchronized (glob.oc) {
            for (Gob gob : glob.oc) {
                for (Gob.Overlay ol : gob.ols) {
                    if (!(ol.spr instanceof nurgling.overlays.NTexMarker)) continue;
                    nurgling.overlays.NTexMarker m = (nurgling.overlays.NTexMarker) ol.spr;
                    if (!m.clickThroughToGob) continue;
                    Coord sc = m.lastScreenCenter;
                    if (sc == null) continue;
                    // Stale icons (gob culled, off-screen, or just despawned) shouldn't
                    // claim clicks. ~200ms covers ~12 frames at 60fps.
                    if (now - m.lastDrawTimeMs > 200) continue;
                    int dx = screenPos.x - sc.x;
                    int dy = screenPos.y - sc.y;
                    if (Math.abs(dx) > half || Math.abs(dy) > half) continue;
                    int dist = dx * dx + dy * dy;
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = gob;
                    }
                }
            }
        }
        return best;
    }

    private Coord lastCoord = null;
    private Coord2d lastCoord2d = new Coord2d();
    @Override
    public void mousemove(MouseMoveEvent ev) {
        lastCoord = ev.c;
        if(commanderView.mousemove(ev.c))
            return;
        if(squadView.mousemove(ev.c))
            return;
        if(wpGrab != null) {
            // Dragging a ground waypoint - don't let the camera/placement follow.
            dragWorldWaypoint(ev.c, false);
            return;
        }
        if(holdGrab != null) {
            holdMove.pointer(ev.c);
            steerHold(ev.c);
        }
        wpHoverId = worldWaypointAt(ev.c);
        super.mousemove(ev);
    }
    
    @Override
    public boolean mouseup(MouseUpEvent ev) {
        if(commanderView.mouseup(ev))
            return true;
        if(squadView.mouseup(ev))
            return true;
        if((holdGrab != null) && (ev.b == 1))
            endHoldSteer();
        if(wpGrab != null) {
            if(ev.b == 1) {
                dragWorldWaypoint(ev.c, true);
                endWorldWaypointDrag();
            }
            return true;
        }
        if(ui.core.mode == NCore.Mode.DRAG) {
            return true;
        }
        return super.mouseup(ev);
    }

    public Coord2d getLCoord() {
        new Maptest(lastCoord){
            public void hit(Coord pc, Coord2d mc) {
                lastCoord2d.x = mc.x;
                lastCoord2d.y = mc.y;
            }
        }.run();
        return lastCoord2d;
    }

    public boolean shiftPressed = false;

    @Override
    public boolean keyup(KeyUpEvent ev) {
        if(commanderView.keyup(ev.code))
            return true;
        if(ev.code == 16) {
            shiftPressed = false;
            ttip.clear();
        }
        return super.keyup(ev);
    }

    @Override
    public boolean keydown(KeyDownEvent ev) {
        if (nurgling.render.Photo.on && (ev.code == java.awt.event.KeyEvent.VK_ESCAPE)) {
            if (ui.gui instanceof NGameUI)
                ((NGameUI) ui.gui).photomode(false);
            return (true);
        }
        if(ev.code == 16) {
            shiftPressed = true;
        }
        /* Commander mode: the arrow keys pan the camera. */
        if(commanderView.keydown(ev.code))
            return true;
        if(presetPlacer != null && presetPlacer.keydown(ev.code)) {
            return true;
        }

        // Check preset keybindings first
        QuickActionPreset matchedPreset = findMatchingPreset(ev);
        if (matchedPreset != null) {
            runQuickActionForPreset(matchedPreset, false, false);
            return true;
        }
        
        // Fallback to legacy keybindings
        if(kb_quickaction.key().match(ev) || kb_quickignaction.key().match(ev) || kb_mousequickaction.key().match(ev)) {
            final NUI boundUI = NUtils.getUI();
            final NGameUI boundGui = (boundUI != null) ? boundUI.gui : null;
            if (boundGui == null) return super.keydown(ev);

            Thread t;
            (t = new Thread(new Runnable()
            {
                @Override
                public void run()
                {
                    ThreadLocalUI.set(boundUI);
                    try
                    {
                        if(kb_quickaction.key().match(ev))
                            new QuickActionBot(false, false).run(boundGui);
                        else if(kb_quickignaction.key().match(ev))
                            new QuickActionBot(true, false).run(boundGui);
                        else if(kb_mousequickaction.key().match(ev))
                            new QuickActionBot(false, true).run(boundGui);
                    }
                    catch (InterruptedException e)
                    {
                        boundGui.msg("quick action error" + ":" + "STOPPED");
                    }
                    finally
                    {
                        ThreadLocalUI.clear();
                    }
                }
            }, "quick action")).start();


        }

        // Handle R key for rotation during area selection
        if(ev.code == 82 && isAreaSelectionMode.get()) {  // R key
            rotationRequested = true;
            return true;
        }
        
        if(kb_displaypbox.key().match(ev) ){
            boolean val = (Boolean) NConfig.get(NConfig.Key.player_box);
            NConfig.set(NConfig.Key.player_box, !val);
            NUtils.getGameUI().msg("Player gridbox: " + !val);
        }
        if(kb_displayfov.key().match(ev) ){
            boolean val = (Boolean) NConfig.get(NConfig.Key.player_fov);
            NConfig.set(NConfig.Key.player_fov, !val);
            NUtils.getGameUI().msg("Player vofbox: " + !val);
        }
        if(kb_displaygrid.key().match(ev) ){
            boolean val = (Boolean) NConfig.get(NConfig.Key.gridbox);
            NConfig.set(NConfig.Key.gridbox, !val);
            NUtils.getGameUI().msg("Gridbox: " + !val);
        }
        if(kb_togglebb.key().match(ev)) {
            boolean val = (Boolean) NConfig.get(NConfig.Key.showBB);
            NConfig.set(NConfig.Key.showBB, !val);
            NUtils.getGameUI().msg("Bounding Boxes: " + (!val ? "enabled" : "disabled"));
            // The World panel stages this value on open and writes it back on Save, so an open
            // panel would otherwise revert what this hotkey just did.
            nurgling.widgets.nsettings.World world = openWorldPanel();
            if (world != null)
                world.syncShowBB();
        }
        if(kb_cyclebbmode.key().match(ev)) {
            String currentMode = (String) NConfig.get(NConfig.Key.bbDisplayMode);
            if (currentMode == null) currentMode = "FILLED";
            
            String newMode;
            switch (currentMode) {
                case "FILLED":
                    newMode = "FILLED_ALWAYS";
                    break;
                case "FILLED_ALWAYS":
                    newMode = "OUTLINE";
                    break;
                case "OUTLINE":
                    newMode = "OUTLINE_ALWAYS";
                    break;
                case "OUTLINE_ALWAYS":
                    newMode = "FILLED";
                    break;
                default:
                    newMode = "FILLED";
                    break;
            }
            
            NConfig.set(NConfig.Key.bbDisplayMode, newMode);
            nurgling.overlays.NModelBox.invalidateStyles();
            
            // Display user-friendly message
            String displayMsg;
            switch (newMode) {
                case "FILLED":
                    displayMsg = "Filled (depth-aware)";
                    break;
                case "FILLED_ALWAYS":
                    displayMsg = "Filled (always visible)";
                    break;
                case "OUTLINE":
                    displayMsg = "Outline (depth-aware)";
                    break;
                case "OUTLINE_ALWAYS":
                    displayMsg = "Outline (always visible)";
                    break;
                default:
                    displayMsg = newMode;
                    break;
            }
            NUtils.getGameUI().msg("Bounding Box Mode: " + displayMsg);
        }
        if(kb_cleardmg.key().match(ev))
        {
            NDMGOverlay.clearAll();
            NUtils.getGameUI().msg("Damage overlays cleared");
            return true;
        }
        if(kb_beehiveradius.key().match(ev))
            return toggleRadius(NConfig.Key.showBeehiveRadius, "opt.keybind.beehive_radius");
        if(kb_troughradius.key().match(ev))
            return toggleRadius(NConfig.Key.showTroughRadius, "opt.keybind.trough_radius");
        if(kb_moundbedradius.key().match(ev))
            return toggleRadius(NConfig.Key.showMoundBedRadius, "opt.keybind.moundbed_radius");
        if(kb_minesupportradius.key().match(ev))
            return toggleRadius(NConfig.Key.showMineSupportRadius, "opt.keybind.minesupport_radius");
        if(kb_storageicons.key().match(ev)) {
            boolean val = !(Boolean) NConfig.get(NConfig.Key.showStorageIcons);
            NConfig.set(NConfig.Key.showStorageIcons, val);
            monitoring.StorageIconCache.configChanged();
            NUtils.getGameUI().msg(nurgling.i18n.L10n.get("opt.keybind.storage_icons") + ": "
                    + nurgling.i18n.L10n.get(val ? "world.radius_on" : "world.radius_off"));
            // An open QoL panel holds a staged copy of this flag and would write it back on Save.
            NGameUI gui = NUtils.getGameUI();
            if (gui.opts != null && gui.opts.nqolwnd instanceof OptWnd.NSettingsPanel) {
                OptWnd.NSettingsPanel panel = (OptWnd.NSettingsPanel) gui.opts.nqolwnd;
                if (panel.settingsWindow != null && panel.settingsWindow.qol != null)
                    panel.settingsWindow.qol.syncStorageIcons();
            }
            return true;
        }
        if(kb_flatworld.key().match(ev)) {
            nurgling.tools.FlatWorld.toggle();
            NUtils.getGameUI().msg("Flat world: " + (nurgling.tools.FlatWorld.isEnabled() ? "enabled" : "disabled"));
            // Same reason as the bounding box hotkey: an open World panel holds a staged copy of
            // this value and would write it back over us on Save.
            nurgling.widgets.nsettings.World world = openWorldPanel();
            if (world != null)
                world.syncFlatSurface();
            return true;
        }
        if(kb_togglenature.key().match(ev)) {
            // GobHide.setEnabled owns the sweep and the minimap button state; settings panels
            // re-read config in load() when they are opened, so nothing needs pushing to them.
            nurgling.tools.GobHide.toggle();
            NUtils.getGameUI().msg("Hide Objects: " + (nurgling.tools.GobHide.isEnabled() ? "enabled" : "disabled"));
            // Must consume: the minimap's hide toggle carries this same binding as its gkey (for the
            // tooltip), and UI.keydown falls through to globtype when nobody handles the event,
            // which would toggle a second time and cancel this one out.
            return true;
        }

        return super.keydown(ev);
    }

    /** The World settings panel, if the user happens to have it open, otherwise null. */
    /** Flips one of the object radius overlays; the overlays watch the flag and redraw themselves. */
    private static boolean toggleRadius(NConfig.Key key, String labelKey) {
        boolean val = !(Boolean) NConfig.get(key);
        NConfig.set(key, val);
        NUtils.getGameUI().msg(nurgling.i18n.L10n.get(labelKey) + ": " + nurgling.i18n.L10n.get(val ? "world.radius_on" : "world.radius_off"));
        // An open World panel holds a staged copy of these flags and would write it back on Save.
        nurgling.widgets.nsettings.World world = openWorldPanel();
        if (world != null)
            world.syncObjectRadii();
        return true;
    }

    private static nurgling.widgets.nsettings.World openWorldPanel() {
        NGameUI gui = NUtils.getGameUI();
        if (gui == null || gui.opts == null || !(gui.opts.nqolwnd instanceof OptWnd.NSettingsPanel))
            return null;
        OptWnd.NSettingsPanel panel = (OptWnd.NSettingsPanel) gui.opts.nqolwnd;
        if (panel.settingsWindow == null)
            return null;
        return panel.settingsWindow.world;
    }

    /**
     * Find a preset that matches the given key event
     */
    @SuppressWarnings("unchecked")
    private QuickActionPreset findMatchingPreset(KeyDownEvent ev) {
        try {
            Object presetsObj = NConfig.get(NConfig.Key.q_presets);
            if (presetsObj instanceof ArrayList) {
                ArrayList<?> presetsList = (ArrayList<?>) presetsObj;
                for (Object obj : presetsList) {
                    QuickActionPreset preset = null;
                    if (obj instanceof QuickActionPreset) {
                        preset = (QuickActionPreset) obj;
                    } else if (obj instanceof HashMap) {
                        preset = new QuickActionPreset((HashMap<String, Object>) obj);
                    }
                    
                    if (preset != null && preset.keybind != null && !preset.keybind.isEmpty()) {
                        KeyMatch km = KeyMatch.restore(preset.keybind);
                        if (km != null && km.match(ev)) {
                            return preset;
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Ignore errors in preset matching
        }
        return null;
    }

    /**
     * Run quick action with patterns from the specified preset
     */
    private void runQuickActionForPreset(QuickActionPreset preset, boolean ignorePattern, boolean useMouse) {
        final NUI boundUI = NUtils.getUI();
        final NGameUI boundGui = (boundUI != null) ? boundUI.gui : null;
        if (boundGui == null) return;

        Thread t = new Thread(() -> {
            ThreadLocalUI.set(boundUI);
            try {
                new QuickActionBot(ignorePattern, useMouse, preset).run(boundGui);
            } catch (InterruptedException e) {
                boundGui.msg("quick action error: STOPPED");
            } finally {
                ThreadLocalUI.clear();
            }
        }, "quick action - " + preset.name);
        t.start();
    }

    public class NSelector extends Selector
    {
        public NSelector(Coord max) {
            super(max);
        }
        
        @Override
        public void mmousemove(Coord mc) {
            super.mmousemove(mc);
            // Update current selection coords for live ghost preview
            if (sc != null) {
                Coord tc = getec(mc);
                Coord c1 = new Coord(Math.min(tc.x, sc.x), Math.min(tc.y, sc.y));
                Coord c2 = new Coord(Math.max(tc.x, sc.x), Math.max(tc.y, sc.y));
                currentSelectionCoords = new Pair<>(c1, c2.add(1, 1));
            }
        }
        
        public boolean mmouseup(Coord mc, int button)
        {
            synchronized (NMapView.this)
            {
                if (sc != null)
                {
                    Coord ec = mc.div(MCache.tilesz2);
                    xl.mv = false;
                    tt = null;
                    areaSpace = new NArea.Space(sc,ec);
                    
                    // Send area to chat ONLY if it was activated via Alt+Ctrl+LMB
                    if(isChatAreaSharingMode.get()) {
                        sendAreaToChat(areaSpace);
                        isChatAreaSharingMode.set(false); // Reset flag after sending
                    }
                    
                    currentSelectionCoords = null;
                    glob.map.remove(ol);
                    mgrab.remove();
                    sc = null;
                    destroy();
                    selection = null;
                    isAreaSelectionMode.set(false);
                }
                return (true);
            }
        }
    }

    /**
     * Selector for zone measurement tool
     * Similar to NSelector but notifies the tool instead of creating areas
     */
    public class ZoneMeasureSelector extends Selector {
        public ZoneMeasureSelector() {
            super(null);  // No max size limit
        }

        @Override
        public void mmousemove(Coord mc) {
            super.mmousemove(mc);
            // Live dimension display is handled by parent Selector's tt field
        }

        @Override
        public boolean mmouseup(Coord mc, int button) {
            synchronized (NMapView.this) {
                if (sc != null) {
                    Coord ec = mc.div(MCache.tilesz2);

                    // Notify the tool with tile coordinates
                    if (zoneMeasureTool != null) {
                        zoneMeasureTool.onAreaSelected(sc, ec);
                    }

                    // Cleanup
                    xl.mv = false;
                    tt = null;
                    glob.map.remove(ol);
                    mgrab.remove();
                    sc = null;
                    destroy();
                    selection = null;
                    zoneMeasureMode = false;
                }
                return true;
            }
        }

        @Override
        public void destroy() {
            synchronized (NMapView.this) {
                // Notify tool of cancellation if we're being destroyed without completing
                if (sc != null && zoneMeasureTool != null) {
                    zoneMeasureTool.onSelectionCancelled();
                }
                super.destroy();
                zoneMeasureMode = false;
            }
        }
    }

    /**
     * Construct a local Plob (no server round-trip) and install it as the
     * current placement. Used by Base planner's MMB clone-pick. Returns true
     * on success, false if the resource couldn't be loaded.
     *
     * Lives in NMapView (a subclass of MapView) so the protected Plob
     * constructor is accessible.
     */
    protected boolean startLocalPlacement(String resName, byte[] sdtBytes) {
        if (resName == null) return false;
        try {
            // Cancel any existing placement preview so the new one takes its place.
            if (this.placing != null) uimsg("unplace");
            final Indir<Resource> res = Resource.remote().load(resName);
            final Message sdt = (sdtBytes != null && sdtBytes.length > 0)
                    ? new MessageBuf(sdtBytes) : Message.nil;
            this.placing = glob.loader.defer(() -> {
                Plob p = createPlob(res, new MessageBuf(sdt));
                p.place();
                return p;
            });
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * One-shot rectangle selector armed by the Base planner "CLEAR IN AREA" button.
     * On release, deletes all ghosts in the active layer that fall within the
     * world-pixel rectangle, then disarms the planner.
     */
    public class PlanningDeleteSelector extends Selector
    {
        public PlanningDeleteSelector() { super(null); }

        @Override
        public void mmousemove(Coord mc) {
            super.mmousemove(mc);
            if (sc != null) {
                Coord tc = getec(mc);
                Coord c1 = new Coord(Math.min(tc.x, sc.x), Math.min(tc.y, sc.y));
                Coord c2 = new Coord(Math.max(tc.x, sc.x), Math.max(tc.y, sc.y));
                currentSelectionCoords = new Pair<>(c1, c2.add(1, 1));
            }
        }

        @Override
        public boolean mmouseup(Coord mc, int button) {
            synchronized (NMapView.this) {
                if (sc != null) {
                    Coord ec = mc.div(MCache.tilesz2);
                    Coord t1 = new Coord(Math.min(ec.x, sc.x), Math.min(ec.y, sc.y));
                    Coord t2 = new Coord(Math.max(ec.x, sc.x), Math.max(ec.y, sc.y)).add(1, 1);
                    Coord2d minW = new Coord2d(t1.x * MCache.tilesz.x, t1.y * MCache.tilesz.y);
                    Coord2d maxW = new Coord2d(t2.x * MCache.tilesz.x, t2.y * MCache.tilesz.y);
                    int removed = NUtils.getUI().core.planningLayer.removeInArea(minW, maxW);
                    NUtils.getGameUI().msg("Base planner: removed " + removed + " ghost(s)");
                    if (NUtils.getGameUI().basePlanner != null) {
                        NUtils.getGameUI().basePlanner.disarmClearInArea();
                        NUtils.getGameUI().basePlanner.refresh();
                    }
                    xl.mv = false;
                    tt = null;
                    currentSelectionCoords = null;
                    glob.map.remove(ol);
                    mgrab.remove();
                    sc = null;
                    destroy();
                    selection = null;
                }
                return true;
            }
        }
    }

    /**
     * One-shot rectangle selector armed by the Base planner "Save region" button. On release, asks
     * for a name and saves the ghosts of every visible layer inside the rectangle as a preset; with
     * {@code fromWorld} (Planner presets "From world"), what is built there as well.
     */
    public class PlanningPresetSelector extends Selector
    {
        private final boolean fromWorld;

        public PlanningPresetSelector(boolean fromWorld) {
            super(null);
            this.fromWorld = fromWorld;
        }

        @Override
        public void mmousemove(Coord mc) {
            super.mmousemove(mc);
            if (sc != null) {
                Coord tc = getec(mc);
                Coord c1 = new Coord(Math.min(tc.x, sc.x), Math.min(tc.y, sc.y));
                Coord c2 = new Coord(Math.max(tc.x, sc.x), Math.max(tc.y, sc.y));
                currentSelectionCoords = new Pair<>(c1, c2.add(1, 1));
            }
        }

        @Override
        public boolean mmouseup(Coord mc, int button) {
            synchronized (NMapView.this) {
                if (sc != null) {
                    Coord ec = mc.div(MCache.tilesz2);
                    Coord t1 = new Coord(Math.min(ec.x, sc.x), Math.min(ec.y, sc.y));
                    Coord t2 = new Coord(Math.max(ec.x, sc.x), Math.max(ec.y, sc.y)).add(1, 1);
                    nurgling.widgets.NBasePlannerWidget planner = NUtils.getGameUI().basePlanner;
                    if (planner != null && fromWorld) {
                        planner.disarmSaveWorldRegion();
                        planner.saveWorldRegion(t1.mul(MCache.tilesz), t2.mul(MCache.tilesz));
                    } else if (planner != null) {
                        planner.disarmSavePresetRegion();
                        planner.savePresetRegion(t1.mul(MCache.tilesz), t2.mul(MCache.tilesz));
                    }
                    xl.mv = false;
                    tt = null;
                    currentSelectionCoords = null;
                    glob.map.remove(ol);
                    mgrab.remove();
                    sc = null;
                    destroy();
                    selection = null;
                }
                return true;
            }
        }
    }

    /** One-shot rectangle selector armed by the Base planner "Build region" button. */
    public class PlanningBuildSelector extends Selector
    {
        public PlanningBuildSelector() { super(null); }

        @Override
        public void mmousemove(Coord mc) {
            super.mmousemove(mc);
            if (sc != null) {
                Coord tc = getec(mc);
                Coord c1 = new Coord(Math.min(tc.x, sc.x), Math.min(tc.y, sc.y));
                Coord c2 = new Coord(Math.max(tc.x, sc.x), Math.max(tc.y, sc.y));
                currentSelectionCoords = new Pair<>(c1, c2.add(1, 1));
            }
        }

        @Override
        public boolean mmouseup(Coord mc, int button) {
            synchronized (NMapView.this) {
                if (sc != null) {
                    Coord ec = mc.div(MCache.tilesz2);
                    Coord t1 = new Coord(Math.min(ec.x, sc.x), Math.min(ec.y, sc.y));
                    Coord t2 = new Coord(Math.max(ec.x, sc.x), Math.max(ec.y, sc.y)).add(1, 1);
                    nurgling.widgets.NBasePlannerWidget planner = NUtils.getGameUI().basePlanner;
                    if (planner != null) {
                        planner.disarmBuildRegion();
                        planner.buildRegion(t1.mul(MCache.tilesz), t2.mul(MCache.tilesz));
                    }
                    xl.mv = false;
                    tt = null;
                    currentSelectionCoords = null;
                    glob.map.remove(ol);
                    mgrab.remove();
                    sc = null;
                    destroy();
                    selection = null;
                }
                return true;
            }
        }
    }

    /**
     * Send selected area to chat in @Area format
     * Format: @Area(grid:x,y;grid:x,y) - two corner points (upper-left and bottom-right)
     */
    private void sendAreaToChat(NArea.Space space) {
        if(space == null || space.space.isEmpty())
            return;
            
        try {
            // Find the overall bounding box across all grids
            Coord minWorldTile = null;
            Coord maxWorldTile = null;
            
            for(Map.Entry<Long, NArea.VArea> entry : space.space.entrySet()) {
                long gridId = entry.getKey();
                Area area = entry.getValue().area;
                
                // Get grid to calculate world tile coordinates
                MCache.Grid grid = NUtils.getGameUI().map.glob.map.findGrid(gridId);
                if(grid == null) continue;
                
                // Convert local grid tile coords to world tile coords
                // grid.gc is grid coordinate, area.ul/br are tile coords within the grid
                // Note: area.br already has +1 added by Space constructor, so we subtract it
                // because Space constructor will add it again when parsing from chat
                Coord worldULTile = grid.gc.mul(MCache.cmaps).add(area.ul);
                Coord worldBRTile = grid.gc.mul(MCache.cmaps).add(area.br.sub(1, 1));
                
                if(minWorldTile == null) {
                    minWorldTile = worldULTile;
                    maxWorldTile = worldBRTile;
                } else {
                    minWorldTile = new Coord(
                        Math.min(minWorldTile.x, worldULTile.x),
                        Math.min(minWorldTile.y, worldULTile.y)
                    );
                    maxWorldTile = new Coord(
                        Math.max(maxWorldTile.x, worldBRTile.x),
                        Math.max(maxWorldTile.y, worldBRTile.y)
                    );
                }
            }
            
            if(minWorldTile == null || maxWorldTile == null)
                return;
                
            // Convert world tile coords back to grid:local format for both corners
            Coord minGrid = minWorldTile.div(MCache.cmaps);
            Coord maxGrid = maxWorldTile.div(MCache.cmaps);
            
            Coord minLocal = minWorldTile.mod(MCache.cmaps);
            Coord maxLocal = maxWorldTile.mod(MCache.cmaps);
            
            MCache.Grid minGridObj = NUtils.getGameUI().map.glob.map.grids.get(minGrid);
            MCache.Grid maxGridObj = NUtils.getGameUI().map.glob.map.grids.get(maxGrid);
            
            if(minGridObj == null || maxGridObj == null)
                return;
            
            // Format: @Area(grid:x,y;grid:x,y)
            String areaStr = String.format("@Area(%d:%d,%d;%d:%d,%d)",
                minGridObj.id, minLocal.x, minLocal.y,
                maxGridObj.id, maxLocal.x, maxLocal.y);
            
            sendToSelectedChat(areaStr);
        } catch(Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Post a line to the chat channel the player currently has selected, which is what
     * decides who sees a ping. Realm chat is redirected to the location channel, because
     * a ping is addressed to the people around you, never to a whole realm.
     */
    public static boolean sendToSelectedChat(String line) {
        GameUI gui = NUtils.getGameUI();
        if(gui == null || gui.chat == null)
            return false;
        ChatUI.Channel chat = gui.chat.sel;
        /* A ping travels as an ordinary chat line, so with no channel selected there is nowhere
         * to send it and the gesture quietly does nothing. */
        if(!(chat instanceof ChatUI.EntryChannel))
            return false;
        if(chat.getClass().getName().contains("Realm"))
            chat = gui.chat.findLocationChat();
        if(!(chat instanceof ChatUI.EntryChannel))
            return false;
        ((ChatUI.EntryChannel)chat).send(line);
        return true;
    }

    /**
     * Broadcast a map ping for one tile, addressed by server grid id plus the tile's
     * offset inside that grid - see {@link nurgling.PingService} for why that is the only
     * coordinate the receiving clients can make sense of.
     */
    public static boolean sendPingToChat(long gridId, Coord local) {
        return sendToSelectedChat(String.format("@Point(%d:%d,%d)", gridId, local.x, local.y));
    }

    /**
     * Ping the tile under a world position, the counterpart of the alt-click object ping
     * in MapView. Returns false when the grid is not loaded, which should not happen for
     * a spot the player just clicked on but leaves the click to fall through if it does.
     */
    public boolean sendPointPing(Coord2d mc) {
        Coord tc = mc.floor(MCache.tilesz);
        MCache.Grid grid;
        synchronized(glob.map.grids) {
            grid = glob.map.grids.get(tc.div(MCache.cmaps));
        }
        if(grid == null)
            return false;
        return sendPingToChat(grid.id, tc.sub(grid.ul));
    }

    /** Plain left-click on a milestone gob while a route is being edited splices it into the route; false if there's nothing to do. */
    public boolean spliceMilestoneAt(Gob gob) {
        NGameUI gui = NUtils.getGameUI();
        if(gui == null || gui.activeRouteEditor == null || gob == null || gob.ngob == null)
            return false;
        String hash = gob.ngob.hash;
        if(hash == null)
            return false;
        return gui.activeRouteEditor.spliceMilestoneFromWorld(hash);
    }

    /**
     * Queue a waypoint at a world position - the world's half of alt+LMB, matching what
     * NMiniMapWnd.clickloc and NMapWnd.handleWaypointClick do from a map.
     *
     * <p>Returning false leaves the click to fall through and walk normally.
     *
     * <p>While a route is being edited, this adds a waypoint to that route instead of queueing a movement.
     */
    public boolean addWaypointAt(Coord2d mc) {
        NGameUI gui = NUtils.getGameUI();
        if(gui == null || gui.mmap == null)
            return false;
        haven.MiniMap.Location sessloc = gui.mmap.sessloc;
        if(sessloc == null)
            return false;
        Coord tc = mc.floor(MCache.tilesz).add(sessloc.tc);
        haven.MiniMap.Location loc = new haven.MiniMap.Location(sessloc.seg, tc);

        if(gui.activeRouteEditor != null) {
            gui.activeRouteEditor.addWaypointFromWorld(loc);
            return true;
        }

        if(gui.waypointMovementService == null)
            return false;
        gui.waypointMovementService.addWaypoint(loc, sessloc);
        return true;
    }

    public Collection<String> areas(){
        LinkedList<String> areasNames = new LinkedList<>();
        for(NArea area : glob.map.areas.values())
        {
            areasNames.add(area.name);
        }
        return areasNames;
    }

    public NArea findArea(String name)
    {
        for(NArea area : glob.map.areas.values())
        {
            if(area.name.equals(name))
            {
                return area;
            }
        }
        return null;
    }

    public void removeArea(String name)
    {
        NArea area = findArea(name);
        if (area != null) {
            removeAreaById(area.id);
        }
    }

    public void removeAreaById(int areaId)
    {
        NArea area = glob.map.areas.get(areaId);
        if (area != null) {
            area.inWork = true;
            glob.map.areas.remove(areaId);
            // Track locally deleted areas to prevent restoration during sync
            locallyDeletedAreas.add(areaId);
            System.out.println("Area deleted locally: " + areaId + " (" + area.name + ")");
            synchronized (dummys) {
                Gob dummy = dummys.get(area.gid);
                if(dummy != null) {
                    glob.oc.remove(dummy);
                    dummys.remove(area.gid);
                }
            }
            NUtils.getGameUI().areas.removeArea(areaId);

            // Delete from database if enabled
            if ((Boolean) nurgling.NConfig.get(nurgling.NConfig.Key.ndbenable) &&
                nurgling.NCore.databaseManager != null && 
                nurgling.NCore.databaseManager.isReady()) {
                String profile = NUtils.getGameUI().getGenus();
                if (profile == null || profile.isEmpty()) {
                    profile = "global";
                }
                nurgling.NCore.databaseManager.getAreaService().deleteAreaAsync(areaId, profile);
            }
        }
    }

    /**
     * Check if an area was deleted locally to prevent restoration during sync
     */
    public boolean isLocallyDeleted(int areaId) {
        return locallyDeletedAreas.contains(areaId);
    }

    /**
     * Clear the locally deleted areas set (called when areas are reloaded)
     */
    public void clearLocallyDeletedAreas() {
        locallyDeletedAreas.clear();
    }

    public void changeArea(String name)
    {
        for(NArea area : glob.map.areas.values())
        {
            if(area.name.equals(name))
            {
                changeArea(area.id);
                break;
            }
        }
    }

    public void changeArea(int id)
    {
        NArea area = glob.map.areas.get(id);
        if (area != null)
        {
            area.inWork = true;
            if(NUtils.getGameUI()!=null && NUtils.getGameUI().map!=null)
            {
                NOverlay nol = NUtils.getGameUI().map.nols.get(area.id);
                if (nol != null)
                    nol.remove();
                synchronized (dummys) {
                    Gob dummy = dummys.get(area.gid);
                    if(dummy != null) {
                        glob.oc.remove(dummy);
                        dummys.remove(area.gid);
                    }
                }
                NUtils.getGameUI().map.nols.remove(area.id);
            }
            NAreaSelector.changeArea(area);
        }
    }

    public void changeAreaName(Integer id, String new_name)
    {
        NArea area = glob.map.areas.get(id);
        area.name = new_name;
        area.markDirty(nurgling.areas.AreaFieldGroup.IDENTITY);
        NConfig.needAreasUpdate();
    }

    void getGob(Coord c) {
        new Hittest(c) {
            @Override
            protected void hit(Coord pc, Coord2d mc, ClickData inf) {
                if (inf != null) {
                    Gob gob = Gob.from(inf.ci);
                    if (gob != null) {
                        selectedGob = gob;
                    }
                    isGobSelectionMode.set(false);
                }
            }
        }.run();
    }
//
//    @Override
//    public boolean drop(final Coord cc, Coord ul) {
//        if(!ui.modctrl) {
//            new Hittest(cc) {
//                public void hit(Coord pc, Coord2d mc, ClickData inf) {
//                    click(mc, 1, ui.mc, mc.floor(posres), 1, ui.modflags());
//                }
//            }.run();
//            return true;
//        }
//        new Hittest(cc) {
//            public void hit(Coord pc, Coord2d mc, ClickData inf) {
//                wdgmsg("drop", pc, mc.floor(posres), ui.modflags());
//            }
//        }.run();
//        return(true);
//    }
//
//    public void click(Coord2d mc, int button, Object... args) {
////        boolean send = true;
////        if(button == 1 ) {
////            if(ui.modmeta) {
////                args[3] = 0;
////                send = NUtils.getGameUI().pathQueue.add(mc);
////            } else {
////                if(NUtils.isIdleCurs())
////                    NUtils.getGameUI().pathQueue.start(mc);
////            }
////        }
////        if(button == 3){
////            if(NUtils.getGameUI().pathQueue.size()<=1)
////                NUtils.getGameUI().pathQueue.clear();
////        }
////        if(send && !NUtils.getGameUI().nomadMod)
//            wdgmsg("click", args);
//    }


    void checkTempMarks() {
        if ((Boolean) NConfig.get(NConfig.Key.tempmark)) {
            final Coord2d cmap = new Coord2d(cmaps);
            if (NUtils.player() != null && ui.gui.mmap != null && ui.gui.mmap.sessloc != null) {
                Coord2d pl = NUtils.player().rc;
                final List<NMiniMap.TempMark> marks = new ArrayList<>(tempMarkList);
                long currenttime = System.currentTimeMillis();
                for (NMiniMap.TempMark cm : marks) {
                    Gob g = Finder.findGob(cm.id);
                    
                    // Check if mark position is inside player's visible area
                    boolean markIsInPlayerVisibleArea = ((NMiniMap) ui.gui.mmap).checktemp(cm, pl);
                    
                    if (g == null) {
                        // Object is no longer in game (disappeared/left server's view)
                        
                        // If this is the FIRST tick where object is gone
                        if (cm.objectExists) {
                            cm.objectExists = false;
                            cm.disappearedAt = currenttime;
                            cm.lastupdate = currenttime;
                            
                            // Check if object is CURRENTLY in inner zone relative to player
                            // (not the saved value, because player might have moved!)
                            boolean currentlyInInnerZone = ((NMiniMap) ui.gui.mmap).isInInnerZone(cm.gc);
                            
                            // If object is inside inner zone (~71 tiles) - it was collected/killed
                            // If object is outside inner zone - it left the area (player moved away or object moved)
                            if (currentlyInInnerZone) {
                                tempMarkList.remove(cm);
                                continue;
                            }
                            
                            // Object is outside inner zone - keep the mark
                            // Record if player is currently near the mark (to detect when they leave and return)
                            cm.wasInsideVisibleArea = markIsInPlayerVisibleArea;
                            continue;
                        }
                        
                        // Calculate age since disappearance
                        long ageSinceDisappeared = currenttime - cm.disappearedAt;
                        
                        // Remove if mark is too old (exceeded temsmarktime minutes since disappearance)
                        int temsmarktime = (Integer) NConfig.get(NConfig.Key.temsmarktime);
                        if (ageSinceDisappeared > temsmarktime * 1000L * 60L) {
                            tempMarkList.remove(cm);
                            continue;
                        }
                        
                        // Throttle distance/visibility checks to once per second
                        if (currenttime - cm.lastupdate > 1000) {
                            cm.lastupdate = currenttime;
                            
                            // Check if distance checking is disabled (for caves/houses)
                            boolean ignoreDist = (Boolean) NConfig.get(NConfig.Key.tempmarkIgnoreDist);
                            
                            // Remove if mark is too far from player (exceeded temsmarkdist)
                            // Skip this check if ignoreDist is enabled
                            if (!ignoreDist) {
                                // temsmarkdist is in "mega grids" - each unit = 100 tiles
                                // So temsmarkdist=4 means 400 tiles square around player
                                int temsmarkdist = (Integer) NConfig.get(NConfig.Key.temsmarkdist);
                                int maxDistTiles = temsmarkdist * 100; // Convert to tiles
                                
                                // Get player position in global tile coords (same system as cm.gc)
                                Coord playerGC = pl.floor(tilesz).add(ui.gui.mmap.sessloc.tc);
                                
                                // Calculate square around player
                                Coord playerUL = playerGC.sub(maxDistTiles, maxDistTiles);
                                Coord playerBR = playerGC.add(maxDistTiles, maxDistTiles);
                                
                                // Check if mark is outside this square
                                if (cm.gc.x < playerUL.x || cm.gc.x > playerBR.x ||
                                    cm.gc.y < playerUL.y || cm.gc.y > playerBR.y) {
                                    tempMarkList.remove(cm);
                                    continue;
                                }
                            }
                            
                            // Track player position relative to mark to detect "return"
                            if (markIsInPlayerVisibleArea) {
                                // Player is near the mark
                                if (!cm.wasInsideVisibleArea) {
                                    // Player RETURNED to mark location (was away, now near)
                                    // Remove mark - player can see object is not there
                                    tempMarkList.remove(cm);
                                    continue;
                                }
                                // Player was already near - keep tracking
                            } else {
                                // Player moved away from mark location
                                cm.wasInsideVisibleArea = false;
                            }
                        }
                    } else {
                        // Object exists in game - mark it as existing and update coordinates
                        cm.objectExists = true;
                        cm.disappearedAt = 0;
                        cm.rc = g.rc;
                        cm.gc = g.rc.floor(tilesz).add(ui.gui.mmap.sessloc.tc);
                        
                        // Always update timestamp while object exists and is being tracked
                        cm.start = currenttime;
                        cm.lastupdate = cm.start;
                        
                        // Check if object is in inner zone (~71 tiles)
                        // wasInsideVisibleArea = true means "in inner zone" while object exists
                        boolean inInnerZone = ((NMiniMap) ui.gui.mmap).isInInnerZone(cm.gc);
                        cm.wasInsideVisibleArea = inInnerZone;
                        
                        // Update buddy color
                        haven.res.ui.obj.buddy.Buddy buddy = g.getattr(haven.res.ui.obj.buddy.Buddy.class);
                        if(buddy != null && buddy.buddy() != null && buddy.buddy().group >= 0 && buddy.buddy().group < BuddyWnd.gc.length) {
                            cm.buddyColor = BuddyWnd.gc[buddy.buddy().group];
                        } else {
                            cm.buddyColor = null;
                        }
                    }
                }
            }
        }
    }

    // Extended Plob class with bounding box support
    public class NPlob extends Plob {
        private NModelBox boundingBox;

        public NPlob(Indir<Resource> res, Message sdt) {
            super(res, sdt);
            // Ctrl-held object-to-object snapping (falls back to grid without Ctrl).
            this.adjust = new NStdPlace();
            // Add bounding box support for temporal objects
            addPlobBoundingBox(res, sdt);
        }

        // Add bounding box support for Plob objects using Gobcopy hitbox
        private void addPlobBoundingBox(Indir<Resource> res, Message sdt)
        {
            // Get the Gob copy that will be placed to extract its hitbox
            ResDrawable drawable = getattr(ResDrawable.class);
            if (drawable != null && drawable.spr instanceof Gobcopy)
            {
                Gobcopy gobcopy = (Gobcopy) drawable.spr;
                Gob targetGob = gobcopy.gob;

                // Check if the target Gob has a hitbox
                if (targetGob != null && targetGob.ngob != null && targetGob.ngob.hitBox != null)
                {
                    // Add NModelBox overlay using the existing hitbox from the target Gob
                    boundingBox = new NModelBox(targetGob);
                    addcustomol(boundingBox);
                }
            }
        }
    }

    /** Ensure the local-placement path (e.g. MMB clone-pick) also gets an NPlob
     *  (with snapping + bounding box) rather than a plain haven Plob. */
    @Override
    public Plob createPlob(Indir<Resource> res, Message sdt) {
        return(new NPlob(res, sdt));
    }

    // Override uimsg to use NPlob instead of Plob
    @Override
    public void uimsg(String msg, Object... args) {
        if(msg.equals("place")) {
            Loader.Future<Plob> placing = this.placing;
            if(placing != null) {
                if(!placing.cancel()) {
                    Plob ob = placing.get();
                    synchronized(ob) {
                        ob.slot.remove();
                    }
                }
                this.placing = null;
            }
            int a = 0;
            Indir<Resource> res = ui.sess.getresv(args[a++]);
            Message sdt;
            if((args.length > a) && (args[a] instanceof byte[]))
                sdt = new MessageBuf((byte[])args[a++]);
            else
                sdt = Message.nil;
            int oa = a;
            // Use NPlob instead of Plob
            this.placing = glob.loader.defer(new Supplier<Plob>() {
                int a = oa;
                Plob ret = null;
                public Plob get() {
                    if(ret == null) {
                        ret = new NPlob(res, new MessageBuf(sdt)); // Use NPlob here
                        nurgling.actions.bots.blueprint.BuildPaginae.notePlaced(res.get().name);
                    }
                    while(a < args.length) {
                        int a2 = a;
                        Indir<Resource> ores = ui.sess.getresv(args[a2++]);
                        Message odt;
                        if((args.length > a2) && (args[a2] instanceof byte[]))
                            odt = new MessageBuf((byte[])args[a2++]);
                        else
                            odt = Message.nil;
                        ret.addol(ores, odt);
                        a = a2;
                    }
                    ret.place();
                    return(ret);
                }
            });
        } else {
            // For all other messages, use the parent implementation
            super.uimsg(msg, args);
        }
    }

    /**
     * Adds a directional vector for triangulation
     * @param originTileCoords Tile coordinates where vector starts (segment-relative)
     * @param targetTileCoords Tile coordinates of the target (segment-relative)
     * @param targetName Name of the target
     * @param targetGobId Gob ID of the target (-1 if none)
     */
    public void addDirectionalVector(Coord originTileCoords, Coord targetTileCoords, String targetName, long targetGobId) {
        // Skip if origin and target are the same
        if(originTileCoords.equals(targetTileCoords)) {
            return;
        }

        nurgling.tools.DirectionalVector vector = new nurgling.tools.DirectionalVector(
            originTileCoords, targetTileCoords, targetName, targetGobId
        );
        directionalVectors.add(vector);
    }

    /**
     * Clears all directional vectors
     */
    public void clearDirectionalVectors() {
        directionalVectors.clear();
    }

    /**
     * Sets the selected marker for line drawing (called from minimap icon clicks)
     * Creates gold line on map and 3D line in world that follows player
     * @param marker The selected marker
     * @param tileCoords Tile coordinates of the marker, or null to clear
     */
    public void setSelectedMarker(MiniMap.DisplayMarker marker, Coord tileCoords) {
        this.selectedMarker = marker;
        this.selectedMarkerTileCoords = tileCoords;

        // Update 3D line overlay
        if(tileCoords == null) {
            // Clear selection
            setMarkerTarget(null);
        } else {
            // Set selection (calculate world position from tile coords)
            NGameUI gui = NUtils.getGameUI();
            if(gui != null && gui.mmap != null && gui.mmap.sessloc != null) {
                Coord2d worldPos = tileCoords.sub(gui.mmap.sessloc.tc).mul(MCache.tilesz).add(MCache.tilesz.div(2));
                setMarkerTarget(worldPos);
            }
        }
    }

    /**
     * Sets the marker target for 3D line overlay drawing
     * @param targetPos World position of the marker, or null to clear
     */
    public void setMarkerTarget(Coord2d targetPos) {
        if(targetPos == null) {
            // Clear the overlay
            if(markerLineSlot != null) {
                markerLineSlot.remove();
                markerLineSlot = null;
            }
            markerLineOverlay = null;
        } else {
            // Create or update the overlay
            if(markerLineOverlay == null) {
                markerLineOverlay = new NMarkerLineOverlay(() -> player());
                markerLineSlot = basic.add(markerLineOverlay);
            }
            markerLineOverlay.setTarget(targetPos);
        }
    }

    /**
     * Toggles ring display for a clicked gob
     * - If gob has GobIcon: saves to settings and updates all matching gobs
     * - If gob has no GobIcon: temporary ring (session-only)
     */
    private void toggleRingForGob(Gob clickedGob) {
        if (clickedGob == null) return;
        
        // Get the gob's icon attribute
        GobIcon icon = clickedGob.getattr(GobIcon.class);
        if (icon == null) {
            // No GobIcon - use temporary ring
            toggleTempRingForGob(clickedGob);
            return;
        }
        
        // Get the settings configuration
        NGameUI gui = NUtils.getGameUI();
        if (gui == null || gui.iconconf == null) return;
        
        // Get icon instance
        GobIcon.Icon iconInstance = icon.icon();
        
        // Get setting using the proper get() method that handles creation
        GobIcon.Setting setting = gui.iconconf.get(iconInstance);
        if (setting == null) return;
        
        // Toggle the ring value and persist it, machine-globally, like every other icon setting
        setting.ring = !setting.ring;
        gui.iconconf.dsave();
        
        // Update all gobs with this icon setting (add or remove rings)
        try {
            synchronized(ui.sess.glob.oc) {
                for(Gob gob : ui.sess.glob.oc) {
                    GobIcon gobIcon = gob.getattr(GobIcon.class);
                    if(gobIcon != null) {
                        try {
                            // Create ID for this gob's icon to compare
                            GobIcon.Icon gobIconInstance = gobIcon.icon();
                            GobIcon.Setting.ID gobSettingId = new GobIcon.Setting.ID(gobIconInstance.res.name, gobIconInstance.id());
                            
                            // Compare by ID instead of object reference
                            if(gobSettingId.equals(setting.id)) {
                                // Remove existing ring
                                Gob.Overlay existingRing = gob.findol(NGobIconRing.class);
                                if(existingRing != null) {
                                    existingRing.remove();
                                }
                                
                                // Add new ring if enabled
                                if(setting.ring) {
                                    NGobIconRing ring = NGobIconRing.createAutoSize(gob);
                                    if(ring != null) {
                                        gob.addcustomol(ring);
                                    }
                                }
                            }
                        } catch (Exception e) {
                            // Skip this gob if there's an error
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Ignore errors during ring update
        }
        
        // Show feedback message
        String iconName = icon.icon().name();
        gui.msg("Ring " + (setting.ring ? "enabled" : "disabled") + " for " + iconName);
    }
    
    /**
     * Toggles temporary ring for objects without GobIcon
     * These rings are session-only and not saved to config
     * Applies to ALL objects with the same resource name
     */
    private void toggleTempRingForGob(Gob clickedGob) {
        if (clickedGob == null) return;
        
        NGameUI gui = NUtils.getGameUI();
        if (gui == null) return;
        
        // Get resource name
        String resName = clickedGob.ngob != null ? clickedGob.ngob.name : null;
        if (resName == null) {
            gui.msg("Cannot add ring - object has no resource name");
            return;
        }
        
        // Toggle state in temp config
        boolean currentState = gui.tempRingResources.getOrDefault(resName, false);
        boolean newState = !currentState;
        gui.tempRingResources.put(resName, newState);
        
        // Update all gobs with this resource name
        try {
            synchronized(ui.sess.glob.oc) {
                for(Gob gob : ui.sess.glob.oc) {
                    if (gob.ngob == null || gob.ngob.name == null) continue;
                    
                    if (gob.ngob.name.equals(resName)) {
                        // Remove existing temp ring
                        Gob.Overlay existingRing = gob.findol(nurgling.overlays.NGobTempRing.class);
                        if (existingRing != null) {
                            existingRing.remove();
                        }
                        
                        // Add new ring if enabled
                        if (newState) {
                            nurgling.overlays.NGobTempRing ring = nurgling.overlays.NGobTempRing.createAutoSize(gob);
                            if (ring != null) {
                                gob.addcustomol(ring);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Ignore errors during ring update
        }
        
        // Show feedback message
        gui.msg("Temporary ring " + (newState ? "enabled" : "disabled") + " for " + resName);
    }

}
