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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

public class Destroyer implements Action {

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        NContext context = new NContext(gui);
        String outsaId = context.createArea("Please, select input area", Resource.loadsimg("baubles/outputArea"));
        NArea outsaArea = context.goToAreaById(outsaId);
        // Gobs we could not walk to; without this an unreachable one would be retried forever.
        Set<Long> skipped = new HashSet<>();
        Gob gob;
        while ((gob = nextGob(outsaArea, skipped)) != null) {
            final Gob target = gob;
            // Look again right before walking: the gob can vanish between the scan and the walk,
            // and PathFinder fails hard on a target that is gone.
            if (Finder.findGob(target.id) == null)
                continue;
            PathFinder pf = new PathFinder(target);
            pf.isHardMode = true;
            if (!pf.run(gui).IsSuccess()) {
                if (Finder.findGob(target.id) != null)
                    skipped.add(target.id);
                continue;
            }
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

    /** The gob in the area closest to where the player stands now, or null when none is left. */
    private static Gob nextGob(NArea area, Set<Long> skipped) throws InterruptedException {
        ArrayList<Gob> gobs = Finder.findGobs(area, null);
        gobs.removeIf(g -> skipped.contains(g.id));
        // Nearest to where the player stands now, so the bot works outward instead of running back and forth.
        gobs.sort(NUtils.d_comp);
        Gob best = null;
        for (Gob g : gobs) {
            if (PathFinder.isAvailable(g)) {
                best = g;
                break;
            }
        }
        return best;
    }
}
