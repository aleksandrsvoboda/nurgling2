package nurgling;

import haven.*;
import haven.res.lib.itemtex.ItemTex;
import haven.res.ui.tt.ingred.Ingredient;
import haven.resutil.FoodInfo;
import mapv4.NMappingClient;
import monitoring.ContainerWatcher;
import monitoring.ItemWatcher;
import monitoring.NGlobalSearchItems;
import nurgling.actions.AutoDrink;
import nurgling.actions.AutoSaveTableware;
import nurgling.iteminfo.NFoodInfo;
import nurgling.equipment.EquipmentPresetManager;
import nurgling.scenarios.ScenarioManager;
import nurgling.sessions.BotExecutor;
import nurgling.tasks.*;
import nurgling.tools.NSearchItem;
import org.json.JSONArray;
import org.json.JSONObject;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;

public class NCore extends Widget
{
    public boolean debug = false;
    boolean isinspect = false;
    public NMappingClient mappingClient;
    public volatile AutoDrink autoDrink = null;
    public volatile AutoSaveTableware autoSaveTableware = null;
    private volatile Thread autoDrinkThread = null;
    private volatile Thread autoSaveTablewareThread = null;
    private final Object autoHelperLock = new Object();
    private boolean autoHelpersDisposed = false;
    public ScenarioManager scenarioManager = new ScenarioManager();
    public EquipmentPresetManager equipmentPresetManager = new EquipmentPresetManager();
    public nurgling.planning.PlanningLayerManager planningLayer = new nurgling.planning.PlanningLayerManager();

    public static volatile nurgling.db.DatabaseManager databaseManager = null;
    public boolean isInspectMode()
    {
        if(debug)
        {
            return isinspect;
        }
        return false;
    }

    public void enableBotMod()
    {
        botmod = true;
    }

    public void disableBotMod()
    {
        botmod = false;
    }

    public void resetTasks()
    {
        synchronized (tasks)
        {
            for (final PendingTask pt : pending_notify)
            {
                synchronized (pt.task)
                {
                    pt.task.notify();
                }
            }
            pending_notify.clear();
            if(tasks.size()>0)
            {
                for (final NTask task : tasks)
                {
                    synchronized (task)
                    {
                        task.notify();
                    }
                }
                tasks.clear();
            }
        }
    }

    public void setLastAction() {
        actions = null;
    }


    public enum Mode
    {
        IDLE,
        DRAG
    }

    public class LastActions
    {
        public String petal = null;
        public WItem item = null;
        public Gob gob = null;
    }

    private LastActions actions = null;

    public LastActions getLastActions()
    {
        return actions;
    }

    public void setLastAction(String petal, WItem item)
    {
        actions = new LastActions();
        actions.petal = petal;
        actions.item = item;
    }

    public void setLastAction(String petal, Gob gob)
    {
        actions = new LastActions();
        actions.petal = petal;
        actions.gob = gob;
    }

    public void setLastAction(Gob gob)
    {
        actions = new LastActions();
        actions.gob = gob;
    }

    public void setLastAction(WItem item)
    {
        actions = new LastActions();
        actions.item = item;
        actions.gob = null;
    }
    public void resetLastAction()
    {
        actions = null;
    }

    /* The gob of the latest right-click on the map. Unlike LastActions this sees every sender -
     * manual clicks, the Q action and bots' raw wdgmsg clicks - so a window that opens afterwards
     * can be told which gob it belongs to. Any other map click clears it; a window that binds to
     * it consumes it. */
    private static final long CLICKED_GOB_TTL_MS = 60_000;
    private volatile long clickedGobId = -1;
    private volatile long clickedGobAt = 0;
    /* The latest gob right-click, never consumed or cleared by other clicks: discovery tracking
     * uses it to tell items the player's own action produced from ones handed over. */
    private volatile long lastRclickGobId = -1;
    private volatile long lastRclickGobAt = 0;

    /* Where the latest placement ("place", e.g. a new stockpile) went down. The new gob does not
     * exist yet when the placement is sent - and a new pile's window may arrive before it - so
     * this is a position to look for it at, not a gob. */
    private volatile Coord2d placedAt = null;
    private volatile long placedAtTime = 0;

    /** Fed from NMapView.wdgmsg("click"). */
    public void noteMapClick(Object[] args)
    {
        placedAt = null;
        if (args.length >= 6 && args[2] instanceof Integer && (Integer) args[2] == 3 && args[5] instanceof Integer) {
            clickedGobId = Integer.toUnsignedLong((Integer) args[5]);
            clickedGobAt = System.currentTimeMillis();
            lastRclickGobId = clickedGobId;
            lastRclickGobAt = clickedGobAt;
        } else {
            clickedGobId = -1;
        }
    }

    /** Fed from NMapView.wdgmsg("place"). */
    public void notePlace(Object[] args)
    {
        clickedGobId = -1;
        if (args.length >= 1 && args[0] instanceof Coord) {
            placedAt = ((Coord) args[0]).mul(OCache.posres);
            placedAtTime = System.currentTimeMillis();
        } else {
            placedAt = null;
        }
    }

    /** Whether a recent placement may still turn into a gob that takePlacedGob would find. */
    public boolean placePending()
    {
        return placedAt != null && System.currentTimeMillis() - placedAtTime <= CLICKED_GOB_TTL_MS;
    }

    /**
     * The accepted gob standing where the latest placement went down, and forget the placement.
     * Null while there is none (yet).
     */
    public Gob takePlacedGob(java.util.function.Predicate<Gob> accept)
    {
        Coord2d at = placedAt;
        if (!placePending() || ui == null || ui.sess == null)
            return null;
        Gob best = null;
        synchronized (ui.sess.glob.oc) {
            for (Gob g : ui.sess.glob.oc) {
                if (g.rc.dist(at) <= PLACED_GOB_RADIUS && accept.test(g)
                        && (best == null || g.rc.dist(at) < best.rc.dist(at)))
                    best = g;
            }
        }
        if (best != null)
            placedAt = null;
        return best;
    }
    private static final double PLACED_GOB_RADIUS = 11;

    /**
     * The latest right-clicked gob if it is still loaded, recent and accepted by the filter, and
     * forget it, so a later unrelated window cannot bind to the same gob. Null otherwise.
     */
    public Gob takeClickedGob(java.util.function.Predicate<Gob> accept)
    {
        long id = clickedGobId;
        if (id < 0 || System.currentTimeMillis() - clickedGobAt > CLICKED_GOB_TTL_MS || ui == null || ui.sess == null)
            return null;
        Gob gob = ui.sess.glob.oc.getgob(id);
        if (gob == null || !accept.test(gob))
            return null;
        clickedGobId = -1;
        return gob;
    }

    /** The gob of the latest right-click within maxAgeMs, even if a window took it or the player clicked the ground since. */
    public Gob lastGobRightClick(long maxAgeMs)
    {
        long id = lastRclickGobId;
        if (id < 0 || System.currentTimeMillis() - lastRclickGobAt > maxAgeMs || ui == null || ui.sess == null)
            return null;
        return ui.sess.glob.oc.getgob(id);
    }

    public Mode mode = Mode.DRAG;
    private boolean botmod = false;
    public boolean enablegrid = true;

    public static class BotmodSettings
    {
        public String user;
        public String pass;
        public String character;
        public Integer scenarioId;
        public String stackTraceFile; // Path to stack trace file for autorunner debugging
        // Without a scenario: tow the nearest cart between areas, then log out. See CartNavTest.
        public boolean cartTest, cartTestRandom, cartTestStayOpen, cartTestMounted, cartTestHouseTrip, cartTestDumpPortals;
        public String cartTestFrom, cartTestTo;
        public int cartTestLaps, cartTestMinutes, cartTestMaxHops, cartTestOpenPiles;
        public long cartTestSeed;

        public BotmodSettings(String user, String password, String character, Integer scenarioId) {
            this.user = user;
            this.pass = password;
            this.character = character;
            this.scenarioId = scenarioId;
        }
    }

    private BotmodSettings bms;

    private final LinkedList<NTask> for_remove = new LinkedList<>();
    private final ConcurrentLinkedQueue<NTask> tasks = new ConcurrentLinkedQueue<>();

    // Deferred notification: tasks wait here after their condition becomes true
    // until all widget commands have been processed (UI CommandQueue idle).
    // This ensures container contents, inventory items, etc. are fully loaded
    // before the bot acts on them.
    private static final long PENDING_SAFETY_TIMEOUT_MS = 2000;
    private static class PendingTask {
        final NTask task;
        final long completedAt;
        PendingTask(NTask task) {
            this.task = task;
            this.completedAt = System.currentTimeMillis();
        }
    }
    private final LinkedList<PendingTask> pending_notify = new LinkedList<>();
    /**
     * Get list of active task names for debug display
     */
    /** The task thread t is currently blocked on in addTask, or null. */
    public NTask waitingTask(Thread t) {
        for (NTask task : tasks) {
            if (task.owner == t)
                return task;
        }
        return null;
    }

    public String[] getActiveTaskNames() {
        synchronized (tasks) {
            if (tasks.isEmpty()) {
                return new String[0];
            }
            return tasks.stream()
                .map(t -> {
                    String name = t.getClass().getName();
                    // Shorten package names
                    name = name.replace("nurgling.actions.", "");
                    name = name.replace("nurgling.tasks.", "");
                    // For anonymous classes, show parent class
                    if (name.contains("$")) {
                        int dollarIdx = name.indexOf('$');
                        String parent = name.substring(0, dollarIdx);
                        String suffix = name.substring(dollarIdx);
                        // Get just class name from parent
                        int lastDot = parent.lastIndexOf('.');
                        if (lastDot > 0) {
                            parent = parent.substring(lastDot + 1);
                        }
                        name = parent + suffix;
                    }
                    return name;
                })
                .toArray(String[]::new);
        }
    }
    /**
     * Get count of active tasks
     */
    public int getActiveTaskCount() {
        return tasks.size();
    }

    public BotmodSettings getBotMod()
    {
        return bms;
    }

    public boolean isBotmod()
    {
        return botmod;
    }

    public NConfig config;

    private final Object cheeseRacksLock = new Object();
    private nurgling.cheese.CheeseRackMemory cheeseRacks = null;

    /** This session's memory of cheese rack shelves; reopened when the profile's file path changes. */
    public nurgling.cheese.CheeseRackMemory cheeseRacks()
    {
        String path = NConfig.getGlobalInstance().getProfileAwarePath(nurgling.cheese.CheeseRackMemory.FILE_NAME);
        synchronized (cheeseRacksLock)
        {
            if (cheeseRacks == null || !cheeseRacks.path().equals(path))
            {
                if (cheeseRacks != null)
                    cheeseRacks.saveIfDue(System.currentTimeMillis(), true);
                cheeseRacks = new nurgling.cheese.CheeseRackMemory(path);
            }
            return cheeseRacks;
        }
    }

    public NCore()
    {
        config = MainFrame.config;
        mode = (Boolean) NConfig.get(NConfig.Key.show_drag_menu) ? Mode.DRAG : Mode.IDLE;
        mappingClient = new NMappingClient();

    }

    /**
     * Updates the config instance to use profile-aware configuration
     * This should be called when the genus becomes available
     */
    public void updateConfigForProfile(String genus) {
        if (genus != null && !genus.isEmpty()) {
            config = nurgling.profiles.ConfigFactory.getConfig(genus);
            planningLayer.initializeForProfile(genus);
        }
    }

    private static final Object dbLock = new Object();

    @Override
    public void tick(double dt)
    {
        try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "nurgling-core")) {
            tickMeasured(dt);
        }
        /* Squad orders run on this session's own thread: the render loop when visible, the headless loop otherwise. */
        nurgling.sessions.squad.SquadExecutor.tick((NUI) ui);
        /* The commander camera's warm-up of this session, when it is in the background. */
        nurgling.sessions.commander.CommanderTick.tick((NUI) ui);
    }

    private void tickMeasured(double dt) {
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager == null)
        {
            synchronized (dbLock) {
                if (databaseManager == null) {  // Double-check inside lock
                    databaseManager = new nurgling.db.DatabaseManager(1);
                    // Start area and route sync after database is initialized
                    startAreaSync();
                    startPlanningSync();
                    startTodoSync();
                    startFishSync();
                    startPeerPositionSync();
                    startQuestShareSync();
                    startTimerSync();
                    startForageSync();
                }
            }
        }

        /* A database that could not be reached at start (VPN down, server briefly away) was never
         * retried: no areas or plans for the whole session. Try again every 30 s, off the UI
         * thread; a database that refused us for another reason is left alone. */
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !databaseManager.isReady()
           && databaseManager.failedToConnect() && !dbRetrying && (System.currentTimeMillis() - lastDbRetry > 30000))
        {
            lastDbRetry = System.currentTimeMillis();
            dbRetrying = true;
            nurgling.db.DatabaseManager dbm = databaseManager;
            Thread rt = new Thread(() -> {
                try {
                    dbm.reconnect();
                } finally {
                    dbRetrying = false;
                }
            }, "DB reconnect");
            rt.setDaemon(true);
            rt.start();
        }
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !areaSyncStarted)
        {
            startAreaSync();
        }
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !planningSyncStarted)
        {
            startPlanningSync();
        }

        /* The database may not have been ready at the moment it was constructed (a slow or briefly
         * unreachable server), in which case the start above was a no-op. Retry until it takes; the
         * started flag makes this free once sync is running. */
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !fishSyncStarted)
        {
            startFishSync();
        }
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !peerPositionSyncStarted)
        {
            startPeerPositionSync();
        }
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !todoSyncStarted)
        {
            startTodoSync();
        }
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !questShareSyncStarted)
        {
            startQuestShareSync();
        }
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !timerSyncStarted)
        {
            startTimerSync();
        }
        if((Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null && !forageSyncStarted)
        {
            startForageSync();
        }

        if(!(Boolean) NConfig.get(NConfig.Key.ndbenable) && databaseManager != null)
        {
            synchronized (dbLock) {
                if (databaseManager != null) {
                    stopAreaSync();
                    stopPlanningSync();
                    stopTodoSync();
                    stopFishSync();
                    stopPeerPositionSync();
                    stopQuestShareSync();
                    stopTimerSync();
                    stopForageSync();
                    databaseManager.shutdown();
                    databaseManager = null;
                }
            }
        }

        NGameUI gui = NUtils.getGameUI();
        /* ui.gui is never cleared, so after a logout to the character list it still points at the destroyed
         * game UI; a destroyed widget has no parent. Start the helpers only for a live one. */
        boolean liveGui = gui != null && gui.parent != null;
        if(liveGui && autoDrink == null && (Boolean)NConfig.get(NConfig.Key.autoDrink))
        {
            synchronized (autoHelperLock) {
                if (!autoHelpersDisposed && autoDrink == null) {
                    AutoDrink action = new AutoDrink();
                    autoDrink = action;
                    autoDrinkThread = BotExecutor.runTask("AutoDrink", () -> {
                        try {
                            NGameUI taskgui = NUtils.getGameUI();
                            if (taskgui != null) {
                                action.run(taskgui);
                            }
                        } catch (InterruptedException ignored) {
                        } finally {
                            synchronized (autoHelperLock) {
                                if (autoDrinkThread == Thread.currentThread())
                                    autoDrinkThread = null;
                                if (autoDrink == action)
                                    autoDrink = null;
                            }
                        }
                    });
                }
            }
        }
        else
        {
            if(autoDrink != null && !(Boolean)NConfig.get(NConfig.Key.autoDrink))
            {
                autoDrink.stop.set(true);
            }
        }

        if(liveGui && autoSaveTableware == null && (Boolean)NConfig.get(NConfig.Key.autoSaveTableware))
        {
            synchronized (autoHelperLock) {
                if (!autoHelpersDisposed && autoSaveTableware == null) {
                    AutoSaveTableware action = new AutoSaveTableware();
                    autoSaveTableware = action;
                    autoSaveTablewareThread = BotExecutor.runTask("AutoSaveTableware", () -> {
                        try {
                            NGameUI taskgui = NUtils.getGameUI();
                            if (taskgui != null) {
                                action.run(taskgui);
                            }
                        } catch (InterruptedException ignored) {
                        } finally {
                            synchronized (autoHelperLock) {
                                if (autoSaveTablewareThread == Thread.currentThread())
                                    autoSaveTablewareThread = null;
                                if (autoSaveTableware == action)
                                    autoSaveTableware = null;
                            }
                        }
                    });
                }
            }
        }
        else
        {
            if(autoSaveTableware != null && !(Boolean)NConfig.get(NConfig.Key.autoSaveTableware))
            {
                autoSaveTableware.stop.set(true);
            }
        }
        super.tick(dt);
        
        // Save global config (UI settings, credentials, etc.)
        if (NConfig.current != null && NConfig.current.isUpdated())
        {
            NConfig.current.write();
        }
        
        // Save profile-specific config and data
        if (config.isUpdated())
        {
            config.write();
        }
        // Area-save trigger is now per-session: check THIS session's own MCache
        // dirty flag (not the genus-shared NConfig) so a same-world session can't
        // clear our flag before our edit is written.
        if (ui != null && ui.gui != null && ui.gui.map != null)
        {
            nurgling.NMapView amap = (nurgling.NMapView) ui.gui.map;
            if (amap.glob.map.isAreasUpdated())
            {
                config.writeAreas(null);
            }
            // File mode: pick up area edits another in-process session wrote to
            // the shared per-genus file (no-op in DB mode, which uses the sync worker).
            amap.reloadAreasFromFileIfChanged();
        }
        if (config.isExploredUpdated())
        {
            config.writeExploredArea(null);
        }
        if (config.isScenariosUpdated())
        {
            config.writeScenarios(null);
        }
        planningLayer.tick();
        if (planningLayer.isDirty())
        {
            planningLayer.save();
        }
        synchronized (tasks)
        {
            // Phase 1: Notify pending tasks when all widget commands have
            // been processed (CommandQueue score is empty). This means every
            // NewWidget, AddWidget, and UiMessage in the dependency chain
            // has finished — windows, inventories, and items are fully created.
            if(!pending_notify.isEmpty())
            {
                boolean queueIdle = ui.queue.isIdle();
                long now = System.currentTimeMillis();
                Iterator<PendingTask> pit = pending_notify.iterator();
                while(pit.hasNext())
                {
                    PendingTask pt = pit.next();
                    if(queueIdle || (now - pt.completedAt >= PENDING_SAFETY_TIMEOUT_MS))
                    {
                        synchronized (pt.task)
                        {
                            pt.task.notify();
                        }
                        pit.remove();
                    }
                }
            }

            // Phase 2: Check active tasks. Completed ones are moved to
            // pending_notify. baseCheck() is called exactly once per task
            // (no counter double-counting).
            for(final NTask task: tasks)
            {
                try
                {
                    if(task.baseCheck())
                    {
                        pending_notify.add(new PendingTask(task));
                        for_remove.add(task);
                    }
                }
                catch (Loading e)
                {
                    NUtils.getGameUI().error(task.toString());
                }
            }
            tasks.removeAll(for_remove);
            for_remove.clear();
        }
        mappingClient.tick(dt);
    }

    /**
     * The game UI is going away but this UI (and this core) lives on: logging out or going to bed returns to
     * the character list over the same session, and the next character gets a new game UI under the same
     * core. Stop the helpers and the auto-mapper bound to the old character without latching them off, so
     * tick() starts them again for the next game UI.
     */
    public void gameUIDisposed() {
        stopAutoHelpers(false);
        mappingClient.stop();
    }

    private void stopAutoHelpers(boolean disposing) {
        synchronized (autoHelperLock) {
            if (disposing)
                autoHelpersDisposed = true;

            AutoDrink drink = autoDrink;
            if (drink != null)
                drink.stop.set(true);
            Thread drinkThread = autoDrinkThread;
            if (drinkThread != null)
                drinkThread.interrupt();

            AutoSaveTableware tableware = autoSaveTableware;
            if (tableware != null)
                tableware.stop.set(true);
            Thread tablewareThread = autoSaveTablewareThread;
            if (tablewareThread != null)
                tablewareThread.interrupt();
        }
    }



    public void addTask(final NTask task) throws InterruptedException
    {
        // A task whose check() is already satisfied never calls task.wait(), the only place that notices an interrupt - so check it here too.
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        synchronized (task)
        {
            if(!task.check())
            {
                task.owner = Thread.currentThread();
                task.waitSince = System.currentTimeMillis();
                synchronized (tasks)
                {
                    tasks.add(task);
                }
                try {
                    task.wait();
                    if(task.criticalExit)
                    {
                        ui.gui.error("Incorrect final of task " + task.getClass().toString());
                    }
                }
                catch (InterruptedException e)
                {
                    synchronized (tasks)
                    {
                        tasks.remove(task);
                        pending_notify.removeIf(pt -> pt.task == task);
                        throw e;
                    }
                }
            }
        }
        if(task.criticalExit)
        {
            throw new InterruptedException();
        }
    }

    @Override
    public void dispose() {
        stopAutoHelpers(true);
        mappingClient.stop();
        // Don't shutdown databaseManager here - it's static and should persist across UI/session changes
        // It will be shutdown only when the application exits or database is disabled
        super.dispose();
    }

    @Override
    public String toString() {
        StringBuilder res = new StringBuilder();
        synchronized (tasks) {
            for (NTask task : tasks) {
                res.append(task.toString() + "|");
            }
        }
        return res.toString();
    }


    // In-memory cache of recently sent recipe hashes to avoid duplicate DB writes
    private static final Set<String> sentRecipeHashes = ConcurrentHashMap.newKeySet();
    private static final int MAX_RECIPE_CACHE_SIZE = 5000;
    // Quick cache for early filtering (name + energy) - checked BEFORE creating task
    private static final Set<String> recipeQuickCache = ConcurrentHashMap.newKeySet();
    private static final int MAX_QUICK_CACHE_SIZE = 2000;
    // Pending recipe tasks counter for debug
    private static final java.util.concurrent.atomic.AtomicInteger pendingRecipeTasks = new java.util.concurrent.atomic.AtomicInteger(0);
    /**
     * Get current recipe cache size for debug display
     */
    public static int getRecipeCacheSize() {
        return sentRecipeHashes.size();
    }
    /**
     * Get pending recipe tasks count for debug
     */
    public static int getPendingRecipeTasks() {
        return pendingRecipeTasks.get();
    }
    /**
     * Check if recipe hash is already in cache (call from main thread before creating task)
     */
    public static boolean isRecipeInCache(String recipeHash) {
        return sentRecipeHashes.contains(recipeHash);
    }
    /**
     * Add recipe hash to cache
     */
    public static void addRecipeToCache(String recipeHash) {
        if (sentRecipeHashes.size() >= MAX_RECIPE_CACHE_SIZE) {
            // Simple eviction: clear half of the cache when full
            int toRemove = MAX_RECIPE_CACHE_SIZE / 2;
            java.util.Iterator<String> it = sentRecipeHashes.iterator();
            while (it.hasNext() && toRemove > 0) {
                it.next();
                it.remove();
                toRemove--;
            }
        }
        sentRecipeHashes.add(recipeHash);
    }
    /**
     * Check if recipe is in quick cache (early filtering before creating task)
     */
    public static boolean isRecipeQuickCached(String quickKey) {
        return recipeQuickCache.contains(quickKey);
    }
    /**
     * Add to quick cache
     */
    public static void addRecipeQuickCache(String quickKey) {
        if (recipeQuickCache.size() >= MAX_QUICK_CACHE_SIZE) {
            // Simple eviction
            int toRemove = MAX_QUICK_CACHE_SIZE / 2;
            java.util.Iterator<String> it = recipeQuickCache.iterator();
            while (it.hasNext() && toRemove > 0) {
                it.next();
                it.remove();
                toRemove--;
            }
        }
        recipeQuickCache.add(quickKey);
    }
    /**
     * Get quick cache size for debug
     */
    public static int getRecipeQuickCacheSize() {
        return recipeQuickCache.size();
    }
    public static class NGItemWriter implements Runnable {
        private final NGItem item;
        private final nurgling.db.DatabaseManager databaseManager;

        public NGItemWriter(NGItem item, nurgling.db.DatabaseManager databaseManager) {
            this.item = item;
            this.databaseManager = databaseManager;
        }

        @Override
        public void run() {
            try {
                // Extract food information
                NFoodInfo fi = item.getInfo(NFoodInfo.class);
                if (fi == null) {
                    return; // Not a food item
                }

                // Calculate hunger value
                String hunger = Utils.odformat2(2 * fi.glut / (1 + Math.sqrt(item.quality / 10)) * 1000, 2);

                // Get composite resource name from item sprite
                String resourceName = getCompositeResourceName();

                // Smoking woods with their shares - part of both the hash and the saved recipe
                java.util.List<nurgling.cookbook.SmokeWood> woods = nurgling.cookbook.SmokeWood.from(item.info);

                // Build recipe hash
                String recipeHash = buildRecipeHash(fi, resourceName, woods);

                // Check if we already sent this recipe (in-memory cache)
                if (sentRecipeHashes.contains(recipeHash)) {
                    nurgling.db.DatabaseManager.incrementSkippedRecipe();
                    return; // Already sent, skip DB write
                }

                // Extract ingredients
                java.util.Map<String, nurgling.cookbook.Recipe.IngredientInfo> ingredients = extractIngredients();

                java.util.Map<String, Double> smokingWoods = new java.util.HashMap<>();
                for (nurgling.cookbook.SmokeWood wood : woods) {
                    smokingWoods.put(wood.name, wood.percentage);
                }

                // Extract food effects (FEPs)
                java.util.Map<String, nurgling.cookbook.Recipe.Fep> feps = extractFeps(fi);

                // Create recipe object
                nurgling.cookbook.Recipe recipe = new nurgling.cookbook.Recipe(
                    recipeHash,
                    item.name(),
                    resourceName,
                    Double.parseDouble(hunger),
                    (int) (fi.energy() * 100),
                    ingredients,
                    smokingWoods,
                    feps
                );

                // Add to cache before saving (prevents duplicates during async save)
                if (sentRecipeHashes.size() >= MAX_RECIPE_CACHE_SIZE) {
                    // Simple eviction: clear half of the cache when full
                    int toRemove = MAX_RECIPE_CACHE_SIZE / 2;
                    Iterator<String> it = sentRecipeHashes.iterator();
                    while (it.hasNext() && toRemove > 0) {
                        it.next();
                        it.remove();
                        toRemove--;
                    }
                }
                sentRecipeHashes.add(recipeHash);

                /* Null whenever the database failed to initialise - an unreachable server, or a
                 * wrong password. Recipe capture is best-effort, so it steps aside rather than
                 * throwing a stack trace for every item the player looks at. */
                if (databaseManager.getRecipeService() == null) {
                    return;
                }
                databaseManager.getRecipeService().saveRecipeAsync(recipe)
                    .exceptionally(ex -> {
                        System.err.println("Failed to save recipe: " + ex.getMessage());
                        return null;
                    });

            } catch (Exception e) {
                // Log error but don't crash - recipe import should be resilient
                System.err.println("Failed to save recipe for item: " + item.name());
                e.printStackTrace();
            } finally {
                // Always decrement pending counter
                pendingRecipeTasks.decrementAndGet();
            }
        }

        private String getCompositeResourceName() {
            String resourceName = item.getres().name;
            try {
                GSprite spr = item.spr;
                if (spr != null) {
                    JSONObject saved = ItemTex.save(spr);
                    if (saved != null) {
                        if (saved.has("layer")) {
                            JSONArray layers = saved.getJSONArray("layer");
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < layers.length(); i++) {
                                if (i > 0) sb.append("+");
                                sb.append(layers.getString(i));
                            }
                            resourceName = sb.toString();
                        } else if (saved.has("static")) {
                            resourceName = saved.getString("static");
                        }
                    }
                }
            } catch (Exception e) {
                // Fallback to base resource name
            }
            return resourceName;
        }

        private String buildRecipeHash(NFoodInfo fi, String resourceName, java.util.List<nurgling.cookbook.SmokeWood> woods) {
            StringBuilder hashInput = new StringBuilder();
            hashInput.append(item.name).append((int) (100 * fi.energy()));
            hashInput.append(resourceName);

            for (ItemInfo info : item.info) {
                if (info instanceof Ingredient) {
                    Ingredient ing = (Ingredient) info;
                    // Use resName if available, otherwise fall back to name
                    if (ing.resName != null) {
                        hashInput.append(ing.resName);
                    } else {
                        hashInput.append(ing.name);
                    }
                    if (ing.val != null) {
                        hashInput.append(ing.val * 100);
                    }
                }
            }

            // Every smoking wood with its share, so different smoking creates different recipes.
            // A lone wood without a share hashes exactly as before woods had shares.
            hashInput.append(nurgling.cookbook.SmokeWood.signature(woods));

            return NUtils.calculateSHA256(hashInput.toString());
        }

        private java.util.Map<String, nurgling.cookbook.Recipe.IngredientInfo> extractIngredients() {
            java.util.Map<String, nurgling.cookbook.Recipe.IngredientInfo> ingredients = new java.util.HashMap<>();

            // Extract regular ingredients
            for (ItemInfo info : item.info) {
                if (info instanceof Ingredient) {
                    Ingredient ing = (Ingredient) info;
                    double percentage = ing.val != null ? ing.val * 100 : 0;
                    // Use pretty name as key, store resName in IngredientInfo for resource lookup
                    ingredients.put(ing.name, new nurgling.cookbook.Recipe.IngredientInfo(percentage, ing.resName));
                }
            }

            return ingredients;
        }

        private java.util.Map<String, nurgling.cookbook.Recipe.Fep> extractFeps(NFoodInfo fi) {
            java.util.Map<String, nurgling.cookbook.Recipe.Fep> feps = new java.util.HashMap<>();
            double multiplier = Math.sqrt(item.quality / 10.0);

            for (FoodInfo.Event ef : fi.evs) {
                double value = Double.parseDouble(Utils.odformat2(ef.a / multiplier, 2));
                double weight = Double.parseDouble(Utils.odformat2(ef.a / fi.fepSum, 2));
                feps.put(ef.ev.nm, new nurgling.cookbook.Recipe.Fep(value, weight));
            }

            return feps;
        }
    }

    public void writeNGItem(NGItem item) {
        if (databaseManager == null) {
            return;
        }
        
        pendingRecipeTasks.incrementAndGet();
        NGItemWriter ngItemWriter = new NGItemWriter(item, databaseManager);
        databaseManager.submitTask(ngItemWriter);
    }

    public void writeContainerInfo(Gob gob) {
        if (gob != null && databaseManager != null && databaseManager.isReady()) {
            ContainerWatcher cw = new ContainerWatcher(gob, databaseManager);
            databaseManager.submitTask(cw);
        }
    }

    public void writeItemInfoForContainer(ArrayList<ItemWatcher.ItemInfo> iis, String containerHash) {
        if (databaseManager == null || !databaseManager.isReady()) {
            return;
        }
        ItemWatcher itemWatcher = new ItemWatcher(iis, databaseManager, containerHash);
        databaseManager.submitTask(itemWatcher);
    }

    /**
     * A carried storage gob was put down somewhere else, so its hash changed: move what is stored
     * for it to the new hash and location. Anything still stored under the new hash belonged to
     * whatever stood there before and is dropped.
     */
    public static void moveStoredContainer(String oldHash, String newHash, long gridId, String coord) {
        if (databaseManager == null || !databaseManager.isReady() || !(Boolean) NConfig.get(NConfig.Key.ndbenable)) {
            return;
        }
        databaseManager.submitTask(() -> {
            try {
                databaseManager.executeOperation(adapter -> {
                    // Same resource on the same spot gives the same hash, so these are a former occupant's
                    adapter.executeUpdate("DELETE FROM storageitems WHERE container = ?", newHash);
                    int moved = adapter.executeUpdate("UPDATE storageitems SET container = ? WHERE container = ?", newHash, oldHash);
                    if (moved > 0) {
                        new nurgling.db.dao.ContainerDao().saveContainer(adapter, newHash, gridId, coord);
                        adapter.executeUpdate("DELETE FROM containers WHERE hash = ?", oldHash);
                        System.out.println("[BulkStorage] moved " + moved + " row(s) " + oldHash.substring(0, 8) + " -> " + newHash.substring(0, 8));
                    }
                    return null;
                });
                ItemWatcher.invalidateContainerCache(oldHash);
                ItemWatcher.invalidateContainerCache(newHash);
                NGlobalSearchItems.clearQueryCache();
                monitoring.StorageIconCache.move(oldHash, newHash);
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    /**
     * Replace every storage row of a stockpile, barrel or cistern with rows; empty clears it.
     * A non-null coord also upserts the containers row, in the same operation.
     * @return whether the write was queued
     */
    public static boolean writeBulkStorage(String containerHash, long gridId, String coord, List<ItemWatcher.Row> rows) {
        if (databaseManager == null || !databaseManager.isReady() || !(Boolean) NConfig.get(NConfig.Key.ndbenable)) {
            return false;
        }
        databaseManager.submitTask(ItemWatcher.replacing(rows, databaseManager, containerHash, gridId, coord));
        return true;
    }

    /**
     * Replace every row of what a character carries with rows; empty clears it. Gated on isEnabled, not
     * isReady: isReady is false while every pooled connection is busy, and a skipped write here would
     * only be retried at the next change.
     * @return whether the write was queued
     */
    public static boolean writeCharacterItems(String character, List<ItemWatcher.Row> rows) {
        if (databaseManager == null || !databaseManager.isEnabled() || !(Boolean) NConfig.get(NConfig.Key.ndbenable)) {
            return false;
        }
        databaseManager.submitTask(ItemWatcher.replacing(rows, databaseManager,
                nurgling.db.dao.StorageItemDao.CHAR_TAG + character, 0, null));
        return true;
    }

    final ArrayList<String> targetGobs = new ArrayList<>();

    public void searchContainer(NSearchItem item) {
        if (databaseManager == null || !databaseManager.isReady()) {
            return;
        }
        NGlobalSearchItems gsi = new NGlobalSearchItems(item, databaseManager);
        databaseManager.submitTask(gsi);
    }

    private static volatile boolean areaSyncStarted = false;
    private static volatile boolean planningSyncStarted = false;
    private static volatile boolean dbRetrying = false;
    private static volatile long lastDbRetry = 0;
    private static volatile boolean todoSyncStarted = false;
    private static volatile boolean fishSyncStarted = false;
    private static volatile boolean routeSyncStarted = false;
    private static volatile boolean peerPositionSyncStarted = false;
    private static volatile boolean questShareSyncStarted = false;
    private static volatile boolean timerSyncStarted = false;
    private static volatile boolean forageSyncStarted = false;

    /**
     * Start periodic area sync from database
     */
    private void startAreaSync() {
        if (areaSyncStarted || databaseManager == null || !databaseManager.isReady()) {
            return;
        }

        // Get current profile
        String profile = "global";
        try {
            if (NUtils.getGameUI() != null) {
                String genus = NUtils.getGameUI().getGenus();
                if (genus != null && !genus.isEmpty()) {
                    profile = genus;
                }
            }
        } catch (Exception e) {
            // Use default profile
        }

        final String syncProfile = profile;

        // Start sync with 4 second interval. Conflict resolution (OCC + 3-way
        // merge) happens in AreaService; this callback just applies results.
        databaseManager.getAreaService().startSync(syncProfile, 4,
            new nurgling.db.service.AreaService.AreaSyncCallback() {
                @Override
                public void onAreasUpdated(java.util.List<nurgling.areas.NArea> updatedAreas) {
                    if (NUtils.getGameUI() == null || NUtils.getGameUI().map == null ||
                        NUtils.getGameUI().map.glob == null || NUtils.getGameUI().map.glob.map == null) {
                        return;
                    }
                    int updated = 0;
                    boolean needsWidgetRefresh = false;
                    java.util.Map<Integer, nurgling.areas.NArea> areasMap = NUtils.getGameUI().map.glob.map.areas;
                    // Same lock NMapView.tick uses when iterating areas (line ~865).
                    synchronized (areasMap) {
                        for (nurgling.areas.NArea newArea : updatedAreas) {
                            if (((NMapView)NUtils.getGameUI().map).isLocallyDeleted(newArea.id)) {
                                continue;
                            }
                            nurgling.areas.NArea localArea = areasMap.get(newArea.id);
                            if (localArea != null) {
                                localArea.updateFrom(newArea);
                            } else {
                                areasMap.put(newArea.id, newArea);
                            }
                            needsWidgetRefresh = true;
                            try {
                                nurgling.overlays.map.NOverlay overlay = NUtils.getGameUI().map.nols.get(newArea.id);
                                if (overlay != null) overlay.requpdate2 = true;
                            } catch (Exception ignore) {}
                            updated++;
                        }
                    }
                    if (needsWidgetRefresh) {
                        refreshAreaLabelsAndWidget();
                    }
                    if (updated > 0) {
                        System.out.println("Sync: applied " + updated + " merged area update(s)");
                    }
                }

                @Override
                public void onAreaDeleted(int areaId) {
                    if (NUtils.getGameUI() != null && NUtils.getGameUI().map != null &&
                        NUtils.getGameUI().map.glob != null && NUtils.getGameUI().map.glob.map != null) {
                        java.util.Map<Integer, nurgling.areas.NArea> areasMap = NUtils.getGameUI().map.glob.map.areas;
                        synchronized (areasMap) {
                            areasMap.remove(areaId);
                        }
                        refreshAreaLabelsAndWidget();
                        System.out.println("Sync: area " + areaId + " was tombstoned by another client");
                    }
                }

                @Override
                public void onFullSync(java.util.Map<Integer, nurgling.areas.NArea> allAreas) {
                    if (NUtils.getGameUI() != null && NUtils.getGameUI().map != null &&
                        NUtils.getGameUI().map.glob != null && NUtils.getGameUI().map.glob.map != null) {
                        java.util.Map<Integer, nurgling.areas.NArea> areasMap = NUtils.getGameUI().map.glob.map.areas;
                        synchronized (areasMap) {
                            areasMap.clear();
                            for (java.util.Map.Entry<Integer, nurgling.areas.NArea> entry : allAreas.entrySet()) {
                                boolean isLocallyDeleted = ((NMapView)NUtils.getGameUI().map).isLocallyDeleted(entry.getKey());
                                if (isLocallyDeleted) continue;
                                areasMap.put(entry.getKey(), entry.getValue());
                            }
                        }
                        refreshAreaLabelsAndWidget();
                        System.out.println("Full sync: loaded " + allAreas.size() + " areas from database");
                    }
                }
            });

        areaSyncStarted = true;
        System.out.println("Area sync started for profile: " + syncProfile);
    }

    /**
     * Refresh area labels on map and NAreasWidget after sync update
     */
    private static void refreshAreaLabelsAndWidget() {
        try {
            if (NUtils.getGameUI() == null || NUtils.getGameUI().map == null) return;
            
            nurgling.NMapView map = (nurgling.NMapView) NUtils.getGameUI().map;
            
            // Refresh area overlays on map
            if (map.nols != null) {
                for (nurgling.overlays.map.NOverlay overlay : map.nols.values()) {
                    if (overlay != null) {
                        overlay.requpdate2 = true;
                    }
                }
            }
            
            // Update area labels (NAreaLabel sprites on dummy gobs)
            if (map.dummys != null) {
                for (haven.Gob dummy : map.dummys.values()) {
                    if (dummy != null) {
                        for (haven.Gob.Overlay ol : dummy.ols) {
                            if (ol != null && ol.spr instanceof nurgling.overlays.NAreaLabel) {
                                ((nurgling.overlays.NAreaLabel) ol.spr).update();
                            }
                        }
                    }
                }
            }
            
            // Refresh NAreasWidget if open
            if (NUtils.getGameUI().areas != null && NUtils.getGameUI().areas.al != null) {
                // Trigger list refresh by re-showing current path
                NUtils.getGameUI().areas.showPath(NUtils.getGameUI().areas.currentPath);
            }
        } catch (Exception e) {
            // Ignore refresh errors
        }
    }

    /**
     * Stop periodic area sync
     */
    private void stopAreaSync() {
        if (databaseManager != null && databaseManager.getAreaService() != null) {
            databaseManager.getAreaService().stopSync();
        }
        areaSyncStarted = false;
    }

    /**
     * Start fish location DB sync. Nothing is pushed on the toggle: fish spots are file OR database,
     * and carrying the file's contents over is the explicit seed action in Database settings.
     */
    private void startFishSync() {
        if (fishSyncStarted || databaseManager == null || !databaseManager.isReady()) {
            return;
        }
        nurgling.db.service.FishLocationDbService svc = databaseManager.getFishLocationService();
        if (svc == null) return;   // optional migration was refused; fish stay on their file

        svc.startSync(4);
        fishSyncStarted = true;
    }

    /**
     * Start live player position sync. Unlike the other workers this one both publishes and reads
     * on every tick, and it groups by world rather than by session - see PeerPositionDbService.
     */
    private void startPeerPositionSync() {
        if (peerPositionSyncStarted || databaseManager == null || !databaseManager.isReady()) {
            return;
        }
        /* Every session ticks this on its own UI thread against one shared service and one static
         * flag. Without the lock two sessions can both get past the check, and the loser's
         * startSync would call stopSync, which waits up to five seconds for the worker to die -
         * on a UI thread. Re-check inside, since the winner sets the flag. */
        synchronized (dbLock) {
            if (peerPositionSyncStarted || databaseManager == null || !databaseManager.isReady()) {
                return;
            }
            nurgling.db.service.PeerPositionDbService svc = databaseManager.getPeerPositionService();
            if (svc == null) return;   // optional migration was refused; the map just shows nobody

            svc.startSync(3);
            peerPositionSyncStarted = true;
        }
    }

    private void stopPeerPositionSync() {
        if (databaseManager != null && databaseManager.getPeerPositionService() != null) {
            /* Take our rows out on the way down rather than leaving them to age out, so shutting the
             * database off actually stops broadcasting instead of merely stopping updates. */
            try {
                databaseManager.getPeerPositionService().withdrawOptedOut();
            } catch (RuntimeException ignore) {
            }
            databaseManager.getPeerPositionService().stopSync();
        }
        peerPositionSyncStarted = false;
    }

    /**
     * Start quest sharing with villagers. Same locking as peer positions: every session ticks this
     * on its own UI thread against one shared service.
     */
    private void startQuestShareSync() {
        if (questShareSyncStarted || databaseManager == null || !databaseManager.isReady()) {
            return;
        }
        synchronized (dbLock) {
            if (questShareSyncStarted || databaseManager == null || !databaseManager.isReady()) {
                return;
            }
            nurgling.db.service.QuestShareDbService svc = databaseManager.getQuestShareService();
            if (svc == null) return;   // optional migration was refused; the tracker has no Village tab

            svc.startSync();
            questShareSyncStarted = true;
        }
    }

    /**
     * Rows are left in place: a character's quests stay true while the database is off, and the
     * tracker hides the Village tab by itself once the service is gone.
     */
    private void stopQuestShareSync() {
        if (databaseManager != null && databaseManager.getQuestShareService() != null) {
            databaseManager.getQuestShareService().stopSync();
        }
        questShareSyncStarted = false;
    }

    /** Start sharing timers with villagers. Same locking as quest sharing, for the same reason. */
    private void startTimerSync() {
        if (timerSyncStarted || databaseManager == null || !databaseManager.isReady()) {
            return;
        }
        synchronized (dbLock) {
            if (timerSyncStarted || databaseManager == null || !databaseManager.isReady()) {
                return;
            }
            nurgling.db.service.TimerSyncService svc = databaseManager.getTimerSyncService();
            if (svc == null) return;   // optional migration not run yet; timers stay on their file

            svc.startSync(15);
            timerSyncStarted = true;
        }
    }

    /** Start sharing forage finds with villagers. Same locking as timers, for the same reason. */
    private void startForageSync() {
        if (forageSyncStarted || databaseManager == null || !databaseManager.isReady()) {
            return;
        }
        synchronized (dbLock) {
            if (forageSyncStarted || databaseManager == null || !databaseManager.isReady()) {
                return;
            }
            nurgling.db.service.ForageSyncService svc = databaseManager.getForageSyncService();
            if (svc == null) return;   // optional migration not run yet; finds stay on their file

            svc.startSync(15);
            forageSyncStarted = true;
        }
    }

    private void stopForageSync() {
        if (databaseManager != null && databaseManager.getForageSyncService() != null) {
            databaseManager.getForageSyncService().stopSync();
        }
        forageSyncStarted = false;
    }

    private void stopTimerSync() {
        if (databaseManager != null && databaseManager.getTimerSyncService() != null) {
            databaseManager.getTimerSyncService().stopSync();
        }
        timerSyncStarted = false;
    }

    private void stopFishSync() {
        if (databaseManager != null && databaseManager.getFishLocationService() != null) {
            databaseManager.getFishLocationService().stopSync();
        }
        fishSyncStarted = false;
    }

    /**
     * Start Base planner DB sync. Pushes the current in-memory tree to DB
     * once (so existing local content survives the toggle), then lets the
     * service's scheduler take over.
     */
    private void startPlanningSync() {
        if (planningSyncStarted || databaseManager == null || !databaseManager.isReady()) {
            return;
        }
        nurgling.db.service.PlanningService svc = databaseManager.getPlanningService();
        if (svc == null) return;

        // One-shot push of whatever the manager has in memory so the toggle
        // doesn't appear to drop user content. The subsequent bulk-load from
        // sync will merge in anything other clients added.
        try {
            if (planningLayer != null) planningLayer.exportTreeToDatabase();
        } catch (Exception e) {
            System.err.println("Planning sync: initial export failed: " + e.getMessage());
        }

        // Adapter callback that resolves the current session's PlanningLayerManager
        // dynamically on each invocation. NUI lifecycle (login screen + game)
        // creates more than one NCore over the app's life, and `this.planningLayer`
        // captured at startSync time can become stale. Resolving each time via
        // NUtils.getUI() (which honors ThreadLocalUI bound by syncTick) sends the
        // event to whichever NCore the current session actually uses. Same pattern
        // as AreaService's onAreasUpdated.
        svc.startSync(4, new nurgling.db.service.PlanningService.PlanningSyncCallback() {
            private nurgling.planning.PlanningLayerManager current() {
                try {
                    NUI ui = NUtils.getUI();
                    if (ui != null && ui.core != null) {
                        return ui.core.planningLayer;
                    }
                } catch (Exception ignore) {}
                return null;
            }
            @Override
            public void onFullSync(nurgling.db.service.PlanningService.TreeSnapshot snap) {
                nurgling.planning.PlanningLayerManager mgr = current();
                if (mgr != null) mgr.onFullSync(snap);
            }
            @Override
            public void onSyncDelta(nurgling.db.service.PlanningService.SyncDelta delta) {
                nurgling.planning.PlanningLayerManager mgr = current();
                if (mgr != null) mgr.onSyncDelta(delta);
            }
        });
        planningSyncStarted = true;
        System.out.println("Planning sync started");
    }

    /**
     * Stop Base planner DB sync.
     */
    private void stopPlanningSync() {
        if (databaseManager != null && databaseManager.getPlanningService() != null) {
            databaseManager.getPlanningService().stopSync();
        }
        planningSyncStarted = false;
    }

    /**
     * Start the shared To-Do list sync. Each session's TodoStore does the work; the service only
     * drives it, so one loop serves every session.
     */
    private void startTodoSync() {
        if (todoSyncStarted || databaseManager == null || !databaseManager.isReady()
            || databaseManager.getTodoService() == null) {
            return;
        }
        databaseManager.getTodoService().startSync(4);
        todoSyncStarted = true;
    }

    private void stopTodoSync() {
        if (databaseManager != null && databaseManager.getTodoService() != null) {
            databaseManager.getTodoService().stopSync();
        }
        todoSyncStarted = false;
    }

}
