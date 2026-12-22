package nurgling.actions.bots.registry;

import nurgling.actions.*;
import nurgling.actions.bots.farmers.PumpkinFarmer;
import nurgling.actions.bots.*;
import nurgling.actions.bots.CarrotFarmerQ;
import nurgling.actions.bots.silk.RefillSilkwormFeedingCupboards;
import nurgling.actions.bots.silk.SilkProductionBot;
import nurgling.actions.bots.cheeseconveyor.CheeseConveyorBot;
import nurgling.actions.bots.areamover.AreaMoverBot;
import nurgling.actions.bots.drinker.DrinkerBot;
import nurgling.actions.bots.blueprint.BlueprintBuilder;
import nurgling.actions.bots.CollectSwillInArea;
import nurgling.actions.bots.swillpiles.SwillPilesToTroughsBot;
import nurgling.actions.bots.farmers.WheatFarmer;
import nurgling.actions.bots.farmers.YellowOnionFarmer;
import nurgling.actions.bots.farmers.WhiteOnionFarmer;
import nurgling.actions.bots.farmers.WatermelonFarmer;
import nurgling.actions.bots.farmers.RadishFarmer;
import nurgling.actions.bots.farmers.StringGrassFarmer;
import nurgling.actions.bots.farmers.WildKaleFarmer;
import nurgling.actions.bots.farmers.WildOnionFarmer;
import nurgling.actions.bots.farmers.WildTuberFarmer;
import nurgling.actions.bots.farmers.WildFlowerFarmer;
import nurgling.actions.test.*;
import nurgling.actions.bots.pickling.PicklingBot;
import nurgling.bots.ChunkNavNavigatorBot;

import java.util.*;
import java.util.stream.Collectors;

public class BotRegistry {
    // Copy-on-write: plugins may register while the UI thread is reading the list.
    private static final List<BotDescriptor> bots = new java.util.concurrent.CopyOnWriteArrayList<>();
    // Declared before the static block below, which fills it.
    private static final Map<BotDescriptor.BotType, List<String>> groupOrder = new EnumMap<>(BotDescriptor.BotType.class);

    static {
        // NAVIGATION
        bots.add(new BotDescriptor(
                "goto_area",
                BotDescriptor.BotType.UTILS,
                "Go to area",
                "Global PF navigate to an area id",
                true,
                false,
                GotoArea.class,
                "goto",
                false
        ));
        bots.add(new BotDescriptor(
                "hearthfire",
                BotDescriptor.BotType.UTILS,
                "Travel to Hearthfire",
                "Travel to Hearthfire",
                true,
                false,
                TravelToHearthFire.class,
                "tohome",
                false
        ));
        bots.add(new BotDescriptor(
                "wait_bot",
                BotDescriptor.BotType.UTILS,
                "Wait",
                "Waits for a specified duration (hh:mm:ss)",
                true,
                false,
                WaitBot.class,
                "pause",
                false
        ));
        bots.add(new BotDescriptor(
                "set_speed",
                BotDescriptor.BotType.UTILS,
                "bot.set_speed.title",
                "bot.set_speed.desc",
                true,
                false,
                SetSpeedBot.class,
                "speed",
                false
        ));
        bots.add(new BotDescriptor(
                "autocraft_bot",
                BotDescriptor.BotType.UTILS,
                "Autocraft",
                "Automatically crafts items using a saved preset",
                true,
                false,
                AutocraftBot.class,
                "autocraft",
                false
        ));
        bots.add(new BotDescriptor(
                "maintain_stock_bot",
                BotDescriptor.BotType.UTILS,
                "Maintain Stock",
                "Maintains a target stock level by counting items in an area and crafting as needed",
                true,
                false,
                MaintainStockBot.class,
                "maintainstock",
                false
        ));

        // RESOURCES (using localization keys: bot.<id>.title and bot.<id>.desc)
        bots.add(new BotDescriptor("choper", BotDescriptor.BotType.RESOURCES, "bot.chopper.title", "bot.chopper.desc", false, true, Chopper.class, "choper", false));
        bots.add(new BotDescriptor("chipper", BotDescriptor.BotType.RESOURCES, "bot.chipper.title", "bot.chipper.desc", false, true, Chipper.class, "chipper", false));
        bots.add(new BotDescriptor("pblocks", BotDescriptor.BotType.RESOURCES, "bot.pblocks.title", "bot.pblocks.desc", false, true, PrepareBlocks.class, "pblocks", false));
        bots.add(new BotDescriptor("pboards", BotDescriptor.BotType.RESOURCES, "bot.pboards.title", "bot.pboards.desc", false, true, PrepareBoards.class, "pboards", false));
        bots.add(new BotDescriptor("clay", BotDescriptor.BotType.RESOURCES, "bot.clay.title", "bot.clay.desc", false, true, ClayDigger.class, "clay", true));
        bots.add(new BotDescriptor("bark", BotDescriptor.BotType.RESOURCES, "bot.bark.title", "bot.bark.desc", false, true, CollectBark.class, "bark", false));
        bots.add(new BotDescriptor("bough", BotDescriptor.BotType.RESOURCES, "bot.bough.title", "bot.bough.desc", false, true, CollectBough.class, "bough", false));
        bots.add(new BotDescriptor("leaf", BotDescriptor.BotType.RESOURCES, "bot.leaf.title", "bot.leaf.desc", false, true, CollectLeaf.class, "leaf", false));
        bots.add(new BotDescriptor("leaf_zone", BotDescriptor.BotType.RESOURCES, "bot.leaf_zone.title", "bot.leaf_zone.desc", true, true, CollectLeafZone.class, "leaf_zone", false));
        bots.add(new BotDescriptor("lp_gatherer", BotDescriptor.BotType.RESOURCES, "bot.lp_gatherer.title", "bot.lp_gatherer.desc", true, true, LpGatherer.class, "lp_gatherer", false));
        bots.add(new BotDescriptor("fisher", BotDescriptor.BotType.RESOURCES, "bot.fisher.title", "bot.fisher.desc", false, true, Fishing.class, "fisher", true));
        bots.add(new BotDescriptor("boatfisher", BotDescriptor.BotType.RESOURCES, "bot.boatfisher.title", "bot.boatfisher.desc", false, true, nurgling.actions.bots.boatfishing.BoatFisher.class, "boatfisher", false));
        bots.add(new BotDescriptor("plower", BotDescriptor.BotType.RESOURCES, "bot.plower.title", "bot.plower.desc", false, true, Plower.class, "plower", true));
        bots.add(new BotDescriptor("plant_trees", BotDescriptor.BotType.RESOURCES, "bot.plant_trees.title", "bot.plant_trees.desc", false, true, PlantTrees.class, "treePlanter", false));
        bots.add(new BotDescriptor("blueprint_tree_planter", BotDescriptor.BotType.RESOURCES, "bot.blueprint_tree_planter.title", "bot.blueprint_tree_planter.desc", false, true, BlueprintTreePlanter.class, "treegardener", false));
        bots.add(new BotDescriptor("boughbee", BotDescriptor.BotType.RESOURCES, "bot.boughbee.title", "bot.boughbee.desc", false, true, BoughBee.class, "boughpyre", false));
        bots.add(new BotDescriptor("forager", BotDescriptor.BotType.RESOURCES, "bot.forager.title", "bot.forager.desc", true, true, Forager.class, "forager", false));
        bots.add(new BotDescriptor("masterminer", BotDescriptor.BotType.RESOURCES, "bot.masterminer.title", "bot.masterminer.desc", false, true, MasterMiner.class, "masterminer", false));
        bots.add(new BotDescriptor("tunneling", BotDescriptor.BotType.RESOURCES, "Tunneling Bot", "Digs tunnels with support placement, or use 'No Support' mode for minesweeper-guided mining without supports.", false, true, TunnelingBot.class, "tunelling", false));
        bots.add(new BotDescriptor("tickbot", BotDescriptor.BotType.RESOURCES, "bot.tick.title", "bot.tick.desc", true, true, TickBot.class, "tick", false));

        // PRODUCTIONS
        bots.add(new BotDescriptor("smelter", BotDescriptor.BotType.PRODUCTIONS, "Smelter", "Smelts ore.", true, true, SmelterAction.class, "smelter", false));
        bots.add(new BotDescriptor("backer", BotDescriptor.BotType.PRODUCTIONS, "Baker", "Bakes stuff.", true, true, BakerAction.class, "backer", false));
        bots.add(new BotDescriptor("ugardenpot", BotDescriptor.BotType.PRODUCTIONS, "Ungarden Pot", "Ungardens pots.", true, true, UnGardentPotAction.class, "ugardenpot", true));
        bots.add(new BotDescriptor("butcher", BotDescriptor.BotType.PRODUCTIONS, "Butcher", "Butchers animals.", true, true, Butcher.class, "butcher", false));
        bots.add(new BotDescriptor("hides", BotDescriptor.BotType.PRODUCTIONS, "Handle hides.", "Handles hides.", true, true, DFrameHidesAction.class, "hides", false));
        bots.add(new BotDescriptor("dryedfish", BotDescriptor.BotType.PRODUCTIONS, "Dry Fish", "Dries fish on drying frames.", true, true, DFrameFishAction.class, "dryedfish", false));
        bots.add(new BotDescriptor("fishroast", BotDescriptor.BotType.PRODUCTIONS, "Spit Roast", "Roasts fish.", false, true, FriedFish.class, "fishroast", true));
        bots.add(new BotDescriptor("leather", BotDescriptor.BotType.PRODUCTIONS, "Leather Action", "Makes leather.", true, true, LeatherAction.class, "leather", false));
        bots.add(new BotDescriptor("gelatin", BotDescriptor.BotType.PRODUCTIONS, "Gelatin", "Crafts gelatin from hides. Fills inventory with hides from readyHides zone and crafts.", true, true, GelatinAction.class, "gelatin", false));
        bots.add(new BotDescriptor("smoking", BotDescriptor.BotType.PRODUCTIONS, "Smoking", "Smokes stuff.", false, true, Smoking.class, "smoking", true));
        bots.add(new BotDescriptor("tarkiln", BotDescriptor.BotType.PRODUCTIONS, "Tarkiln Action", "Burns stuff in tarkiln.", true, true, TarkilnAction.class, "tarkiln", false));
        bots.add(new BotDescriptor("tabaco", BotDescriptor.BotType.PRODUCTIONS, "Tabaco Action", "Processes tabaco.", true, true, TabacoAction.class, "tabaco", false));
        bots.add(new BotDescriptor("brick", BotDescriptor.BotType.PRODUCTIONS, "Bricks Action", "Makes bricks.", true, true, BricksAction.class, "brick", true));
        bots.add(new BotDescriptor("branch", BotDescriptor.BotType.PRODUCTIONS, "Branch Action", "Processes branches.", true, true, BranchAction.class, "branch", false));
        bots.add(new BotDescriptor("wrap", BotDescriptor.BotType.PRODUCTIONS, "Wrap Action", "Wraps items.", true, true, WrapAction.class, "wrap", true));
        bots.add(new BotDescriptor("bonestoash", BotDescriptor.BotType.PRODUCTIONS, "Bone Ash", "Burns bones to ash.", true, true, BoneAshAction.class, "bonestoash", true));
        bots.add(new BotDescriptor("ash", BotDescriptor.BotType.PRODUCTIONS, "Block Ash", "Blocks ash.", true, true, BlockAshAction.class, "ash", false));
        bots.add(new BotDescriptor("ovenash", BotDescriptor.BotType.PRODUCTIONS, "bot.ovenash.title", "bot.ovenash.desc", true, true, OvenAshAction.class, "ovenash", false));
        bots.add(new BotDescriptor("lye", BotDescriptor.BotType.PRODUCTIONS, "Lye Boiler", "Boils lye.", true, true, LyeBoiler.class, "lye", false));
        bots.add(new BotDescriptor("steel", BotDescriptor.BotType.PRODUCTIONS, "Steel Action", "Makes steel.", true, true, SteelAction.class, "steel", false));
        bots.add(new BotDescriptor("fineryforge", BotDescriptor.BotType.PRODUCTIONS, "Forging ", "Forging.", true, true, FFAction.class, "fineryforge", false));
        bots.add(new BotDescriptor("irrlight", BotDescriptor.BotType.PRODUCTIONS, "Irrlight Farmer", "Cycles a metal bar into nuggets and back at a lit crucible to call Irrlights, and catches every one that spawns.", false, true, IrrlightBot.class, "irrlight", false));
        bots.add(new BotDescriptor("smokering", BotDescriptor.BotType.PRODUCTIONS, "Smokering Farmer", "Smokes Pipestuff from the equipped Bull Pipe and catches every Smokering and Smokeship that appears; refills from a Pipestuff barrel and stops below 50% HP.", false, true, SmokeringBot.class, "smokering", false));

        // Silk
        bots.add(new BotDescriptor("mulberry_leaf_refiller", BotDescriptor.BotType.PRODUCTIONS, "Refill silkworm cupboards with mulberry leafs", "Refill silkworm cupboards with mulberry leafs.", true, true, RefillSilkwormFeedingCupboards.class, "mulberry_leaf", false));
        bots.add(new BotDescriptor("silk_production", BotDescriptor.BotType.PRODUCTIONS, "bot.silkworm_cocoon.title", "bot.silkworm_cocoon.desc", true, true, SilkProductionBot.class, "silkworm_cocoon", false));

        bots.add(new BotDescriptor("pickling", BotDescriptor.BotType.PRODUCTIONS, "Pickling Bot", "Complete automated pickling system. Manages brine levels, fills jars with fresh vegetables, extracts ready pickled items, and maintains continuous production cycle.", true, true, PicklingBot.class, "pickle", true));
        bots.add(new BotDescriptor("grapejuicer", BotDescriptor.BotType.PRODUCTIONS, "Grape Juicer", "Presses grapes in extraction press and fills barrels with grape juice.", true, true, GrapeJuicer.class, "grapejuicer", false));

        // BATTLE
        bots.add(new BotDescriptor("reagro", BotDescriptor.BotType.BATTLE, "Reagro", "Reagros enemies.", true, true, Reagro.class, "reagro", false));
        bots.add(new BotDescriptor("attacknearcurs", BotDescriptor.BotType.BATTLE, "Aggro Near Cursor", "Aggros near cursor.", true, true, AggroNearCurs.class, "attacknearcurs", false));
        bots.add(new BotDescriptor("attacknear", BotDescriptor.BotType.BATTLE, "Aggro Nearest", "Aggros nearest enemy.", true, true, AggroNearest.class, "attacknear", false));
        bots.add(new BotDescriptor("attacknearborka", BotDescriptor.BotType.BATTLE, "Aggro Nearest Borka", "Aggros nearest Borka.", true, true, AggroNearestBorka.class, "attacknearborka", false));
        bots.add(new BotDescriptor("attackall", BotDescriptor.BotType.BATTLE, "Attack All", "Attacks all enemies.", true, true, AttackAll.class, "attackall", false));
        bots.add(new BotDescriptor("taming", BotDescriptor.BotType.BATTLE, "Tame an animal", "Attacks the nearest animal waiting to be tamed, allows it to escape. Ties the animal on a rope if the corresponding setting is set. Fighting on your own", false, true, TaimingAnimal.class, "taming", false));
        bots.add(new BotDescriptor("combatdist", BotDescriptor.BotType.BATTLE, "Combat Distance Tool", "Opens a window to manage combat distance. Shows current distance to target, allows manual distance input, and auto-calculates optimal kiting distance based on enemy type and vehicle.", false, true, CombatDistanceTool.class, "combatdist", false));
        bots.add(new BotDescriptor("quickbarrage", BotDescriptor.BotType.BATTLE, "bot.quickbarrage.title", "bot.quickbarrage.desc", false, true, QuickBarrageBot.class, "quickbarrage", false));
        bots.add(new BotDescriptor("shoottarget", BotDescriptor.BotType.BATTLE, "bot.shoottarget.title", "bot.shoottarget.desc", false, true, ShootTarget.class, "shoottarget", false));

        // FARMING
        bots.add(new BotDescriptor("turnip", BotDescriptor.BotType.FARMING, "Turnip Farmer", "Automatically harvests and replants turnips.", true, true, nurgling.actions.bots.farmers.TurnipsFarmer.class, "turnip", false));
        bots.add(new BotDescriptor("carrot", BotDescriptor.BotType.FARMING, "Carrot Farmer", "Automatically harvests and replants carrots.", true, true, nurgling.actions.bots.farmers.CarrotFarmer.class, "carrot", false));
        bots.add(new BotDescriptor("beetroot", BotDescriptor.BotType.FARMING, "Beetroot Farmer", "Automatically harvests and replants beetroots.", true, true, nurgling.actions.bots.farmers.BeetrootFarmer.class, "beetroot", false));
        bots.add(new BotDescriptor("red_onion", BotDescriptor.BotType.FARMING, "Red Onion Farmer", "Automatically harvests and replants red onions.", true, true, nurgling.actions.bots.farmers.RedOnionFarmer.class, "red_onion", false));
        bots.add(new BotDescriptor("yellow_onion", BotDescriptor.BotType.FARMING, "Yellow Onion Farmer", "Automatically harvests and replants yellow onions.", true, true, YellowOnionFarmer.class, "yellow_onion", false));
        bots.add(new BotDescriptor("white_onion", BotDescriptor.BotType.FARMING, "bot.white_onion.title", "bot.white_onion.desc", true, true, WhiteOnionFarmer.class, "white_onion", false));
        bots.add(new BotDescriptor("leek", BotDescriptor.BotType.FARMING, "Leek Farmer", "Automatically harvests and replants leek.", true, true, nurgling.actions.bots.farmers.LeekFarmer.class, "leek", false));
        bots.add(new BotDescriptor("radish", BotDescriptor.BotType.FARMING, "bot.radish.title", "bot.radish.desc", true, true, RadishFarmer.class, "radish", false));
        bots.add(new BotDescriptor("champignon", BotDescriptor.BotType.FARMING, "bot.champignon.title", "bot.champignon.desc", true, true, nurgling.actions.bots.farmers.ChampignonFarmer.class, "champignon", false));
        bots.add(new BotDescriptor("garlic", BotDescriptor.BotType.FARMING, "Garlic Farmer", "Automatically harvests and replants garlic.", true, true, nurgling.actions.bots.farmers.GarlicFarmer.class, "garlic", false));
        bots.add(new BotDescriptor("hemp", BotDescriptor.BotType.FARMING, "Hemp Farmer", "Automatically harvests and replants hemp.", true, true, nurgling.actions.bots.farmers.HempFarmer.class, "hemp", false));
        bots.add(new BotDescriptor("flax", BotDescriptor.BotType.FARMING, "Flax Farmer", "Automatically harvests and replants flax.", true, true, nurgling.actions.bots.farmers.FlaxFarmer.class, "flax", false));
        bots.add(new BotDescriptor("lettuce", BotDescriptor.BotType.FARMING, "Lettuce Farmer", "Automatically harvests and replants lettuce.", true, true, nurgling.actions.bots.farmers.LettuceFarmer.class, "lettuce", true));
        bots.add(new BotDescriptor("green_kale", BotDescriptor.BotType.FARMING, "Green Kale Farmer", "Automatically harvests and replants green kale.", true, true, nurgling.actions.bots.farmers.GreenKaleFarmer.class, "green_kale", false));
        bots.add(new BotDescriptor("pumpkin", BotDescriptor.BotType.FARMING, "Pumpkin Farmer", "Automatically harvests and replants pumpkins.", true, true, PumpkinFarmer.class, "pumpkin", true));
        bots.add(new BotDescriptor("watermelon", BotDescriptor.BotType.FARMING, "bot.watermelon.title", "bot.watermelon.desc", true, true, WatermelonFarmer.class, "watermelon", true));
        bots.add(new BotDescriptor("barley", BotDescriptor.BotType.FARMING, "Barley Farmer", "Automatically harvests and replants barley.", true, true, nurgling.actions.bots.farmers.BarleyFarmer.class, "barley", false));
        bots.add(new BotDescriptor("millet", BotDescriptor.BotType.FARMING, "Millet Farmer", "Automatically harvests and replants millet.", true, true, nurgling.actions.bots.farmers.MilletFarmer.class, "millet", false));
        bots.add(new BotDescriptor("wheat", BotDescriptor.BotType.FARMING, "Wheat Farmer", "Automatically harvests and replants wheat.", true, true, WheatFarmer.class, "wheat", false));
        bots.add(new BotDescriptor("poppy", BotDescriptor.BotType.FARMING, "Poppy Farmer", "Automatically harvests and replants poppies.", true, true, nurgling.actions.bots.farmers.PoppyFarmer.class, "poppy", true));
        bots.add(new BotDescriptor("pipeweed", BotDescriptor.BotType.FARMING, "Pipeweed Farmer", "Automatically harvests and replants pipeweed.", true, true, nurgling.actions.bots.farmers.PipeweedFarmer.class, "pipeweed", false));
        bots.add(new BotDescriptor("grape", BotDescriptor.BotType.FARMING, "Grape Farmer", "Automatically harvests grapes from trellis.", true, true, GrapeFarmer.class, "grape", false));
        bots.add(new BotDescriptor("hops", BotDescriptor.BotType.FARMING, "Hops Farmer", "Automatically harvests hops from trellis.", true, true, HopsFarmer.class, "hops", false));
        bots.add(new BotDescriptor("peppercorn", BotDescriptor.BotType.FARMING, "Peppercorn Farmer", "Automatically harvests peppercorn from trellis.", true, true, PeppercornFarmer.class, "peppercorn", false));
        bots.add(new BotDescriptor("pea", BotDescriptor.BotType.FARMING, "Pea Farmer", "Automatically harvests and replants peas.", true, true, PeaFarmer.class, "pea", false));
        bots.add(new BotDescriptor("cucumber", BotDescriptor.BotType.FARMING, "Cucumber Farmer", "Automatically harvests and replants cucumbers.", true, true, CucumberFarmer.class, "cucumber", false));
        bots.add(new BotDescriptor("stringgrass", BotDescriptor.BotType.FARMING, "String Grass Farmer", "Automatically harvests and replants string grass.", true, true, StringGrassFarmer.class, "stringgrass", false));
        bots.add(new BotDescriptor("wildkale", BotDescriptor.BotType.FARMING, "Wild Kale Farmer", "Automatically harvests and replants wild kale.", true, true, WildKaleFarmer.class, "wildkale", false));
        bots.add(new BotDescriptor("wildonion", BotDescriptor.BotType.FARMING, "Wild Onion Farmer", "Automatically harvests and replants wild onions.", true, true, WildOnionFarmer.class, "wildonion", false));
        bots.add(new BotDescriptor("wildtuber", BotDescriptor.BotType.FARMING, "Wild Tuber Farmer", "Automatically harvests and replants wild tubers.", true, true, WildTuberFarmer.class, "wildtuber", false));
        bots.add(new BotDescriptor("wildgourd", BotDescriptor.BotType.FARMING, "Wild Gourd Farmer", "Automatically harvests wild gourds from trellis.", true, true, WildGourdFarmer.class, "wildgourd", false));
        bots.add(new BotDescriptor("wildflower", BotDescriptor.BotType.FARMING, "Wild Flower Farmer", "Automatically harvests and replants wild flowers.", true, true, WildFlowerFarmer.class, "wildflower", false));

        bots.add(new BotDescriptor("compostbin", BotDescriptor.BotType.FARMING, "Compost Bin", "Pull mulch out of compost bins.", true, true, CompostBinUnloader.class, "compostbin", false));
        bots.add(new BotDescriptor("curdingtub", BotDescriptor.BotType.FARMING, "Unload curding Tubs", "Pull curd out of curding tubs.", true, true, CurdingTubUnloader.class, "cheese_empty", false));
        bots.add(new BotDescriptor("cheese", BotDescriptor.BotType.FARMING, "Cheese Production Bot", "Process cheese orders.", true, true, CheeseProductionBot.class, "cheese", false));
        bots.add(new BotDescriptor("cheese_conveyor", BotDescriptor.BotType.FARMING, "bot.cheese_conveyor.title", "bot.cheese_conveyor.desc", true, true, CheeseConveyorBot.class, "cheese_conveyor", false));
        // Garden pot farming (harvest, fill, plant cycle)
        bots.add(new BotDescriptor("gardenpot_farmer", BotDescriptor.BotType.FARMING, "Garden Pot Farmer", "Complete garden pot farming cycle: harvests ready plants, fills with soil/water, and plants new items.", true, true, GardenPotFarmer.class, "gardenpot", false));

        // ANIMALS
        bots.add(new BotDescriptor("goats", BotDescriptor.BotType.ANIMALS, "Goat Manager", "Manages goat herds.", true, true, GoatsAction.class, "goats", false));
        bots.add(new BotDescriptor("sheeps", BotDescriptor.BotType.ANIMALS, "Sheep Manager", "Manages sheep herds.", true, true, SheepsAction.class, "sheeps", false));
        bots.add(new BotDescriptor("pigs", BotDescriptor.BotType.ANIMALS, "Pig Manager", "Manages pig herds.", true, true, PigsAction.class, "pigs", false));
        bots.add(new BotDescriptor("horses", BotDescriptor.BotType.ANIMALS, "Horse Manager", "Manages horses.", true, true, HorsesAction.class, "horses", false));
        bots.add(new BotDescriptor("cows", BotDescriptor.BotType.ANIMALS, "Cow Manager", "Manages cows.", true, true, nurgling.actions.bots.CowsAction.class, "cows", false));
        bots.add(new BotDescriptor("reindeers", BotDescriptor.BotType.ANIMALS, "Teimdeer Manager", "Manages teimdeer.", true, true, nurgling.actions.bots.DeersAction.class, "reindeers", false));
        bots.add(new BotDescriptor("chicken", BotDescriptor.BotType.ANIMALS, "Chicken Manager", "Manages chicken coops.", true, true, KFC.class, "chicken", false));
        bots.add(new BotDescriptor("duck", BotDescriptor.BotType.ANIMALS, "bot.duck.title", "bot.duck.desc", true, true, DuckMaster.class, "duck", false));
        bots.add(new BotDescriptor("rabbit", BotDescriptor.BotType.ANIMALS, "Rabbit Manager", "Manages rabbit hutches.", true, true, RabbitMaster.class, "rabbit", false));
        bots.add(new BotDescriptor("bee", BotDescriptor.BotType.ANIMALS, "Beehive Manager", "Collects honey and wax from beehives.", true, true, HoneyAndWaxCollector.class, "bee", false));
        bots.add(new BotDescriptor("trufflepig", BotDescriptor.BotType.ANIMALS, "Truffle Pig Hunter", "Hunt truffles with a leashed pig along a defined path.", true, true, TrufflePigHunter.class, "trufflepig", false));

        // FARMING QUALITY
        bots.add(new BotDescriptor("turnipq", BotDescriptor.BotType.FARMING_QUALITY, "Turnip Farmer Quality", "Automatically harvests and replants turnips in X*Y cell patches.", true, true, TurnipsFarmerQ.class, "turnipq", false));
        bots.add(new BotDescriptor("carrotq", BotDescriptor.BotType.FARMING_QUALITY, "Carrot Farmer Quality", "Automatically harvests and replants carrots in X*Y cell patches.", true, true, CarrotFarmerQ.class, "carrotq", false));
        bots.add(new BotDescriptor("beetrootq", BotDescriptor.BotType.FARMING_QUALITY, "Beetroot Farmer Quality", "Automatically harvests and replants beetroot in X*Y cell patches.", true, true, BeetrootFarmerQ.class, "beetrootq", false));
        bots.add(new BotDescriptor("red_onionq", BotDescriptor.BotType.FARMING_QUALITY, "Red Onion Farmer Quality", "Automatically harvests and replants red onions in X*Y cell patches.", true, true, RedOnionFarmerQ.class, "red_onionq", false));
        bots.add(new BotDescriptor("yellow_onionq", BotDescriptor.BotType.FARMING_QUALITY, "Yellow Onion Farmer Quality", "Automatically harvests and replants yellow onions in X*Y cell patches.", true, true, YellowOnionFarmerQ.class, "yellow_onionq", false));
        bots.add(new BotDescriptor("white_onionq", BotDescriptor.BotType.FARMING_QUALITY, "bot.white_onionq.title", "bot.white_onionq.desc", true, true, WhiteOnionFarmerQ.class, "white_onionq", false));
        bots.add(new BotDescriptor("leekq", BotDescriptor.BotType.FARMING_QUALITY, "Leek Farmer Quality", "Automatically harvests and replants leek in X*Y cell patches.", true, true, LeekFarmerQ.class, "leekq", false));
        bots.add(new BotDescriptor("radishq", BotDescriptor.BotType.FARMING_QUALITY, "bot.radishq.title", "bot.radishq.desc", true, true, RadishFarmerQ.class, "radishq", false));
        bots.add(new BotDescriptor("champignonq", BotDescriptor.BotType.FARMING_QUALITY, "bot.champignonq.title", "bot.champignonq.desc", true, true, ChampignonFarmerQ.class, "champignonq", false));
        bots.add(new BotDescriptor("garlicq", BotDescriptor.BotType.FARMING_QUALITY, "Garlic Farmer Quality", "Automatically harvests and replants garlic in X*Y cell patches.", true, true, GarlicFarmerQ.class, "garlicq", false));
        bots.add(new BotDescriptor("hempq", BotDescriptor.BotType.FARMING_QUALITY, "Hemp Farmer Quality", "Automatically harvests and replants hemp in X*Y cell patches.", true, true, HempFarmerQ.class, "hempq", false));
        bots.add(new BotDescriptor("flaxq", BotDescriptor.BotType.FARMING_QUALITY, "Flax Farmer Quality", "Automatically harvests and replants flax in X*Y cell patches.", true, true, FlaxFarmerQ.class, "flaxq", false));
        bots.add(new BotDescriptor("green_kaleq", BotDescriptor.BotType.FARMING_QUALITY, "Green Kale Farmer Quality", "Automatically harvests and replants green kale in X*Y cell patches.", true, true, GreenKaleFarmerQ.class, "green_kaleq", false));
        bots.add(new BotDescriptor("lettuceq", BotDescriptor.BotType.FARMING_QUALITY, "Lettuce Farmer Quality", "Automatically harvests and replants lettuce in X*Y cell patches.", true, true, LettuceFarmerQ.class, "lettuceq", false));
        bots.add(new BotDescriptor("pumpkinq", BotDescriptor.BotType.FARMING_QUALITY, "Pumpkin Farmer Quality", "Automatically harvests and replants pumpkins in X*Y cell patches.", true, true, PumpkinFarmerQ.class, "pumpkinq", false));
        bots.add(new BotDescriptor("watermelonq", BotDescriptor.BotType.FARMING_QUALITY, "bot.watermelonq.title", "bot.watermelonq.desc", true, true, WatermelonFarmerQ.class, "watermelonq", false));

        bots.add(new BotDescriptor("barleyq", BotDescriptor.BotType.FARMING_QUALITY, "Barley Farmer Quality", "Automatically harvests and replants barley in X*Y cell patches.", true, true, BarleyFarmerQ.class, "barleyq", false));
        bots.add(new BotDescriptor("milletq", BotDescriptor.BotType.FARMING_QUALITY, "Millet Farmer Quality", "Automatically harvests and replants millet in X*Y cell patches.", true, true, MilletFarmerQ.class, "milletq", false));
        bots.add(new BotDescriptor("wheatq", BotDescriptor.BotType.FARMING_QUALITY, "Wheat Farmer Quality", "Automatically harvests and replants wheat in X*Y cell patches.", true, true, WheatFarmerQ.class, "wheatq", false));
        bots.add(new BotDescriptor("poppyq", BotDescriptor.BotType.FARMING_QUALITY, "Poppy Farmer Quality", "Automatically harvests and replants poppy in X*Y cell patches.", true, true, PoppyFarmerQ.class, "poppyq", false));
        bots.add(new BotDescriptor("pipeweedq", BotDescriptor.BotType.FARMING_QUALITY, "Pipeweed Farmer Quality", "Automatically harvests and replants pipeweed in X*Y cell patches.", true, true, PipeweedFarmerQ.class, "pipeweedq", false));

        // UTILS
        bots.add(new BotDescriptor("calculators", BotDescriptor.BotType.UTILS, "bot.calculators.title", "bot.calculators.desc", false, true, CalculatorsTool.class, "calculators", false));
        bots.add(new BotDescriptor("equipment_bot", BotDescriptor.BotType.UTILS, "Equipment Bot", "Equip items from a saved preset.", true, false, EquipmentBot.class, "shieldsword", false));
        bots.add(new BotDescriptor("shieldsword", BotDescriptor.BotType.UTILS, "Equip Shield/Sword", "Equips shield and sword.", true, true, EquipShieldSword.class, "shieldsword", false));
        bots.add(new BotDescriptor("filwater", BotDescriptor.BotType.UTILS, "Fill Waterskins (Select Zone)", "Fills waterskins - always prompts to select water zone.", false, true, FillWaterskins.class, "filwater", false));
        bots.add(new BotDescriptor("filwaterzone", BotDescriptor.BotType.UTILS, "Fill Waterskins (Global Zone)", "Fills waterskins using global water zone with chunk navigation.", true, true, FillWaterskinsGlobal.class, "filwaterzone", false));
        bots.add(new BotDescriptor("unbox", BotDescriptor.BotType.UTILS, "Free Containers", "Frees containers in area.", false, true, FreeContainersInArea.class, "unbox", false));
        bots.add(new BotDescriptor("unbox_zone", BotDescriptor.BotType.UTILS, "Free Containers in Unbox Zone", "Automatically navigates to unbox zone and frees containers.", true, true, FreeContainersInUnboxZone.class, "unbox_zone", false));
        bots.add(new BotDescriptor("sort_containers", BotDescriptor.BotType.UTILS, "Sort Containers in Area", "Sorts all items across containers in a selected area.", false, true, SortContainersInArea.class, "sort_containers", false));
        bots.add(new BotDescriptor("area_mover", BotDescriptor.BotType.UTILS, "bot.area_mover.title", "bot.area_mover.desc", true, true, AreaMoverBot.class, "area_mover", false));
        bots.add(new BotDescriptor("water_cheker", BotDescriptor.BotType.UTILS, "Check Water", "Checks water.", false, true, CheckWater.class, "water_cheker", false));
        bots.add(new BotDescriptor("pave_areas", BotDescriptor.BotType.UTILS, "Pave Areas", "Paves every area with the Paving specialisation, fetching its configured stone from that stone's Take area.", false, true, PaveAreas.class, "paver", false));
        bots.add(new BotDescriptor("clay_cheker", BotDescriptor.BotType.UTILS, "Check Clay", "Checks clay.", false, true, CheckClay.class, "clay_cheker", true));
        bots.add(new BotDescriptor("clover", BotDescriptor.BotType.UTILS, "Feed Clover", "Feeds clover.", false, true, FeedClover.class, "clover", false));
        bots.add(new BotDescriptor("collectalltopile", BotDescriptor.BotType.UTILS, "Collect To Pile", "Collects same items from earth.", false, true, CollectSameItemsFromEarth.class, "collectalltopile", false));
        bots.add(new BotDescriptor("worldexplorer", BotDescriptor.BotType.UTILS, "bot.worldexplorer.title", "bot.worldexplorer.desc", false, true, WorldExplorer.class, "worldexplorer", true));
        bots.add(new BotDescriptor("riverexplorer", BotDescriptor.BotType.UTILS, "bot.riverexplorer.title", "bot.riverexplorer.desc", false, true, RiverExplorer.class, "riverexplorer", true));
        bots.add(new BotDescriptor("lift", BotDescriptor.BotType.UTILS, "Transfer Liftable (Select Zone)", "Lifts items - always prompts for input zone selection.", false, true, TransferLiftable.class, "lift", false));
        bots.add(new BotDescriptor("lift_global", BotDescriptor.BotType.UTILS, "Transfer Liftable (Global Zone)", "Lifts items using global zones with chunk navigation.", true, true, TransferLiftableGlobal.class, "liftzone", false));
        bots.add(new BotDescriptor("loading", BotDescriptor.BotType.UTILS, "Transfer To Vehicle", "Loads vehicle.", false, true, TransferToVeh.class, "loading", false));
        bots.add(new BotDescriptor("unloading", BotDescriptor.BotType.UTILS, "Transfer From Vehicle", "Unloads vehicle.", false, true, TransferFromVeh.class, "unloading", false));
        bots.add(new BotDescriptor("swap", BotDescriptor.BotType.UTILS, "Swap Vehicles", "Swaps between vehicles.", false, true, TransferFromVehToVeh.class, "swap", false));
        bots.add(new BotDescriptor("eater", BotDescriptor.BotType.UTILS, "Eating bot", "Eat in the food area.", true, true, Eater.class, "eater", false));
        bots.add(new BotDescriptor("drinker", BotDescriptor.BotType.UTILS, "bot.drinker.title", "bot.drinker.desc", true, true, DrinkerBot.class, "drinker", false));
        bots.add(new BotDescriptor("zoneminer", BotDescriptor.BotType.UTILS, "Mine in area", "Mine rocks in the area.", false, true, MineAction.class, "zoneminer", true));
        bots.add(new BotDescriptor("bed", BotDescriptor.BotType.UTILS, "Go to bed", "Go to any free bed in a bed area nearby.", true, false, Sleep.class, "bed", false));
        bots.add(new BotDescriptor("soil", BotDescriptor.BotType.UTILS, "Create piles with soil", "Create piles with soil in area.", false, true, CreateSoilPiles.class, "soil", false));
        bots.add(new BotDescriptor("destroy", BotDescriptor.BotType.UTILS, "Destroyer", "Destroy objects in area.", false, true, Destroyer.class, "destroy", false));
        bots.add(new BotDescriptor("destroytrellisplants", BotDescriptor.BotType.UTILS, "Destroy Trellis Plants", "Destroys all trellis plants in selected area.", false, true, DestroyTrellisPlants.class, "trellis_cleaner", false));
        bots.add(new BotDescriptor("flag", BotDescriptor.BotType.UTILS, "Survey Supporter", "Survey Supporter.", false, true, SurveySupport.class, "flag", false));
        bots.add(new BotDescriptor("leveler", BotDescriptor.BotType.UTILS, "bot.leveler.title", "bot.leveler.desc", true, true, Leveler.class, "leveler", false));

        bots.add(new BotDescriptor("dream_catcher", BotDescriptor.BotType.UTILS, "Collect dreams", "Collect dreams from all dream catchers in a dream catcher area.", true, true, CollectDreams.class, "dream_catcher", false));
        bots.add(new BotDescriptor("bugs", BotDescriptor.BotType.UTILS, "Catch bugs", "Catch bugs around player.", false, true, CatchBugsAround.class, "bugs", false));
        bots.add(new BotDescriptor("freeinv", BotDescriptor.BotType.UTILS, "Free inventory", "Free inventory with Area system.", true, true, FreeInvBot.class, "freeinv", false));
        bots.add(new BotDescriptor("travellerssack", BotDescriptor.BotType.UTILS, "Equip travellers sacks", "Equip travellers sacks.", false, true, EquipTravellersSacksFromBelt.class, "travellerssack", false));
        bots.add(new BotDescriptor("studytable", BotDescriptor.BotType.UTILS, "bot.studytable.title", "bot.studytable.desc", true, true, StudyDeskFiller.class, "studytable", false));
        // Same class as "studytable" (fillAll=false) - allowedAsStepInScenario=false since
        // schedules pick this via that step's own All/Just Owned setting instead (StepSettingsPanel).
        bots.add(new BotDescriptor("studytable_nearest", BotDescriptor.BotType.UTILS, "bot.studytable_nearest.title", "bot.studytable_nearest.desc", false, true, StudyDeskFiller.class, "studytable_nearest", false, Map.of("fillAll", false)));
        bots.add(new BotDescriptor("swill_collector", BotDescriptor.BotType.UTILS, "Swill Collector", "Collects swill items from area and feeds to troughs/cisterns.", false, true, CollectSwillToTrough.class, "swillcollector", false));
        bots.add(new BotDescriptor("swill_to_trough", BotDescriptor.BotType.UTILS, "Swill To Trough", "Collects swill from area to selected trough (click to select).", false, true, CollectSwillInArea.class, "swillzone", false));
        bots.add(new BotDescriptor("swill_piles_to_troughs", BotDescriptor.BotType.UTILS, "bot.swill_piles.title", "bot.swill_piles.desc", true, true, SwillPilesToTroughsBot.class, "swill_piles", false));
        bots.add(new BotDescriptor("qzone", BotDescriptor.BotType.UTILS, "Quality in Zone", "Scan the quality of all typical objects in the area.", false, true, InspectQualityBot.class, "qzone", false));
        bots.add(new BotDescriptor("autoflaction", BotDescriptor.BotType.UTILS, "Auto Flower Action", "Perform the specified flower pop-up menu action for all objects in the area.", false, true, AutoFlowerActionBot.class, "autoflaction", false));
        bots.add(new BotDescriptor("dropsoil", BotDescriptor.BotType.UTILS, "Drop Soil", "Drops soil from stockpile until there is 10 soil left in the stockpile..", false, true, SoilStockpileDropper.class, "dropsoil", false));
        bots.add(new BotDescriptor("measure_length", BotDescriptor.BotType.UTILS, "Zone Measure Tool", "Measure and mark zones on the ground. Select areas, view dimensions, and manage multiple selections.", false, true, ZoneMeasureTool.class, "measuring_length", false));
        bots.add(new BotDescriptor("fire", BotDescriptor.BotType.UTILS, "Fire Starter", "Ignites objects (Ovens, Smelters, Kilns, etc.) and refuels them if needed.", false, true, FireStarterAction.class, "fire", true));
        // Not a Scenario step - blindly toggles mount/dismount, unsafe for an unattended/rerun schedule entry.
        bots.add(new BotDescriptor("coracle", BotDescriptor.BotType.UTILS, "Coracle", "Mount or dismount a coracle.", false, true, CoracleBot.class, "coracle", false, Map.of(), true));
        bots.add(new BotDescriptor("skis", BotDescriptor.BotType.UTILS, "Wilderness Skis", "Mount or dismount wilderness skis.", true, true, SkisBot.class, "skis", false));
        // Forager-only - a gate along a route is a per-waypoint concern, not a general Scenario step.
        bots.add(new BotDescriptor("gate", BotDescriptor.BotType.UTILS, "Open/Close Gate", "Opens or closes the nearest gate, per this step's Action setting; does nothing if it's already in that state.", false, false, GateBot.class, "goto", false, Map.of("mode", "open"), true));
        // Hidden from the main bot menu - a pre-flight prep action (swamp fever prevention),
        // meant to be set up via the Scheduler/general Scenario step list before a Forager run
        // starts, not as an in-route Forager waypoint step (which can walk off the route's
        // segment, e.g. indoors, breaking the route mid-run - out of scope for a "post-flight,
        // along the route" step).
        bots.add(new BotDescriptor("apply_tansy", BotDescriptor.BotType.UTILS, "bot.apply_tansy.title", "bot.apply_tansy.desc", true, false, ApplyTansyIfMissing.class, "leaf", false, Map.of("targetStacks", 10), false));

        // BUILD
        bots.add(new BotDescriptor("dframe", BotDescriptor.BotType.BUILD, "Build Drying Frame", "Builds drying frame.", false, true, BuildDryingFrame.class, "dframe", true));
        bots.add(new BotDescriptor("cellar", BotDescriptor.BotType.BUILD, "Build Cellar", "Builds cellar.", false, true, BuildCellar.class, "cellar", false));
        bots.add(new BotDescriptor("ttub", BotDescriptor.BotType.BUILD, "Build Tub", "Builds tub.", false, true, BuildTtub.class, "ttub", false));
        bots.add(new BotDescriptor("cupboard", BotDescriptor.BotType.BUILD, "Build Cupboard", "Builds cupboard.", false, true, BuildCupboard.class, "cupboard", false));
        bots.add(new BotDescriptor("cheese_rack", BotDescriptor.BotType.BUILD, "Build Cheese Rack", "Builds cheese rack.", false, true, BuildCheeseRack.class, "cheese_rack", false));
        bots.add(new BotDescriptor("kiln", BotDescriptor.BotType.BUILD, "Build Kiln", "Builds kiln.", false, true, BuildKiln.class, "kiln", false));
        bots.add(new BotDescriptor("barrel", BotDescriptor.BotType.BUILD, "Build Barrel", "Builds barrel.", false, true, BuildBarrel.class, "barrel", false));
        bots.add(new BotDescriptor("chest", BotDescriptor.BotType.BUILD, "Build Chest", "Builds chest.", false, true, BuildChest.class, "chest", false));
        bots.add(new BotDescriptor("stone_casket", BotDescriptor.BotType.BUILD, "Build Stone Casket", "Builds stone casket.", false, true, BuildStoneCasket.class, "stonecasket", false));
        bots.add(new BotDescriptor("lchest", BotDescriptor.BotType.BUILD, "Build Large Chest", "Builds large chest.", false, true, BuildLargeChest.class, "lchest", true));
        bots.add(new BotDescriptor("tarkilnb", BotDescriptor.BotType.BUILD, "Build Tar Kiln", "Builds tar kiln.", false, true, BuildTarKiln.class, "tarkilnb", false));
        bots.add(new BotDescriptor("smoke_shed", BotDescriptor.BotType.BUILD, "Build Smoke Shed", "Builds smoke shed.", false, true, BuildSmokeShed.class, "smoke_shed", false));
        bots.add(new BotDescriptor("trellis", BotDescriptor.BotType.BUILD, "Build Trellis", "Builds trellis.", false, true, BuildTrellis.class, "trellis", false));
        bots.add(new BotDescriptor("htable", BotDescriptor.BotType.BUILD, "Build Herbalist Tables", "Builds herbalist tables.", false, true, BuildHerbalistTable.class, "htable", true));
        bots.add(new BotDescriptor("moundbed", BotDescriptor.BotType.BUILD, "Build Mound Bed", "Builds mound bed.", false, true, BuildMoundBed.class, "moundbed", true));
        bots.add(new BotDescriptor("crate", BotDescriptor.BotType.BUILD, "Build Crate", "Builds crates.", false, true, BuildCrate.class, "crate", true));
        bots.add(new BotDescriptor("blueprint_builder", BotDescriptor.BotType.BUILD, "bot.blueprint_builder.title", "bot.blueprint_builder.desc", true, true, BlueprintBuilder.class, "blueprint", false));

        // TOOLS (for debug)
        bots.add(new BotDescriptor("test1", BotDescriptor.BotType.TOOLS, "Test 1", "Debug test 1.", false, true, TESTMapv4.class, "test1", false));
        bots.add(new BotDescriptor("test2", BotDescriptor.BotType.TOOLS, "Show Active Tasks", "Shows all active tasks in NCore.", false, true, TESTShowActiveTasks.class, "test2", false));
        bots.add(new BotDescriptor("test4", BotDescriptor.BotType.TOOLS, "Test 4", "Debug test 4.", false, true, TESTbranchinvtransferpacks.class, "test4", false));
        bots.add(new BotDescriptor("test5", BotDescriptor.BotType.TOOLS, "Test 5", "Auxiliary deferred callback iterator for async reference validation.", false, true, TESTAuxIterProc.class, "test5", false));
        bots.add(new BotDescriptor("test7", BotDescriptor.BotType.TOOLS, "Test 7", "Debug test 7.", false, true, TESTselectfloweraction.class, "test7", false));
        bots.add(new BotDescriptor("test8", BotDescriptor.BotType.TOOLS, "Test 8", "Debug test 8.", false, true, TESTpf.class, "test8", false));
        bots.add(new BotDescriptor("test9", BotDescriptor.BotType.TOOLS, "Test 9", "Debug test 9.", false, true, TESTAvalaible.class, "test9", false));
        bots.add(new BotDescriptor("test12", BotDescriptor.BotType.TOOLS, "Test 12", "Debug test 12.", false, true, TestBot.class, "test12", false));
        bots.add(new BotDescriptor("lanternstand_probe", BotDescriptor.BotType.TOOLS, "Lanternstand Probe", "Logs overlays, sprite data and attributes of every lantern stand in view to lanternstand_probe.txt.", false, true, TESTLanternstandProbe.class, "test2", false));
        bots.add(new BotDescriptor("cheeserack_probe", BotDescriptor.BotType.TOOLS, "Cheese Rack Probe", "Logs overlays, shelves, the tile under each cheese rack in view and the trays of an open rack window to cheese_rack_probe.txt.", false, true, nurgling.actions.test.TESTCheeseRackProbe.class, "test2", false));
        bots.add(new BotDescriptor("chunknav_navigator", BotDescriptor.BotType.TOOLS, "ChunkNav Navigator", "Opens UI to navigate to areas using chunk-based navigation.", false, true, ChunkNavNavigatorBot.class, "test14", false));
        bots.add(new BotDescriptor("navstresstest", BotDescriptor.BotType.TOOLS, "Navigation Stress Test", "Continuously tests chunk navigation between random areas. Results saved to JSON file.", false, true, NavigationStressTest.class, "test16", true));
        bots.add(new BotDescriptor("navareatest", BotDescriptor.BotType.TOOLS, "Area Navigation Test", "Walks between reachable areas in several orders, plus areas that cannot be reached, which must fail cleanly. Log saved under nav_test/.", false, true, AreaNavigationTest.class, "test15", false,
                Map.of("reachable", 5, "unavailable", 3, "maxCostTiles", 600, "seed", 20261114)));
        //bots.add(new BotDescriptor("testzonepatroller", BotDescriptor.BotType.UTILS, "Test Zone Patroller", "Patrols 15 test zones (test1-test15) every 30 minutes, returning to test16 between cycles.", true, true, TestZonePatroller.class, "worldexplorer", false));
        // TOOLS - large fields (testing): farmers for fields bigger than the view, one per crop
        for (Map.Entry<String, String> c : nurgling.actions.bots.largefields.LargeFieldFarmer.crops().entrySet())
            bots.add(new BotDescriptor("lf_" + c.getKey(), BotDescriptor.BotType.TOOLS, "Large Field: " + c.getValue(),
                    "Harvests and replants " + c.getValue() + " fields of any size, block by block, walking to the seed and put areas whenever the inventory fills. Uses the same areas as the regular " + c.getValue() + " farmer. Every " + c.getValue() + " crop area is farmed. Testing.",
                    false, true, nurgling.actions.bots.largefields.LargeFieldFarmer.class, c.getKey(), false, Map.of("crop", c.getKey())));
        bots.add(new BotDescriptor("collect_silkworm_eggs_by_quality", BotDescriptor.BotType.TOOLS, "Collect Best Silkworm Eggs", "Collects highest quality silkworm eggs from containers in selected area. Considers individual egg quality within stacks.", false, true, CollectHighestQualitySilkwormEggs.class, "test35", false));
        bots.add(new BotDescriptor("bard", BotDescriptor.BotType.TOOLS, "bot.bard.title", "bot.bard.desc", false, true, nurgling.actions.bots.Bard.class, "bard", false));
        bots.add(new BotDescriptor("band", BotDescriptor.BotType.TOOLS, "bot.band.title", "bot.band.desc", false, true, nurgling.actions.bots.Band.class, "band", false));
        bots.add(new BotDescriptor("ear", BotDescriptor.BotType.TOOLS, "bot.ear.title", "bot.ear.desc", false, true, nurgling.actions.bots.Ear.class, "ear", false));
        bots.add(new BotDescriptor("acid_sequencer", BotDescriptor.BotType.TOOLS, "bot.acid_sequencer.title", "bot.acid_sequencer.desc", false, true, nurgling.actions.bots.AcidSequencer.class, "acidseq", false));
        bots.add(new BotDescriptor("play_song", BotDescriptor.BotType.TOOLS, "bot.play_song.title", "bot.play_song.desc", true, false, nurgling.actions.bots.PlaySongStep.class, "bard", false,
                Map.of("song", "", "instrument", "Any", "tempo", 100, "times", 1)).stepSettings(nurgling.widgets.bots.PlaySongStepSettings::new));

        // BOT MENU GROUPS: sub-headings inside each folder. Groups appear in the order they are
        // first named here; bots inside a group are sorted by name. A bot left out lands in its
        // folder's trailing "Other" group, so a new bot is never lost.
        group("trees", "choper", "pblocks", "pboards", "bark", "bough", "leaf", "leaf_zone", "plant_trees", "blueprint_tree_planter", "boughbee");
        group("stone", "chipper", "clay", "masterminer", "tunneling", "plower");
        group("gathering", "forager", "lp_gatherer", "fisher", "boatfisher", "tickbot");

        group("metal", "smelter", "steel", "fineryforge");
        group("food", "backer", "dryedfish", "fishroast", "pickling", "grapejuicer", "smoking", "gelatin");
        group("animal_products", "butcher", "hides", "leather", "bonestoash");
        group("materials", "brick", "tarkiln", "branch", "ash", "ovenash", "lye", "wrap", "tabaco");
        group("silk", "mulberry_leaf_refiller", "silk_production");
        group("special_farms", "irrlight", "smokering", "ugardenpot");

        group("aggro", "reagro", "attacknearcurs", "attacknear", "attacknearborka", "attackall", "quickbarrage");

        group("crops", "turnip", "carrot", "beetroot", "red_onion", "yellow_onion", "white_onion", "leek", "radish", "garlic",
                "barley", "millet", "wheat", "hemp", "flax", "lettuce", "green_kale", "pumpkin", "watermelon", "poppy", "pipeweed", "stringgrass", "champignon");
        group("trellis", "grape", "hops", "peppercorn", "pea", "cucumber");
        group("wild", "wildkale", "wildonion", "wildtuber", "wildgourd", "wildflower");
        group("cheese", "curdingtub", "cheese", "cheese_conveyor");
        group("crops", "turnipq", "carrotq", "beetrootq", "red_onionq", "yellow_onionq", "white_onionq", "leekq", "radishq", "garlicq",
                "barleyq", "milletq", "wheatq", "hempq", "flaxq", "lettuceq", "green_kaleq", "pumpkinq", "watermelonq", "poppyq", "pipeweedq", "champignonq");

        group("herds", "cows", "goats", "sheeps", "pigs", "horses", "reindeers");
        group("small_animals", "chicken", "duck", "rabbit");

        group("containers", "unbox", "unbox_zone", "sort_containers", "area_mover", "collectalltopile", "freeinv");
        group("hauling", "lift", "lift_global", "loading", "unloading", "swap", "coracle", "skis");
        group("land", "pave_areas", "leveler", "flag", "zoneminer", "soil", "dropsoil", "destroy", "destroytrellisplants");
        group("character", "eater", "drinker", "filwater", "filwaterzone", "shieldsword", "travellerssack", "dream_catcher", "bugs", "studytable", "studytable_nearest", "fire");
        group("feeding", "clover", "swill_collector", "swill_to_trough", "swill_piles_to_troughs");
        group("checks", "water_cheker", "clay_cheker", "qzone", "measure_length", "calculators", "worldexplorer", "riverexplorer", "autoflaction");

        group("storage", "chest", "lchest", "cupboard", "crate", "barrel", "stone_casket", "cellar");
        group("workstations", "kiln", "tarkilnb", "smoke_shed", "ttub", "dframe", "htable", "cheese_rack");

        List<String> largeFields = new ArrayList<>();
        for (String id : nurgling.actions.bots.largefields.LargeFieldFarmer.crops().keySet())
            largeFields.add("lf_" + id);
        group("large_fields", largeFields.toArray(new String[0]));
        group("tools", "chunknav_navigator", "test2", "collect_silkworm_eggs_by_quality");
        group("music", "bard", "band", "ear", "acid_sequencer");
        group("developer", "test1", "test4", "test5", "test7", "test8", "test9", "test12", "lanternstand_probe", "cheeserack_probe", "navstresstest");
    }

    private static void group(String key, String... ids) {
        for (String id : ids) {
            BotDescriptor bot = byId(id);
            if (bot == null) {
                System.err.println("[BotRegistry] group '" + key + "' names unknown bot '" + id + "'");
                continue;
            }
            bot.group = key;
            List<String> order = groupOrder.computeIfAbsent(bot.type, t -> new ArrayList<>());
            if (!order.contains(key))
                order.add(key);
        }
    }

    /** Group keys of a bot menu folder, in display order (without the trailing "Other" group). */
    public static List<String> groupsOf(BotDescriptor.BotType type) {
        return Collections.unmodifiableList(groupOrder.getOrDefault(type, Collections.emptyList()));
    }

    /**
     * Adds a bot from outside the client (a plugin). It shows wherever its flags allow, like the built-in
     * ones. Returns false, adding nothing, when a bot with that id already exists.
     */
    public static synchronized boolean register(BotDescriptor bot) {
        if (byId(bot.id) != null) {
            System.err.println("[BotRegistry] not registering '" + bot.id + "': the id is taken");
            return false;
        }
        bots.add(bot);
        return true;
    }

    public static BotDescriptor byId(String id) {
        for (BotDescriptor bot : bots) {
            if (bot.id.equals(id)) return bot;
        }
        return null;
    }

    public static List<BotDescriptor> byType(BotDescriptor.BotType type) {
        return bots.stream().filter(b -> b.type == type).collect(Collectors.toList());
    }

    public static List<BotDescriptor> allowedInBotMenu() {
        return bots.stream().filter(b -> b.allowedAsItemInBotMenu).collect(Collectors.toList());
    }

    public static List<BotDescriptor> all() {
        return Collections.unmodifiableList(bots);
    }
}