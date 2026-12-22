package nurgling;

import haven.*;
import haven.res.ui.rbuff.RealmBuff;
import nurgling.conf.NDiscordNotification;
import nurgling.conf.NDragProp;
import nurgling.conf.NToolBeltProp;
import nurgling.notifications.DiscordHookObject;
import nurgling.overlays.QualityOl;
import nurgling.tools.NAlias;
import nurgling.tools.NNoticeLog;
import nurgling.tools.NParser;
import nurgling.tools.NSearchItem;
import nurgling.widgets.*;

import java.awt.event.KeyEvent;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static haven.Inventory.invsq;

public class NGameUI extends GameUI
{
    public boolean nomadMod = false;
    /** Set only by CartHauler while this session's character has a cart tied; null otherwise. */
    public volatile nurgling.actions.cart.CartTow cartTow = null;
    public NBotsMenu botsMenu;
    public NAlarmWdg alarmWdg;
    public StarvationAlertWidget starvationAlertWidget;
    public AutoLogoutWidget autoLogoutWidget;
    public NQuestInfo questinfo;
    public NGUIInfo guiinfo;
    public NSearchItem itemsForSearch = null;
    public NCraftWindow craftwnd;
    public NCompass compass;
    public nurgling.craft.CraftAtlas atlas;
    public NCraftAtlas atlasWindow;
    public nurgling.widgets.NDiscoveryAtlas discoveryAtlas;
    public NEditAreaName nean;
    public NEditFolderName nefn;
    public NImportStrategyDialog importDialog;
    public Specialisation spec;
    public BotsInterruptWidget biw;
    public NEquipProxy nep;
    /** System notices from the server, so bots can react to text-only events. */
    public final NNoticeLog notices = new NNoticeLog();
    /** Red damage seen on creatures, for the HP bar over fight opponents. */
    public final nurgling.combat.CreatureDamage creatureDamage = new nurgling.combat.CreatureDamage();
    public NBeltProxy nbp;
    private SwimmingStatusBuff swimmingBuff = null;
    private TrackingStatusBuff trackingBuff = null;
    private CrimeStatusBuff crimeBuff = null;
    private AllowVisitingStatusBuff allowVisitingBuff = null;
    public NRecentActionsPanel recentActionsPanel;
    public DrinkMeter drinkMeter;
    /** This world's timers; the same instance for every session on the world. */
    public nurgling.timers.TimerStore timerStore;
    /** Localized resources: quality and timers from inspecting and collecting. */
    public nurgling.localres.LocalRes localRes;
    /** This world's forage finds; the same instance for every session on the world. */
    public nurgling.forage.ForageStore forageStore;
    /** This world's leveling plans; shared with every other session on the world. */
    public nurgling.leveling.LevelPlans levelPlans;
    public nurgling.widgets.LevelPlanWindow levelPlanWindow = null;
    public nurgling.forage.ForageRecorder forageRecorder;
    public monitoring.PileWatch pileWatch;
    public monitoring.PileLedger pileLedger;
    public monitoring.CharacterItems characterItems;
    public nurgling.equipment.AmmoCounter ammo;
    public nurgling.minelevel.MineLevelTracker mineLevel;
    public nurgling.widgets.ForageSearchWindow forageSearchWindow = null;
    public nurgling.timers.TimerNotifier timerNotifier;
    public nurgling.todo.TaskDeadlines taskDeadlines;
    public nurgling.widgets.timers.TimerBanners timerBanners;
    public nurgling.widgets.timers.TimersPanel timersPanel;
    private nurgling.widgets.timers.TimerPopover timerPopover;
    public WaypointMovementService waypointMovementService;
    public PingService pingService;
    public FishLocationService fishLocationService;
    /** Items the player marked to keep in the inventory; bots pass over them. */
    public final nurgling.tools.KeptItems keptItems;
    public nurgling.todo.TodoStore todoStore;
    public PeerPositionService peerPositionService;
    /** Quest sharing with villagers on the database; written by QuestShareDbService, read by the tracker. */
    public nurgling.widgets.quest.VillageQuestStore villageQuests;
    public FishSearchWindow fishSearchWindow = null;
    public final Map<String, FishLocationDetailsWindow> openFishDetailWindows = new HashMap<>();
    public TreeLocationService treeLocationService;
    public TreeSearchWindow treeSearchWindow = null;

    public MineralSearchWindow mineralSearchWindow = null;
    public final Map<String, TreeLocationDetailsWindow> openTreeDetailWindows = new HashMap<>();
    public LabeledMarkService labeledMarkService;
    /** Marks "Something glimmers in the vein." on the map; see {@link nurgling.tools.GlimmerWatch}. */
    public nurgling.tools.GlimmerWatch glimmers;
    public MapToolsWindow mapToolsWindow = null;
    public RouteWalkerWindow routeWalkerWindow = null;
    public StudyDeskPlannerWidget studyDeskPlanner = null;
    public NDraggableWidget studyReportWidget = null;
    public DbStatsOverlay dbStatsOverlay = null;
    public FpsPanel fpsPanel;
    /* New UI: drag-mode slot for the action progress ring. */
    private NDraggableWidget progressSlot;
    public nurgling.routes.ForagerPath activeBotPath = null;
    // Index into activeBotPath.waypoints Forager is currently heading toward, -1 when idle - lets NWaypointOverlay color current/passed/queued waypoints differently.
    public int activeBotWaypointIndex = -1;
    // Waypoint indices Forager couldn't reach this run, for NWaypointOverlay to render distinctly; reset in the run's finally block.
    public java.util.Set<Integer> activeBotFailedWaypoints = null;
    // The route currently being edited in Forager Settings, shown live on the real map - independent of activeBotPath.
    public nurgling.widgets.nsettings.ForagerRouteMap activeRouteEditor = null;
    // Live breadcrumb trail (world Coord2d, most-recent-last) for Forager's off-path detours, null when idle; mutated live by the bot thread.
    public java.util.List<haven.Coord2d> activeBotDetourTrail = null;
    // Current detour target position, rendered as the trail's active node; set/cleared alongside activeBotDetourTrail.
    public haven.Coord2d activeBotDetourTarget = null;
    // Where a bot is sailing/walking now (River Explorer): drawn in the world and on the minimap; null when idle. Replaced whole, never mutated.
    public volatile BotCourse activeBotCourse = null;

    /** A bot's way ahead, in session world coords: near = the planned course from here (followed closely), far = rough
     *  waypoints after it up to the target (drawn dashed, minimap only). */
    public static final class BotCourse {
        public final java.util.List<haven.Coord2d> near, far;

        public BotCourse(java.util.List<haven.Coord2d> near, java.util.List<haven.Coord2d> far) {
            this.near = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(near));
            this.far = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(far));
        }
    }

    /** Prospecting results waiting to be paired up with their window; see NProspecting. */
    public final NProspecting.Pending prospecting = new NProspecting.Pending();

    // Temporary rings (session-only, for objects without GobIcon)
    // Maps resource name to ring enabled state
    public final Map<String, Boolean> tempRingResources = Collections.synchronizedMap(new HashMap<>());
    
    // Maps gob id to kin name for party member names on minimap
    public static Map<Long, String> gobIdToKinName = new ConcurrentHashMap<>();

    public static float worldSpeed;
    public static final float DEFAULT_WORLD_SPEED = 3.29f;
    private static final Map<String, Float> WORLD_SPEED_MAP = new HashMap<>();

    private void initWorldSpeedMap() {
        WORLD_SPEED_MAP.put("c646473983afec09", DEFAULT_WORLD_SPEED); // W16
    }

    /**
     * Gets the genus (world identifier) for this game instance
     */
    public String getGenus() {
        return genus;
    }

    /**
     * Gets equipment proxy slots from config and converts to Slots array.
     * Handles both Integer and Long types that may come from JSON parsing.
     */
    public static NEquipory.Slots[] getEquipProxySlotsFromConfig() {
        Object configValue = NConfig.get(NConfig.Key.equipProxySlots);

        // Convert config value to list of integers, handling various types
        ArrayList<Integer> slotIndices = new ArrayList<>();
        if (configValue instanceof ArrayList) {
            for (Object item : (ArrayList<?>) configValue) {
                if (item instanceof Number) {
                    slotIndices.add(((Number) item).intValue());
                }
            }
        }

        if (slotIndices.isEmpty()) {
            // Return default slots if config is empty
            return new NEquipory.Slots[]{NEquipory.Slots.HAND_LEFT, NEquipory.Slots.HAND_RIGHT, NEquipory.Slots.BELT};
        }

        ArrayList<NEquipory.Slots> slots = new ArrayList<>();
        for (Integer idx : slotIndices) {
            for (NEquipory.Slots slot : NEquipory.Slots.values()) {
                if (slot.idx == idx) {
                    slots.add(slot);
                    break;
                }
            }
        }
        return slots.toArray(new NEquipory.Slots[0]);
    }

    public NGameUI(String chrid, long plid, String genus, NUI nui)
    {
        super(chrid, plid, genus, nui);
        keptItems = new nurgling.tools.KeptItems(genus, chrid);

        // Initialize world-specific profile
        nurgling.profiles.ConfigFactory.initializeProfile(genus);

        add(new NDraggableWidget(botsMenu = new NBotsMenu(), "botsmenu", botsMenu.sz.add(NDraggableWidget.delta))).setRotations(4);

        // Initialize world speed
        initWorldSpeedMap();
        Float actualWorldSpeed = WORLD_SPEED_MAP.get(genus);
        worldSpeed = Objects.requireNonNullElse(actualWorldSpeed, DEFAULT_WORLD_SPEED);
    }

    private void initHeavyWidgets() {
        atlas = new nurgling.craft.CraftAtlas(this);
        // Draggable in drag mode; first placement is top centre, then wherever the user drops it
        compass = new NCompass(this);
        boolean compassPlaced = NDragProp.get("Compass").c != Coord.z;
        NDraggableWidget compassWdg = add(new NDraggableWidget(compass, "Compass", compass.sz.add(NDraggableWidget.delta)));
        if(!compassPlaced)
            compassWdg.target_c = new Coord((sz.x - compassWdg.sz.x) / 2, UI.scale(28) - NDraggableWidget.off.y);
        // The wrapper shows its content by default; keep a disabled compass hidden
        if(!compass.enabled())
            compass.hide();
        // Squad panel: hides itself without a squad; first placement is on the right, below the minimap area
        nurgling.sessions.squad.SquadPanel squadPanel = new nurgling.sessions.squad.SquadPanel();
        boolean squadPlaced = NDragProp.get(nurgling.sessions.squad.SquadPanel.DRAG_NAME).c != Coord.z;
        NDraggableWidget squadWdg = add(new NDraggableWidget(squadPanel, nurgling.sessions.squad.SquadPanel.DRAG_NAME,
                                                             squadPanel.sz.add(NDraggableWidget.delta)));
        if(!squadPlaced)
            squadWdg.target_c = new Coord(sz.x - squadWdg.sz.x - UI.scale(20), UI.scale(220));
        // Commander screen (Alt+G): theater bar, character cards, order panel, alerts; each hides itself outside the mode
        nurgling.sessions.commander.CommanderHud.install(this);
        itemsForSearch = new NSearchItem();
        // Replace Cal with NCal to keep calendar customizations in nurgling package
        Widget oldCalendarWidget = null;
        for(Widget wdg : children()) {
            if(wdg instanceof NDraggableWidget) {
                // Check if this draggable widget contains the Cal
                for(Widget child : wdg.children()) {
                    if(child instanceof Cal && !(child instanceof NCal)) {
                        oldCalendarWidget = wdg;
                        break;
                    }
                }
                if(oldCalendarWidget != null) break;
            }
        }
        if(oldCalendarWidget != null) {
            Coord calPos = oldCalendarWidget.c;
            oldCalendarWidget.destroy();
            calendar = new NCal();
            add(new NDraggableWidget(calendar, "Calendar", NCal.COMPACT_SZ), calPos);
        }
        add(new NDraggableWidget(alarmWdg = new NAlarmWdg(),"alarm",NStyle.alarm[0].sz().add(NDraggableWidget.delta)));
        // Starvation alert widget - monitors energy and shows warnings
        add(starvationAlertWidget = new StarvationAlertWidget());
        // Auto-logout widget - logs out when energy is critically low
        add(autoLogoutWidget = new AutoLogoutWidget());
        nep = new NEquipProxy(getEquipProxySlotsFromConfig());
        add(new NDraggableWidget(nep, "EquipProxy", nep.sz.add(NDraggableWidget.delta)));
        add(new NDraggableWidget(nbp = new NBeltProxy(), "BeltProxy", UI.scale(825, 55)));
        for(int i = 0; i<(Integer)NConfig.get(NConfig.Key.numbelts); i++)
        {
            String name = "belt" + String.valueOf(i);
            NDraggableWidget belt = add(new NDraggableWidget(new NToolBelt(name, i * 12, 4, 12), name, UI.scale(new Coord(500, 56))));
            belt.setFlipped(true);
        }


        // Resizable, like the minimap and chat: the tracker scrolls its own content, so the
        // player sets the panel size instead of the quest log deciding it.
        NResizableWidget questwdg = new NResizableWidget(
            questinfo = new NQuestInfo(), "quests", questinfo.sz.add(NDraggableWidget.delta));
        questwdg.minSize = new Coord(200, 110);
        add(questwdg);
        add(new NDraggableWidget(recentActionsPanel = new NRecentActionsPanel(), "recentactions", recentActionsPanel.sz.add(NDraggableWidget.delta))).setFlipped(true);
        // Add drink meter widget to show water/tea capacity (uses IMeter.fsz to match other meters)
        drinkMeter = new DrinkMeter();
        add(new NDraggableWidget(drinkMeter, "drinkmeter", IMeter.fsz));
        add(guiinfo = new NGUIInfo(),new Coord(sz.x/2 - NGUIInfo.xs/2,sz.y/5 ));
        if(!(Boolean) NConfig.get(NConfig.Key.show_drag_menu))
            guiinfo.hide();
        // Position NEditAreaName relative to areas widget center
        add(nean = new NEditAreaName(), new Coord(sz.x/2 - nean.sz.x/2, sz.y/2 - nean.sz.y/2));
        nean.hide();
        // Position NImportStrategyDialog relative to areas widget center
        add(importDialog = new NImportStrategyDialog(), new Coord(sz.x/2 - importDialog.sz.x/2, sz.y/2 - importDialog.sz.y/2));
        importDialog.hide();
        // Bot Status strip; first placement is under the portrait, then wherever the user drags it
        biw = new BotsInterruptWidget();
        boolean placed = NDragProp.get(BotsInterruptWidget.DRAG_NAME).c != Coord.z;
        NDraggableWidget botStatus = add(new NDraggableWidget(biw, BotsInterruptWidget.DRAG_NAME, biw.sz.add(NDraggableWidget.delta)));
        if(!placed && portrait != null)
            botStatus.target_c = portrait.c.add(0, portrait.sz.y);
        waypointMovementService = new WaypointMovementService(this);
        pingService = new PingService(this);
        fishLocationService = new FishLocationService(this, genus);
        todoStore = new nurgling.todo.TodoStore(this, genus);
        peerPositionService = new PeerPositionService(this);
        villageQuests = new nurgling.widgets.quest.VillageQuestStore();
        treeLocationService = new TreeLocationService(this, genus);
        // Before the mark service: it registers the glimmer icon ahead of any saved copy.
        glimmers = new nurgling.tools.GlimmerWatch(this);
        labeledMarkService = new LabeledMarkService(this, genus);
        // These widgets depend on areas which is created in GameUI constructor
        // Position NEditFolderName relative to areas widget
        add(nefn = new NEditFolderName(areas), new Coord(sz.x/2 - nefn.sz.x/2, sz.y/2 - nefn.sz.y/2));
        nefn.hide();
        // Position Specialisation relative to areas widget center
        add(spec = new Specialisation(), new Coord(sz.x/2 - spec.sz.x/2, sz.y/2 - spec.sz.y/2));
        spec.hide();

        // Timers: the store is per world, the widgets per session
        timerStore = nurgling.sessions.SessionManager.getInstance().timerStore(genus);
        forageStore = nurgling.sessions.SessionManager.getInstance().forageStore(genus);
        localRes = new nurgling.localres.LocalRes(this, nurgling.sessions.SessionManager.getInstance().localResStore(genus));
        levelPlans = nurgling.sessions.SessionManager.getInstance().levelPlans(genus);
        forageRecorder = new nurgling.forage.ForageRecorder(this);
        pileWatch = new monitoring.PileWatch(this);
        pileLedger = new monitoring.PileLedger(this);
        characterItems = new monitoring.CharacterItems(this);
        ammo = new nurgling.equipment.AmmoCounter(this);
        mineLevel = new nurgling.minelevel.MineLevelTracker(this, nurgling.sessions.SessionManager.getInstance().mineLevels(genus));
        timerNotifier = new nurgling.timers.TimerNotifier(this);
        taskDeadlines = new nurgling.todo.TaskDeadlines(this);
        add(timersPanel = new nurgling.widgets.timers.TimersPanel(), new Coord(100, 100));
        add(timerBanners = new nurgling.widgets.timers.TimerBanners(), Coord.z);
        
        // Database debug overlay - shows in top-right corner
        add(dbStatsOverlay = new DbStatsOverlay(), new Coord(sz.x - 290, 10));
        dbStatsOverlay.hide(); // Hidden by default, toggle with F11 or settings
        add(fpsPanel = new FpsPanel(), new Coord(Math.max(0, sz.x - UI.scale(450)), UI.scale(150)));
        boolean progressPlaced = NDragProp.get("progress").c != Coord.z;
        progressSlot = add(new NDraggableWidget("progress", GameUI.Progress.flatsz.add(NDraggableWidget.delta)));
        if(!progressPlaced)
            progressSlot.target_c = sz.sub(progressSlot.sz).mul(0.5, 0.35);
        fpsPanel.keepOnScreen();

        // Profile-aware components are now initialized in attached() before super.attached()

        // Load external plugins and let them attach to this session's UI.
        nurgling.plugins.NPluginManager.onGameUIReady(this);
    }

    @Override
    protected void attached() {
        nurgling.web.WebAttach.maybeStart();
        // Initialize profile-aware components BEFORE calling super.attached()
        // This ensures RouteGraphManager is available when RoutesWidget is created
        if (map instanceof NMapView) {
            ((NMapView) map).initializeWithGenus(genus);
        }

        // Update NCore to use profile-aware config (now that UI and core are available)
        if (ui != null && ui.core != null) {
            ui.core.updateConfigForProfile(genus);
        }

        // Reload explored area with profile-specific data
        if (mmap != null && mmap instanceof NCornerMiniMap) {
            NCornerMiniMap nmmap = (NCornerMiniMap) mmap;
            if (nmmap.exploredArea != null) {
                nmmap.exploredArea.reloadFromFile();
            }
        }

        // Load areas now that genus is available
        if (map != null && map.glob != null && map.glob.map != null) {
            map.glob.map.loadAreasIfNeeded();
        }

        super.attached();
        initHeavyWidgets();
    }

    private void initializeInventoryVisibility() {
        Object setting = NConfig.get(NConfig.Key.openInventoryOnLogin);
        boolean shouldOpenInventory = setting instanceof Boolean ? (Boolean) setting : false;

        if (shouldOpenInventory) {
            // Get the inventory window by its caption
            Window inventoryWindow = getWindow("Inventory");
            if (inventoryWindow != null) {
                // Use togglewnd to properly show the inventory window
                togglewnd(inventoryWindow);
            }
        }
        // If shouldOpenInventory is false, inventory stays hidden (default behavior)
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        if(atlas != null) atlas.tick(dt);
        if(progressSlot != null) {
            boolean show = nurgling.styles.UITheme.on() && !nurgling.render.Photo.on;
            if(progressSlot.visible() != show)
                progressSlot.show(show);
        }
        nurgling.diagnostics.MovementTrace.poll(ui);
        if(fpsPanel != null) {
            boolean show = FpsPanel.enabled() && !nurgling.render.Photo.on;
            if(fpsPanel.visible() != show) {
                fpsPanel.show(show);
                if(show) { fpsPanel.keepOnScreen(); fpsPanel.raise(); }
            }
        }
        if(todoStore != null)
            todoStore.tick();
        if(timerNotifier != null)
            timerNotifier.tick();
        if(taskDeadlines != null)
            taskDeadlines.tick();
        if(forageRecorder != null)
            forageRecorder.tick();
        if(pileWatch != null)
            pileWatch.tick();
        if(pileLedger != null)
            pileLedger.tick();
        if(characterItems != null)
            characterItems.tick();
        if(ammo != null)
            ammo.tick();
        if(mineLevel != null)
            mineLevel.tick();
        /* Last, so widgets that show themselves every tick are hidden again before anything is drawn. */
        commanderScreen.tick();
    }

    @Override
    public void destroy() {
        /* Before the children go: a game UI torn down with its whole UI only gets dispose(), so that flushes too */
        if(characterItems != null)
            characterItems.flush();
        super.destroy();
    }

    @Override
    public void dispose() {
        if(characterItems != null)
            characterItems.flush();
        nurgling.plugins.NPluginManager.onGameUIDisposed(this);
        if(atlas != null) atlas.flush();
        if(todoStore != null)
            todoStore.flushFile();
        if(fishLocationService != null)
            fishLocationService.dispose();
        if(labeledMarkService != null)
            labeledMarkService.dispose();
        if(forageStore != null)
            forageStore.flush();
        if(levelPlans != null)
            levelPlans.flush();
        if(mineLevel != null)
            mineLevel.store().flush();
        /* Take this character's published position out on the way down. It would age out on its own
         * within the minute, but that minute is a minute of showing someone who has left, and
         * "logged out" and "standing still" are exactly the two states these markers exist to tell
         * apart, so it is worth one delete to make the marker go the instant the player does. */
        if(peerPositionService != null && nurgling.NCore.databaseManager != null
           && nurgling.NCore.databaseManager.getPeerPositionService() != null) {
            String profile = getGenus();
            nurgling.NCore.databaseManager.getPeerPositionService()
                .withdraw((profile == null || profile.isEmpty()) ? "global" : profile, chrid);
            peerPositionService.clear();
        }
        /* This UI's core, not NUtils.getUI()'s: a background session's game UI is torn down off the visual
         * thread, where that resolves to the active session. Only the game UI goes here; the core survives
         * into the character list, so it must not be disposed (that latched auto-drink off until restart). */
        NCore core = (ui != null) ? ui.core : null;
        if(core != null)
            core.gameUIDisposed();
        // Shutdown ChunkNav to prevent thread accumulation on game restart
        if(map instanceof NMapView) {
            NMapView nmapView = (NMapView) map;
            if(nmapView.getChunkNavManager() != null)
                nmapView.getChunkNavManager().shutdown();
        }
        /* Icons are keyed by resource name, and the next session may load a different
         * resource set, so they must not be carried across. */
        nurgling.actions.bots.MasterMiner.clearIconCache();
        super.dispose();
    }

    public int getMaxBase(){
        if(chrwdg == null || chrwdg.battr == null || chrwdg.battr.attrs.isEmpty())
            return 0;
        return chrwdg.battr.attrs.stream().max(new Comparator<BAttrWnd.Attr>() {
                    @Override
                    public int compare(BAttrWnd.Attr o1, BAttrWnd.Attr o2) {
                        return Integer.compare(o1.attr.base,o2.attr.base);
                    }
                }).get().attr.base;
    }

    public NCharacterInfo getCharInfo() {
        return ((NUI)ui).sessInfo.characterInfo;
    }

    public Window getWindow ( String cap ) {
        for ( Widget w = lchild ; w != null ; w = w.prev ) {
            if ( w instanceof Window ) {
                Window wnd = ( Window ) w;
                if ( wnd.cap != null && wnd.cap.equals(cap)) {
                    return wnd;
                }
            }
        }
        return null;
    }

    public int getWindowsNum(String name) {
        int count = 0;
        for ( Widget w = lchild ; w != null ; w = w.prev ) {
            if ( w instanceof Window ) {
                Window wnd = ( Window ) w;
                if ( wnd.cap != null && wnd.cap.equals(name)) {
                    count++;
                }
            }
        }
        return count;
    }

    public ArrayList<Window> getWindows(String name) {
        ArrayList<Window> windows = new ArrayList<>();
        for ( Widget w = lchild ; w != null ; w = w.prev ) {
            if ( w instanceof Window ) {
                Window wnd = ( Window ) w;
                if ( wnd.cap != null && wnd.cap.equals(name)) {
                    windows.add(wnd);
                }
            }
        }
        return windows;
    }

    public Window getWindowWithButton ( String cap, String button ) {
        for ( Widget w = lchild ; w != null ; w = w.prev ) {
            if ( w instanceof Window ) {
                Window wnd = ( Window ) w;
                if ( wnd.cap != null && wnd.cap.equals(cap)) {
                    for(Widget w2 = wnd.lchild ; w2 !=null ; w2= w2.prev )
                    {
                        if ( w2 instanceof Button ) {
                            Button b = ((Button)w2);
                            if(b.text!=null && b.text.text.equals(button)){
                                return (Window)w;
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    public boolean isWindowExist ( Window twnd )
    {
        for (Widget w = lchild; w != null; w = w.prev)
        {
            if (w instanceof Window)
            {
                Window wnd = (Window) w;
                if (wnd.equals(twnd))
                {
                    return true;
                }
            }
        }
        return false;
    }

    public double getTableMod() {
        double table_mod = 1;
        Window table = getWindowWithButton("Table", "Feast!");
        if(table!=null)
        {
            for (Widget wdg = table.child; wdg != null; wdg = wdg.next) {
                if (wdg instanceof Label) {
                    Label text = (Label) wdg;
                    if (text.text().contains("Food")) {
                        table_mod = table_mod + Double.parseDouble(text.text().substring(text.text().indexOf(":") + 1, text.text().indexOf("%"))) / 100.;
                        break;
                    }
                }
            }
        }
        return table_mod;
    }

    public double getRealmMod()
    {
        double realmBuff = 0;

        for (Widget wdg1 = child; wdg1 != null; wdg1 = wdg1.next)
        {
            if (wdg1 instanceof Bufflist)
            {
                for (Widget pbuff = wdg1.child; pbuff != null; pbuff = pbuff.next)
                {
                    if (pbuff instanceof RealmBuff)
                    {
                        if (((Buff) pbuff).info!=null)
                        {
                            ArrayList<ItemInfo> realm = new ArrayList<>(((Buff) pbuff).info);
                            for (Object data : realm)
                            {
                                if (data instanceof ItemInfo.AdHoc)
                                {
                                    ItemInfo.AdHoc ah = ((ItemInfo.AdHoc) data);
                                    if (NParser.checkName(ah.str.text, new NAlias("Food event")))
                                    {
                                        realmBuff = realmBuff + Double.parseDouble(ah.str.text.substring(ah.str.text.indexOf("+") + 1, ah.str.text.indexOf("%"))) / 100.;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return realmBuff;
    }

    /**
     * Called when swimming toggle state changes (event-driven)
     */
    public void onSwimmingStateChanged(boolean isSwimmingEnabled) {
        if (isSwimmingEnabled && swimmingBuff == null) {
            // Create and add swimming status buff
            swimmingBuff = new SwimmingStatusBuff();
            buffs.addchild(swimmingBuff);
        } else if (!isSwimmingEnabled && swimmingBuff != null) {
            // Remove swimming status buff
            swimmingBuff.reqdestroy();
            swimmingBuff = null;
        }
    }

    /**
     * Called when tracking toggle state changes (event-driven)
     */
    public void onTrackingStateChanged(boolean isTrackingEnabled) {
        if (isTrackingEnabled && trackingBuff == null) {
            // Create and add tracking status buff
            trackingBuff = new TrackingStatusBuff();
            buffs.addchild(trackingBuff);
        } else if (!isTrackingEnabled && trackingBuff != null) {
            // Remove tracking status buff
            trackingBuff.reqdestroy();
            trackingBuff = null;
        }
    }

    /**
     * Called when crime toggle state changes (event-driven)
     */
    public void onCrimeStateChanged(boolean isCrimeEnabled) {
        if (isCrimeEnabled && crimeBuff == null) {
            // Create and add crime status buff
            crimeBuff = new CrimeStatusBuff();
            buffs.addchild(crimeBuff);
        } else if (!isCrimeEnabled && crimeBuff != null) {
            // Remove crime status buff
            crimeBuff.reqdestroy();
            crimeBuff = null;
        }
    }

    /**
     * Called when allow visiting toggle state changes (event-driven)
     */
    public void onAllowVisitingStateChanged(boolean isAllowVisitingEnabled) {
        if (isAllowVisitingEnabled && allowVisitingBuff == null) {
            // Create and add allow visiting status buff
            allowVisitingBuff = new AllowVisitingStatusBuff();
            buffs.addchild(allowVisitingBuff);
        } else if (!isAllowVisitingEnabled && allowVisitingBuff != null) {
            // Remove allow visiting status buff
            allowVisitingBuff.reqdestroy();
            allowVisitingBuff = null;
        }
    }

    @Override
    public void addchild(Widget child, Object... args)
    {
        String place = ((String) args[0]).intern();
        if (place == "craft") {
            if (craftwnd == null) {
                NCraftWindow cwnd = new NCraftWindow();
                cwnd.posmem("craft");
                craftwnd = add(cwnd, cwnd.restorepos(new Coord(400, 200)));
                fitwdg(craftwnd);
            }
            craftwnd.add(child);
            craftwnd.pack();
            fitwdg(craftwnd);
            craftwnd.raise();
            craftwnd.show();
        }
        else
        {
            super.addchild(child, args);

            // Apply preferred movement speed when Speedget widget is loaded
            if (place != null && place.equals("meter") && child instanceof haven.Speedget) {
                applyUserPreferredSpeed();
            }

            // Add fishing extension if this is the "This is bait" window
            if (child instanceof Window) {
                Window wnd = (Window) child;
                if ("This is bait".equals(wnd.cap)) {
                    FishingWindowExtension.addSaveFishButton(wnd, this);
                }
                nurgling.widgets.BulkStorageWindowExtension.attach(wnd);
                nurgling.widgets.MilestoneWindowExtension.attach(wnd);
            }

            if (maininv != null && !((NInventory) maininv).mainInvInstalled)
            {
                ((NInventory) maininv).installMainInv(this);
            }

            // Check if this is the inventory being added
            if (place != null && place.equals("inv")) {
                // Inventory window was just created, now check the setting
                initializeInventoryVisibility();
            }
        }
    }

    public void tickmsg(String msg) {
        msg("TICK#" + NUtils.getTickId() + " MSG: " + msg);
    }

    public NInventory getInventory ( String name ) {
        Window spwnd = getWindow ( name );
        if(spwnd == null){
            return null;
        }
        for ( Widget sp = spwnd.lchild ; sp != null ; sp = sp.prev ) {
            if ( sp instanceof Inventory ) {
                return ( ( NInventory ) sp );
            }
        }
        return null;
    }

    public NInventory getInventory () {
        return (NInventory) maininv;
    }

    public NISBox getStockpile () {
        Window spwnd = getWindow ( "Stockpile" );
        if(spwnd == null){
            return null;
        }
        for ( Widget sp = spwnd.lchild ; sp != null ; sp = sp.prev ) {
            if ( sp instanceof NISBox ) {
                return ( ( NISBox ) sp );
            }
        }
        return null;
    }

    @Override
    public void resize(Coord sz)
    {
        super.resize(sz);
        if(fpsPanel != null) fpsPanel.keepOnScreen();
        if(guiinfo != null)
            guiinfo.move(new Coord(Math.max(0, (sz.x - guiinfo.sz.x) / 2), Math.max(0, (sz.y - guiinfo.sz.y) / 2)));
        if(areas != null)
            areas.move(new Coord(sz.x / 2 - NGUIInfo.xs / 2, sz.y / 5));
        if(storageItemsWidget != null)
            storageItemsWidget.move(new Coord(sz.x / 2 - NGUIInfo.xs / 2, sz.y / 5));
        if(nean != null)
            nean.move(new Coord(sz.x / 2 - NGUIInfo.xs / 2, sz.y / 7));
        if(spec != null)
            spec.move(new Coord(sz.x / 2 - NGUIInfo.xs / 2, sz.y / 7));
        if(blueprintWidget != null)
            blueprintWidget.move(new Coord(sz.x / 2 - NGUIInfo.xs / 2, sz.y / 5));
    }

    public List<IMeter.Meter> getmeters (String name ) {
        synchronized (meters) {
            try {
                for (Widget meter : new ArrayList<>(meters)) {
                    if (meter instanceof IMeter) {
                        IMeter im = (IMeter) meter;
                        Resource res = im.bg.get();
                        if (res != null) {
                            if (res.basename().equals(name)) {
                                return im.meters;
                            }
                        }
                    }
                }
            } catch (IndexOutOfBoundsException | ConcurrentModificationException e) {
                // Handle concurrent modification or index errors gracefully
                return null;
            }
        }
        return null;
    }

    /**
     * The meter widget itself rather than its bars, so callers can read the per-session
     * values parsed off its tooltip (soft health, sparring) instead of IMeter's statics,
     * which belong to whichever session updated last.
     */
    public IMeter getimeter (String name ) {
        synchronized (meters) {
            try {
                for (Widget meter : new ArrayList<>(meters)) {
                    if (meter instanceof IMeter) {
                        Resource res = ((IMeter) meter).bg.get();
                        if (res != null && res.basename().equals(name)) {
                            return (IMeter) meter;
                        }
                    }
                }
            } catch (IndexOutOfBoundsException | ConcurrentModificationException | Loading e) {
                return null;
            }
        }
        return null;
    }

    public IMeter.Meter getmeter (
            String name,
            int midx
    ) {
        List<IMeter.Meter> meters = getmeters ( name );
        if ( meters != null && midx < meters.size () ) {
            return meters.get ( midx );
        }
        return null;
    }

    public IMeter getIMeter(String name) {
        synchronized (meters) {
            try {
                for (Widget meter : new ArrayList<>(meters)) {
                    if (meter instanceof IMeter) {
                        IMeter im = (IMeter) meter;
                        Resource res = im.bg.get();
                        if (res != null && res.basename().equals(name)) {
                            return im;
                        }
                    }
                }
            } catch (IndexOutOfBoundsException | ConcurrentModificationException e) {
                return null;
            }
        }
        return null;
    }

    public double getBarrelContent()
    {
        return getBarrelContent(new NAlias(""));
    }

    public double getBarrelContent(NAlias content){
        Window spwnd = getWindow ( "Barrel" );
        if(spwnd!=null) {
            for (ItemInfo inf : nurgling.tools.LiquidContent.tipInfos(spwnd)) {
                if (inf instanceof ItemInfo.Name) {
                    String name = ((ItemInfo.Name) inf).str.text;
                    if (NParser.checkName(name.toLowerCase(), content))
                        return Double.parseDouble(name.substring(0, name.indexOf(' ')));
                    // Handle seed name format difference: "Flax Seeds" vs "1234 seeds of Flax"
                    if (name.toLowerCase().contains(" seeds of ")) {
                        int ofIndex = name.toLowerCase().indexOf(" seeds of ");
                        String seedType = name.substring(ofIndex + 10).trim(); // Extract "Flax" from "1234 seeds of Flax"
                        String inventoryFormat = seedType + " seeds"; // Convert to "Flax seeds"
                        if (NParser.checkName(inventoryFormat.toLowerCase(), content))
                            return Double.parseDouble(name.substring(0, name.indexOf(' ')));
                    }
                } else if (inf instanceof ItemInfo.AdHoc) {
                    if (NParser.checkName(((ItemInfo.AdHoc) inf).str.text, "Empty")) {
                        return 0;
                    }
                }
            }
        }
        return -1;
    }

    public double findBarrelContent(ArrayList<Window> windows, NAlias content){
        for (Window spwnd: windows) {
            if (spwnd != null) {
                for (ItemInfo inf : nurgling.tools.LiquidContent.tipInfos(spwnd)) {
                    if (inf instanceof ItemInfo.Name) {
                        String name = ((ItemInfo.Name) inf).str.text;
                        if (NParser.checkName(name.toLowerCase(), content))
                            return Double.parseDouble(name.substring(0, name.indexOf(' ')));
                        // Handle seed name format difference: "Flax Seeds" vs "1234 seeds of Flax"
                        if (name.toLowerCase().contains(" seeds of ")) {
                            int ofIndex = name.toLowerCase().indexOf(" seeds of ");
                            String seedType = name.substring(ofIndex + 10).trim(); // Extract "Flax" from "1234 seeds of Flax"
                            String inventoryFormat = seedType + " seeds"; // Convert to "Flax seeds"
                            if (NParser.checkName(inventoryFormat.toLowerCase(), content))
                                return Double.parseDouble(name.substring(0, name.indexOf(' ')));
                        }
                    }
                }
            }
        }
        return -1;
    }


    public void msgToDiscord(NDiscordNotification settings, String message)
    {
        if (message != null && !message.isEmpty())
        {
            if (settings != null)
            {
                DiscordHookObject webhook = new DiscordHookObject(settings.webhookUrl);

                webhook.setContent(message);

                webhook.setAvatarUrl(settings.webhookIcon);
                webhook.setUsername(settings.webhookUsername);
                webhook.addEmbed(new nurgling.notifications.DiscordHookObject.EmbedObject()
                        .setColor(java.awt.Color.RED)
                        .setThumbnail(settings.webhookIcon)
                        .setAuthor("Nurgling2", "https://github.com/Katodiy/nurgling2", "https://raw.githubusercontent.com/Katodiy/nurgling2/master/resources/src/nurgling/hud/dragmode/title.res/image/image_0.png")
                        .setUrl("https://github.com/Katodiy/nurgling2"));
                new Thread(webhook).start();

            }
            else
            {
                error("No discord wrapper settings");
            }
        }
    }

    public void toggleol(String tag, boolean a) {
        if(map != null) {
            if(a)
                map.enol(tag);
            else
                map.disol(tag);
        }
    }



    public class NToolBelt extends Belt implements KeyBinding.Bindable{

        public static final int GAP = 10;
        public static final int PAD = 2;
        public static final int BTNSZ = 17;
        public final Coord INVSZ = invsq.sz();

        final int group;
        final int start;
        final int size;
        final String name;
        private boolean vertical = false;
        ArrayList<NKeyBinding> beltkeys = new ArrayList<>();
        public NToolBelt(String name, int start, int group, int size) {
            super( new Coord(0,0) );
            this.start = start;
            this.group = group;
            this.size = size;
            this.name = name;
            sz = beltc(size - 1).add(INVSZ);
            NToolBeltProp prop = NToolBeltProp.get(name);
            for(KeyBinding kb: prop.getKb())
            {
                beltkeys.add(new NKeyBinding(kb));
            }
        }

        @Override
        public void flip(boolean val) {
            vertical = val;
            resize();
        }

        private void resize() {
            sz = beltc(size - 1).add(INVSZ);
        }

        @Override
        public int beltslot(Coord c) {
            for (int i = 0; i < size; i++) {
                if(c.isect(beltc(i), invsq.sz())) {
                    return slot(i);
                }
            }
            return (-1);
        }

        @Override
        public KeyBinding getbinding(Coord cc) {
            int slot = beltslot(cc);
            if(slot!=-1)
                return beltkeys.get(slot - start).kb;
            return null;
        }

        @Override
        public void draw(GOut g) {
            for (int i = 0; i < size; i++) {
                Coord c = beltc(i);
                int slot = slot(i);
                g.image(Inventory.slotsq, c);
                try {
                    Object item = belt(slot);
                    if (item != null) {
                        if(item instanceof BeltSlot)
                            ((BeltSlot)item).draw(g.reclip(c.add(1, 1), invsq.sz().sub(2, 2)));
                        else if (item instanceof NBotsMenu.NButton)
                            ((NBotsMenu.NButton)item).btn.draw(g.reclip(c.add(1, 1), invsq.sz().sub(2, 2)));
                        else if (item instanceof NScenarioButton)
                            ((NScenarioButton)item).draw(g.reclip(c.add(1, 1), invsq.sz().sub(2, 2)));
                        else if (item instanceof nurgling.widgets.NEquipmentPresetButton)
                            ((nurgling.widgets.NEquipmentPresetButton)item).draw(g.reclip(c.add(1, 1), invsq.sz().sub(2, 2)));
                        else if (item instanceof nurgling.craft.AtlasCatalog.Recipe) {
                            nurgling.craft.AtlasCatalog.Recipe recipe = (nurgling.craft.AtlasCatalog.Recipe)item;
                            nurgling.craft.AtlasCatalog.Material output = recipe.outputs.isEmpty() ? null : recipe.outputs.get(0);
                            Tex icon = output == null ? nurgling.tools.ItemIcons.get("", recipe.name, false)
                                : nurgling.tools.ItemIcons.get(output.resource, output.name, output.category);
                            nurgling.tools.ItemIcons.draw(g, icon, c.add(UI.scale(3, 3)), Math.min(INVSZ.x, INVSZ.y) - UI.scale(6));
                        }
                    }
                } catch (Loading ignored) {
                }
                if (beltkeys.get(i).tex != null) {
                    g.aimage(beltkeys.get(i).tex, c.add(INVSZ.sub(2, 0)), 1, 1);
                }
            }
            super.draw(g);
        }

        @Override
        public void keyact(int slot) {
            if(map != null) {
                NToolBeltProp prop = NToolBeltProp.get(name);
                String path;
                if((path = prop.custom.get(slot))!=null) {
                    if(path.startsWith("atlas:")) {
                        useAtlasRecipe(slot, path.substring("atlas:".length()));
                        return;
                    } else if(path.startsWith("scenario:")) {
                        // Handle scenario button execution
                        String scenarioName = path.substring("scenario:".length());
                        ui.core.scenarioManager.executeScenarioByName(scenarioName, ui.gui);
                        return;
                    } else if(path.startsWith("equippreset:")) {
                        // Handle equipment preset button execution
                        String presetId = path.substring("equippreset:".length());
                        ui.core.equipmentPresetManager.executePreset(presetId);
                        return;
                    } else {
                        // Handle regular bot button
                        NBotsMenu.NButton btn = NUtils.getGameUI().botsMenu.find(path);
                        if(btn!=null) {
                            btn.btn.click();
                            return;
                        }
                    }
                }
                super.keyact(slot);
            }
        }

        @Override
        public boolean mousedown(MouseDownEvent ev) {
            NToolBeltProp prop = NToolBeltProp.get(name);
            int slot = beltslot(ev.c);
            if(ev.b == 3)
            {
                if(prop.custom.get(slot)!=null) {
                    prop.custom.remove(slot);
                    NToolBeltProp.set(name, prop);
                    return true;
                }
            }
            else if (ev.b == 1)
            {
                String path;
                if((path = prop.custom.get(slot))!=null) {
                    if(path.startsWith("atlas:")) {
                        useAtlasRecipe(slot, path.substring("atlas:".length()));
                        return true;
                    } else if(path.startsWith("scenario:")) {
                        // Handle scenario button execution
                        String scenarioName = path.substring("scenario:".length());
                        ui.core.scenarioManager.executeScenarioByName(scenarioName, ui.gui);
                        return true;
                    } else if(path.startsWith("equippreset:")) {
                        // Handle equipment preset button execution
                        String presetId = path.substring("equippreset:".length());
                        ui.core.equipmentPresetManager.executePreset(presetId);
                        return true;
                    } else {
                        // Handle regular bot button
                        NBotsMenu.NButton btn = NUtils.getGameUI().botsMenu.find(path);
                        if(btn!=null) {
                            btn.btn.click();
                            return true;
                        }
                    }
                }
            }
            return super.mousedown(ev);
        }


        private void useAtlasRecipe(int slot, String id) {
            MenuGrid.Pagina page = atlas.shortcut(id);
            if(page == null) {
                error(nurgling.i18n.L10n.get("atlas.shortcut_unavailable"));
                return;
            }
            // Upgrade shortcuts written by the previous client to native belt actions.
            if(dropthing(beltc(slot - start).add(1, 1), page))
                page.button().use(new MenuGrid.Interaction());
        }

        @Override
        public Object tooltip(Coord c, Widget previous) {
            String path = NToolBeltProp.get(name).custom.get(beltslot(c));
            if(path != null && path.startsWith("atlas:")) {
                nurgling.craft.AtlasCatalog.Recipe recipe = atlas.catalog().get(path.substring("atlas:".length()));
                return recipe == null ? null : recipe.name;
            }
            return super.tooltip(c, previous);
        }

        /* Scenario and preset buttons per belt path. Building one makes
         * its icon images and textures, so they must outlive a frame;
         * a button is rebuilt only when its scenario or preset object
         * is no longer the current one. */
        private final Map<String, Object> slotbuttons = new HashMap<>();

        private Object belt(int slot) {
            if(slot < 0) {return null;}
            String path;
            if((path = NToolBeltProp.get(name).custom.get(slot) )== null) {
                GameUI.BeltSlot res = null;
                if (ui != null && belt[slot] != null)
                    res = belt[slot];
                return res;
            }
            else
            {
                if(path.startsWith("atlas:")) {
                    return atlas.catalog().get(path.substring("atlas:".length()));
                } else if(path.startsWith("scenario:")) {
                    String scenarioName = path.substring("scenario:".length());
                    for(nurgling.scenarios.Scenario scenario : ui.core.scenarioManager.getScenarios().values()) {
                        if(scenario.getName().equals(scenarioName)) {
                            Object cur = slotbuttons.get(path);
                            if((cur instanceof NScenarioButton) && (((NScenarioButton)cur).getScenario() == scenario))
                                return cur;
                            NScenarioButton btn = new NScenarioButton(scenario);
                            slotbuttons.put(path, btn);
                            return btn;
                        }
                    }
                    return null;
                } else if(path.startsWith("equippreset:")) {
                    String presetId = path.substring("equippreset:".length());
                    nurgling.equipment.EquipmentPreset preset = ui.core.equipmentPresetManager.getPreset(presetId);
                    if(preset != null) {
                        Object cur = slotbuttons.get(path);
                        if((cur instanceof nurgling.widgets.NEquipmentPresetButton) && (((nurgling.widgets.NEquipmentPresetButton)cur).getPreset() == preset))
                            return cur;
                        nurgling.widgets.NEquipmentPresetButton btn = new nurgling.widgets.NEquipmentPresetButton(preset);
                        slotbuttons.put(path, btn);
                        return btn;
                    }
                    return null;
                } else {
                    return botsMenu.find(path);
                }
            }
        }

        private int slot(int i) {return i + start;}

        private Coord beltc(int i) {
            return vertical ?
                    new Coord(0, BTNSZ + ((INVSZ.y + PAD) * i) + (GAP * (i / group))) :
                    new Coord(BTNSZ + ((INVSZ.x + PAD) * i) + (GAP * (i /group )), 0);
        }

        @Override
        public void tick(double dt) {
            super.tick(dt);
            boolean res = false;
            for(NKeyBinding kb : beltkeys)
                res |= kb.tick();
            if(res)
            {
                NToolBeltProp.set(name,NToolBeltProp.get(name));
            }
        }

        @Override
        public boolean globtype(GlobKeyEvent ev) {
            if (!visible) {
                return false;
            }
            for (int i = 0; i < beltkeys.size(); i++) {
                KeyMatch key = beltkeys.get(i).key;
                if (key != null && key.keycode() != KeyEvent.VK_UNDEFINED && ev.code == key.keycode() && ui.modflags() == key.modmatch) {
                    keyact(slot(i));
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean dropthing(Coord c, Object thing) {
            if(thing instanceof nurgling.craft.AtlasCatalog.Recipe) {
                thing = atlas.shortcut(((nurgling.craft.AtlasCatalog.Recipe)thing).resource);
                if(thing == null) return false;
            }
            boolean res = super.dropthing(c,thing);
            int slot = beltslot(c);
            if(res) {
                if(slot!=-1)
                {
                    NToolBeltProp prop = NToolBeltProp.get(name);
                    prop.custom.remove(slot);
                    NToolBeltProp.set(name,prop);
                }
                return true;
            }

            if(slot != -1) {
                if(thing instanceof NBotsMenu.NButton) {
                    NBotsMenu.NButton pag = (NBotsMenu.NButton)thing;
                    NToolBeltProp prop = NToolBeltProp.get(name);
                    prop.custom.put(slot,pag.path);
                    NToolBeltProp.set(name,prop);
                    return(true);
                } else if(thing instanceof nurgling.widgets.NScenarioButton) {
                    nurgling.widgets.NScenarioButton scenarioBtn = (nurgling.widgets.NScenarioButton)thing;
                    NToolBeltProp prop = NToolBeltProp.get(name);
                    // Use scenario name as the identifier for scenarios
                    prop.custom.put(slot, "scenario:" + scenarioBtn.getScenario().getName());
                    NToolBeltProp.set(name,prop);
                    return(true);
                } else if(thing instanceof nurgling.widgets.NEquipmentPresetButton) {
                    nurgling.widgets.NEquipmentPresetButton presetBtn = (nurgling.widgets.NEquipmentPresetButton)thing;
                    NToolBeltProp prop = NToolBeltProp.get(name);
                    // Use preset id as the identifier for equipment presets
                    prop.custom.put(slot, "equippreset:" + presetBtn.getPreset().getId());
                    NToolBeltProp.set(name,prop);
                    return(true);
                }
            }
            return(false);
        }

    }

    public static class NKeyBinding
    {
        public int modign;
        public KeyMatch key;
        KeyBinding kb;
        public NKeyBinding(KeyBinding old) {
            this.kb = old;
            this.key = old.key;
            this.modign = old.modign;
            updateTex();
        }

        Tex tex;
        public void set(KeyMatch key) {
            kb.set(key);
            updateTex();
        }

        void updateTex()
        {
            String hotKey;
            int mode  = 0;
            if( key != null)
            {
                hotKey = KeyEvent.getKeyText(key.keycode());
                mode = key.modmatch;

                if (NParser.checkName(hotKey, new NAlias("Num")))
                {
                    hotKey = "N" + hotKey.substring(hotKey.indexOf("-") + 1);
                }
                if (NParser.checkName(hotKey, new NAlias("inus")))
                {
                    hotKey = "-";
                }
                else if (NParser.checkName(hotKey, new NAlias("quals")))
                {
                    hotKey = "=";
                }
                if ((mode & KeyMatch.C) != 0)
                    hotKey = "C" + hotKey;
                if ((mode & KeyMatch.S) != 0)
                    hotKey = "S" + hotKey;
                if ((mode & KeyMatch.M) != 0)
                    hotKey = "A" + hotKey;
                tex = NStyle.hotkey.render(hotKey).tex();
            } else {
                tex = null;
            }
        }

        boolean tick()
        {
            if(kb.key!=key || kb.modign!=modign)
            {
                key = kb.key;
                modign = kb.modign;
                updateTex();
                return true;
            }
            return false;
        }


    }



    /** An inspected crafting station's quality goes to station_qualities; anything else is only labelled. */
    private void recordStation(Gob gob, int q) {
        if (gob.ngob == null || !nurgling.tools.StationCatalog.isStation(gob.ngob.name)
                || !(Boolean) NConfig.get(NConfig.Key.ndbenable) || NCore.databaseManager == null)
            return;
        nurgling.db.service.StationQualityService stations = NCore.databaseManager.getStationQualityService();
        String hash = gob.ngob.storageHash();
        Coord at = gob.ngob.storageCoord();
        if (stations == null || hash == null || at == null)
            return;
        stations.inspected(new nurgling.db.dao.StationQualityDao.Station(hash, gob.ngob.name, q,
                gob.ngob.storageGridId(), at.toString(), chrid, System.currentTimeMillis()));
    }

    public boolean msg(UI.Notice msg) {
        String text = msg.message();
        notices.add(text);
        if (glimmers != null)
            glimmers.onNotice(text);
        if (localRes != null && localRes.onNotice(text, map.clickedGob != null ? map.clickedGob.gob : null)) {
            map.clickedGob = null;
        } else if (text != null && text.contains("Quality")) {
            if(map.clickedGob!=null)
            {
                Matcher m = Pattern.compile("Quality: (\\d+)").matcher(text);
                if(m.matches()) {
                    try {
                        int q = Integer.parseInt(m.group(1));
                        map.clickedGob.gob.addcustomol(new QualityOl(map.clickedGob.gob, q));
                        recordStation(map.clickedGob.gob, q);
                    } catch (NumberFormatException ignored) {
                    } finally {
                        map.clickedGob = null;
                    }
                }
            }
        }
        return super.msg(msg);
    }

    @Override
    public boolean keydown(KeyDownEvent ev) {
        nurgling.tasks.WaitKeyPress.setLastKeyPressed(ev.code);

        // F11 - Toggle DB stats overlay
        if (ev.code == KeyEvent.VK_F11 && (Boolean) NConfig.get(NConfig.Key.ndbenable)) {
            if (dbStatsOverlay != null) {
                if (dbStatsOverlay.visible()) {
                    dbStatsOverlay.hide();
                } else {
                    dbStatsOverlay.show();
                    dbStatsOverlay.raise();
                }
            }
            return true;
        }

        return super.keydown(ev);
    }

    /* Photo mode (a graphics option, Vulkan only): hides the
     * interface for screenshots; see nurgling.render.Photo. */
    public static final KeyBinding kb_photo = KeyBinding.get("photo-mode", KeyMatch.forchar('P', KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_atlas = KeyBinding.get("craft-atlas", KeyMatch.forchar('K', KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_compass = KeyBinding.get("navigation-compass", KeyMatch.nil);
    public static final KeyBinding kb_discoveries = KeyBinding.get("discovery-atlas", KeyMatch.nil);

    @Override
    protected Widget progslot() {
        return((progressSlot != null) && nurgling.styles.UITheme.on()) ? progressSlot : null;
    }

    public void toggleDiscoveryAtlas() {
        nurgling.widgets.NCharacterInfo info = getCharInfo();
        if(info == null) return;
        if(discoveryAtlas == null) {
            discoveryAtlas = new nurgling.widgets.NDiscoveryAtlas(info.ledger());
            add(discoveryAtlas, discoveryAtlas.restorepos(UI.scale(140, 110)));
            fitwdg(discoveryAtlas);
        } else togglewnd(discoveryAtlas);
    }

    public void toggleCraftAtlas() {
        if(atlas == null) return;
        if(atlasWindow == null) {
            atlasWindow = new NCraftAtlas(atlas);
            add(atlasWindow, atlasWindow.restorepos(UI.scale(120, 100)));
            fitwdg(atlasWindow);
        } else togglewnd(atlasWindow);
    }
    private final java.util.List<Widget> photohidden = new java.util.ArrayList<>();
    /** Commander mode's own screen: the character's widgets hidden while it is on. */
    public final nurgling.sessions.commander.CommanderScreen commanderScreen = new nurgling.sessions.commander.CommanderScreen(this);

    public void photomode(boolean on) {
        if (on == nurgling.render.Photo.on)
            return;
        if (on) {
            if ((ui == null) || !nurgling.render.NGfx.supported(ui.getenv())) {
                msg(nurgling.i18n.L10n.get("photo.novulkan"));
                return;
            }
            photohidden.clear();
            for (Widget w = child; w != null; w = w.next) {
                if ((w != map) && w.visible && !w.detached) {
                    photohidden.add(w);
                    w.hide();
                }
            }
            nurgling.render.Photo.focus = 0;
            nurgling.render.Photo.since = Utils.rtime();
            nurgling.render.Photo.on = true;
            if (map != null)
                setfocus(map);
        } else {
            nurgling.render.Photo.on = false;
            for (Widget w : photohidden)
                w.show();
            photohidden.clear();
        }
    }

    /** Adds {@code :squad probe} (nurgling.sessions.squad.SquadProbe) and {@code :commander} (nurgling.sessions.commander.CommanderProbe). */
    @Override
    public Map<String, Console.Command> findcmds() {
        Map<String, Console.Command> cmds = new TreeMap<>(super.findcmds());
        cmds.put("squad", (cons, args) -> nurgling.sessions.squad.SquadProbe.run(this, args));
        cmds.put("commander", (cons, args) -> nurgling.sessions.commander.CommanderProbe.run(this, args));
        return cmds;
    }

    @Override
    public boolean globtype(GlobKeyEvent ev) {
        if(kb_atlas.key().match(ev)) { toggleCraftAtlas(); return true; }
        if(kb_discoveries.key().match(ev)) { toggleDiscoveryAtlas(); return true; }
        if(kb_compass.key().match(ev) && compass != null) { compass.toggle(); return true; }
        if (nurgling.diagnostics.MovementTrace.capture.key().match(ev)) {
            nurgling.diagnostics.MovementTrace.trigger(ui);
            return true;
        }
        if (FpsPanel.toggle.key().match(ev)) {
            FpsPanel.enabled(!FpsPanel.enabled());
            return true;
        }
        if (kb_photo.key().match(ev)) {
            photomode(!nurgling.render.Photo.on);
            return true;
        }
        if (timersPanel != null && nurgling.widgets.timers.TimersPanel.kb_quickadd.key().match(ev)) {
            timersPanel.showQuickAdd();
            return true;
        }
        nurgling.sessions.SessionManager sm = nurgling.sessions.SessionManager.getInstance();

        if (nurgling.sessions.squad.SquadView.kb_mode.key().match(ev)) {
            sm.squad().setCommander(!sm.squad().commander());
            return true;
        }

        // Check session switching keybindings
        if (nurgling.sessions.SessionTabBar.kb_session_prev.key().match(ev)) {
            sm.switchToPreviousSession();
            return true;
        }
        if (nurgling.sessions.SessionTabBar.kb_session_next.key().match(ev)) {
            sm.switchToNextSession();
            return true;
        }

        // Check per-session hotkeys (Alt+1 through Alt+0)
        for (int i = 0; i < nurgling.sessions.SessionTabBar.SESSION_BINDINGS.length; i++) {
            if (nurgling.sessions.SessionTabBar.SESSION_BINDINGS[i].key().match(ev)) {
                sm.switchToSessionByIndex(i);
                return true;
            }
        }

        if (BotsInterruptWidget.kb_interrupt_bots.key().match(ev) && biw != null && biw.hasRunningBots()) {
            biw.interruptAll();
            return true;
        }

        return super.globtype(ev);
    }

    public void toggleTimersPanel() {
        if(timersPanel == null)
            return;
        if(timersPanel.visible())
            timersPanel.hide();
        else
            timersPanel.show();
    }

    /** Open the To-Do window on one task. */
    public void openTodoTask(int taskId) {
        if(todoStore == null)
            return;
        if(todoWnd == null || !todoWnd.visible())
            toggleTodo();
        if(todoWnd != null) {
            todoWnd.focusTask(taskId);
            todoWnd.raise();
        }
    }

    public void showTimersPanel() {
        if(timersPanel != null)
            timersPanel.show();
    }

    /** Open a timer popover next to the mouse, closing any other one. */
    public void showTimerPopover(nurgling.widgets.timers.TimerPopover p) {
        if(p == null) {
            msg(nurgling.i18n.L10n.get("timers.not_on_map"));
            return;
        }
        if(timerPopover != null && timerPopover.parent != null)
            ui.destroy(timerPopover);
        timerPopover = p;
        Coord at = ui.mc.sub(rootpos()).add(UI.scale(12), UI.scale(12));
        add(p, at);
        p.c = Coord.of(Math.max(0, Math.min(at.x, sz.x - p.sz.x)), Math.max(0, Math.min(at.y, sz.y - p.sz.y)));
        p.raise();
    }

    /**
     * Apply user's preferred movement speed from config
     */
    private void applyUserPreferredSpeed() {
        try {
            Object speedPref = NConfig.get(NConfig.Key.preferredMovementSpeed);
            if (speedPref instanceof Number) {
                int preferredSpeed = ((Number) speedPref).intValue();
                if (preferredSpeed >= 0 && preferredSpeed <= 3) { // Valid range
                    // Small delay to ensure speedget is fully initialized
                    new Thread(() -> {
                        try {
                            Thread.sleep(100); // Brief pause
                            NUtils.setSpeed(preferredSpeed);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } catch (Exception e) {
                            System.err.println("[NGameUI] Failed to set preferred speed: " + e.getMessage());
                        }
                    }).start();
                }
            }
        } catch (Exception e) {
            System.err.println("[NGameUI] Failed to apply preferred movement speed: " + e.getMessage());
        }
    }
}
