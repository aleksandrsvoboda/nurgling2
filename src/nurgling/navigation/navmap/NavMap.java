package nurgling.navigation.navmap;

import nurgling.NConfig;
import nurgling.NGameUI;

/**
 * One session's handle on the new navigation map: the world's shared {@link NavMapStore}, plus this session's
 * recorder and door tracker. Used by {@code ChunkNavManager} when "Navigation map: new" is chosen, and for shadow
 * recording while the classic map is still the one planned on.
 */
public final class NavMap {
    public final NavMapStore store;
    private final NavMapPortals portals;
    private final NavMapRecorder recorder;
    private boolean closed;

    private NavMap(NavMapStore store) {
        this.store = store;
        this.portals = new NavMapPortals(store);
        this.recorder = new NavMapRecorder(store, portals);
    }

    public static NavMap open(String genus) {
        return new NavMap(NavMapStore.acquire(genus));
    }

    public NavMapGraph graph() {
        return store.graph;
    }

    /** "Pause map learning" in the Navigation settings. */
    public static boolean paused() {
        return Boolean.TRUE.equals(NConfig.get(NConfig.Key.navMapPause));
    }

    /** From the map view's tick (the UI thread): track doors and record what is in view every 2 s. */
    public void uiTick(NGameUI gui) {
        if (closed || paused())
            return;
        portals.uiTick(gui);
        recorder.uiTick(gui);
    }

    /** Before a plan and after a walk, on the calling thread. */
    public void recordNow(NGameUI gui) {
        if (closed || paused())
            return;
        recorder.recordNow(gui);
    }

    /** A plan or a recording pass: chunks read from now on count as recently used. */
    public void touch() {
        store.epoch++;
    }

    /** A right-click on a gob was just sent (any thread): if it is a portal, remember it before any teleport. */
    public void noteClick(NGameUI gui, long gobId) {
        if (!closed && !paused())
            portals.noteClick(gui, gobId);
    }

    public void portalFailed(long fromGrid, long toGrid) {
        if (!closed)
            portals.failed(fromGrid, toGrid);
    }

    public void close() {
        if (closed)
            return;
        closed = true;
        NavMapStore.release(store);
    }
}
