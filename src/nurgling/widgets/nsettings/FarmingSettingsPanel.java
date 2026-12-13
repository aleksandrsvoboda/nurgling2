package nurgling.widgets.nsettings;

import haven.*;
import nurgling.NConfig;
import nurgling.i18n.L10n;

public class FarmingSettingsPanel extends Panel {
    private TextEntry xEntry, yEntry;
    private CheckBox harvestRefillCheck;
    private CheckBox cleanupQContainersCheck;
    private CheckBox qfarmerStashScytheCheck;
    private CheckBox fillCompostWithSwill;
    private CheckBox ignoreStrawInFarmers;
    private CheckBox autoEquipTravellersSacksCheck;
    private CheckBox validateAllCropsBeforeHarvestCheck;
    private CheckBox skipButcherInKFCCheck;
    private CheckBox skipPluckingCocksInKFCCheck;
    private CheckBox skipButcherInDuckCheck;
    private CheckBox skipPluckingDrakesInDuckCheck;

    public FarmingSettingsPanel() {
        super(L10n.get("farming.title"));
        int y = UI.scale(36);
        int margin = UI.scale(10);

        harvestRefillCheck = new CheckBox(L10n.get("farming.refill_water")) {
            public void set(boolean val) {
                a = val;
            }
        };
        add(harvestRefillCheck, new Coord(margin, y));
        y += UI.scale(28);

        cleanupQContainersCheck = new CheckBox(L10n.get("farming.quality_containers")) {
            public void set(boolean val) {
                a = val;
            }
        };
        add(cleanupQContainersCheck, new Coord(margin, y));
        y += UI.scale(18);

        add(new Label(L10n.get("farming.quality_containers_desc")),
                new Coord(UI.scale(30), y));
        y += UI.scale(28);

        qfarmerStashScytheCheck = new CheckBox(L10n.get("farming.qfarmer_stash_scythe")) {
            public void set(boolean val) {
                a = val;
            }
        };
        add(qfarmerStashScytheCheck, new Coord(margin, y));
        y += UI.scale(18);

        add(new Label(L10n.get("farming.qfarmer_stash_scythe_desc")),
                new Coord(UI.scale(30), y));
        y += UI.scale(28);

        fillCompostWithSwill = new CheckBox(L10n.get("farming.compost_swill")) {
            public void set(boolean val) {
                a = val;
            }
        };

        add(fillCompostWithSwill, new Coord(margin, y));
        y += UI.scale(28);

        ignoreStrawInFarmers = new CheckBox(L10n.get("farming.ignore_straw")) {
            public void set(boolean val) {
                a = val;
            }
        };

        add(ignoreStrawInFarmers, new Coord(margin, y));
        y += UI.scale(28);

        autoEquipTravellersSacksCheck = new CheckBox(L10n.get("farming.auto_equip_sacks")) {
            public void set(boolean val) {
                a = val;
            }
        };

        add(autoEquipTravellersSacksCheck, new Coord(margin, y));
        y += UI.scale(28);

        validateAllCropsBeforeHarvestCheck = new CheckBox(L10n.get("farming.validate_crops")) {
            public void set(boolean val) {
                a = val;
            }
        };

        add(validateAllCropsBeforeHarvestCheck, new Coord(margin, y));
        y += UI.scale(28);

        skipButcherInKFCCheck = new CheckBox(L10n.get("farming.skip_butcher_kfc")) {
            public void set(boolean val) {
                a = val;
            }
        };

        add(skipButcherInKFCCheck, new Coord(margin, y));
        y += UI.scale(28);

        skipPluckingCocksInKFCCheck = new CheckBox(L10n.get("farming.skip_pluck_cocks_kfc")) {
            public void set(boolean val) {
                a = val;
            }
        };

        add(skipPluckingCocksInKFCCheck, new Coord(margin, y));
        y += UI.scale(28);

        skipButcherInDuckCheck = new CheckBox(L10n.get("farming.skip_butcher_duck")) {
            public void set(boolean val) {
                a = val;
            }
        };

        add(skipButcherInDuckCheck, new Coord(margin, y));
        y += UI.scale(28);

        skipPluckingDrakesInDuckCheck = new CheckBox(L10n.get("farming.skip_pluck_drakes_duck")) {
            public void set(boolean val) {
                a = val;
            }
        };

        add(skipPluckingDrakesInDuckCheck, new Coord(margin, y));
        y += UI.scale(28);

        add(new Label(L10n.get("farming.pattern_x")), new Coord(margin, y));
        y += UI.scale(24);

        xEntry = new TextEntry.NumberValue(50, "") {
            @Override
            public void done(ReadLine buf) {
                super.done(buf);
            }
        };
        add(xEntry, new Coord(margin, y));
        y += UI.scale(32);

        add(new Label(L10n.get("farming.pattern_y")), new Coord(margin, y));
        y += UI.scale(24);

        yEntry = new TextEntry.NumberValue(50, "") {
            @Override
            public void done(ReadLine buf) {
                super.done(buf);
            }
        };
        add(yEntry, new Coord(margin, y));
    }

    @Override
    public void load() {
        Boolean refill = (Boolean) NConfig.get(NConfig.Key.harvestautorefill);
        harvestRefillCheck.a = refill != null && refill;

        Boolean cleanupQContainers = (Boolean) NConfig.get(NConfig.Key.cleanupQContainers);
        cleanupQContainersCheck.a = cleanupQContainers != null && cleanupQContainers;

        Boolean qfarmerStashScythe = (Boolean) NConfig.get(NConfig.Key.qfarmerStashScythe);
        qfarmerStashScytheCheck.a = qfarmerStashScythe != null && qfarmerStashScythe;

        Boolean fillConstBinsWithSwill = (Boolean) NConfig.get(NConfig.Key.fillCompostWithSwill);
        fillCompostWithSwill.a = fillConstBinsWithSwill != null && fillConstBinsWithSwill;

        Boolean ignoreStraw = (Boolean) NConfig.get(NConfig.Key.ignoreStrawInFarmers);
        ignoreStrawInFarmers.a = ignoreStraw != null && ignoreStraw;

        Boolean autoEquipSacks = (Boolean) NConfig.get(NConfig.Key.autoEquipTravellersSacks);
        autoEquipTravellersSacksCheck.a = autoEquipSacks != null && autoEquipSacks;

        Boolean validateAllCrops = (Boolean) NConfig.get(NConfig.Key.validateAllCropsBeforeHarvest);
        validateAllCropsBeforeHarvestCheck.a = validateAllCrops != null && validateAllCrops;

        Boolean skipButcher = (Boolean) NConfig.get(NConfig.Key.skipButcherInKFC);
        skipButcherInKFCCheck.a = skipButcher != null && skipButcher;

        Boolean skipPluckCocks = (Boolean) NConfig.get(NConfig.Key.skipPluckingCocksInKFC);
        skipPluckingCocksInKFCCheck.a = skipPluckCocks != null && skipPluckCocks;

        Boolean skipButcherDuck = (Boolean) NConfig.get(NConfig.Key.skipButcherInDuck);
        skipButcherInDuckCheck.a = skipButcherDuck != null && skipButcherDuck;

        Boolean skipPluckDrakes = (Boolean) NConfig.get(NConfig.Key.skipPluckingDrakesInDuck);
        skipPluckingDrakesInDuckCheck.a = skipPluckDrakes != null && skipPluckDrakes;

        String pat = (String) NConfig.get(NConfig.Key.qualityGrindSeedingPatter);
        if (pat == null || !pat.matches("\\d+x\\d+")) pat = "3x3";
        String[] parts = pat.split("x");
        xEntry.settext(parts[0]);
        yEntry.settext(parts[1]);
    }

    @Override
    public void save() {
        NConfig.set(NConfig.Key.harvestautorefill, harvestRefillCheck.a);
        NConfig.set(NConfig.Key.cleanupQContainers, cleanupQContainersCheck.a);
        NConfig.set(NConfig.Key.qfarmerStashScythe, qfarmerStashScytheCheck.a);
        NConfig.set(NConfig.Key.ignoreStrawInFarmers, ignoreStrawInFarmers.a);
        NConfig.set(NConfig.Key.fillCompostWithSwill, fillCompostWithSwill.a);
        NConfig.set(NConfig.Key.autoEquipTravellersSacks, autoEquipTravellersSacksCheck.a);
        NConfig.set(NConfig.Key.validateAllCropsBeforeHarvest, validateAllCropsBeforeHarvestCheck.a);
        NConfig.set(NConfig.Key.skipButcherInKFC, skipButcherInKFCCheck.a);
        NConfig.set(NConfig.Key.skipPluckingCocksInKFC, skipPluckingCocksInKFCCheck.a);
        NConfig.set(NConfig.Key.skipButcherInDuck, skipButcherInDuckCheck.a);
        NConfig.set(NConfig.Key.skipPluckingDrakesInDuck, skipPluckingDrakesInDuckCheck.a);
        String xVal = xEntry.text();
        String yVal = yEntry.text();
        if (!xVal.matches("\\d+")) xVal = "3";
        if (!yVal.matches("\\d+")) yVal = "3";
        NConfig.set(NConfig.Key.qualityGrindSeedingPatter, xVal + "x" + yVal);
        NConfig.needUpdate();
    }
}
