package nurgling.actions.bots;

import haven.Gob;
import haven.Resource;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.*;
import nurgling.areas.NArea;
import nurgling.areas.NContext;
import nurgling.tasks.NTask;
import nurgling.tools.Finder;

import java.util.HashSet;
import java.util.Set;

public class Destroyer implements Action {

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        NContext context = new NContext(gui);
        String outsaId = context.createArea("Please, select input area", Resource.loadsimg("baubles/outputArea"));
        NArea outsaArea = context.goToAreaById(outsaId);
        // Gobs we could not walk to since the last one was destroyed; cleared after each destroy,
        // since removing a gob can open the way to the ones behind it.
        Set<Long> skipped = new HashSet<>();
        Gob gob;
        while ((gob = nextGob(outsaArea, skipped)) != null) {
            final Gob target = gob;
            // Look again right before walking: the gob can vanish between the scan and the walk,
            // and PathFinder fails hard on a target that is gone.
            if (Finder.findGob(target.id) == null) {
                skipped.add(target.id);
                continue;
            }
            PathFinder pf = new PathFinder(target);
            pf.isHardMode = true;
            if (!pf.run(gui).IsSuccess()) {
                if (Finder.findGob(target.id) != null)
                    skipped.add(target.id);
                continue;
            }
            skipped.clear();
            while (Finder.findGob(target.id) != null) {
                new RestoreResources().run(gui);
                NUtils.destroy(target);
                NUtils.addTask(new NTask() {
                    @Override
                    public boolean check() {
                        return NUtils.getEnergy() < 0.25 || NUtils.getStamina() < 0.25 || Finder.findGob(target.id) == null;
                    }
                });
            }
        }
        return Results.SUCCESS();
    }

    /**
     * The gob in the area closest to where the player stands now, or null when none is left. No
     * reachability test here: each one builds a whole path map, so the walk itself is the test.
     */
    private static Gob nextGob(NArea area, Set<Long> skipped) throws InterruptedException {
        Gob player = NUtils.getGameUI().map.player();
        Gob best = null;
        double bestDist = Double.MAX_VALUE;
        for (Gob g : Finder.findGobs(area, null)) {
            // The area scan also sees client-only objects (planner ghosts and the like) that the
            // id lookup cannot find and nothing can destroy; leave those out.
            if (skipped.contains(g.id) || Finder.findGob(g.id) != g)
                continue;
            double d = (player != null) ? g.rc.dist(player.rc) : 0;
            if (d < bestDist) {
                bestDist = d;
                best = g;
            }
        }
        return best;
    }
}
