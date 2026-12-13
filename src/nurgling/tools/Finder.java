package nurgling.tools;

import haven.*;
import haven.res.gfx.fx.eq.Equed;
import nurgling.*;
import nurgling.areas.*;
import nurgling.pf.*;
import nurgling.tasks.*;

import java.util.*;
import java.util.regex.Pattern;

public class Finder
{
    // -1 - less than, 1 - greater than, 0 - equal, all inversed for descending
    static final Comparator<Coord2d> x_pos_comp = (lhs, rhs) ->
            (lhs.x > rhs.x) ? -1 : ((lhs.x < rhs.x) ? 1 : (lhs.y > rhs.y) ? -1 : (lhs.y < rhs.y) ? 1 : 0);

    static final Comparator<Coord2d> y_pos_comp = (lhs, rhs) ->
            (lhs.y > rhs.y) ? -1 : ((lhs.y < rhs.y) ? 1 : (lhs.x > rhs.x) ? -1 : (lhs.x < rhs.x) ? 1 : 0);

    static final Comparator<Gob> x_comp = byPosition(x_pos_comp);
    static final Comparator<Gob> y_comp = byPosition(y_pos_comp);

    static Comparator<Gob> byPosition(Comparator<Coord2d> positions) {
        return (lhs, rhs) -> positions.compare(lhs.rc, rhs.rc);
    }

    /**
     * Order gobs the way a zone with no configured fill direction has always been
     * ordered: primary key is the axis the cluster is *narrower* on (so the walk
     * runs along its long axis), and both keys descend.
     */
    static void sort(ArrayList<Gob> gobs)
    {
        sort(gobs, PileFillDirection.DEFAULT);
    }

    /**
     * Order gobs for a zone with a fill direction. {@link PileFillDirection#DEFAULT}
     * reproduces the legacy order above byte for byte, so zones the user has not
     * configured keep behaving exactly as before.
     *
     * The direction here has to agree with {@link #getFreePlace}: a zone whose arrow
     * says left-to-right must both create piles from the left and visit its cupboards
     * from the left.
     */
    static void sort(ArrayList<Gob> gobs, PileFillDirection direction)
    {
        if(gobs.isEmpty())
            return;
        ArrayList<Coord2d> positions = new ArrayList<>(gobs.size());
        for(Gob gob: gobs)
            positions.add(gob.rc);
        gobs.sort(byPosition(positionComparator(positions, direction)));
    }

    /**
     * The comparator {@link #sort} will use for a set of positions.
     *
     * For an explicit direction this is {@link #directedComparator}. For
     * {@link PileFillDirection#DEFAULT} it is the legacy rule: primary key is the axis
     * the cluster spans *less* of - so the walk runs along its long axis - and both
     * keys descend.
     */
    public static Comparator<Coord2d> positionComparator(Collection<Coord2d> positions,
                                                  PileFillDirection direction)
    {
        Comparator<Coord2d> directed = directedComparator(direction);
        if(directed != null)
            return directed;
        return legacyPrimaryIsX(positions) ? x_pos_comp : y_pos_comp;
    }

    /** The legacy axis choice: true when the cluster is taller than it is wide. */
    static boolean legacyPrimaryIsX(Collection<Coord2d> positions)
    {
        if(positions.isEmpty())
            return false;
        Coord2d first = positions.iterator().next();
        double minX = first.x, maxX = first.x, minY = first.y, maxY = first.y;
        for(Coord2d pos: positions)
        {
            maxX = Math.max(pos.x, maxX);
            maxY = Math.max(pos.y, maxY);
            minX = Math.min(pos.x, minX);
            minY = Math.min(pos.y, minY);
        }
        return Math.abs(maxY - minY) > Math.abs(maxX - minX);
    }

    /**
     * Comparator for an explicit fill direction, or null for
     * {@link PileFillDirection#DEFAULT} (the caller then applies the legacy rule).
     *
     * Only the outer axis ever flips - the inner axis stays ascending - which mirrors
     * how {@link #placementOffsets} orders its candidates.
     */
    static Comparator<Coord2d> directedComparator(PileFillDirection direction)
    {
        if(direction == null || direction == PileFillDirection.DEFAULT)
            return null;
        final boolean xOuter = (direction == PileFillDirection.LEFT_TO_RIGHT
                || direction == PileFillDirection.RIGHT_TO_LEFT);
        final boolean outerDescending = (direction == PileFillDirection.RIGHT_TO_LEFT
                || direction == PileFillDirection.BOTTOM_TO_TOP);
        return (lhs, rhs) -> {
            int res = Double.compare(xOuter ? lhs.x : lhs.y, xOuter ? rhs.x : rhs.y);
            if(res != 0)
                return outerDescending ? -res : res;
            return Double.compare(xOuter ? lhs.y : lhs.x, xOuter ? rhs.y : rhs.x);
        };
    }

    /**
     * The fill direction carried by a bounds object, or DEFAULT for bounds that did
     * not come from a saved zone (ad-hoc drag selections, tile rectangles, ...).
     */
    public static PileFillDirection directionOf(Pair<Coord2d,Coord2d> bounds)
    {
        return (bounds instanceof NArea.DirectedAreaBounds)
                ? ((NArea.DirectedAreaBounds) bounds).direction()
                : PileFillDirection.DEFAULT;
    }

    public static ArrayList<Gob> findGobs(NArea area, NAlias name) throws InterruptedException
    {
        Pair<Coord2d,Coord2d> space = area.getRCArea();
        return findGobs(space,name);
    }

    /** The gobs in the area whose resource name passes the test; never the player. */
    public static ArrayList<Gob> findGobsByName(NArea area, java.util.function.Predicate<String> resName) throws InterruptedException
    {
        return findGobsByName(area.getRCArea(), resName);
    }

    /**
     * The gobs in the space whose resource name passes the test; never the player. Names are resolved
     * outside the object-cache lock, waiting for each as {@link NParser#isIt(Gob, NAlias)} does.
     */
    public static ArrayList<Gob> findGobsByName(Pair<Coord2d,Coord2d> space, java.util.function.Predicate<String> resName) throws InterruptedException
    {
        ArrayList<Gob> inside = new ArrayList<>();
        if (space == null)
            return inside;
        long plid = NUtils.playerID();
        synchronized ( NUtils.getGameUI().ui.sess.glob.oc ) {
            for ( Gob gob : NUtils.getGameUI().ui.sess.glob.oc ) {
                if (!(gob instanceof OCache.Virtual) && gob.id != plid
                        && gob.rc.x >= space.a.x && gob.rc.y >= space.a.y && gob.rc.x <= space.b.x && gob.rc.y <= space.b.y)
                    inside.add(gob);
            }
        }
        ArrayList<Gob> result = new ArrayList<>();
        for (Gob gob : inside) {
            NUtils.getUI().core.addTask(new nurgling.tasks.GetGobName(gob));
            if (resName.test(gob.ngob.name))
                result.add(gob);
        }
        sort(result, directionOf(space));
        return result;
    }

    public static ArrayList<Gob> findGobs(Pair<Coord2d,Coord2d> space, NAlias name) throws InterruptedException
    {
        ArrayList<Gob> result = new ArrayList<> ();
        synchronized ( NUtils.getGameUI().ui.sess.glob.oc ) {
            for ( Gob gob : NUtils.getGameUI().ui.sess.glob.oc ) {
                if (!(gob instanceof OCache.Virtual) && space!=null)
                {
                    if (gob.rc.x >= space.a.x && gob.rc.y >= space.a.y && gob.rc.x <= space.b.x && gob.rc.y <= space.b.y)
                    {
                        if ((name == null && gob.id!=NUtils.playerID()) || NParser.isIt(gob, name))
                        {
                            result.add(gob);
                        }
                    }
                }
            }
        }
        sort(result, directionOf(space));
        return result;
    }

    public static ArrayList<Gob> findGobs(Coord pos) {
        ArrayList<Gob> result = new ArrayList<> ();
        Pair<Coord2d,Coord2d> space = new Pair<>(new Coord2d(pos.x*MCache.tilesz.x,pos.y*MCache.tilesz.y),new Coord2d((pos.x + 1) *MCache.tilesz.x,(pos.y+1)*MCache.tilesz.y));
//        NUtils.getGameUI().msg(space.a + " " +  space.b);
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    // Только внутри тайла, без пересечений
                    if (gob.id!= NUtils.playerID() && gob.rc.x >=space.a.x && gob.rc.y >=space.a.y && gob.rc.x <=space.b.x && gob.rc.y <=space.b.y)
                    {
                        result.add(gob);
                    }
                }
            }
        }
        return result;
    }

    public static ArrayList<Coord2d> findTilesInArea (
            NAlias name,
            Pair<Coord2d,Coord2d> area_rc
    ) {
        ArrayList<Coord2d> result = new ArrayList<> ();
        boolean rev = false;
        for ( double x = area_rc.a.x ; x < area_rc.b.x ; x += 11 ) {
            ArrayList<Coord2d> line = new ArrayList<> ();
            for ( double y = area_rc.a.y ; y < area_rc.b.y ; y += 11 ) {
                Coord pltc = ( new Coord2d ( ( x ) / 11, ( y ) / 11 ) ).floor ();

                if ( NParser.isIt ( pltc, name ) ) {
                    line.add ( new Coord2d ( x, y ) );
                }
            }
            if(rev)
            {
                for(int i = line.size()-1; i >= 0; i--)
                {
                    result.add( line.get(i) );
                }
            }
            else
            {
                result.addAll(line);
            }
            rev = !rev;

        }
        return result;
    }

    public static ArrayList<Gob> findGobs(Area area, NAlias name) throws InterruptedException
    {
        Coord2d b = area.ul.mul(MCache.tilesz);
        Coord2d e = area.br.mul(MCache.tilesz).add(MCache.tilesz);
        Pair<Coord2d,Coord2d> space = new Pair<>(b,e);
        ArrayList<Gob> result = new ArrayList<> ();
        synchronized ( NUtils.getGameUI().ui.sess.glob.oc ) {
            for ( Gob gob : NUtils.getGameUI().ui.sess.glob.oc ) {
                if (!(gob instanceof OCache.Virtual))
                {
                    if (gob.rc.x >= space.a.x && gob.rc.y >= space.a.y && gob.rc.x <= space.b.x && gob.rc.y <= space.b.y)
                    {
                        if (NParser.isIt(gob, name))
                        {
                            result.add(gob);
                        }
                    }
                }
            }
        }
        sort(result, directionOf(space));
        return result;
    }

    public static ArrayList<Gob> findGobs(NArea area, NAlias name, int mattr) throws InterruptedException
    {
        Pair<Coord2d,Coord2d> space = area.getRCArea();
        ArrayList<Gob> result = new ArrayList<> ();
        synchronized ( NUtils.getGameUI().ui.sess.glob.oc ) {
            for ( Gob gob : NUtils.getGameUI().ui.sess.glob.oc ) {
                if (!(gob instanceof OCache.Virtual))
                {
                    if (gob.rc.x >= space.a.x && gob.rc.y >= space.a.y && gob.rc.x <= space.b.x && gob.rc.y <= space.b.y)
                    {
                        if (NParser.isIt(gob, name) && gob.ngob.getModelAttribute() == mattr)
                        {
                            result.add(gob);
                        }
                    }
                }
            }
        }
        sort(result, directionOf(space));
        return result;
    }


    public static ArrayList<Gob> findGobs(NArea area) throws InterruptedException
    {
        Pair<Coord2d,Coord2d> space = area.getRCArea();
        ArrayList<Gob> result = new ArrayList<> ();
        synchronized ( NUtils.getGameUI().ui.sess.glob.oc ) {
            for ( Gob gob : NUtils.getGameUI().ui.sess.glob.oc ) {
                if (!(gob instanceof OCache.Virtual))
                {
                    if (gob.rc.x >= space.a.x && gob.rc.y >= space.a.y && gob.rc.x <= space.b.x && gob.rc.y <= space.b.y)
                    {
                        result.add(gob);
                    }
                }
            }
        }
        sort(result, directionOf(space));
        return result;
    }

    public static Gob findGob(NArea area, NAlias name) throws InterruptedException {
        return findGob(area.getRCArea(),name);
    }

    public static Gob findGob(Pair<Coord2d,Coord2d> space, NAlias name) throws InterruptedException
    {
        NUtils.getUI().core.addTask(new FindPlayer());

        Gob result = null;
        double dist = 10000;
        synchronized ( NUtils.getGameUI().ui.sess.glob.oc ) {
            for ( Gob gob : NUtils.getGameUI().ui.sess.glob.oc ) {
                if (!(gob instanceof OCache.Virtual))
                {
                    if (gob.rc.x >= space.a.x && gob.rc.y >= space.a.y && gob.rc.x <= space.b.x && gob.rc.y <= space.b.y)
                    {
                        if (NParser.isIt(gob, name) && NUtils.player()!=null)
                        {
                            double new_dist;
                            if((new_dist = gob.rc.dist(NUtils.player().rc))<dist)
                            {
                                dist = new_dist;
                                result = gob;
                            }
                        }
                    }
                }
            }
        }
        return result;
    }


    public static Gob findGob(NAlias name) throws InterruptedException
    {
        NUtils.getUI().core.addTask(new FindPlayer());
        return findGob(NUtils.player().rc, name, null, 10000);
    }

    public static Gob findGob(NAlias name, ArrayList<Long> exceptions) throws InterruptedException
    {
        NUtils.getUI().core.addTask(new FindPlayer());
        return findGob(NUtils.player().rc, name, null, 10000, exceptions);
    }

    public static Gob findGob(Coord2d coord2d, NAlias name, NAlias poses, double dist) throws InterruptedException
    {
        Gob result = null;
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    if (NParser.isIt(gob, name) && NUtils.player() != null && gob.id!=NUtils.player().id)
                    {
                        if(poses!=null) {
                            if (gob.pose() != null) {
                                if (NParser.checkName(gob.pose(), poses)) {
                                    double new_dist;
                                    if ((new_dist = gob.rc.dist(coord2d)) < dist) {
                                        dist = new_dist;
                                        result = gob;
                                    }
                                }
                            }
                        }
                        else
                        {
                            double new_dist;
                            if ((new_dist = gob.rc.dist(coord2d)) < dist) {
                                dist = new_dist;
                                result = gob;
                            }
                        }
                    }
                }
            }
        }
        return result;
    }

    public static Gob findGob(Coord2d coord2d, NAlias name, NAlias poses, double dist, ArrayList<Long> exceptions) throws InterruptedException
    {
        Gob result = null;
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    if (NParser.isIt(gob, name) && NUtils.player() != null && gob.id!=NUtils.player().id && !exceptions.contains(gob.id))
                    {
                        if(poses!=null) {
                            if (gob.pose() != null) {
                                if (NParser.checkName(gob.pose(), poses)) {
                                    double new_dist;
                                    if ((new_dist = gob.rc.dist(coord2d)) < dist) {
                                        dist = new_dist;
                                        result = gob;
                                    }
                                }
                            }
                        }
                        else
                        {
                            double new_dist;
                            if ((new_dist = gob.rc.dist(coord2d)) < dist) {
                                dist = new_dist;
                                result = gob;
                            }
                        }
                    }
                }
            }
        }
        return result;
    }

    public static ArrayList<Gob> findGobs(Coord2d coord2d, NAlias name, NAlias poses, double dist) throws InterruptedException
    {

        ArrayList<Gob> result = new ArrayList<>();
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    if (NParser.isIt(gob, name) && NUtils.player() != null)
                    {
                        if(poses!=null) {
                            if (gob.pose() != null) {
                                if (NParser.checkName(gob.pose(), poses)) {
                                    if(gob.rc.dist(coord2d)<dist)
                                        result.add(gob);
                                }
                            }
                        }
                        else
                        {
                            if(gob.rc.dist(coord2d)<dist)
                                result.add(gob);
                        }
                    }
                }
            }
        }
        return result;
    }

    public static Gob findGob(long gobid)
    {
        if(gobid == -1)
        {
            if(NUtils.getGameUI().map.placing!=null && NUtils.getGameUI().map.placing.ready())
                return NUtils.getGameUI().map.placing.get();
            return null;
        }
        else
        {
            if(NUtils.getGameUI()!=null)
                return NUtils.getGameUI().ui.sess.glob.oc.getgob(gobid);
            return null;
        }
    }

    public static Gob findGob(Coord pos) {
        Pair<Coord2d,Coord2d> space = new Pair<>(new Coord2d(pos.x*MCache.tilesz.x,pos.y*MCache.tilesz.y),new Coord2d((pos.x + 1) *MCache.tilesz.x,(pos.y+1)*MCache.tilesz.y));
//        NUtils.getGameUI().msg(space.a + " " +  space.b);
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    // Только внутри тайла, без пересечений
                    if (gob.id!= NUtils.playerID() && gob.rc.x >=space.a.x && gob.rc.y >=space.a.y && gob.rc.x <=space.b.x && gob.rc.y <=space.b.y)
                    {
                        return gob;
                    }
                }
            }
        }
        return null;
    }

    public static Gob findGob(Coord2d pos) {
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    if (gob.id!= NUtils.playerID() && gob.rc.dist(pos)<0.5 && !(gob instanceof MapView.Plob) && gob.id>0)
                    {
                        return gob;
                    }
                }
            }
        }
        return null;
    }



    public static Gob findGob(Coord pos, NAlias exc){
        Pair<Coord2d,Coord2d> space = new Pair<>(new Coord2d(pos.x*MCache.tilesz.x,pos.y*MCache.tilesz.y),new Coord2d((pos.x + 1) *MCache.tilesz.x,(pos.y+1)*MCache.tilesz.y));
//        NUtils.getGameUI().msg(space.a + " " +  space.b);
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if(gob.ngob!=null && gob.ngob.name!=null && !NParser.checkName(gob.ngob.name,exc)) {
                    if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector"))) {
                        // Только внутри тайла, без пересечений
                        if (gob.id != NUtils.playerID() && gob.rc.x >= space.a.x && gob.rc.y >= space.a.y && gob.rc.x <= space.b.x && gob.rc.y <= space.b.y) {
                            return gob;
                        }
                    }
                }
            }
        }
        return null;
    }


    public static Gob findLiftedbyPlayer() {
        long plid;
        Following fl;
        if ((plid = NUtils.playerID()) != -1) {
            synchronized (NUtils.getGameUI().ui.sess.glob.oc) {
                for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc) {
                    if ((fl = gob.getattr(Following.class)) != null) {

                        if (fl.tgt == plid) {
                            return gob;
                        }
                    }
                }
            }
        }
        return null;
    }

    public static Gob findGob(Coord pos, NAlias crop, int stage) {
        Pair<Coord2d,Coord2d> space = new Pair<>(new Coord2d(pos.x*MCache.tilesz.x,pos.y*MCache.tilesz.y),new Coord2d((pos.x + 1) *MCache.tilesz.x,(pos.y+1)*MCache.tilesz.y));
//        NUtils.getGameUI().msg(space.a + " " +  space.b);
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    // Только внутри тайла, без пересечений
                    if (gob.id!= NUtils.playerID() && gob.rc.x >=space.a.x && gob.rc.y >=space.a.y && gob.rc.x <=space.b.x && gob.rc.y <=space.b.y && NParser.checkName(gob.ngob.name,crop) && gob.ngob.getModelAttribute()==stage)
                    {
                        return gob;
                    }
                }
            }
        }
        return null;
    }

    public static ArrayList<Gob> findGobs(Area area, NAlias name, int stage) {
        Coord2d b = area.ul.mul(MCache.tilesz);
        Coord2d e = area.br.mul(MCache.tilesz).add(MCache.tilesz);
        Pair<Coord2d,Coord2d> space = new Pair<>(b,e);
        ArrayList<Gob> result = new ArrayList<> ();
        synchronized ( NUtils.getGameUI().ui.sess.glob.oc ) {
            for ( Gob gob : NUtils.getGameUI().ui.sess.glob.oc ) {
                if (!(gob instanceof OCache.Virtual))
                {
                    if (gob.rc.x >= space.a.x && gob.rc.y >= space.a.y && gob.rc.x <= space.b.x && gob.rc.y <= space.b.y)
                    {
                        if (gob.ngob.name!=null && NParser.checkName(gob.ngob.name, name) && gob.ngob.getModelAttribute() == stage )
                        {
                            result.add(gob);
                        }
                    }
                }
            }
        }
        sort(result, directionOf(space));
        return result;
    }

    public static Coord2d getFreePlace(Pair<Coord2d,Coord2d> area, Gob placed) {
        return getFreePlace(area,placed.ngob.hitBox, 0);
    }

    public static Coord2d getFreePlace(Pair<Coord2d,Coord2d> area, NHitBox hitBox) {
        return getFreePlace(area, hitBox, 0);
    }
    
    public static Coord2d getFreePlace(Pair<Coord2d,Coord2d> area, NHitBox hitBox, double angle) {
        return getFreePlace(area, hitBox, angle, 0);
    }

    /**
     * Like {@link #getFreePlace(Pair, NHitBox, double)}, but the chosen spot also keeps
     * {@code spread} world units (11 = one tile) of clear ground between the placed
     * hitbox and every other object in the area. The zone edge needs no gap.
     */
    public static Coord2d getFreePlace(Pair<Coord2d,Coord2d> area, NHitBox hitBox, double angle, double spread) {
        Coord2d pos = null;


        ArrayList<NHitBoxD> significantGobs = new ArrayList<> ();
        NHitBoxD chekerOfArea = new NHitBoxD(area.a, area.b);

        // Check area size with rotated hitbox dimensions
        NHitBoxD temporalGobBox = new NHitBoxD(hitBox.begin, hitBox.end, Coord2d.of(0), angle);
        if(chekerOfArea.c[2].sub(chekerOfArea.c[0]).x < temporalGobBox.getCircumscribedBR().sub(temporalGobBox.getCircumscribedUL()).x ||
                chekerOfArea.c[2].sub(chekerOfArea.c[0]).y < temporalGobBox.getCircumscribedBR().sub(temporalGobBox.getCircumscribedUL()).y )
            return null;

        // Riding: the horse moves with the character, like the player it is not in the way (-1 on foot).
        long ridden = nurgling.actions.mount.HorseRide.riddenId(NUtils.getGameUI());
        synchronized ( NUtils.getGameUI().ui.sess.glob.oc ) {
            for ( Gob gob : NUtils.getGameUI().ui.sess.glob.oc ) {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector"))) {
                    if (gob.id == ridden)
                        continue;
                    // Skip ghost gobs from preview (they have GhostAlpha)
                    if (gob.getattr(GhostAlpha.class) != null) {
                        continue;
                    }
                    
                    NHitBox effectiveHitBox = gob.ngob.hitBox;

                    // If gob has no hitbox, check if there's a custom hitbox defined for it
                    // (useful for things like mound beds that have null hitboxes but need collision during building)
                    if (effectiveHitBox == null && gob.ngob.name != null) {
                        effectiveHitBox = NHitBox.findCustom(gob.ngob.name);
                    }

                    if(effectiveHitBox != null && gob.getattr(Following.class)==null  && gob.id!= NUtils.player().id){
                        NHitBoxD gobBox = new NHitBoxD(effectiveHitBox.begin, effectiveHitBox.end, gob.rc, gob.a);
                        if (gobBox.intersects(chekerOfArea,true))
                            significantGobs.add(gobBox);
                    }
                }
            }
        }

        Coord inchMax = area.b.sub(area.a).floor();
        
        // Create a test box to get actual rotated dimensions for margin calculation
        NHitBoxD tempBox = new NHitBoxD(hitBox.begin, hitBox.end, Coord2d.of(0), angle);
        Coord2d rotatedUL = tempBox.getCircumscribedUL();
        Coord2d rotatedBR = tempBox.getCircumscribedBR();
        Coord margin = rotatedBR.sub(rotatedUL).floor(2, 2);
        // For hitboxes with odd dimensions (e.g. 11x11 = one full tile), the center must land
        // on a half-integer tile center (5.5, 16.5, ...). Add 0.5 offset so the integer loop
        // hits those positions instead of being snapped by the server.
        double xOffset = ((rotatedBR.x - rotatedUL.x) % 2.0 > 0.5) ? 0.5 : 0.0;
        double yOffset = ((rotatedBR.y - rotatedUL.y) % 2.0 > 0.5) ? 0.5 : 0.0;

        for (Coord offset : placementOffsets(margin, inchMax, directionOf(area)))
        {
            boolean passed = true;
            NHitBoxD testGobBox = new NHitBoxD(hitBox.begin.sub(spread, spread), hitBox.end.add(spread, spread), area.a.add(offset.x + xOffset, offset.y + yOffset), angle);
            for ( NHitBoxD significantHitbox : significantGobs )
                if(significantHitbox.intersects(testGobBox,false))
                    passed = false;
            if(passed)
                return Coord2d.of(testGobBox.rc.x, testGobBox.rc.y);
        }
        return pos;
    }

    /**
     * The order candidate positions are tried in, for a zone spanning
     * {@code [margin .. inchMax - margin]} on each axis.
     *
     * {@link PileFillDirection#DEFAULT} resolves to LEFT_TO_RIGHT, which is the
     * x-outer/y-inner ascending walk this scan has always used - so an unconfigured
     * zone places objects exactly where it did before.
     *
     * Only the outer axis is reversed for the "backwards" directions; the inner axis
     * always ascends, matching {@link #directedComparator}.
     *
     * The returned list computes each element on access rather than storing them, so
     * {@link #getFreePlace} - which usually stops on one of the first candidates -
     * does not pay for the whole grid. A large zone is hundreds of units on a side,
     * which would otherwise be tens of thousands of Coords per call.
     */
    public static List<Coord> placementOffsets(Coord margin, Coord inchMax, PileFillDirection direction)
    {
        PileFillDirection resolved = (direction == null ? PileFillDirection.DEFAULT : direction).forPlacement();
        final boolean rowMajor = (resolved == PileFillDirection.TOP_TO_BOTTOM
                || resolved == PileFillDirection.BOTTOM_TO_TOP);
        final int[] xs = axisOffsets(margin.x, inchMax.x - margin.x,
                resolved == PileFillDirection.RIGHT_TO_LEFT);
        final int[] ys = axisOffsets(margin.y, inchMax.y - margin.y,
                resolved == PileFillDirection.BOTTOM_TO_TOP);

        final int[] outer = rowMajor ? ys : xs;
        final int[] inner = rowMajor ? xs : ys;
        final int size = outer.length * inner.length;

        return new java.util.AbstractList<Coord>() {
            @Override
            public int size() {
                return size;
            }

            @Override
            public Coord get(int index) {
                if(index < 0 || index >= size)
                    throw new IndexOutOfBoundsException(String.valueOf(index));
                int o = outer[index / inner.length];
                int i = inner[index % inner.length];
                return rowMajor ? new Coord(i, o) : new Coord(o, i);
            }
        };
    }

    /** Every integer in {@code [min, max]}, ascending or descending. Empty when max &lt; min. */
    static int[] axisOffsets(int min, int max, boolean descending)
    {
        int count = Math.max(0, max - min + 1);
        int[] values = new int[count];
        for(int i = 0; i < count; i++)
            values[i] = descending ? (max - i) : (min + i);
        return values;
    }


//    public static Coord2d getFreePlace (
//            NHitBox hitBox,
//            NArea area,
//            String exep
//    )
//    {
//        NHitBox worked = new NHitBox ( hitBox );
//        double shift_x = worked.end.x - worked.begin.x;
//        double shift_y = worked.end.y - worked.begin.y;
//        worked.begin.x += 0.05;
//        worked.begin.y += 0.05;
//        worked.end.x -= 0.05;
//        worked.end.y -= 0.05;
//        double x_pos = area.begin.x;
//        double y_pos = area.begin.y;
//        while ( x_pos < area.end.x ) {
//            while ( y_pos < area.end.y ) {
//                Coord tile = new Coord2d ( x_pos + 5.5, y_pos + 5.5 ).floor ( MCache.tilesz );
//                Coord2d test_c = new Coord2d ( tile.x * MCache.tilesz.x + 5.5, tile.y * MCache.tilesz.y + 5.5 );
//                if ( shift_x < shift_y ) {
//                    test_c.x -= shift_x;
//                }
//                else {
//                    test_c.y -= shift_y;
//                }
//                Coord ftext_c = test_c.floor ( MCache.tilesz );
//                while ( ftext_c.x == tile.x && ftext_c.y == tile.y ) {
//                    worked.correct ( test_c, worked.orientation );
//                    if ( exep.length () == 0 ) {
//                        if ( !Finder.isGobInAreaEx ( worked,
//                                new NAlias ( new ArrayList<String> ( Arrays.asList ( "plant", "item" ) ),
//                                        new ArrayList<String> ( Arrays.asList ( "trellis" ) ) ) ) ) {
//                            return worked.center;
//                        }
//                    }
//                    else if ( !Finder.isGobInAreaEx ( worked,
//                            new NAlias ( new ArrayList<String> ( Arrays.asList ( exep, "plant", "item" ) ),
//                                    new ArrayList<String> ( Arrays.asList ( "trellis" ) ) ) ) ) {
//                        return worked.center;
//                    }
//                    if ( shift_x < shift_y ) {
//                        test_c.x += shift_x;
//                    }
//                    else {
//                        test_c.y += shift_y;
//                    }
//                    ftext_c = test_c.floor ( MCache.tilesz );
//                }
//                y_pos += 11;
//            }
//            y_pos = area.begin.y;
//            x_pos += 11;
//        }
//        throw new NoFreeSpace ();
//    }

    public static ArrayList<Gob> findGobByPatterns(ArrayList<Pattern> qaPatterns, double dist) {
        ArrayList<Gob> result = new ArrayList<>();
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    if(gob.ngob!=null && gob.ngob.name!=null) {
                        for(Pattern pattern : qaPatterns) {
                            if(pattern.matcher(gob.ngob.name).matches()) {
                                double new_dist;
                                if (gob.id != NUtils.playerID() && (new_dist = gob.rc.dist(NUtils.player().rc)) < dist) {
                                    if(!(Boolean)NConfig.get(NConfig.Key.q_visitor) || (!(NParser.checkName(gob.ngob.name, new NAlias("palisadebiggate","palisadegate"))) || gob.findol(Equed.class)==null)) {
                                        result.add(gob);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return result;
    }

    public static ArrayList<Gob> findGobByPatternsAroundPoint(ArrayList<Pattern> qaPatterns, double dist, Coord2d centerPoint) {
        ArrayList<Gob> result = new ArrayList<>();
        synchronized (NUtils.getGameUI().ui.sess.glob.oc)
        {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc)
            {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector")))
                {
                    if(gob.ngob!=null && gob.ngob.name!=null) {
                        for(Pattern pattern : qaPatterns) {
                            if(pattern.matcher(gob.ngob.name).matches()) {
                                double new_dist;
                                if (gob.id != NUtils.playerID() && (new_dist = gob.rc.dist(centerPoint)) < dist) {
                                    if(!(Boolean)NConfig.get(NConfig.Key.q_visitor) || (!(NParser.checkName(gob.ngob.name, new NAlias("palisadebiggate","palisadegate"))) || gob.findol(Equed.class)==null)) {
                                        result.add(gob);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return result;
    }

    public static ArrayList<Gob> findGobs(NAlias alias) {
        ArrayList<Gob> result = new ArrayList<>();
        synchronized (NUtils.getGameUI().ui.sess.glob.oc) {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc) {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector"))) {
                    if (gob.ngob != null && gob.ngob.name != null && NParser.checkName(gob.ngob.name, alias))
                    {
                        result.add(gob);
                    }
                }
            }
        }
        return result;
    }

    /** The gob the storage database files under this key; differs from findGob(hash) only for a moved container. */
    public static Gob findStorageGob(String key) {
        synchronized (NUtils.getGameUI().ui.sess.glob.oc) {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc) {
                if (gob.ngob != null && gob.ngob.name != null && key.equals(gob.ngob.storageHash()))
                    return gob;
            }
        }
        return null;
    }

    public static Gob findGob(String hash) {
        synchronized (NUtils.getGameUI().ui.sess.glob.oc) {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc) {
                if (!(gob instanceof OCache.Virtual || gob.attr.isEmpty() || gob.getClass().getName().contains("GlobEffector"))) {
                    if (gob.ngob != null && gob.ngob.name != null && gob.ngob.hash != null && gob.ngob.hash.equals(hash))
                    {
                        return gob;
                    }
                }
            }
        }
        return null;
    }
}
