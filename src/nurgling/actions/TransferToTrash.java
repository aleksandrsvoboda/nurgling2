package nurgling.actions;

import haven.Coord2d;
import haven.Gob;
import haven.Pair;
import haven.WItem;
import nurgling.NGItem;
import nurgling.NGameUI;
import nurgling.NInventory;
import nurgling.NUtils;
import nurgling.actions.bots.areamover.AreaScan;
import nurgling.areas.NArea;
import nurgling.areas.NContext;
import nurgling.i18n.L10n;
import nurgling.tools.Container;
import nurgling.tools.Finder;
import nurgling.tools.NAlias;
import nurgling.tools.StackSupporter;
import nurgling.widgets.Specialisation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Puts what normal routing left behind into the containers of the Trash storage areas, nearest
 * area first. Trash is an item no area lists as a PUT item, or overflow: an item that had a PUT
 * area it could reach at its quality and is still here after routing, so that area had no room.
 * An item whose area could not be reached, or takes only higher qualities, stays in the inventory.
 * Storage containers only: an item may not be pileable, and PileMaker waits forever on one that is not.
 */
public class TransferToTrash implements Action {
    private final NContext context;
    /** isTrash answers per name, kind and quality; the overflow test can scan areas, so ask once. */
    private final Map<String, Boolean> verdicts = new HashMap<>();

    public TransferToTrash(NContext context) {
        this.context = context;
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        if (trashItems(gui).isEmpty())
            return Results.SUCCESS();
        ArrayList<NArea> areas = NContext.findAllSpec(Specialisation.SpecName.trash.toString());
        if (areas.isEmpty())
            return Results.SUCCESS();

        for (NArea area : areas) {
            Pair<Coord2d, Coord2d> rc = reach(area);
            if (rc == null) {
                System.out.println("[TransferToTrash] could not reach trash area " + area.name);
                continue;
            }
            for (Gob gob : containersByDistance(rc)) {
                if (trashItems(gui).isEmpty())
                    return Results.SUCCESS();
                if (!StackSupporter.isFullFor(gob, NContext.contcaps.get(gob.ngob.name), names(trashItems(gui))))
                    fill(gui, gob, area);
            }
            if (trashItems(gui).isEmpty())
                return Results.SUCCESS();
        }

        int left = trashItems(gui).size();
        if (left > 0)
            gui.msg(L10n.get("freeinv.trash_full", left));
        return Results.SUCCESS();
    }

    /** Opens the container once and puts in every trash item that fits. */
    private void fill(NGameUI gui, Gob gob, NArea area) throws InterruptedException {
        if (!PathFinder.isAvailable(gob) || !new PathFinder(gob).run(gui).IsSuccess())
            return;
        Container container = new Container(gob, NContext.contcaps.get(gob.ngob.name), area);
        container.initattr(Container.Space.class);
        new OpenTargetContainer(container).run(gui);
        NInventory target = gui.getInventory(container.cap);
        if (target != null) {
            // An item that would not go in is passed over, so one odd item cannot stop the rest.
            Set<WItem> refused = new HashSet<>();
            while (true) {
                WItem next = null;
                for (WItem item : trashItems(gui)) {
                    if (!refused.contains(item) && StackSupporter.hasRoomFor(target, item)) {
                        next = item;
                        break;
                    }
                }
                if (next == null)
                    break;
                if (TransferToContainer.transfer(next, target, Integer.MAX_VALUE) <= 0)
                    refused.add(next);
            }
            container.update();
        }
        new CloseTargetContainer(container).run(gui);
    }

    private static Set<String> names(ArrayList<WItem> items) {
        Set<String> names = new HashSet<>();
        for (WItem item : items)
            names.add(((NGItem) item.item).name());
        return names;
    }

    private ArrayList<WItem> trashItems(NGameUI gui) throws InterruptedException {
        ArrayList<WItem> result = new ArrayList<>();
        for (WItem item : gui.getInventory().getItems()) {
            if (item.item instanceof NGItem && isTrash((NGItem) item.item))
                result.add(item);
        }
        return result;
    }

    private boolean isTrash(NGItem item) throws InterruptedException {
        double q = item.quality != null ? item.quality : 1;
        String routeName = context.outKey(item, q);
        String key = item.name() + "|" + routeName + "|" + q;
        Boolean verdict = verdicts.get(key);
        if (verdict == null) {
            verdict = !NContext.hasAnyOutArea(item) || context.addOutItem(routeName, null, q);
            verdicts.put(key, verdict);
        }
        return verdict;
    }

    private static ArrayList<Gob> containersByDistance(Pair<Coord2d, Coord2d> rc) throws InterruptedException {
        // Storage only (the Area Mover's list): a kiln, rack or table may refuse an item, and the put then waits forever
        ArrayList<Gob> gobs = Finder.findGobs(rc, new NAlias(new ArrayList<>(AreaScan.STORAGE), new ArrayList<>()));
        gobs.removeIf(gob -> gob.ngob.name == null || !AreaScan.STORAGE.contains(gob.ngob.name));
        gobs.sort(NUtils.d_comp);
        return gobs;
    }

    /**
     * Walks to the area and returns its bounds, or null when it could not be reached. A failed
     * walk must not reach the container scan: an area that never loaded looks just like an empty one.
     */
    private static Pair<Coord2d, Coord2d> reach(NArea area) throws InterruptedException {
        for (int attempt = 0; attempt < 2; attempt++) {
            if (NUtils.navigateToArea(area, true)) {
                Pair<Coord2d, Coord2d> rc = area.getRCArea();
                if (rc != null)
                    return rc;
            }
        }
        return null;
    }
}
