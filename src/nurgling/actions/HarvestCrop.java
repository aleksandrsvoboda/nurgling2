package nurgling.actions;

import haven.*;
import nurgling.*;
import nurgling.areas.NArea;
import nurgling.conf.CropRegistry;
import nurgling.tasks.NoGob;
import nurgling.tasks.WaitInventoryItemsSettled;
import nurgling.tasks.WaitMoreItems;
import nurgling.tools.Container;
import nurgling.areas.NContext;
import nurgling.tools.Finder;
import nurgling.tools.NAlias;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class HarvestCrop implements Action {

    final NArea field;
    final NArea seed;

    final NArea trougha;
    NArea swill = null;

    final NAlias crop;
    boolean isQualityGrid = false;

    // When set (quality farmers with a per-field minimum harvest stage), only plants at or
    // above this stage are harvested; younger plants are left standing to keep growing.
    Integer minStage = null;

    // Container-stored crops (champignons): the store the harvest goes to, reached by global
    // navigation. Null for every other farmer, whose paths are unchanged.
    AreaContainerStore store = null;

    public HarvestCrop(NArea field, NArea seed, NArea trough, NAlias crop) {
        this.field = field;
        this.seed = seed;
        this.trougha = trough;
        this.crop = crop;
    }

    public HarvestCrop(NArea field, NArea seed, NArea trough, NArea swill, NAlias crop) {
        this(field,seed,trough,crop, false);
        this.swill = swill;
    }

    public HarvestCrop(NArea field, NArea seed, NArea trough, NAlias crop, boolean isQualityGrid) {
        this(field,seed,trough,crop);
        this.isQualityGrid = isQualityGrid;
    }

    // Quality-grid harvest that respects the field's minimum harvest stage: plants below it
    // are left growing (partial harvest), so the grid refills them on the next cycle.
    public HarvestCrop(NArea field, NArea seed, NArea trough, NAlias crop, boolean isQualityGrid, NArea.Specialisation spec) {
        this(field,seed,trough,crop,isQualityGrid);
        if (field != null && spec != null) {
            NArea.Specialisation fs = field.getSpecialisation(spec);
            if (fs != null)
                this.minStage = fs.minHarvestStage;
        }
    }

    // Regular harvest of a container-stored crop (champignons), honouring the field's harvest
    // stage. There are no barrels or troughs: everything goes to the store, and the stock
    // needed to replant the harvested tiles is kept in the inventory at the end.
    public HarvestCrop(NArea field, AreaContainerStore store, NAlias crop, NArea.Specialisation spec) {
        this(field, null, null, crop);
        this.store = store;
        if (field != null && spec != null) {
            NArea.Specialisation fs = field.getSpecialisation(spec);
            if (fs != null)
                this.minStage = fs.minHarvestStage;
        }
    }

    // Set once this run has harvested anything: the final cleanup then waits for the yield.
    private boolean harvested = false;

    private boolean stageAllowed(int stage) {
        return minStage == null || stage >= minStage;
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException {

        ArrayList<Gob> barrels = seed == null ? new ArrayList<>() : Finder.findGobs(seed, new NAlias("barrel"));

        // The trough area is optional (farmers register it via Validator's opt list), so trougha
        // is null whenever none is configured or one is out of findSpec()'s range. Everything
        // downstream already handles an empty trough list - TransferToTrough returns early on it,
        // and the quality-grid path leaves it empty deliberately.
        List<Gob> troughs = isQualityGrid ? List.of() : TransferToTrough.findTroughs(trougha);

        Gob cistern = null;
        if(this.swill!=null)
        {
            cistern = Finder.findGob(swill, new NAlias("gfx/terobjs/cistern"));
        }
        HashMap<Gob, AtomicBoolean> barrelInfo = new HashMap();
        if (barrels.isEmpty() && requiresBarrel(crop)) {
            return Results.ERROR("No barrel for seed");
        }

        for (CropRegistry.CropStage stage : CropRegistry.HARVESTABLE.getOrDefault(crop, Collections.emptyList())) {
            if (stage.storageBehavior == CropRegistry.StorageBehavior.BARREL) {
                // For each barrel, transfer all items of this type
                for (Gob barrel : barrels) {
                    TransferToBarrel tb = new TransferToBarrel(barrel, stage.result);
                    tb.run(gui);
                    barrelInfo.put(barrel, new AtomicBoolean(tb.isFull()));
                }
                // After barrels, transfer leftovers to trough/cistern
                if (!gui.getInventory().getItems(stage.result).isEmpty()) {
                    new TransferToTrough(troughs, stage.result, cistern).run(gui);
                }
            }
        }

        Coord start = gui.map.player().rc.dist(field.getArea().br.mul(MCache.tilesz)) < gui.map.player().rc.dist(field.getArea().ul.mul(MCache.tilesz)) ? field.getArea().br.sub(1, 1) : field.getArea().ul;
        Coord pos = new Coord(start);
        boolean rev = (pos.equals(field.getArea().ul));

        boolean revdir = rev;

        while (hasAnyCropStage(field, crop) || !Finder.findGobs(field, new NAlias("gfx/terobjs/plants/fallowplant"), 0).isEmpty()) {
                if (!rev) {
                    while (pos.x >= field.getArea().ul.x) {
                        AtomicBoolean setDir = new AtomicBoolean(true);
                        if (revdir) {
                            while (pos.y <= field.getArea().br.y - 1) {
                                Coord endPos = new Coord(Math.max(pos.x - 2, field.getArea().ul.x), Math.min(pos.y + 1, field.getArea().br.y - 1));
                                Area harea = new Area(pos, endPos, true);

                                Coord2d plantGobEndpoint = harea.ul.mul(MCache.tilesz).add( MCache.tilesz.x + MCache.tilehsz.x, MCache.tilehsz.y).sub(0,MCache.tileqsz.y);
                                Coord2d pathfinderEndpoint = harea.ul.sub(0, 1).mul(MCache.tilesz).add( MCache.tilesz.x + MCache.tilehsz.x, MCache.tilehsz.y  + MCache.tileqsz.y);

                                harvest(gui, barrelInfo, troughs, cistern, harea, revdir, pathfinderEndpoint, plantGobEndpoint, setDir);
                                pos.y += 2;
                            }
                            pos.y = field.getArea().br.y - 1;
                        } else {
                            while (pos.y >= field.getArea().ul.y) {
                                Coord endPos = new Coord(Math.max(pos.x - 2, field.getArea().ul.x), Math.max(pos.y - 1, field.getArea().ul.y));
                                Area harea = new Area(pos, endPos, true);
                                Coord2d plantGobEndpoint = harea.br.mul(MCache.tilesz).add(MCache.tilehsz.x, MCache.tilehsz.y).sub(MCache.tilesz.x, 0).add(0,MCache.tileqsz.y);
                                Coord2d pathfinderEndpoint = harea.br.mul(MCache.tilesz).add(MCache.tilehsz.x, MCache.tilehsz.y).sub(MCache.tilesz.x, 0).add(0,MCache.tileqsz.y);
                                harvest(gui, barrelInfo, troughs, cistern, harea, revdir, pathfinderEndpoint , plantGobEndpoint, setDir);
                                pos.y -= 2;
                            }
                            pos.y = field.getArea().ul.y;
                        }
                        revdir = !revdir;
                        pos.x -= 3;
                    }
                } else {
                    while (pos.x <= field.getArea().br.x - 1) {
                        AtomicBoolean setDir = new AtomicBoolean(true);
                        if (revdir) {
                            while (pos.y <= field.getArea().br.y - 1) {
                                Coord endPos = new Coord(Math.min(pos.x + 2, field.getArea().br.x - 1), Math.min(pos.y + 1, field.getArea().br.y - 1));
                                Area harea = new Area(pos, endPos, true);
                                Coord2d plantGobEndpoint = harea.ul.mul(MCache.tilesz).add(MCache.tilehsz.x+MCache.tilesz.x, MCache.tilehqsz.y + MCache.tileqsz.y);
                                Coord2d pathfinderEndpoint = harea.ul.sub(0, 1).mul(MCache.tilesz).add( MCache.tilesz.x + MCache.tilehsz.x, MCache.tilehsz.y + MCache.tileqsz.y);
                                harvest(gui, barrelInfo, troughs, cistern, harea, revdir, pathfinderEndpoint, plantGobEndpoint, setDir);
                                pos.y += 2;
                            }
                            pos.y = field.getArea().br.y - 1;
                        } else {
                            while (pos.y >= field.getArea().ul.y) {
                                Coord endPos = new Coord(Math.min(pos.x + 2, field.getArea().br.x - 1), Math.max(pos.y - 1, field.getArea().ul.y));
                                Area harea = new Area(pos, endPos, true);
                                Coord2d plantGobEndpoint = harea.br.mul(MCache.tilesz).add(MCache.tilehsz).sub(MCache.tilesz.x, 0);
                                Coord2d pathfinderEndpoint = harea.br.mul(MCache.tilesz).add(MCache.tilehsz).sub(MCache.tilesz.x, 0).add(0,MCache.tileqsz.y);
                                harvest(gui, barrelInfo, troughs, cistern, harea, revdir, pathfinderEndpoint, plantGobEndpoint, setDir);
                                pos.y -= 2;
                            }
                            pos.y = field.getArea().ul.y;
                        }
                        revdir = !revdir;
                        pos.x += 3;
                    }
                }
        }

        finalCleanup(gui, barrelInfo.keySet(), troughs, cistern);

        return Results.SUCCESS();
    }


    void harvest(NGameUI gui, HashMap<Gob,AtomicBoolean> barrelInfo, List<Gob> troughs, Gob cistern, Area area, boolean rev, Coord2d pathfinderEndpoint, Coord2d plantGobEndpoint, AtomicBoolean setDir) throws InterruptedException {
        dropOffSeed(gui, barrelInfo.keySet(), troughs, cistern);

        if(NUtils.getStamina()<0.35) {
            if (!new Drink(0.9, false).run(gui).isSuccess)
                if ((Boolean) NConfig.get(NConfig.Key.harvestautorefill)) {
                    if (FillWaterskinsGlobal.checkIfNeed())
                        if (!(new FillWaterskinsGlobal().run(gui).IsSuccess()))
                            throw new InterruptedException();
                        else if (!new Drink(0.9, false).run(gui).isSuccess)
                            throw new InterruptedException();
                } else {
                    throw new InterruptedException();
                }
        }
        Gob plant;
        plant = null;
        for (CropRegistry.CropStage cropStage : CropRegistry.HARVESTABLE.getOrDefault(crop, Collections.emptyList())) {
            if (!stageAllowed(cropStage.stage))
                continue;
            plant = Finder.findGob(plantGobEndpoint.div(MCache.tilesz).floor(), crop, cropStage.stage);
            if(plant != null) {
                break;
            }
        }
        if(plant == null)
        {
            plant = Finder.findGob(plantGobEndpoint.div(MCache.tilesz).floor(),new NAlias("gfx/terobjs/plants/fallowplant"), 0);
        }
        if(plant!=null) {
            dropOffSeed(gui, barrelInfo.keySet(), troughs, cistern);
            if(PathFinder.isAvailable(pathfinderEndpoint)) {
                new PathFinder(pathfinderEndpoint).run(NUtils.getGameUI());
                if (setDir.get()) {
                    if (rev)
                        new SetDir(new Coord2d(0, 1)).run(gui);
                    else
                        new SetDir(new Coord2d(0, -1)).run(gui);
                    setDir.set(false);
                }
            }
            else
            {
                new PathFinder(plant).run(NUtils.getGameUI());
            }
            new SelectFlowerAction("Harvest", plant).run(gui);
            harvested = true;
            NUtils.getUI().core.addTask(new NoGob(plant.id));

            if(crop.keys.contains("plants/beet")) {
                NUtils.getUI().core.addTask(new WaitMoreItems(NUtils.getGameUI().getInventory(), new NAlias("Beetroot"), 1));
            }

            dropOffSeed(gui, barrelInfo.keySet(), troughs, cistern);
        }

        ArrayList<Gob> plants;
        List<CropRegistry.CropStage> cropStages = CropRegistry.HARVESTABLE.getOrDefault(crop, Collections.emptyList());
        for (CropRegistry.CropStage cropStage : cropStages) {
            if (!stageAllowed(cropStage.stage))
                continue;
            ArrayList<Gob> plantsToHarvest;
            while (!(plantsToHarvest = Finder.findGobs(area, crop, cropStage.stage)).isEmpty()) {
                dropOffSeed(gui, barrelInfo.keySet(), troughs, cistern);
                Gob plantToHarvest = plantsToHarvest.get(0);
                new PathFinder(plantToHarvest).run(gui);
                new SelectFlowerAction("Harvest", plantToHarvest).run(gui);
                harvested = true;
                NUtils.getUI().core.addTask(new NoGob(plantToHarvest.id));

                if(crop.keys.contains("beet")) {
                    NUtils.getUI().core.addTask(new WaitMoreItems(NUtils.getGameUI().getInventory(), new NAlias("Beetroot"), 1));
                }

                dropOffSeed(gui, barrelInfo.keySet(), troughs, cistern);
            }
        }

        while (!(plants = Finder.findGobs(area,new NAlias("gfx/terobjs/plants/fallowplant"), 0)).isEmpty())
        {
            dropOffSeed(gui, barrelInfo.keySet(), troughs, cistern);
            plant = plants.get(0);
            new PathFinder(plant).run(gui);
            new SelectFlowerAction("Harvest", plant).run(gui);
            harvested = true;
            NUtils.getUI().core.addTask(new NoGob(plant.id));

            if(crop.keys.contains("beet")) {
                NUtils.getUI().core.addTask(new WaitMoreItems(NUtils.getGameUI().getInventory(), new NAlias("Beetroot"), 1));
            }

            dropOffSeed(gui, barrelInfo.keySet(), troughs, cistern);
        }

        dropOffSeed(gui, barrelInfo.keySet(), troughs, cistern);
    }

    private void dropOffSeed(NGameUI gui, Set<Gob> barrels, List<Gob> troughs, Gob cistern) throws InterruptedException {
        processHarvestedItems(gui, barrels, troughs, cistern, true);
    }

    private void finalCleanup(NGameUI gui, Set<Gob> barrels, List<Gob> troughs, Gob cistern) throws InterruptedException {
        // The last harvest's yield reaches the bag a moment after the plant disappears. Read too
        // early, the bag looks empty and the quality cleanup skips the seed container.
        if (harvested) {
            ArrayList<String> results = new ArrayList<>();
            for (CropRegistry.CropStage stage : CropRegistry.HARVESTABLE.getOrDefault(crop, Collections.emptyList()))
                results.addAll(stage.result.keys);
            if (!results.isEmpty())
                NUtils.getUI().core.addTask(new WaitInventoryItemsSettled(gui.getInventory(), new NAlias(results), 300, 1000));
        }
        processHarvestedItems(gui, barrels, troughs, cistern, false);
    }

    private void processHarvestedItems(
            NGameUI gui,
            Set<Gob> barrels,
            List<Gob> troughs,
            Gob cistern,
            boolean barrelOnlyIfInventoryFull
    ) throws InterruptedException {
        Map<NAlias, CropRegistry.CropStage> resultStage = new HashMap<>();
        for (CropRegistry.CropStage stage : CropRegistry.HARVESTABLE.getOrDefault(crop, Collections.emptyList())) {
            resultStage.put(stage.result, stage);
        }

        List<WItem> barrelItems = new ArrayList<>();
        List<WItem> stockpileItems = new ArrayList<>();
        List<WItem> unplantableItems = new ArrayList<>();
        List<WItem> containerItems = new ArrayList<>();

        String name = "";
        for (WItem item : gui.getInventory().getItems()) {
            name = ((NGItem) item.item).name();
            CropRegistry.CropStage stage = resultStage.get(new NAlias(name));
            if (stage == null) continue;
            if (stage.storageBehavior == CropRegistry.StorageBehavior.BARREL) barrelItems.add(item);
            else if (stage.storageBehavior == CropRegistry.StorageBehavior.STOCKPILE) stockpileItems.add(item);
            else if (stage.storageBehavior == CropRegistry.StorageBehavior.CONTAINER) containerItems.add(item);
            if (!stage.plantable) unplantableItems.add(item);
        }

        if(!isQualityGrid) {
            // In case item ends up in hand - drop it. A container-stored harvest can't be
            // picked back up into a pile, so it goes back to the inventory instead.
            if(NUtils.getGameUI().vhand!=null) {
                if (store != null)
                    NUtils.dropToInv();
                else
                    NUtils.drop(NUtils.getGameUI().vhand);
            }

            if (store != null && !containerItems.isEmpty()) {
                List<NAlias> kinds = CropRegistry.getPlantingMaterials(crop, CropRegistry.StorageBehavior.CONTAINER);
                if (!barrelOnlyIfInventoryFull)
                    store.deposit(gui, kinds, freeSoilTiles());
                else if (gui.getInventory().getFreeSpace() < 3)
                    store.deposit(gui, kinds, 0);
            }

            // 1. Always drop stockpile items
            if(!stockpileItems.isEmpty()) {
                dropAllItemsOfExactName(gui, stockpileItems);
            }
            // 2. Transfer barrel items if required
            boolean transferBarrel = !barrelItems.isEmpty()
                    && (!barrelOnlyIfInventoryFull || gui.getInventory().getFreeSpace() < 3);

            if (transferBarrel) {
                NAlias seedAlias = new NAlias(((NGItem) barrelItems.get(0).item).name());
                for (Gob barrel : barrels) {
                    TransferToBarrel tb = new TransferToBarrel(barrel, seedAlias);
                    tb.run(gui);
                    if (!tb.isFull()) break;
                }
                // 3. Leftover to trough/cistern
                if (!gui.getInventory().getItems(seedAlias).isEmpty()) {
                    new TransferToTrough(troughs, seedAlias, cistern).run(gui);
                }
            }
        } else {
            // Nothing harvested this pass (partial harvest can leave a field with only
            // immature plants): skip the container trip entirely rather than walking over
            // to open and close it for no items.
            if (barrelItems.isEmpty() && stockpileItems.isEmpty() && unplantableItems.isEmpty() && containerItems.isEmpty()) {
                if (!barrelOnlyIfInventoryFull)
                    System.out.println("[HarvestCrop] final cleanup: no harvest items in the bag, skipping the container trip");
                return;
            }
            // The seed container holds planting material only: a product that can't be
            // planted (radishes) is dropped as on a regular field, and the bot sweeps it
            // into its pile afterwards.
            if (!unplantableItems.isEmpty()) {
                dropAllItemsOfExactName(gui, unplantableItems);
                stockpileItems.removeAll(unplantableItems);
            }
            if(!barrelOnlyIfInventoryFull || gui.getInventory().getFreeSpace() <= 7) {
                // Find all containers in the seed area
                ArrayList<Container> containers = new ArrayList<>();
                for (Gob sm : Finder.findGobs(seed.getRCArea(), new NAlias(new ArrayList<>(NContext.contcaps.keySet())))) {
                    Container cand = new Container(sm, NContext.contcaps.get(sm.ngob.name), null);
                    cand.initattr(Container.Space.class);
                    containers.add(cand);
                }

                if (containers.isEmpty())
                    throw new RuntimeException("No container found in seed area!");
                Container container = containers.get(0);

                List<WItem> allItems = new ArrayList<>();
                allItems.addAll(barrelItems);
                allItems.addAll(stockpileItems);
                allItems.addAll(containerItems);

                Set<String> processed = new HashSet<>();

                for (WItem item : allItems) {
                    String itemName = ((NGItem) item.item).name();
                    if (processed.add(itemName)) {
                        new TransferToContainer(container, new NAlias(itemName)).run(gui);
                    }
                }

                new CloseTargetContainer(container).run(gui);
            }
        }

    }

    // Tiles of the field's soil with nothing growing on them: what the replant will need.
    private int freeSoilTiles() throws InterruptedException {
        int soil = field.getTiles(new NAlias(CropRegistry.getSoilTile(crop))).size();
        return Math.max(0, soil - Finder.findGobs(field, crop).size());
    }

    private boolean hasAnyCropStage(NArea field, NAlias crop) throws InterruptedException {
        List<CropRegistry.CropStage> cropStages = CropRegistry.HARVESTABLE.getOrDefault(crop, Collections.emptyList());

        if (cropStages.isEmpty())
            return false;

        for (CropRegistry.CropStage cs : cropStages) {
            if (!stageAllowed(cs.stage))
                continue;
            if (!Finder.findGobs(field, crop, cs.stage).isEmpty())
                return true;
        }

        return false;
    }

    private boolean requiresBarrel(NAlias crop) {
        if(isQualityGrid) {
            return false;
        }

        for (CropRegistry.CropStage stage : CropRegistry.HARVESTABLE.getOrDefault(crop, Collections.emptyList())) {
            if (stage.storageBehavior == CropRegistry.StorageBehavior.BARREL) {
                return true;
            }
        }
        return false;
    }

    private void dropAllItemsOfExactName(NGameUI gui, List<WItem> targetItems) throws InterruptedException {
        if(!targetItems.isEmpty()) {
            String targetName = ((NGItem) targetItems.get(0).item).name();

            ArrayList<WItem> items = gui.getInventory().getWItems(dropAlias(crop, targetName));

            for (WItem item : items) {
                NUtils.drop(item);
            }
        }
    }

    // The drop matches every item whose name contains the target's - on purpose, as that also
    // sheds by-products such as Beetroot Leaves (and the seeds of leek/carrot/turnip, which those
    // bots have always lost this way). A product that can't be replanted is the exception: it
    // spares the crop's other registered products, since "Radish Seeds" are the only way to
    // resow a radish field.
    static NAlias dropAlias(NAlias crop, String targetName) {
        List<CropRegistry.CropStage> stages = CropRegistry.HARVESTABLE.getOrDefault(crop, Collections.emptyList());
        boolean unplantable = false;
        for (CropRegistry.CropStage stage : stages) {
            if (!stage.plantable && stage.result.keys.contains(targetName))
                unplantable = true;
        }
        if (!unplantable)
            return new NAlias(targetName);

        ArrayList<String> siblings = new ArrayList<>();
        for (CropRegistry.CropStage stage : stages) {
            for (String key : stage.result.keys) {
                if (!targetName.toLowerCase().contains(key.toLowerCase()))
                    siblings.add(key);
            }
        }
        return new NAlias(Collections.singletonList(targetName), siblings);
    }
}
