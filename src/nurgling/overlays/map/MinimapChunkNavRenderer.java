package nurgling.overlays.map;

import haven.*;
import nurgling.NConfig;
import nurgling.NMapView;
import nurgling.navigation.NavChunk;
import nurgling.navigation.NavGraph;
import nurgling.navigation.ChunkNavManager;
import nurgling.widgets.NMiniMap;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.util.HashMap;
import java.util.Map;

/**
 * Renders ChunkNav exploration overlay on the minimap: nothing over explored ground, a hatched fog over the
 * sections (5x5 per chunk) that still have unseen tiles, and a faint outline where the recorded area ends.
 * Simple approach: iterate MCache grids directly, use p2c() for screen positions.
 */
public class MinimapChunkNavRenderer {

    // Section configuration - must match NavChunk
    private static final int TOTAL_SECTIONS = nurgling.navigation.ChunkNavData.TOTAL_SECTIONS; // 25
    private static final int SECTIONS_PER_SIDE = nurgling.navigation.ChunkNavData.SECTIONS_PER_SIDE; // 5
    // For rendering: overlay image is 100x100 pixels (MCache.cmaps), so section size = 100/5 = 20
    // Note: NavChunk uses 200x200 cells internally, but overlay renders at tile resolution
    private static final int RENDER_PIXELS_PER_SECTION = MCache.cmaps.x / SECTIONS_PER_SIDE; // 100/5 = 20

    // Unseen sections: a dark wash with light diagonal hatching; the recorded area's edge: a faint accent line
    private static final Color FOG = new Color(12, 18, 20, 80);
    private static final Color HATCH = new Color(205, 214, 214, 120);
    private static final Color EDGE = new Color(233, 156, 84, 150);
    private static final int HATCH_EVERY = 5;

    // Cache for overlay textures (keyed by grid ID)
    private static final Map<Long, OverlayCache> textureCache = new HashMap<>();

    private static class OverlayCache {
        Tex texture;
        boolean[] sectionStates;
        int edges;
    }

    /**
     * Main rendering method called from NMiniMap.drawparts()
     */
    public static void renderChunkNav(NMiniMap map, GOut g) {
        // Check if feature is enabled
        Object val = NConfig.get(NConfig.Key.chunkNavOverlay);
        if (!(val instanceof Boolean) || !(Boolean) val) {
            return;
        }

        if (map.ui == null || map.ui.gui == null || map.ui.gui.map == null) {
            return;
        }

        if (!(map.ui.gui.map instanceof NMapView)) {
            return;
        }

        NMapView mapView = (NMapView) map.ui.gui.map;
        ChunkNavManager chunkNav = mapView.getChunkNavManager();

        if (chunkNav == null || !chunkNav.isInitialized()) {
            return;
        }

        NavGraph graph = chunkNav.getGraph();
        if (graph == null) {
            return;
        }

        if (map.dloc == null || map.sessloc == null) {
            return;
        }

        // Only render in player's segment
        if (map.curloc != null && map.sessloc.seg.id != map.curloc.seg.id) {
            return;
        }

        MCache mcache = null;
        try {
            mcache = map.ui.sess.glob.map;
        } catch (Exception e) {
            return;
        }
        if (mcache == null) return;

        // Get current segment ID for filtering
        long currentSegmentId = map.dloc.seg.id;

        try {
            // Iterate MCache grids directly
            synchronized (mcache.grids) {
                for (MCache.Grid grid : mcache.grids.values()) {
                    if (grid == null || grid.ul == null) {
                        continue;
                    }

                    // Filter grids by segment to prevent rendering on wrong position
                    // Near segment boundaries, mcache can contain grids from different segments.
                    // Using p2c() with grids from other segments produces incorrect screen positions
                    // because sessloc.tc offset is computed for one segment only.
                    MapFile.GridInfo gridInfo = null;
                    if (map.file.lock.readLock().tryLock()) {
                        try {
                            gridInfo = map.file.gridinfo.get(grid.id);
                        } finally {
                            map.file.lock.readLock().unlock();
                        }
                    }

                    // Skip grids without segment info or from different segments
                    if (gridInfo == null || gridInfo.seg != currentSegmentId) {
                        continue;
                    }

                    // Look up ChunkNav data by grid ID
                    NavChunk chunk = graph.getChunk(grid.id);

                    // Get section states
                    boolean[] sectionStates = new boolean[TOTAL_SECTIONS];
                    boolean hasData = (chunk != null);
                    if (hasData) {
                        for (int i = 0; i < TOTAL_SECTIONS; i++) {
                            sectionStates[i] = chunk.isSectionFullyObserved(i);
                        }
                    }

                    // Skip grids with no ChunkNav data
                    if (!hasData) {
                        continue;
                    }

                    // Sides where the neighbouring grid has no ChunkNav data: the edge of the recorded area
                    int edges = 0;
                    int[][] sides = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
                    for (int i = 0; i < 4; i++) {
                        MCache.Grid nb = mcache.grids.get(grid.gc.add(sides[i][0], sides[i][1]));
                        if (nb == null || graph.getChunk(nb.id) == null) edges |= 1 << i;
                    }

                    // Get overlay texture
                    Tex overlayTex = getOverlayTexture(grid.id, sectionStates, edges);
                    if (overlayTex == null) {
                        continue;
                    }

                    // Convert grid corners to screen positions using p2c()
                    // grid.ul is upper-left tile, grid covers cmaps tiles
                    Coord2d worldUL = new Coord2d(grid.ul).mul(MCache.tilesz);
                    Coord2d worldBR = new Coord2d(grid.ul.add(MCache.cmaps)).mul(MCache.tilesz);

                    Coord screenUL = map.p2c(worldUL);
                    Coord screenBR = map.p2c(worldBR);

                    if (screenUL == null || screenBR == null) {
                        continue;
                    }

                    Coord imgsz = screenBR.sub(screenUL);

                    // Draw the overlay
                    g.image(overlayTex, screenUL, imgsz);
                }
            }
        } catch (Exception e) {
            // Silently handle errors
        }
    }

    /**
     * Get or create overlay texture for a grid.
     */
    private static Tex getOverlayTexture(long gridId, boolean[] sectionStates, int edges) {
        OverlayCache cache = textureCache.get(gridId);

        // Check if cache is valid
        if (cache != null && cache.edges == edges && statesMatch(cache.sectionStates, sectionStates)) {
            return cache.texture;
        }

        // Generate new overlay
        BufferedImage overlayBuf = renderSectionOverlay(sectionStates, edges);
        Tex overlayTex = new TexI(overlayBuf);

        // Update cache
        if (cache != null && cache.texture != null) cache.texture.dispose();
        cache = new OverlayCache();
        cache.texture = overlayTex;
        cache.sectionStates = sectionStates.clone();
        cache.edges = edges;
        textureCache.put(gridId, cache);

        return overlayTex;
    }

    private static boolean statesMatch(boolean[] a, boolean[] b) {
        if (a == null || b == null) return a == b;
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    /**
     * Render the section overlay image (5x5 grid = 25 sections): fog over unseen sections, an edge line on the
     * sides in {@code edges} (bit 0 north, 1 east, 2 south, 3 west).
     */
    private static BufferedImage renderSectionOverlay(boolean[] sectionStates, int edges) {
        WritableRaster buf = PUtils.imgraster(MCache.cmaps);

        int width = MCache.cmaps.x;  // 100
        int height = MCache.cmaps.y; // 100

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                // Determine which section this pixel is in (5x5 grid)
                // Use RENDER_PIXELS_PER_SECTION (20) not CELLS_PER_SECTION (40)
                // because overlay image is 100x100 pixels, not 200x200 cells
                int sx = x / RENDER_PIXELS_PER_SECTION;  // 0-4
                int sy = y / RENDER_PIXELS_PER_SECTION;  // 0-4
                int section = sy * SECTIONS_PER_SIDE + sx;  // 0-24

                boolean edge = ((edges & 1) != 0 && y == 0) || ((edges & 2) != 0 && x == width - 1)
                        || ((edges & 4) != 0 && y == height - 1) || ((edges & 8) != 0 && x == 0);
                Color col;
                if (edge) col = EDGE;
                else if (sectionStates[section]) continue;
                else col = ((x + y) % HATCH_EVERY == 0) ? HATCH : FOG;

                buf.setSample(x, y, 0, col.getRed());
                buf.setSample(x, y, 1, col.getGreen());
                buf.setSample(x, y, 2, col.getBlue());
                buf.setSample(x, y, 3, col.getAlpha());
            }
        }

        return PUtils.rasterimg(buf);
    }

    /**
     * Clear texture cache. Call when switching genus.
     */
    public static void clearCache() {
        textureCache.clear();
    }
}
