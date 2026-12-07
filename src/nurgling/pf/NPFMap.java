package nurgling.pf;

import haven.*;
import haven.Window;
import nurgling.*;
import nurgling.tasks.GateDetector;

import java.awt.*;
import java.util.*;


public class NPFMap
{
    public boolean waterMode = false;
    public boolean gatesAlwaysClosed = false;
    // Opt-in (PathFinder.blockCliffBuffer): >= 0 blocks every cell within this many tiles of a cliff (Ridges.brokenp); -1 leaves cliffs walkable.
    public int cliffBuffer = -1;
    public Cell[][] cells;

    // Upper bound (world units) on the constructor's fallback-grid growth - see its use below.
    private static final double MAX_FALLBACK_RADIUS = 3000.0;

    public boolean lastMul = false;
    // 1 hitbox
    // 0 have path
    // 2 unpathable tiles
    // 4 pf been here
    // 7 approach point (marked blue)
    // 8 pf line
    // 9 pf turn
    public Coord begin;
    Coord end;
    int dsize;
    public int size;
    long currentTransport = -1;
    public boolean bad = false;
    // build() the fast way (buildFast: the same cells, each ground tile looked up once). Set by PathFinder's fast mode.
    public boolean fastBuild = false;
    // What the last build() spent on objects and on the ground.
    public long gobNs, tileNs;

    public CellsArray addGob(Gob gob) {
        CellsArray ca;

        if (gob.ngob != null && gob.ngob.hitBox != null && (ca = getCa(gob)) != null && NUtils.player() != null && gob.id != NUtils.player().id && gob.getattr(Following.class) == null) {
            CellsArray old = new CellsArray(ca.x_len, ca.y_len);
            old.begin = ca.begin;
            old.end = ca.end;
            if (ca.end.x >= begin.x && ca.begin.x <= end.x &&
                    ca.end.y >= begin.y && ca.begin.y <= end.y) {
                for (int i = 0; i < ca.x_len; i++)
                    for (int j = 0; j < ca.y_len; j++) {
                        int ii = i + ca.begin.x - begin.x;
                        int jj = j + ca.begin.y - begin.y;
                        if (ii > 0 && (ii + 1) < size && jj > 0 && (jj + 1) < size) {
                            old.cells[i][j] = cells[ii][jj].val;

                            if (ca.cells[i][j] != 0) {
                                if (cells[ii][jj].val != 1)
                                    cells[ii][jj].val = ca.cells[i][j];
                                cells[ii][jj].content.add(gob.id);
                            }
                        }
                    }
            }
            return old;
        }
        return null;
    }

    public void setCellArray(CellsArray ca) {
        if (ca.end.x >= begin.x && ca.begin.x <= end.x &&
                ca.end.y >= begin.y && ca.begin.y <= end.y) {
            for (int i = 0; i < ca.x_len; i++)
                for (int j = 0; j < ca.y_len; j++) {
                    int ii = i + ca.begin.x - begin.x;
                    int jj = j + ca.begin.y - begin.y;
                    if (ii > 0 && (ii + 1) < size && jj > 0 && (jj + 1) < size) {
                        cells[ii][jj].val = ca.cells[i][j];
                        //TODO placeable vs passable
                        cells[ii][jj].fullVal.force((ca.cells[i][j] == 0) ? CellType.Placeable : CellType.Blocked);
                    }
                }
        }
    }

    public enum  CellType {
        Land((byte) 0, (byte) -1, -1),
        Bog((byte) 1, (byte) -1, -1),
        Shallow((byte) 2, (byte) -1, -1),
        ShallowOcean((byte) 3, (byte) -1, -1),
        Deep((byte) 4, (byte) -1, -1),
        DeepOcean((byte) 5, (byte) -1, -1),
        OpenSea((byte) 6, (byte) -1, -1),

        Placeable((byte) -1, (byte) 0, -1),
        Passable((byte) -1, (byte) 1, -1),
        Blocked((byte) -1, (byte) 2, -1),
        Forbidden((byte) -1, (byte) 3, -1),

        PavedFloor((byte) -1, (byte) -1, 1),
        GrassFloor((byte) -1, (byte) -1, 0.8),
        ForestFloor((byte) -1, (byte) -1, 0.6),
        SubmergedWalk((byte) -1, (byte) -1, 0.2),

        Default((byte) 0, (byte) 0, 1);

        CellType(byte land, byte obstruct, double moveSpeed) {
            landType = land;
            obstructionState = obstruct;
            speedK = moveSpeed;
        }

        void cumulate(CellType other) {
            if (other.landType != -1)
                if (landType < other.landType)
                    landType = other.landType;
            if (other.obstructionState != -1)
                if (obstructionState < other.obstructionState)
                    obstructionState = other.obstructionState;
            if (other.speedK != -1)
                if (speedK > other.speedK)
                    speedK = other.speedK;
        }
        void force(CellType other) {
            if (other.landType != -1)
                landType = other.landType;
            if (other.obstructionState != -1)
                obstructionState = other.obstructionState;
            if (other.speedK != -1)
                speedK = other.speedK;
        }

        private byte landType;
        //0 walkable
        //1 bog
        //2 shallow
        //3 shallow ocean
        //4 deep
        //5 deep ocean
        //6 open sea

        private byte obstructionState;
        //0 passable & placeable
        //1 non-placeable
        //2 blocked by hit-box
        //3 blocked by immovable object

        private double speedK;
        public short pfColour = -1;
        //0 traversable
        //1

        public boolean isPfVisited() {
            return pfVisited;
        }

        public void visitedByPf() {
            this.pfVisited = true;
        }


        private boolean pfVisited = false;

        public boolean isPlace_able() {
            return ((landType == 0) && (obstructionState < 1));
        }

        public boolean isWalk_able() {
            return ((landType <= 3) && (obstructionState < 2));
        }

        public boolean isSwim_able() {
            return ((landType >= 1) && (landType <= 6) && (obstructionState < 2));
        }

        public boolean isSail_able() {
            return ((landType >= 2) && (landType <= 6) && (obstructionState < 2));
        }

        public boolean isBlockedByMajorObject() {
            return (obstructionState == 2);
        }

        public boolean isBlockedByHitbox() {
            return (obstructionState == 3);
        }

        public boolean isBlocked() {
            return (obstructionState == 3) || (obstructionState == 2);
        }

        public double getMoveSpeed() {
            return speedK;
        }
    }

    public static class Cell
    {
        public Cell(Coord pos)
        {
            this.pos = pos;
        }

        public Coord pos;

        public short val;
        public CellType fullVal = CellType.Default;

        public ArrayList<Long> content = new ArrayList<>();
    }



    public NPFMap(Coord2d src, Coord2d tgt, int mul) {
        Coord2d a = new Coord2d(Math.min(src.x, tgt.x), Math.min(src.y, tgt.y));
        Coord2d b = new Coord2d(Math.max(src.x, tgt.x), Math.max(src.y, tgt.y));
        Coord center = Utils.toPfGrid((a.add(b)).div(2));
        dsize = Math.max(8,((int) Math.ceil(b.dist(a) / MCache.tilehsz.x)) * mul);
        size = 2 * dsize + 1;

        cells = new Cell[size][size];
        begin = center.sub(dsize, dsize);
        end = center.add(dsize, dsize);
        if(!Utils.inVisibleArea(Utils.pfGridToWorld(begin)) || !Utils.inVisibleArea(Utils.pfGridToWorld(end)))
        {
            Gob player = NUtils.player();
            if(player!=null) {
                Coord2d cc = player.rc;
                Coord2d cmap = new Coord2d(MCache.cmaps);
                Coord2d fixator = cc.floor(cmap).mul(cmap).add(cmap.div(2));
                // Grow past the fixed 450 fallback radius when src/tgt is farther, so a legitimately
                // long target isn't left outside the grid entirely - but capped, since size scales
                // with radius and an uncapped grow for a genuinely distant target (e.g. a milestone
                // splice) could allocate a huge Cell[][] and stall or OOM instead of just failing to path.
                double radius = Math.min(MAX_FALLBACK_RADIUS, Math.max(450, Math.max(cc.dist(a), cc.dist(b)) + 50));
                Coord2d ul = fixator.add(radius,radius);
                Coord2d br = fixator.sub(radius,radius);
                end = Utils.toPfGrid(ul);
                begin = Utils.toPfGrid(br);
                size = end.x-begin.x;
                cells = new Cell[size][size];
                lastMul = true;
            }
        }
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                cells[i][j] = new Cell(begin.add(i, j));
                if (i == 0 || j == 0 || i == size - 1 || j == size - 1)
                    cells[i][j].val = 2;
            }
        }

    }

    public NPFMap(Coord2d src, Coord2d dst, int mul, boolean waterMode)throws InterruptedException
    {
        this(src,dst,mul);
        this.waterMode = waterMode;
    }

    public Coord getBegin()
    {
        return begin;
    }

    public Coord getEnd()
    {
        return end;
    }

    public Cell[][] getCells()
    {
        return cells;
    }

    public int getSize()
    {
        return size;
    }

    public void build()
    {
        if (fastBuild) {
            buildFast();
            return;
        }
        long t0 = System.nanoTime();
        if(NUtils.playerID()!=-1) {
            Following fl = NUtils.player().getattr(Following.class);
            if(fl!= null)
            {
                currentTransport = fl.tgt;
            }
        }
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {

            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if(gob.id!=currentTransport)
                    addGob(gob);
            }
        }
        long t1 = System.nanoTime();
        gobNs = t1 - t0;
        for (int i = 0; i < size; i += 1)
        {
            for (int j = 0; j < size; j += 1)
            {

                if (cells[i][j].val == 0)
                {
                    ArrayList<Coord> cand = new ArrayList<>();
                    cand.add((Utils.pfGridToWorld(cells[i][j].pos).add(new Coord2d(-MCache.tileqsz.x,MCache.tileqsz.y))).div(MCache.tilesz).floor());
                    cand.add((Utils.pfGridToWorld(cells[i][j].pos).add(new Coord2d(MCache.tileqsz.x,-MCache.tileqsz.y))).div(MCache.tilesz).floor());
                    cand.add((Utils.pfGridToWorld(cells[i][j].pos).add(new Coord2d(-MCache.tileqsz.x,-MCache.tileqsz.y))).div(MCache.tilesz).floor());
                    cand.add((Utils.pfGridToWorld(cells[i][j].pos).add(new Coord2d(MCache.tileqsz.x,MCache.tileqsz.y))).div(MCache.tilesz).floor());

                    if (!waterMode) {
                        for (Coord c : cand) {
                            // gettile() throws Loading for a not-yet-streamed-in tile - treat as "unknown", not blocked, rather than crashing the thread.
                            String name;
                            try {
                                name = NUtils.getGameUI().ui.sess.glob.map.tilesetname(NUtils.getGameUI().ui.sess.glob.map.gettile(c));
                            } catch (Loading l) {
                                continue;
                            }
                            if (name != null && (name.startsWith("gfx/tiles/cave") || name.startsWith("gfx/tiles/rocks") || name.equals("gfx/tiles/deep") || name.equals("gfx/tiles/odeep") || name.startsWith("gfx/tiles/nil"))) {
                                cells[i][j].val = 2;
                            }
                        }
                    } else {
                        // Only ONE of the 4 sampled corners needs to be water - blocking on any bad corner would make narrow channels/shorelines unpathable.
                        boolean anyWater = false;
                        boolean anyResolved = false;
                        for (Coord c : cand) {
                            String name;
                            try {
                                name = NUtils.getGameUI().ui.sess.glob.map.tilesetname(NUtils.getGameUI().ui.sess.glob.map.gettile(c));
                            } catch (Loading l) {
                                continue;
                            }
                            anyResolved = true;
                            if (isValidWaterTileName(name)) {
                                anyWater = true;
                                break;
                            }
                        }
                        // Only block once at least one corner actually resolved and none were
                        // water - if every corner is still Loading, that's unknown, not land,
                        // matching the non-water-mode branch's treatment of an unresolved tile above.
                        if (anyResolved && !anyWater) {
                            cells[i][j].val = 2;
                        }
                    }
                }
            }
        }
        if (cliffBuffer >= 0 && !waterMode)
            blockCliffs();
        tileNs = System.nanoTime() - t1;
    }

    // Ground classes, per tile and per tileset id, while buildFast runs.
    private static final byte T_UNSEEN = 0, T_OPEN = 1, T_BLOCKS = 2, T_UNKNOWN = 3;

    /**
     * build() with the same result, faster: objects as build() puts them, then the ground. build() looks up four
     * tiles for every free cell (each tile about sixteen times, with a string test each time, and a Loading thrown
     * each time for a tile not loaded); here each tile is looked up once and each tileset's name tested once.
     * Water mode keeps build()'s rule: blocked only once a corner resolved and none was water.
     */
    private void buildFast()
    {
        long t0 = System.nanoTime();
        if(NUtils.playerID()!=-1) {
            Following fl = NUtils.player().getattr(Following.class);
            if(fl!= null)
            {
                currentTransport = fl.tgt;
            }
        }
        Gob player = NUtils.player();
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if(gob.id!=currentTransport)
                    addGobFast(gob, player);
            }
        }
        long t1 = System.nanoTime();
        gobNs = t1 - t0;

        MCache map = NUtils.getGameUI().ui.sess.glob.map;
        double hs = MCache.tilehsz.x, qs = MCache.tileqsz.x, ts = MCache.tilesz.x;
        int tx0 = (int) Math.floor((begin.x * hs - qs) / ts), ty0 = (int) Math.floor((begin.y * hs - qs) / ts);
        int tx1 = (int) Math.floor(((begin.x + size - 1) * hs + qs) / ts), ty1 = (int) Math.floor(((begin.y + size - 1) * hs + qs) / ts);
        int tw = tx1 - tx0 + 1, th = ty1 - ty0 + 1;
        byte[] tiles = new byte[tw * th];
        byte[] byId = new byte[256];
        for (int i = 0; i < size; i++)
        {
            Cell[] row = cells[i];
            for (int j = 0; j < size; j++)
            {
                Cell cell = row[j];
                if (cell.val != 0)
                    continue;
                double wx = cell.pos.x * hs, wy = cell.pos.y * hs;
                int ax = (int) Math.floor((wx - qs) / ts) - tx0, bx = (int) Math.floor((wx + qs) / ts) - tx0;
                int ay = (int) Math.floor((wy - qs) / ts) - ty0, by = (int) Math.floor((wy + qs) / ts) - ty0;
                byte c1 = tileClass(map, tiles, tw, tx0, ty0, ax, ay, byId);
                byte c2 = tileClass(map, tiles, tw, tx0, ty0, bx, ay, byId);
                byte c3 = tileClass(map, tiles, tw, tx0, ty0, ax, by, byId);
                byte c4 = tileClass(map, tiles, tw, tx0, ty0, bx, by, byId);
                if (!waterMode) {
                    if (c1 == T_BLOCKS || c2 == T_BLOCKS || c3 == T_BLOCKS || c4 == T_BLOCKS)
                        cell.val = 2;
                } else {
                    // T_OPEN = a resolved water tile, T_BLOCKS = a resolved tile that isn't water
                    boolean anyWater = c1 == T_OPEN || c2 == T_OPEN || c3 == T_OPEN || c4 == T_OPEN;
                    boolean anyResolved = anyWater || c1 == T_BLOCKS || c2 == T_BLOCKS || c3 == T_BLOCKS || c4 == T_BLOCKS;
                    if (anyResolved && !anyWater)
                        cell.val = 2;
                }
            }
        }
        if (cliffBuffer >= 0 && !waterMode)
            blockCliffs();
        tileNs = System.nanoTime() - t1;
    }

    /** addGob for buildFast: the same cells marked, without the copy of the covered cells addGob returns (build drops it). */
    private void addGobFast(Gob gob, Gob player)
    {
        CellsArray ca;
        if (gob.ngob != null && gob.ngob.hitBox != null && (ca = getCa(gob)) != null && player != null && gob.id != player.id && gob.getattr(Following.class) == null) {
            if (ca.end.x >= begin.x && ca.begin.x <= end.x &&
                    ca.end.y >= begin.y && ca.begin.y <= end.y) {
                for (int i = 0; i < ca.x_len; i++) {
                    int ii = i + ca.begin.x - begin.x;
                    if (!(ii > 0 && (ii + 1) < size))
                        continue;
                    short[] col = ca.cells[i];
                    Cell[] row = cells[ii];
                    for (int j = 0; j < ca.y_len; j++) {
                        int jj = j + ca.begin.y - begin.y;
                        if (jj > 0 && (jj + 1) < size && col[j] != 0) {
                            Cell c = row[jj];
                            if (c.val != 1)
                                c.val = col[j];
                            c.content.add(gob.id);
                        }
                    }
                }
            }
        }
    }

    /** One ground tile's class for buildFast, looked up the first time it is asked for. */
    private byte tileClass(MCache map, byte[] tiles, int tw, int tx0, int ty0, int x, int y, byte[] byId)
    {
        int k = x + y * tw;
        byte c = tiles[k];
        if (c != T_UNSEEN)
            return c;
        int id;
        try {
            id = map.gettile(tx0 + x, ty0 + y);
        } catch (Loading l) {
            return tiles[k] = T_UNKNOWN;
        }
        if (id >= 0 && id < byId.length && byId[id] != T_UNSEEN)
            return tiles[k] = byId[id];
        String name = map.tilesetname(id);
        if (!waterMode)
            c = (name != null && (name.startsWith("gfx/tiles/cave") || name.startsWith("gfx/tiles/rocks") || name.equals("gfx/tiles/deep") || name.equals("gfx/tiles/odeep") || name.startsWith("gfx/tiles/nil"))) ? T_BLOCKS : T_OPEN;
        else
            c = isValidWaterTileName(name) ? T_OPEN : T_BLOCKS;
        // a tileset still loading has no name yet: decided for this tile only, asked again for the next
        if (name != null && id >= 0 && id < byId.length)
            byId[id] = c;
        return tiles[k] = c;
    }

    /** Marks every free cell whose sampled tiles lie within cliffBuffer tiles of a cliff unpathable; an unloaded tile is unknown, not a cliff. */
    private void blockCliffs()
    {
        MCache map = NUtils.getGameUI().ui.sess.glob.map;
        int pad = cliffBuffer + 1;
        Coord tul = Utils.pfGridToWorld(cells[0][0].pos).floor(MCache.tilesz).sub(pad, pad);
        Coord tbr = Utils.pfGridToWorld(cells[size - 1][size - 1].pos).floor(MCache.tilesz).add(pad, pad);
        int w = tbr.x - tul.x + 1, h = tbr.y - tul.y + 1;
        boolean[][] near = new boolean[w][h];
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                if (!isCliff(map, tul.add(x, y)))
                    continue;
                for (int dx = Math.max(0, x - cliffBuffer); dx <= Math.min(w - 1, x + cliffBuffer); dx++)
                    for (int dy = Math.max(0, y - cliffBuffer); dy <= Math.min(h - 1, y + cliffBuffer); dy++)
                        near[dx][dy] = true;
            }
        }
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                if (cells[i][j].val != 0)
                    continue;
                Coord2d c = Utils.pfGridToWorld(cells[i][j].pos);
                for (int k = 0; k < 4; k++) {
                    Coord t = c.add((k & 1) == 0 ? -MCache.tileqsz.x : MCache.tileqsz.x, (k & 2) == 0 ? -MCache.tileqsz.y : MCache.tileqsz.y).floor(MCache.tilesz).sub(tul);
                    if (t.x >= 0 && t.y >= 0 && t.x < w && t.y < h && near[t.x][t.y]) {
                        cells[i][j].val = 2;
                        break;
                    }
                }
            }
        }
    }

    private static boolean isCliff(MCache map, Coord tc)
    {
        try {
            return haven.resutil.Ridges.brokenp(map, tc);
        } catch (Loading l) {
            return false;
        }
    }

    /** Whether tileName is water a coracle can launch/land on or cross - open water plus bog/fen/swamp/marsh; shared with CoracleBot's own check. */
    public static boolean isValidWaterTileName(String tileName) {
        return tileName != null && (
                tileName.startsWith("gfx/tiles/water") || tileName.startsWith("gfx/tiles/owater") ||
                tileName.equals("gfx/tiles/deep") || tileName.equals("gfx/tiles/odeep") ||
                tileName.contains("bog") || tileName.contains("fen") ||
                tileName.contains("swamp") || tileName.contains("marsh"));
    }

    public ArrayList<Coord> checkCA(CellsArray ca) {
        ArrayList<Coord> result = new ArrayList<>();
        if ((ca.begin.x >= begin.x && ca.begin.x <= end.x ||
                ca.end.x >= begin.x && ca.end.x <= end.x) &&
                (ca.begin.y >= begin.y && ca.begin.y <= end.y ||
                        ca.end.y >= begin.y && ca.end.y <= end.y))
        {
            for (int i = 0; i < ca.x_len; i++)
                for (int j = 0; j < ca.y_len; j++)
                {
                    int ii = i + ca.begin.x - begin.x;
                    int jj = j + ca.begin.y - begin.y;
                    if (ii > 0 && ii < size && jj > 0 && jj < size)
                    {
                        if(ca.cells[i][j] != 0 && cells[ii][jj].val !=0)
                        {
                            result.add(new Coord(ii,jj));
                        }
                    }
                }
        }
        return result;
    }

    public static Window wnd = null;
    public static void print(int size, Cell[][] cells)
    {
        if(NUtils.getUI().core.debug && (Boolean) NConfig.get(NConfig.Key.printpfmap))
        {
            Coord csz = new Coord(UI.scale(10), UI.scale(10));
            if(wnd!=null)
                wnd.destroy();
            wnd = NUtils.getUI().root.add(new Window(new Coord(size * UI.scale(10), size * UI.scale(10)), "PFMAP")
            {
                @Override
                public void draw(GOut g)
                {
                    super.draw(g);
                    for (int i = 0; i < size; i++)
                    {
                        for (int j = size - 1; j >= 0; j--)
                        {
                            if (cells[i][j].val == 1) {
                                g.chcolor(Color.RED);
                                g.frect(new Coord(i * UI.scale(10), j * UI.scale(10)).add(deco.contarea().ul), csz);
                                continue;
                            }
                            else if (cells[i][j].val == 0)
                                g.chcolor(Color.GREEN);
                            else if (cells[i][j].val == 4)
                            {
                                g.chcolor(Color.YELLOW);
                                g.frect(new Coord(i * UI.scale(10), j * UI.scale(10)).add(deco.contarea().ul), csz);
                                continue;
                            }
                            else if (cells[i][j].val == 7)
                                g.chcolor(Color.BLUE);
                            else if (cells[i][j].val == 8)
                            {
                                g.chcolor(Color.MAGENTA);
                                g.frect(new Coord(i * UI.scale(10), j * UI.scale(10)).add(deco.contarea().ul), csz);
                                continue;
                            }
                            else if (cells[i][j].val == 9)
                            {
                                g.chcolor(Color.CYAN);
                                g.frect(new Coord(i * UI.scale(10), j * UI.scale(10)).add(deco.contarea().ul), csz);
                                continue;
                            }
                            else
                                g.chcolor(Color.BLACK);
                            g.rect(new Coord(i * UI.scale(10), j * UI.scale(10)).add(deco.contarea().ul), csz);
                        }
                    }
                }

                public void wdgmsg(Widget sender, String msg, Object... args)
                {
                    if ((sender == this) && (msg == "close"))
                    {
                        destroy();
                    }
                    else
                    {
                        super.wdgmsg(sender, msg, args);
                    }
                }

            }, new Coord(UI.scale(100), UI.scale(100)));
            NUtils.getUI().bind(wnd, 7002);
        }
    }

    private CellsArray getCa(Gob gob) {
        if(gatesAlwaysClosed && GateDetector.isGate(gob)) {
            return gob.ngob.getTrueCA();
        } else {
            return gob.ngob.getCA();
        }
    }
}
