package nurgling.sessions;

import haven.*;
import nurgling.NConfig;
import nurgling.NGameUI;
import nurgling.NMapView;
import nurgling.NUI;

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;

/**
 * Holds all state for a single game session.
 * A session can be in either visual mode (rendered on screen) or headless mode (bot only).
 */
public class SessionContext {
    /** Unique identifier for this session */
    public final String sessionId;

    /** The network session - handles server communication */
    public Session session;

    /** The UI instance for this session */
    public NUI ui;

    /** The game UI widget (available after character selection) */
    public NGameUI gameUI;

    /** Per-world configuration */
    public NConfig config;

    /** Character name for display */
    public String characterName;

    /** World identifier (genus) */
    public String genus;

    /** Username for this session */
    public String username;

    /** Whether this session is running in headless mode */
    private volatile boolean headless = false;

    /** The headless tick thread (when headless) */
    private Thread headlessThread;

    /** Whether this session is connected and active */
    private volatile boolean connected = false;

    /** Timestamp of last activity (for status display) */
    private volatile long lastActivityTime = System.currentTimeMillis();

    /** Current bot name if running (for status display) */
    private volatile String currentBotName = null;

    /** Squad orders waiting for this session's own tick; see nurgling.sessions.squad.SquadExecutor. */
    public final java.util.concurrent.ConcurrentLinkedQueue<nurgling.sessions.squad.SquadCommand> squadInbox =
        new java.util.concurrent.ConcurrentLinkedQueue<>();

    /** What this session last published about its character; the viewpoint only reads it. */
    public volatile nurgling.sessions.squad.MemberReport squadReport;

    /** Squad executor state, touched only by this session's tick and squad thread. */
    public final nurgling.sessions.squad.SquadExecutor.State squadState = new nurgling.sessions.squad.SquadExecutor.State();

    /** Dedicated ForkJoinPool for headless tick processing.
     *  Prevents parallel streams in OCache.ctick() from using the common pool,
     *  which would cause cross-session task interference with the UI thread.
     *  Uses 2 threads — headless sessions don't render and need minimal parallelism.
     *
     *  Every worker is bound to this session's UI at creation. Gob ticks reach code that asks for
     *  "the" game UI; without a binding those calls fall back to the active (rendered) session, so
     *  a background session would read and mutate the foreground session's state. Binding at thread
     *  creation rather than per-task is deliberate: OCache.ctick() forks parallel work onto sibling
     *  workers in this same pool, which never see a per-task binding. */
    private final ForkJoinPool headlessTickPool = new ForkJoinPool(2, pool -> new ForkJoinWorkerThread(pool) {
        @Override
        protected void onStart() {
            super.onStart();
            setName("HeadlessTick-" + sessionId);
            ThreadLocalUI.set(ui);
        }
    }, null, false);

    /* Atomic: background logins create sessions on several threads at once. */
    private static final java.util.concurrent.atomic.AtomicInteger sessionCounter = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Create a new session context.
     */
    public SessionContext() {
        this.sessionId = "session-" + sessionCounter.incrementAndGet();
    }

    /**
     * Create a session context with existing session and UI.
     */
    public SessionContext(Session session, NUI ui) {
        this();
        this.session = session;
        this.ui = ui;
        if (session != null && session.user != null) {
            this.username = session.user.name;
        }
        this.connected = true;
    }

    /**
     * Check if this session is in headless mode.
     */
    public boolean isHeadless() {
        return headless;
    }

    /**
     * Check if this session is connected.
     */
    public boolean isConnected() {
        return connected && session != null;
    }

    /**
     * Mark this session as disconnected.
     */
    public void setDisconnected() {
        this.connected = false;
    }

    /**
     * Get the game UI if available.
     */
    public NGameUI getGameUI() {
        if (gameUI != null) {
            return gameUI;
        }
        if (ui != null) {
            return ui.gui;
        }
        return null;
    }

    /**
     * Get display name for this session.
     */
    public String getDisplayName() {
        // First try cached character name
        if (characterName != null && !characterName.isEmpty()) {
            return characterName;
        }
        // Try to get character name from gameUI (dynamic lookup)
        NGameUI gui = getGameUI();
        if (gui != null && gui.chrid != null && !gui.chrid.isEmpty()) {
            this.characterName = gui.chrid; // Cache it
            return characterName;
        }
        // Fall back to username
        if (username != null && !username.isEmpty()) {
            return username;
        }
        return sessionId;
    }

    /**
     * Get the current bot name if any.
     */
    public String getCurrentBotName() {
        return currentBotName;
    }

    /**
     * Set the current bot name.
     */
    public void setCurrentBotName(String botName) {
        this.currentBotName = botName;
        this.lastActivityTime = System.currentTimeMillis();
    }

    /**
     * Check if this session has any bots running.
     * Checks the BotsInterruptWidget's observed threads list.
     */
    public boolean isRunningBot() {
        NGameUI gui = getGameUI();
        if (gui != null && gui.biw != null) {
            return gui.biw.hasRunningBots();
        }
        return false;
    }

    /**
     * Check if this session has a PvP alarm the user should be told about.
     * Includes alarms latched while this session was in the background, so a hostile that walked
     * past a headless character still leaves a visible trace in the session list.
     */
    public boolean hasAlarm() {
        NGameUI gui = getGameUI();
        return gui != null && gui.alarmWdg != null && gui.alarmWdg.hasAlarm();
    }

    /** Whether ready timers are waiting to be announced here until the user switches to this session. */
    public boolean hasTimerAttention() {
        NGameUI gui = getGameUI();
        return gui != null && gui.timerNotifier != null && gui.timerNotifier.needsAttention();
    }

    /** Whether this session's sounds are muted. Alarms still play (see NAlarmManager.sfx). */
    public boolean isMuted() {
        return ui != null && ui.audio.muted();
    }

    public void setMuted(boolean muted) {
        if (ui != null)
            ui.audio.setmuted(muted);
    }

    /**
     * Clear a latched alarm. Called when the user switches to this session - looking at it is
     * the acknowledgement.
     */
    public void acknowledgeAlarm() {
        NGameUI gui = getGameUI();
        if (gui != null && gui.alarmWdg != null) {
            gui.alarmWdg.acknowledgeAlarm();
        }
    }

    /**
     * Check if this session is in combat.
     * Detects combat by checking if Fightview exists, is visible, and has active opponents.
     */
    public boolean isInCombat() {
        NGameUI gui = getGameUI();
        if (gui == null || gui.fv == null) {
            return false;
        }
        // Check if fightview is visible AND has actual opponents
        // lsrel (list of relations) contains the opponents - if empty, not in combat
        return gui.fv.tvisible() && gui.fv.lsrel != null && !gui.fv.lsrel.isEmpty();
    }

    /**
     * Demote this session from visual to headless mode.
     * This stops the session from being rendered and starts a headless tick loop.
     * Note: We don't change ui.env because widgets still hold render tree slot
     * references that would become invalid. We just stop rendering this session.
     */
    public void demoteToHeadless() {
        if (headless) {
            return; // Already headless
        }

        headless = true;
        /* Commander mode keeps a session the camera is next to warm: dropping its meshes now would only rebuild them. */
        if (camTarget == null)
            keepMeshes(false);
        else
            warmedMeshes = true;

        // Clear path line visualization - prevents frozen lines when switching back
        NGameUI gui = getGameUI();
        if (gui != null && gui.map instanceof NMapView) {
            ((NMapView)gui.map).clickDestination = null;
            // Clear path data and detach from render tree to prevent cross-session rendering
            if (gui.map.glob != null && gui.map.glob.oc != null) {
                gui.map.glob.oc.paths.clear();
                gui.map.glob.oc.paths.detachFromRenderTree();
            }
        }

        // If this was the active session, clear it so the next session becomes active
        SessionManager sm = SessionManager.getInstance();
        if (sm.getActiveSession() == this) {
            sm.clearActiveSession();
        }

        // Signal the RemoteUI message loop to detach to background
        // This wakes up getuimsg() and causes NRemoteUI to spawn background thread
        if (session != null) {
            session.injectMessage(new DetachMessage());
        }

        startHeadlessTick();
    }

    /**
     * Commander camera: where the viewpoint wants this (headless) session ready to be shown, or null. The session
     * keeps its ground built around that point in its own tick (CommanderTick), so a switch to it shows at once.
     */
    public volatile nurgling.sessions.commander.Focus camTarget;
    /** Set by the session itself: its ground around {@link #camTarget} is all built. */
    public volatile boolean warmReady;
    /** Set by the render thread (CommanderPrime): its view has been drawn off screen and is ready to show. */
    public volatile boolean primeReady;
    /** Written by the session's own tick only (CommanderTick). */
    public long warmUntil;
    public boolean warmedMeshes;

    /** The thread running this session's background message loop while it is headless, or null. */
    volatile Thread bgLoop;

    /**
     * Wait until the background message loop has let go of the session (it exits on the PromotedMessage that
     * {@link #promoteToVisual} sends), so two threads never read its messages at once.
     */
    public void awaitBackgroundLoop(long ms) throws InterruptedException {
        Thread t = bgLoop;
        if (t != null && t != Thread.currentThread())
            t.join(ms);
        bgLoop = null;
    }

    /**
     * Start a session that was never on screen (a background login) in headless mode. Unlike
     * {@link #demoteToHeadless} there is no on-screen message loop to detach and nothing drawn to
     * clear; the caller runs the background message loop itself.
     */
    public void startHeadless() {
        if (headless) {
            return;
        }
        headless = true;
        keepMeshes(false);
        startHeadlessTick();
    }

    /** Start the headless tick thread for game logic (glob ticks, UI ticks). */
    private void startHeadlessTick() {
        headlessThread = new Thread(() -> {
            try {
                runHeadlessLoop();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "Headless-" + sessionId);
        headlessThread.setDaemon(true);
        headlessThread.start();
    }

    /**
     * Promote this session from headless to visual mode.
     * This stops the headless tick loop and prepares for rendering.
     *
     * @param env The GL environment to use for rendering
     */
    public void promoteToVisual(haven.render.Environment env) {
        if (!headless) {
            return; // Already visual
        }

        // Stop headless thread
        if (headlessThread != null) {
            headlessThread.interrupt();
            try {
                headlessThread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            headlessThread = null;
        }

        headless = false;
        // After the headless thread has stopped, so its last tick can't drop meshes the visible session now needs
        keepMeshes(true);
        NGameUI vgui = getGameUI();
        if (vgui != null) {
            /* What changed in its scene while it was in the background is built in the first frame, not over many. */
            if (vgui.map != null)
                vgui.map.settle();
            /* Commander mode: the character's own widgets are hidden before its first frame, not after. */
            vgui.commanderScreen.enter();
        }

        // Signal background message loop to exit
        if (session != null) {
            session.injectMessage(new PromotedMessage());
        }

        // Set the GL environment for rendering
        if (ui != null && env != null) {
            ui.env = env;
        }

        // Re-attach path visualizer to render tree
        NGameUI gui = getGameUI();
        if (gui != null && gui.map instanceof NMapView) {
            NMapView mapView = (NMapView)gui.map;
            // Only re-attach if not already attached
            if (mapView.glob != null && mapView.glob.oc != null &&
                !mapView.glob.oc.paths.isAttachedToRenderTree()) {
                try {
                    mapView.basic.add(mapView.glob.oc.paths);
                } catch (haven.render.RenderTree.SlotRemoved e) {
                    // Slot was removed during session transition - ignore
                    // The visualizer will be re-attached when map is fully initialized
                }
            }
        }
    }

    /**
     * A session in the background is never drawn, so its map keeps no terrain meshes (MCache.meshes): they were about
     * 250 MB a session, and bots don't read them. The map is the session's, not a game UI's, so this holds across characters.
     */
    private void keepMeshes(boolean on) {
        if (session != null && session.glob != null)
            session.glob.map.meshes(on);
    }

    /**
     * Run the headless tick loop for this session.
     */
    private void runHeadlessLoop() throws InterruptedException {
        final double TICK_RATE = 20.0;
        final double TICK_DURATION = 1.0 / TICK_RATE;
        double lastTick = Utils.rtime();

        // Set thread-local UI for this headless thread so that bot actions
        // can access the correct session's UI via NUtils.getUI()/getGameUI().
        ThreadLocalUI.set(ui);

        try {
            while (!Thread.currentThread().isInterrupted() && headless && isConnected()) {
                double now = Utils.rtime();

                if (ui != null) {
                    synchronized (ui) {
                        // Tick glob separately — rendering-related failures (NPE from null env,
                        // SlotRemoved from stale render tree, ConcurrentModification from parallel
                        // gob iteration) must NOT prevent ui.tick() from running, because NCore
                        // task processing lives there. Without it, bot threads hang on task.wait().
                        try {
                            if (ui.sess != null) {
                                headlessTickPool.submit(() -> {
                                    ui.sess.glob.ctick();
                                }).join();
                                ui.sess.glob.map.sendreqs();
                            }
                        } catch (Exception e) {
                            // Glob tick failed — non-fatal, gob state may be stale this tick
                            reportTickFailure("glob tick", e);
                        }

                        // Tick the UI (processes widget state, bot actions, etc.)
                        // This MUST run even when glob.ctick() fails above, otherwise
                        // NCore never checks tasks and all bot threads hang indefinitely.
                        try {
                            ui.tick();
                            ui.lastevent = now;
                        } catch (Exception e) {
                            // Widget tick failed — non-fatal
                            reportTickFailure("ui tick", e);
                        }
                    }
                }

                lastActivityTime = System.currentTimeMillis();

                // Maintain tick rate
                double targetTime = lastTick + TICK_DURATION;
                double sleepTime = targetTime - Utils.rtime();
                if (sleepTime > 0) {
                    Thread.sleep((long)(sleepTime * 1000));
                }
                lastTick = targetTime;
            }
        } finally {
            // Clean up thread-local UI when the headless loop exits
            ThreadLocalUI.clear();
        }
    }

    /* Headless tick failures are survived, but a widget that throws on every tick stops the rest of
     * the tree (the map view among them) from ticking. Say so once per kind, with where it came from. */
    private final java.util.Set<String> reportedTickFailures = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private void reportTickFailure(String where, Exception e) {
        StackTraceElement[] st = e.getStackTrace();
        String key = where + ":" + e.getClass().getName() + ":" + ((st.length > 0) ? st[0] : "");
        if (reportedTickFailures.size() < 20 && reportedTickFailures.add(key)) {
            System.out.println("[SessionContext] " + getDisplayName() + " (" + sessionId + "): headless " + where + " failed (shown once):");
            e.printStackTrace(System.out);
        }
    }

    /**
     * Close this session and clean up resources.
     */
    public void close() {
        connected = false;

        // Stop headless thread if running
        if (headlessThread != null) {
            headlessThread.interrupt();
            headlessThread = null;
        }

        // Close the network session
        if (session != null) {
            session.close();
        }

        /* Not under synchronized (ui): UI.destroy() first waits for the UI's queued widget commands,
         * and each of those takes the UI lock on the loader thread. Holding the lock here would make
         * that wait endless and freeze the window, which also draws under this lock. UI.destroy()
         * takes the lock itself once the queue is empty. */
        if (ui != null) {
            ui.destroy();
        }
    }

    /**
     * Update character info when game UI becomes available.
     */
    public void updateFromGameUI() {
        NGameUI gui = getGameUI();
        if (gui != null) {
            // Extract character name from charname or chrid
            if (gui.chrid != null) {
                this.characterName = gui.chrid;
            }
            // Get genus for config — each session gets its own independent copy
            if (gui.getGenus() != null && this.config == null) {
                this.genus = gui.getGenus();
                this.config = NConfig.createForSession(this.genus);
            }
        }
    }
}
