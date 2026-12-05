package nurgling.widgets.options;

import haven.*;
import nurgling.NConfig;
import nurgling.NGameUI;
import nurgling.NMapView;
import nurgling.NUtils;
import nurgling.i18n.L10n;
import nurgling.overlays.NLPassistant;
import nurgling.overlays.NObjHarvestOl;
import nurgling.tools.HarvestSpecs;
import nurgling.widgets.nsettings.Panel;

public class QoL extends Panel {
    private CheckBox showCropStage;
    private CheckBox showCheeseRackTrays;
    private CheckBox showStorageIcons;
    private CheckBox simpleCrops;
    private CheckBox nightVision;
    private HSlider nightVisionBrightnessSlider;
    private Label nightVisionBrightnessLabel;
    private CheckBox autoDrink;
    private HSlider autoDrinkThresholdSlider;
    private Label autoDrinkThresholdLabel;
    private CheckBox autoSaveTableware;
    private CheckBox showCritterCircles;
    private CheckBox showCSprite;
    private CheckBox miningOL;
    private CheckBox minesweeperOL;
    private CheckBox showMineLevel;
    private CheckBox tracking;
    private CheckBox crime;
    private CheckBox swimming;
    private CheckBox openInventoryOnLogin;
    private CheckBox autoShowSiegeEngines;
    private CheckBox disableMenugridKeys;
    private CheckBox questNotified;
    private CheckBox lpassistent;
    private CheckBox debug;
    private CheckBox tempmark;
    private CheckBox tempmarkIgnoreDist;
    private CheckBox shortCupboards;
    private CheckBox shortPalisades;
    private CheckBox shortWalls;
    private CheckBox decalsOnTop;
    private CheckBox lockDecals;
    private CheckBox thinOutlines;
    private CheckBox printpfmap;
    private CheckBox uniformBiomeColors;
    private CheckBox reliefMap;
    private HSlider reliefStrengthSlider;
    private Label reliefStrengthLabel;
    private CheckBox showTerrainName;
    private CheckBox verboseCal;
    private CheckBox showPersonalClaims;
    private CheckBox showVillageClaims;
    private CheckBox showRealmOverlays;
    private CheckBox disableDrugEffects;
    private CheckBox showFishNodes;
    private CheckBox showFishWorldIcons;
    private HSlider fishNodeLinkSlider;
    private Label fishNodeLinkLabel;
    private CheckBox disableEasterEggs;
    private CheckBox simpleInspect;
    private CheckBox localResTracking;
    private CheckBox alwaysObfuscate;
    private CheckBox randomAreaColor;
    private CheckBox treeScaleDisableZoomHide;
    private CheckBox treeHarvestOverlay;
    private CheckBox treeHarvestSeeds;
    private CheckBox treeHarvestLeaves;
    private CheckBox treeHarvestBoughs;
    private CheckBox treeHarvestBark;
    private CheckBox bushHarvestOverlay;
    private CheckBox logHarvestOverlay;
    private CheckBox stoneHarvestOverlay;
    private CheckBox oldtrunkHarvestOverlay;
    private CheckBox syncCamera;
    private CheckBox invGilding;
    private CheckBox invVarOverlay;
    private CheckBox invSlotNumbers;
    private CheckBox invStudyGhosts;
    private CheckBox curioFinishedSound;
    private CheckBox invStackOverlay;
    private CheckBox invAutoSplit;
    private TextEntry treeScaleMinThresholdEntry;
    private HSlider treeDisplayScaleSlider;
    private Label treeDisplayScaleLabel;
    private HSlider hideStockpileScaleSlider;
    private Label hideStockpileScaleLabel;

    private Dropbox<String> preferredSpeedDropbox;
    private Dropbox<String> preferredHorseSpeedDropbox;
    private Dropbox<String> languageDropbox;
    private TextEntry temsmarkdistEntry;
    private TextEntry temsmarktimeEntry;

    private Scrollport scrollport;
    private Widget content;
    private Widget leftColumn;
    private Widget rightColumn;

    public QoL() {
        super("");
        int margin = UI.scale(10);

        // Create scrollport to contain all settings (wider for 2 columns)
        int scrollWidth = UI.scale(720);
        int scrollHeight = UI.scale(550);
        scrollport = add(new Scrollport(new Coord(scrollWidth, scrollHeight)), new Coord(margin, margin));

        // Create main content container
        content = new Widget(new Coord(scrollWidth - UI.scale(20), UI.scale(50))) {
            @Override
            public void pack() {
                // Auto-resize based on children
                resize(contentsz());
            }
        };
        scrollport.cont.add(content, Coord.z);

        // Create two columns
        int columnWidth = UI.scale(340);
        int contentMargin = UI.scale(5);

        leftColumn = new Widget(new Coord(columnWidth, UI.scale(50))) {
            @Override
            public void pack() {
                resize(contentsz());
            }
        };

        rightColumn = new Widget(new Coord(columnWidth, UI.scale(50))) {
            @Override
            public void pack() {
                resize(contentsz());
            }
        };

        content.add(leftColumn, new Coord(contentMargin, contentMargin));
        content.add(rightColumn, new Coord(contentMargin + columnWidth + UI.scale(10), contentMargin));

        // LEFT COLUMN - Visual & Interface Settings
        Widget leftPrev = leftColumn.add(new Label("● " + L10n.get("qol.section.visual")), new Coord(5, 5));
        leftPrev = leftColumn.add(new CheckBox(L10n.get("compass.setting")) {
            { a = Utils.getprefb("navigation-compass", true); }
            public void changed(boolean value) {
                super.changed(value);
                Utils.setprefb("navigation-compass", value);
            }
        }, leftPrev.pos("bl").adds(0, 10));
        leftPrev = showCropStage = leftColumn.add(new CheckBox(L10n.get("qol.show_crop_stage")), leftPrev.pos("bl").adds(0, 10));
        leftPrev = showCheeseRackTrays = leftColumn.add(new CheckBox(L10n.get("qol.show_cheese_rack_trays")), leftPrev.pos("bl").adds(0, 5));
        showCheeseRackTrays.settip(L10n.get("qol.show_cheese_rack_trays.tip"));
        leftPrev = showStorageIcons = leftColumn.add(new CheckBox(L10n.get("qol.show_storage_icons")), leftPrev.pos("bl").adds(0, 5));
        showStorageIcons.settip(L10n.get("qol.show_storage_icons.tip"));
        leftPrev = simpleCrops = leftColumn.add(new CheckBox(L10n.get("qol.simple_crops")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = nightVision = leftColumn.add(new CheckBox(L10n.get("qol.night_vision")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = leftColumn.add(new Label(L10n.get("qol.night_vision_brightness")), leftPrev.pos("bl").adds(10, 3));
        {
            nightVisionBrightnessLabel = new Label("65%");
            nightVisionBrightnessSlider = new HSlider(UI.scale(150), 0, 100, 65) {
                public void changed() {
                    nightVisionBrightnessLabel.settext(String.format("%d%%", this.val));
                }
            };
            leftColumn.addhlp(leftPrev.pos("bl").adds(0, 2), UI.scale(5), nightVisionBrightnessSlider, nightVisionBrightnessLabel);
            leftPrev = nightVisionBrightnessSlider;
        }
        leftPrev = showCritterCircles = leftColumn.add(new CheckBox(L10n.get("qol.critter_circles")), leftPrev.pos("bl").adds(-10, 5));
        leftPrev = showCSprite = leftColumn.add(new CheckBox(L10n.get("qol.show_decorative")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = uniformBiomeColors = leftColumn.add(new CheckBox(L10n.get("qol.uniform_biome")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = reliefMap = leftColumn.add(new CheckBox(L10n.get("qol.relief_map")), leftPrev.pos("bl").adds(0, 5));
        reliefMap.settip(L10n.get("qol.relief_map_tip"));
        leftPrev = leftColumn.add(new Label(L10n.get("qol.relief_strength")), leftPrev.pos("bl").adds(10, 3));
        {
            reliefStrengthLabel = new Label("100%");
            reliefStrengthSlider = new HSlider(UI.scale(150), 0, 200, 100) {
                public void changed() {
                    reliefStrengthLabel.settext(String.format("%d%%", this.val));
                }
            };
            leftColumn.addhlp(leftPrev.pos("bl").adds(0, 2), UI.scale(5), reliefStrengthSlider, reliefStrengthLabel);
            leftPrev = reliefStrengthSlider;
        }
        leftPrev = showTerrainName = leftColumn.add(new CheckBox(L10n.get("qol.show_terrain_name")), leftPrev.pos("bl").adds(-10, 5));
        leftPrev = simpleInspect = leftColumn.add(new CheckBox(L10n.get("qol.simple_inspect")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = localResTracking = leftColumn.add(new CheckBox(L10n.get("qol.localres_tracking")), leftPrev.pos("bl").adds(0, 5));
        localResTracking.settip(L10n.get("qol.localres_tracking_tip"));
        leftPrev = shortCupboards = leftColumn.add(new CheckBox(L10n.get("qol.short_cupboards")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = shortPalisades = leftColumn.add(new CheckBox(L10n.get("qol.short_palisades")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = shortWalls = leftColumn.add(new CheckBox(L10n.get("qol.short_walls")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = decalsOnTop = leftColumn.add(new CheckBox(L10n.get("qol.decals_on_top")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = lockDecals = leftColumn.add(new CheckBox(L10n.get("qol.lock_decals")), leftPrev.pos("bl").adds(0, 5));
        lockDecals.settip(L10n.get("qol.lock_decals_tip"));
        leftPrev = thinOutlines = leftColumn.add(new CheckBox(L10n.get("qol.thin_outlines")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = leftColumn.add(new Label(L10n.get("qol.hide_stockpile_scale")), leftPrev.pos("bl").adds(10, 3));
        {
            hideStockpileScaleLabel = new Label("50%");
            hideStockpileScaleSlider = new HSlider(UI.scale(150), 25, 100, 50) {
                public void changed() {
                    hideStockpileScaleLabel.settext(String.format("%d%%", this.val));
                }
            };
            leftColumn.addhlp(leftPrev.pos("bl").adds(0, 2), UI.scale(5), hideStockpileScaleSlider, hideStockpileScaleLabel);
            leftPrev = hideStockpileScaleSlider;
        }

        leftPrev = leftColumn.add(new Label("● " + L10n.get("qol.section.tree_growth")), leftPrev.pos("bl").adds(-10, 15));
        leftPrev = treeScaleDisableZoomHide = leftColumn.add(new CheckBox(L10n.get("qol.tree_always_show")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = leftColumn.add(new Label(L10n.get("qol.tree_min_threshold")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = treeScaleMinThresholdEntry = leftColumn.add(new TextEntry.NumberValue(50, "0"), leftPrev.pos("bl").adds(0, 5));
        leftPrev = treeHarvestOverlay = leftColumn.add(new CheckBox(L10n.get("qol.tree_harvest_overlay")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = treeHarvestSeeds = leftColumn.add(new CheckBox(L10n.get("qol.tree_harvest_seeds")), leftPrev.pos("bl").adds(10, 3));
        leftPrev = treeHarvestLeaves = leftColumn.add(new CheckBox(L10n.get("qol.tree_harvest_leaves")), leftPrev.pos("bl").adds(0, 3));
        leftPrev = treeHarvestBoughs = leftColumn.add(new CheckBox(L10n.get("qol.tree_harvest_boughs")), leftPrev.pos("bl").adds(0, 3));
        leftPrev = treeHarvestBark = leftColumn.add(new CheckBox(L10n.get("qol.tree_harvest_bark")), leftPrev.pos("bl").adds(0, 3));
        leftPrev = bushHarvestOverlay = leftColumn.add(new CheckBox(L10n.get("qol.bush_harvest_overlay")), leftPrev.pos("bl").adds(-10, 8));
        leftPrev = logHarvestOverlay = leftColumn.add(new CheckBox(L10n.get("qol.log_harvest_overlay")), leftPrev.pos("bl").adds(0, 3));
        leftPrev = stoneHarvestOverlay = leftColumn.add(new CheckBox(L10n.get("qol.stone_harvest_overlay")), leftPrev.pos("bl").adds(0, 3));
        leftPrev = oldtrunkHarvestOverlay = leftColumn.add(new CheckBox(L10n.get("qol.oldtrunk_harvest_overlay")), leftPrev.pos("bl").adds(0, 3));
        // No de-indent here: bushHarvestOverlay above already stepped back out of the harvest
        // sub-options, so subtracting another 10 put this label - and, since the column positions
        // each widget relative to the previous one, everything below it - at a negative x.
        leftPrev = leftColumn.add(new Label(L10n.get("qol.tree_display_scale")), leftPrev.pos("bl").adds(0, 8));
        {
            treeDisplayScaleLabel = new Label("100%");
            treeDisplayScaleSlider = new HSlider(UI.scale(150), 25, 100, 100) {
                public void changed() {
                    treeDisplayScaleLabel.settext(String.format("%d%%", this.val));
                }
            };
            leftColumn.addhlp(leftPrev.pos("bl").adds(0, 2), UI.scale(5), treeDisplayScaleSlider, treeDisplayScaleLabel);
            leftPrev = treeDisplayScaleSlider;
        }

        leftPrev = leftColumn.add(new Label("● " + L10n.get("qol.section.network")), leftPrev.pos("bl").adds(0, 15));
        leftPrev = alwaysObfuscate = leftColumn.add(new CheckBox(L10n.get("qol.always_obfuscate")), leftPrev.pos("bl").adds(0, 5));

        leftPrev = leftColumn.add(new Label("● " + L10n.get("qol.section.login")), leftPrev.pos("bl").adds(0, 15));
        leftPrev = tracking = leftColumn.add(new CheckBox(L10n.get("qol.tracking")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = crime = leftColumn.add(new CheckBox(L10n.get("qol.crime")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = swimming = leftColumn.add(new CheckBox(L10n.get("qol.swimming")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = openInventoryOnLogin = leftColumn.add(new CheckBox(L10n.get("qol.open_inventory")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = autoShowSiegeEngines = leftColumn.add(new CheckBox(L10n.get("qol.auto_show_siege_engines")), leftPrev.pos("bl").adds(0, 5));

        leftPrev = leftColumn.add(new Label(L10n.get("qol.preferred_speed")), leftPrev.pos("bl").adds(0, 10));
        leftPrev = preferredSpeedDropbox = leftColumn.add(new Dropbox<String>(UI.scale(150), 4, UI.scale(16)) {
            private String[] getSpeedNames() {
                return new String[]{L10n.get("qol.speed.crawl"), L10n.get("qol.speed.walk"), L10n.get("qol.speed.run"), L10n.get("qol.speed.sprint")};
            }

            @Override
            protected String listitem(int i) {
                return getSpeedNames()[i];
            }

            @Override
            protected int listitems() {
                return 4;
            }

            @Override
            protected void drawitem(GOut g, String item, int i) {
                g.text(item, Coord.z);
            }

            @Override
            public void change(String item) {
                super.change(item);
                String[] speeds = getSpeedNames();
                for (int i = 0; i < speeds.length; i++) {
                    if (speeds[i].equals(item)) {
                        NConfig.set(NConfig.Key.preferredMovementSpeed, i);
                        NConfig.needUpdate();
                        break;
                    }
                }
            }
        }, leftPrev.pos("bl").adds(0, 5));

        leftPrev = leftColumn.add(new Label(L10n.get("qol.preferred_horse_speed")), leftPrev.pos("bl").adds(0, 10));
        leftPrev = preferredHorseSpeedDropbox = leftColumn.add(new Dropbox<String>(UI.scale(150), 4, UI.scale(16)) {
            private String[] getSpeedNames() {
                return new String[]{L10n.get("qol.speed.crawl"), L10n.get("qol.speed.walk"), L10n.get("qol.speed.run"), L10n.get("qol.speed.sprint")};
            }

            @Override
            protected String listitem(int i) {
                return getSpeedNames()[i];
            }

            @Override
            protected int listitems() {
                return 4;
            }

            @Override
            protected void drawitem(GOut g, String item, int i) {
                g.text(item, Coord.z);
            }

            @Override
            public void change(String item) {
                super.change(item);
                String[] speeds = getSpeedNames();
                for (int i = 0; i < speeds.length; i++) {
                    if (speeds[i].equals(item)) {
                        NConfig.set(NConfig.Key.preferredHorseSpeed, i);
                        NConfig.needUpdate();
                        break;
                    }
                }
            }
        }, leftPrev.pos("bl").adds(0, 5));

        leftPrev = leftColumn.add(new Label("● " + L10n.get("qol.section.map_overlays")), leftPrev.pos("bl").adds(0, 15));
        leftPrev = miningOL = leftColumn.add(new CheckBox(L10n.get("qol.mining_overlay")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = minesweeperOL = leftColumn.add(new CheckBox(L10n.get("qol.minesweeper_overlay")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = showMineLevel = leftColumn.add(new CheckBox(L10n.get("qol.mine_level")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = showPersonalClaims = leftColumn.add(new CheckBox(L10n.get("qol.personal_claims")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = showVillageClaims = leftColumn.add(new CheckBox(L10n.get("qol.village_claims")), leftPrev.pos("bl").adds(0, 5));
        leftPrev = showRealmOverlays = leftColumn.add(new CheckBox(L10n.get("qol.realm_overlays")), leftPrev.pos("bl").adds(0, 5));

        // RIGHT COLUMN - Advanced Settings
        Widget rightPrev = null;
        rightPrev = rightColumn.add(new Label("● " + L10n.get("qol.section.language")), new Coord(5, 5));
        rightPrev = languageDropbox = rightColumn.add(new Dropbox<String>(UI.scale(150), L10n.SUPPORTED_LANGUAGES.length, UI.scale(16)) {
            @Override
            protected String listitem(int i) {
                return L10n.SUPPORTED_LANGUAGES[i][1]; // Display name
            }

            @Override
            protected int listitems() {
                return L10n.SUPPORTED_LANGUAGES.length;
            }

            @Override
            protected void drawitem(GOut g, String item, int i) {
                g.text(item, Coord.z);
            }

            @Override
            public void change(String item) {
                super.change(item);
                // Find language code by display name
                for (String[] lang : L10n.SUPPORTED_LANGUAGES) {
                    if (lang[1].equals(item)) {
                        NConfig.set(NConfig.Key.language, lang[0]);
                        NConfig.needUpdate();
                        L10n.setLanguage(lang[0]);
                        // Notify user that restart may be needed for full effect
                        if (NUtils.getGameUI() != null) {
                            NUtils.getGameUI().msg(L10n.get("msg.language_changed"));
                        }
                        break;
                    }
                }
            }
        }, rightPrev.pos("bl").adds(0, 5));

        rightPrev = rightColumn.add(new Label("● " + L10n.get("qol.section.qol")), rightPrev.pos("bl").adds(0, 15));
        rightPrev = autoDrink = rightColumn.add(new CheckBox(L10n.get("qol.auto_drink")), rightPrev.pos("bl").adds(0, 5));
        autoDrink.settip(L10n.get("qol.auto_drink_tip"));
        rightPrev = rightColumn.add(new Label(L10n.get("qol.auto_drink_threshold")), rightPrev.pos("bl").adds(10, 5));
        {
            autoDrinkThresholdLabel = new Label("50%");
            autoDrinkThresholdSlider = new HSlider(UI.scale(150), 10, 95, 50) {
                public void changed() {
                    autoDrinkThresholdLabel.settext(String.format("%d%%", this.val));
                }
            };
            rightColumn.addhlp(rightPrev.pos("bl").adds(0, 2), UI.scale(5), autoDrinkThresholdSlider, autoDrinkThresholdLabel);
            rightPrev = autoDrinkThresholdSlider;
        }
        rightPrev = autoSaveTableware = rightColumn.add(new CheckBox(L10n.get("qol.auto_save_tableware")), rightPrev.pos("bl").adds(-10, 8));
        rightPrev = questNotified = rightColumn.add(new CheckBox(L10n.get("qol.quest_notified")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = lpassistent = rightColumn.add(new CheckBox(L10n.get("qol.lp_assistant")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = disableMenugridKeys = rightColumn.add(new CheckBox(L10n.get("qol.disable_menugrid")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = verboseCal = rightColumn.add(new CheckBox(L10n.get("qol.verbose_cal")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = disableDrugEffects = rightColumn.add(new CheckBox(L10n.get("qol.disable_drugs")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = showFishNodes = rightColumn.add(new CheckBox(L10n.get("qol.show_fish_nodes")), rightPrev.pos("bl").adds(0, 5));
        showFishNodes.settip(L10n.get("qol.show_fish_nodes_tip"));
        rightPrev = showFishWorldIcons = rightColumn.add(new CheckBox(L10n.get("qol.show_fish_world_icons")), rightPrev.pos("bl").adds(0, 5));
        showFishWorldIcons.settip(L10n.get("qol.show_fish_world_icons_tip"));
        rightPrev = rightColumn.add(new Label(L10n.get("qol.fish_node_link")), rightPrev.pos("bl").adds(10, 5));
        {
            fishNodeLinkLabel = new Label("14");
            fishNodeLinkSlider = new HSlider(UI.scale(150), 4, 40, 14) {
                public void changed() {
                    fishNodeLinkLabel.settext(String.valueOf(this.val));
                }
            };
            rightColumn.addhlp(rightPrev.pos("bl").adds(0, 2), UI.scale(5), fishNodeLinkSlider, fishNodeLinkLabel);
            rightPrev = fishNodeLinkSlider;
        }
        rightPrev = randomAreaColor = rightColumn.add(new CheckBox(L10n.get("qol.random_area_color")), rightPrev.pos("bl").adds(-10, 8));
        rightPrev = syncCamera = rightColumn.add(new CheckBox("Sync camera across sessions"), rightPrev.pos("bl").adds(0, 5));

        rightPrev = rightColumn.add(new Label("● " + L10n.get("qol.section.inventory")), rightPrev.pos("bl").adds(0, 15));
        rightPrev = invGilding = rightColumn.add(new CheckBox(L10n.get("qol.inv_gilding_overlay")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = invVarOverlay = rightColumn.add(new CheckBox(L10n.get("qol.inv_var_overlay")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = invSlotNumbers = rightColumn.add(new CheckBox(L10n.get("qol.inv_slot_numbers")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = invStackOverlay = rightColumn.add(new CheckBox(L10n.get("qol.inv_stack_overlay")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = invAutoSplit = rightColumn.add(new CheckBox(L10n.get("qol.inv_auto_split")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = invStudyGhosts = rightColumn.add(new CheckBox(L10n.get("qol.inv_study_ghosts")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = curioFinishedSound = rightColumn.add(new CheckBox(L10n.get("qol.curio_finished_sound")), rightPrev.pos("bl").adds(0, 5));

        rightPrev = rightColumn.add(new Label("● " + L10n.get("qol.section.debug")), rightPrev.pos("bl").adds(0, 15));
        rightPrev = debug = rightColumn.add(new CheckBox(L10n.get("qol.debug")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = printpfmap = rightColumn.add(new CheckBox(L10n.get("qol.printpfmap")), rightPrev.pos("bl").adds(0, 5));

        rightPrev = rightColumn.add(new Label("● " + L10n.get("qol.section.temp_marks")), rightPrev.pos("bl").adds(0, 15));
        rightPrev = tempmark = rightColumn.add(new CheckBox(L10n.get("qol.save_temp_marks")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = tempmarkIgnoreDist = rightColumn.add(new CheckBox(L10n.get("qol.ignore_distance")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = rightColumn.add(new Label(L10n.get("qol.max_distance")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = temsmarkdistEntry = rightColumn.add(new TextEntry.NumberValue(50, ""), rightPrev.pos("bl").adds(0, 5));
        rightPrev = rightColumn.add(new Label(L10n.get("qol.storage_duration")), rightPrev.pos("bl").adds(0, 5));
        rightPrev = temsmarktimeEntry = rightColumn.add(new TextEntry.NumberValue(50, ""), rightPrev.pos("bl").adds(0, 5));

        // Last in the column so that, while hidden, it leaves no gap. Only shown once one has been seen.
        rightPrev = disableEasterEggs = rightColumn.add(new CheckBox(L10n.get("qol.disable_easter_eggs")), rightPrev.pos("bl").adds(0, 15));
        disableEasterEggs.hide();

        // Pack columns and update content
        leftColumn.pack();
        rightColumn.pack();

        // Pack content and update scrollbar
        content.pack();
        scrollport.cont.update();

        pack();
    }

    @Override
    public void load() {
        disableEasterEggs.a = getBool(NConfig.Key.disableEasterEggs);
        if(disableEasterEggs.show(getBool(NConfig.Key.easterEggSeen))) {
            rightColumn.pack();
            content.pack();
            scrollport.cont.update();
        }
        showCropStage.a = getBool(NConfig.Key.showCropStage);
        showCheeseRackTrays.a = getBool(NConfig.Key.showCheeseRackTrays);
        showStorageIcons.a = getBool(NConfig.Key.showStorageIcons);
        simpleCrops.a = getBool(NConfig.Key.simplecrops);
        nightVision.a = getBool(NConfig.Key.nightVision);
        
        // Load night vision brightness
        Object brightnessPref = NConfig.get(NConfig.Key.nightVisionBrightness);
        int brightnessValue = 65; // Default
        if (brightnessPref instanceof Number) {
            brightnessValue = (int)(((Number) brightnessPref).doubleValue() * 100);
        }
        nightVisionBrightnessSlider.val = brightnessValue;
        nightVisionBrightnessLabel.settext(String.format("%d%%", brightnessValue));
        
        autoDrink.a = getBool(NConfig.Key.autoDrink);

        Object autoDrinkThresholdPref = NConfig.get(NConfig.Key.autoDrinkThreshold);
        int autoDrinkThresholdValue = 50;
        if (autoDrinkThresholdPref instanceof Number) {
            autoDrinkThresholdValue = ((Number) autoDrinkThresholdPref).intValue();
        }
        autoDrinkThresholdSlider.val = autoDrinkThresholdValue;
        autoDrinkThresholdLabel.settext(String.format("%d%%", autoDrinkThresholdValue));

        autoSaveTableware.a = getBool(NConfig.Key.autoSaveTableware);
        showCritterCircles.a = getBool(NConfig.Key.showCritterCircles);
        showCSprite.a = getBool(NConfig.Key.nextshowCSprite);

        miningOL.a = getBool(NConfig.Key.miningol);
        minesweeperOL.a = getBool(NConfig.Key.minesweeperol);
        showMineLevel.a = getBool(NConfig.Key.showMineLevel);
        tracking.a = getBool(NConfig.Key.tracking);
        crime.a = getBool(NConfig.Key.crime);
        swimming.a = getBool(NConfig.Key.swimming);
        openInventoryOnLogin.a = getBool(NConfig.Key.openInventoryOnLogin);
        autoShowSiegeEngines.a = getBool(NConfig.Key.autoShowSiegeEngines);
        disableMenugridKeys.a = getBool(NConfig.Key.disableMenugridKeys);
        questNotified.a = getBool(NConfig.Key.questNotified);
        lpassistent.a = getBool(NConfig.Key.lpassistent);
        debug.a = getBool(NConfig.Key.debug);
        printpfmap.a = getBool(NConfig.Key.printpfmap);
        tempmark.a = getBool(NConfig.Key.tempmark);
        tempmarkIgnoreDist.a = getBool(NConfig.Key.tempmarkIgnoreDist);
        shortCupboards.a = getBool(NConfig.Key.shortCupboards);
        shortPalisades.a = getBool(NConfig.Key.shortPalisades);
        shortWalls.a = getBool(NConfig.Key.shortWalls);
        decalsOnTop.a = getBool(NConfig.Key.decalsOnTop);
        lockDecals.a = getBool(NConfig.Key.lockDecals);
        thinOutlines.a = getBool(NConfig.Key.thinOutlines);
        uniformBiomeColors.a = getBool(NConfig.Key.uniformBiomeColors);
        reliefMap.a = getBool(NConfig.Key.reliefMap);
        reliefStrengthSlider.val = reliefStrengthPercent();
        reliefStrengthLabel.settext(String.format("%d%%", reliefStrengthSlider.val));
        showTerrainName.a = getBool(NConfig.Key.showTerrainName);
        simpleInspect.a = getBool(NConfig.Key.simpleInspect);
        localResTracking.a = getBool(NConfig.Key.localResTracking);
        verboseCal.a = getBool(NConfig.Key.verboseCal);
        showPersonalClaims.a = getBool(NConfig.Key.minimapClaimol);
        showVillageClaims.a = getBool(NConfig.Key.minimapVilol);
        showRealmOverlays.a = getBool(NConfig.Key.minimapRealmol);
        disableDrugEffects.a = getBool(NConfig.Key.disableDrugEffects);
        showFishNodes.a = getBool(NConfig.Key.showFishNodes);
        showFishWorldIcons.a = getBool(NConfig.Key.showFishWorldIcons);
        Object fishNodeLinkPref = NConfig.get(NConfig.Key.fishNodeLink);
        int fishNodeLinkValue = (fishNodeLinkPref instanceof Number) ? ((Number) fishNodeLinkPref).intValue() : 14;
        fishNodeLinkSlider.val = fishNodeLinkValue;
        fishNodeLinkLabel.settext(String.valueOf(fishNodeLinkValue));
        alwaysObfuscate.a = getBool(NConfig.Key.alwaysObfuscate);
        randomAreaColor.a = getBool(NConfig.Key.randomAreaColor);
        treeScaleDisableZoomHide.a = getBool(NConfig.Key.treeScaleDisableZoomHide);
        treeHarvestOverlay.a = getBool(NConfig.Key.treeHarvestOverlay);
        treeHarvestSeeds.a = getBool(NConfig.Key.treeHarvestSeeds);
        treeHarvestLeaves.a = getBool(NConfig.Key.treeHarvestLeaves);
        treeHarvestBoughs.a = getBool(NConfig.Key.treeHarvestBoughs);
        treeHarvestBark.a = getBool(NConfig.Key.treeHarvestBark);
        bushHarvestOverlay.a = getBool(NConfig.Key.bushHarvestOverlay);
        logHarvestOverlay.a = getBool(NConfig.Key.logHarvestOverlay);
        stoneHarvestOverlay.a = getBool(NConfig.Key.stoneHarvestOverlay);
        oldtrunkHarvestOverlay.a = getBool(NConfig.Key.oldtrunkHarvestOverlay);
        syncCamera.a = getBool(NConfig.Key.sync_camera);

        invGilding.a = getBool(NConfig.Key.showGilding);
        invVarOverlay.a = getBool(NConfig.Key.showVarity);
        invSlotNumbers.a = getBool(NConfig.Key.showInventoryNums);
        invStackOverlay.a = getBool(NConfig.Key.showStackOverlay);
        invAutoSplit.a = getBool(NConfig.Key.autoSplitter);
        invStudyGhosts.a = getBool(NConfig.Key.showStudyReportGhosts);
        curioFinishedSound.a = getBool(NConfig.Key.curioFinishedSound);

        Object treeScalePref = NConfig.get(NConfig.Key.treeDisplayScale);
        int treeScaleValue = 100;
        if (treeScalePref instanceof Number) {
            treeScaleValue = ((Number) treeScalePref).intValue();
        }
        treeDisplayScaleSlider.val = treeScaleValue;
        treeDisplayScaleLabel.settext(String.format("%d%%", treeScaleValue));

        Object hideStockpilePref = NConfig.get(NConfig.Key.hideStockpileScale);
        int hideStockpileValue = 50;
        if (hideStockpilePref instanceof Number) {
            hideStockpileValue = ((Number) hideStockpilePref).intValue();
        }
        hideStockpileScaleSlider.val = hideStockpileValue;
        hideStockpileScaleLabel.settext(String.format("%d%%", hideStockpileValue));

        Object minThreshold = NConfig.get(NConfig.Key.treeScaleMinThreshold);
        treeScaleMinThresholdEntry.settext(minThreshold == null ? "0" : minThreshold.toString());

        // Load language setting
        Object langPref = NConfig.get(NConfig.Key.language);
        String currentLang = langPref != null ? langPref.toString() : L10n.getLanguage();
        for (int i = 0; i < L10n.SUPPORTED_LANGUAGES.length; i++) {
            if (L10n.SUPPORTED_LANGUAGES[i][0].equals(currentLang)) {
                languageDropbox.change(L10n.SUPPORTED_LANGUAGES[i][1]);
                break;
            }
        }

        // Load preferred movement speed
        Object speedPref = NConfig.get(NConfig.Key.preferredMovementSpeed);
        int speedIndex = 2; // Default to Run
        if (speedPref instanceof Number) {
            speedIndex = ((Number) speedPref).intValue();
        }
        if (speedIndex >= 0 && speedIndex < 4) {
            String[] speeds = {L10n.get("qol.speed.crawl"), L10n.get("qol.speed.walk"), L10n.get("qol.speed.run"), L10n.get("qol.speed.sprint")};
            preferredSpeedDropbox.change(speeds[speedIndex]);
        }

        // Load preferred horse speed
        Object horseSpeedPref = NConfig.get(NConfig.Key.preferredHorseSpeed);
        int horseSpeedIndex = 2; // Default to Run
        if (horseSpeedPref instanceof Number) {
            horseSpeedIndex = ((Number) horseSpeedPref).intValue();
        }
        if (horseSpeedIndex >= 0 && horseSpeedIndex < 4) {
            String[] horseSpeeds = {L10n.get("qol.speed.crawl"), L10n.get("qol.speed.walk"), L10n.get("qol.speed.run"), L10n.get("qol.speed.sprint")};
            preferredHorseSpeedDropbox.change(horseSpeeds[horseSpeedIndex]);
        }

        Object dist = NConfig.get(NConfig.Key.temsmarkdist);
        temsmarkdistEntry.settext(dist == null ? "" : dist.toString());

        Object time = NConfig.get(NConfig.Key.temsmarktime);
        temsmarktimeEntry.settext(time == null ? "" : time.toString());
    }

    public void syncMiningOverlay() {
        miningOL.a = getBool(NConfig.Key.miningol);
        minesweeperOL.a = getBool(NConfig.Key.minesweeperol);
        showMineLevel.a = getBool(NConfig.Key.showMineLevel);
    }

    @Override
    public void save() {
        if(disableEasterEggs.visible)
            NConfig.set(NConfig.Key.disableEasterEggs, disableEasterEggs.a);
        NConfig.set(NConfig.Key.showCropStage, showCropStage.a);
        NConfig.set(NConfig.Key.showCheeseRackTrays, showCheeseRackTrays.a);
        NConfig.set(NConfig.Key.showStorageIcons, showStorageIcons.a);
        monitoring.StorageIconCache.configChanged();
        NConfig.set(NConfig.Key.simplecrops, simpleCrops.a);
        NConfig.set(NConfig.Key.nightVision, nightVision.a);
        NConfig.set(NConfig.Key.nightVisionBrightness, nightVisionBrightnessSlider.val / 100.0);
        
        // Update brightness immediately
        if(NUtils.getGameUI() != null && NUtils.getGameUI().ui != null && NUtils.getGameUI().ui.sess != null && NUtils.getGameUI().ui.sess.glob != null) {
            NUtils.getGameUI().ui.sess.glob.brighten();
        }
        
        NConfig.set(NConfig.Key.autoDrink, autoDrink.a);
        NConfig.set(NConfig.Key.autoDrinkThreshold, autoDrinkThresholdSlider.val);
        NConfig.set(NConfig.Key.autoSaveTableware, autoSaveTableware.a);
        NConfig.set(NConfig.Key.showCritterCircles, showCritterCircles.a);
        NConfig.set(NConfig.Key.nextshowCSprite, showCSprite.a);
        
        // Save mining overlay and sync with minimap button
        boolean oldMiningOL = getBool(NConfig.Key.miningol);
        NConfig.set(NConfig.Key.miningol, miningOL.a);
        NConfig.set(NConfig.Key.minesweeperol, minesweeperOL.a);
        NConfig.set(NConfig.Key.showMineLevel, showMineLevel.a);
        if(oldMiningOL != miningOL.a) {
            // Sync with minimap button
            if(NUtils.getGameUI() != null && NUtils.getGameUI().mmapw != null && NUtils.getGameUI().mmapw.minesup != null) {
                NUtils.getGameUI().mmapw.minesup.a = miningOL.a;
            }
        }
        NConfig.set(NConfig.Key.tracking, tracking.a);
        NConfig.set(NConfig.Key.crime, crime.a);
        NConfig.set(NConfig.Key.swimming, swimming.a);
        NConfig.set(NConfig.Key.openInventoryOnLogin, openInventoryOnLogin.a);
        NConfig.set(NConfig.Key.autoShowSiegeEngines, autoShowSiegeEngines.a);
        NConfig.set(NConfig.Key.disableMenugridKeys, disableMenugridKeys.a);
        NConfig.set(NConfig.Key.questNotified, questNotified.a);

        // Handle LP assistant setting change - remove overlays if disabled
        boolean oldLpassistent = getBool(NConfig.Key.lpassistent);
        NConfig.set(NConfig.Key.lpassistent, lpassistent.a);
        if(oldLpassistent != lpassistent.a) {
            if(!lpassistent.a) {
                // LP assistant was disabled - remove all LP assistant overlays
                if(NUtils.getGameUI() != null && NUtils.getGameUI().ui != null && NUtils.getGameUI().ui.sess != null) {
                    OCache oc = NUtils.getGameUI().ui.sess.glob.oc;
                    synchronized(oc) {
                        for(Gob gob : oc) {
                            if(gob != null) {
                                Gob.Overlay ol = gob.findol(NLPassistant.class);
                                if(ol != null) {
                                    ol.remove();
                                }
                            }
                        }
                    }
                }
            }
            // Force update config cache in all NGob instances to reflect the change immediately
            if(NUtils.getGameUI() != null && NUtils.getGameUI().ui != null && NUtils.getGameUI().ui.sess != null) {
                OCache oc = NUtils.getGameUI().ui.sess.glob.oc;
                synchronized(oc) {
                    for(Gob gob : oc) {
                        if(gob != null && gob.ngob != null) {
                            gob.ngob.updateConfigCache(true);
                        }
                    }
                }
            }
        }
        
        NConfig.set(NConfig.Key.debug, debug.a);
        NConfig.set(NConfig.Key.printpfmap, printpfmap.a);
        NConfig.set(NConfig.Key.tempmark, tempmark.a);
        NConfig.set(NConfig.Key.tempmarkIgnoreDist, tempmarkIgnoreDist.a);
        
        // Save cupboard settings and rebuild cupboards if changed
        boolean oldShortCupboards = getBool(NConfig.Key.shortCupboards);
        boolean oldDecalsOnTop = getBool(NConfig.Key.decalsOnTop);
        NConfig.set(NConfig.Key.shortCupboards, shortCupboards.a);
        NConfig.set(NConfig.Key.decalsOnTop, decalsOnTop.a);
        NConfig.set(NConfig.Key.lockDecals, lockDecals.a);
        if(oldShortCupboards != shortCupboards.a || oldDecalsOnTop != decalsOnTop.a) {
            rebuildCupboards();
        }

        // Save palisade settings and rebuild palisades if changed
        boolean oldShortPalisades = getBool(NConfig.Key.shortPalisades);
        NConfig.set(NConfig.Key.shortPalisades, shortPalisades.a);
        if(oldShortPalisades != shortPalisades.a) {
            rebuildPalisades();
        }

        NConfig.set(NConfig.Key.thinOutlines, thinOutlines.a);

        // Save shortWalls and trigger map re-render if changed
        boolean oldShortWalls = getBool(NConfig.Key.shortWalls);
        NConfig.set(NConfig.Key.shortWalls, shortWalls.a);
        if(oldShortWalls != shortWalls.a) {
            // Force map mesh rebuild when short walls setting changes
            if(NUtils.getGameUI() != null && NUtils.getGameUI().map != null && NUtils.getGameUI().map.glob != null) {
                MCache map = NUtils.getGameUI().map.glob.map;
                synchronized(map.grids) {
                    // Invalidate all loaded grids to trigger mesh rebuild
                    for(Coord gc : map.grids.keySet()) {
                        map.invalidate(gc);
                    }
                }

                // Also rebuild the rock tile highlight overlay since it uses wall height
                try {
                    NMapView rockTileOverlay = (NMapView) NUtils.getGameUI().map;
                    if(rockTileOverlay != null) {
                        nurgling.overlays.map.NRockTileHighlightOverlay overlay = NMapView.getRockTileOverlay();
                        if(overlay != null) {
                            overlay.forceRebuild();
                        }
                    }
                } catch(Exception e) {
                    // Silently ignore if overlay doesn't exist
                }
            }
        }

        NConfig.set(NConfig.Key.showTerrainName, showTerrainName.a);
        NConfig.set(NConfig.Key.simpleInspect, simpleInspect.a);
        NConfig.set(NConfig.Key.localResTracking, localResTracking.a);
        NConfig.set(NConfig.Key.verboseCal, verboseCal.a);
        NConfig.set(NConfig.Key.disableDrugEffects, disableDrugEffects.a);
        NConfig.set(NConfig.Key.showFishNodes, showFishNodes.a);
        NConfig.set(NConfig.Key.showFishWorldIcons, showFishWorldIcons.a);
        NConfig.set(NConfig.Key.fishNodeLink, fishNodeLinkSlider.val);
        NConfig.set(NConfig.Key.alwaysObfuscate, alwaysObfuscate.a);
        NConfig.set(NConfig.Key.randomAreaColor, randomAreaColor.a);
        NConfig.set(NConfig.Key.treeScaleDisableZoomHide, treeScaleDisableZoomHide.a);

        // Capture old harvest-overlay settings before saving
        boolean oldTreeHarvestOverlay = getBool(NConfig.Key.treeHarvestOverlay);
        boolean oldTreeHarvestSeeds = getBool(NConfig.Key.treeHarvestSeeds);
        boolean oldTreeHarvestLeaves = getBool(NConfig.Key.treeHarvestLeaves);
        boolean oldTreeHarvestBoughs = getBool(NConfig.Key.treeHarvestBoughs);
        boolean oldTreeHarvestBark = getBool(NConfig.Key.treeHarvestBark);
        boolean oldBushHarvestOverlay = getBool(NConfig.Key.bushHarvestOverlay);
        boolean oldLogHarvestOverlay = getBool(NConfig.Key.logHarvestOverlay);
        boolean oldStoneHarvestOverlay = getBool(NConfig.Key.stoneHarvestOverlay);
        boolean oldOldtrunkHarvestOverlay = getBool(NConfig.Key.oldtrunkHarvestOverlay);

        NConfig.set(NConfig.Key.treeHarvestOverlay, treeHarvestOverlay.a);
        NConfig.set(NConfig.Key.treeHarvestSeeds, treeHarvestSeeds.a);
        NConfig.set(NConfig.Key.treeHarvestLeaves, treeHarvestLeaves.a);
        NConfig.set(NConfig.Key.treeHarvestBoughs, treeHarvestBoughs.a);
        NConfig.set(NConfig.Key.treeHarvestBark, treeHarvestBark.a);
        NConfig.set(NConfig.Key.bushHarvestOverlay, bushHarvestOverlay.a);
        NConfig.set(NConfig.Key.logHarvestOverlay, logHarvestOverlay.a);
        NConfig.set(NConfig.Key.stoneHarvestOverlay, stoneHarvestOverlay.a);
        NConfig.set(NConfig.Key.oldtrunkHarvestOverlay, oldtrunkHarvestOverlay.a);

        // Rebuild harvest overlays if any setting changed
        if (oldTreeHarvestOverlay != treeHarvestOverlay.a
                || oldTreeHarvestSeeds != treeHarvestSeeds.a
                || oldTreeHarvestLeaves != treeHarvestLeaves.a
                || oldTreeHarvestBoughs != treeHarvestBoughs.a
                || oldTreeHarvestBark != treeHarvestBark.a
                || oldBushHarvestOverlay != bushHarvestOverlay.a
                || oldLogHarvestOverlay != logHarvestOverlay.a
                || oldStoneHarvestOverlay != stoneHarvestOverlay.a
                || oldOldtrunkHarvestOverlay != oldtrunkHarvestOverlay.a) {
            rebuildHarvestOverlays();
        }

        NConfig.set(NConfig.Key.sync_camera, syncCamera.a);

        int oldTreeDisplayScale = 100;
        Object oldTreeDisplayScaleObj = NConfig.get(NConfig.Key.treeDisplayScale);
        if (oldTreeDisplayScaleObj instanceof Number) {
            oldTreeDisplayScale = ((Number) oldTreeDisplayScaleObj).intValue();
        }
        NConfig.set(NConfig.Key.treeDisplayScale, treeDisplayScaleSlider.val);
        if (oldTreeDisplayScale != treeDisplayScaleSlider.val) {
            rebuildTreeScale();
        }

        int oldHideStockpileScale = 50;
        Object oldHideStockpileScaleObj = NConfig.get(NConfig.Key.hideStockpileScale);
        if (oldHideStockpileScaleObj instanceof Number) {
            oldHideStockpileScale = ((Number) oldHideStockpileScaleObj).intValue();
        }
        NConfig.set(NConfig.Key.hideStockpileScale, hideStockpileScaleSlider.val);
        if (oldHideStockpileScale != hideStockpileScaleSlider.val) {
            rebuildHideStockpiles();
        }

        int minThreshold = parseIntOrDefault(treeScaleMinThresholdEntry.text(), 0);
        NConfig.set(NConfig.Key.treeScaleMinThreshold, minThreshold);

        // Save minimap overlay settings (separate from 3D ground overlays)
        NConfig.set(NConfig.Key.minimapClaimol, showPersonalClaims.a);
        NConfig.set(NConfig.Key.minimapVilol, showVillageClaims.a);
        NConfig.set(NConfig.Key.minimapRealmol, showRealmOverlays.a);

        // Map colours and relief: both maps redraw their grids when any of these change
        boolean mapLookChanged = (getBool(NConfig.Key.uniformBiomeColors) != uniformBiomeColors.a)
            || (getBool(NConfig.Key.reliefMap) != reliefMap.a)
            || (reliefStrengthPercent() != reliefStrengthSlider.val);
        NConfig.set(NConfig.Key.uniformBiomeColors, uniformBiomeColors.a);
        NConfig.set(NConfig.Key.reliefMap, reliefMap.a);
        NConfig.set(NConfig.Key.reliefStrength, reliefStrengthSlider.val);
        if(mapLookChanged)
            redrawMaps();

        int dist = parseIntOrDefault(temsmarkdistEntry.text(), 0);
        int time = parseIntOrDefault(temsmarktimeEntry.text(), 0);
        NConfig.set(NConfig.Key.temsmarkdist, dist);
        NConfig.set(NConfig.Key.temsmarktime, time);

        if(NUtils.getGameUI() != null) {
            if(NUtils.getGameUI().mmapw != null) {
                NUtils.getGameUI().mmapw.nightvision.a = nightVision.a;
            }
        }
        if(NUtils.getUI() != null && NUtils.getUI().core != null)
            NUtils.getUI().core.debug = debug.a;

        // Inventory overlays / behavior (moved out of the inventory window).
        // For the three overlay flags backed by static fields, mirror the value so
        // the change takes effect immediately without reopening inventories.
        NConfig.set(NConfig.Key.showGilding, invGilding.a);
        haven.res.ui.tt.slot.Slotted.show = invGilding.a;
        NConfig.set(NConfig.Key.showVarity, invVarOverlay.a);
        nurgling.iteminfo.NFoodInfo.show = invVarOverlay.a;
        NConfig.set(NConfig.Key.showInventoryNums, invSlotNumbers.a);
        NConfig.set(NConfig.Key.showStackOverlay, invStackOverlay.a);
        haven.res.ui.tt.stackn.Stack.show = invStackOverlay.a;
        NConfig.set(NConfig.Key.autoSplitter, invAutoSplit.a);
        NConfig.set(NConfig.Key.showStudyReportGhosts, invStudyGhosts.a);
        NConfig.set(NConfig.Key.curioFinishedSound, curioFinishedSound.a);

        NConfig.needUpdate();
    }

    private boolean getBool(NConfig.Key key) {
        Object val = NConfig.get(key);
        return val instanceof Boolean ? (Boolean) val : false;
    }
    private static int reliefStrengthPercent() {
        Object v = NConfig.get(NConfig.Key.reliefStrength);
        return (v instanceof Number) ? ((Number) v).intValue() : 100;
    }

    /** Re-renders the grids of the corner minimap and the map window. */
    private static void redrawMaps() {
        NGameUI gui = NUtils.getGameUI();
        if(gui == null)
            return;
        if(gui.mmapw != null && gui.mmapw.miniMap != null) {
            if(gui.mmapw.miniMap instanceof nurgling.widgets.NMiniMap)
                ((nurgling.widgets.NMiniMap) gui.mmapw.miniMap).invalidateDisplayCache();
            gui.mmapw.miniMap.needUpdate = true;
        }
        if(gui.mapfile != null && gui.mapfile.view != null) {
            if(gui.mapfile.view instanceof nurgling.widgets.NMiniMap)
                ((nurgling.widgets.NMiniMap) gui.mapfile.view).invalidateDisplayCache();
            gui.mapfile.view.needUpdate = true;
        }
    }

    private int parseIntOrDefault(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch(Exception e) { return def; }
    }
    
    private void rebuildTreeScale() {
        if(NUtils.getGameUI() == null || NUtils.getGameUI().ui == null || NUtils.getGameUI().ui.sess == null) {
            return;
        }
        int scale = treeDisplayScaleSlider.val;
        OCache oc = NUtils.getGameUI().ui.sess.glob.oc;
        synchronized(oc) {
            for(Gob gob : oc) {
                if(gob != null && gob.ngob != null && gob.ngob.name != null
                    && gob.ngob.name.startsWith("gfx/terobjs/trees")
                    && !gob.ngob.name.endsWith("log") && !gob.ngob.name.endsWith("stump") && !gob.ngob.name.endsWith("oldtrunk")) {
                    gob.ngob.updateConfigCache(true);
                    if(scale < 100) {
                        gob.setattr(new nurgling.gattrr.NTreeDisplayScale(gob, scale / 100.0f));
                    } else {
                        gob.delattr(nurgling.gattrr.NTreeDisplayScale.class);
                    }
                }
            }
        }
    }

    /**
     * Applies a changed hide-stockpile display size to every hide stockpile already in view.
     */
    private void rebuildHideStockpiles() {
        if(NUtils.getGameUI() == null || NUtils.getGameUI().ui == null || NUtils.getGameUI().ui.sess == null) {
            return;
        }
        int scale = hideStockpileScaleSlider.val;
        OCache oc = NUtils.getGameUI().ui.sess.glob.oc;
        synchronized(oc) {
            for(Gob gob : oc) {
                if(gob != null && gob.ngob != null && gob.ngob.name != null
                    && gob.ngob.name.equals(nurgling.NGob.HIDE_STOCKPILE_RES)) {
                    gob.ngob.updateConfigCache(true);
                    if(scale < 100) {
                        gob.setattr(new nurgling.gattrr.NHideStockpileScale(gob, scale / 100.0f));
                    } else {
                        gob.delattr(nurgling.gattrr.NHideStockpileScale.class);
                    }
                }
            }
        }
    }

    private void rebuildHarvestOverlays() {
        if(NUtils.getGameUI() == null || NUtils.getGameUI().ui == null || NUtils.getGameUI().ui.sess == null) {
            return;
        }
        NObjHarvestOl.clearLabelCache();
        OCache oc = NUtils.getGameUI().ui.sess.glob.oc;
        synchronized(oc) {
            for(Gob gob : oc) {
                if(gob != null && gob.ngob != null && gob.ngob.name != null
                    && HarvestSpecs.forResource(gob.ngob.name) != null) {
                    gob.ngob.refreshHarvestOverlay();
                }
            }
        }
    }

    /**
     * Rebuilds all cupboard gobs to apply changed settings (shortCupboards, decalsOnTop).
     * Updates NCustomScale attribute and recreates decal overlays.
     */
    private void rebuildCupboards() {
        if(NUtils.getGameUI() == null || NUtils.getGameUI().ui == null || NUtils.getGameUI().ui.sess == null) {
            return;
        }
        OCache oc = NUtils.getGameUI().ui.sess.glob.oc;
        synchronized(oc) {
            for(Gob gob : oc) {
                if(gob != null && gob.ngob != null && gob.ngob.name != null 
                    && gob.ngob.name.contains("cupboard")) {
                    // Update config cache to reflect new settings
                    gob.ngob.updateConfigCache(true);
                    
                    // Update NCustomScale for short cupboards
                    if(shortCupboards.a) {
                        if(gob.getattr(nurgling.gattrr.NCustomScale.class) == null) {
                            gob.setattr(new nurgling.gattrr.NCustomScale(gob));
                        }
                    } else {
                        gob.delattr(nurgling.gattrr.NCustomScale.class);
                    }
                    
                    // Recreate parchment-decal overlays so bone offset is re-evaluated
                    java.util.List<Gob.Overlay> decalsToRecreate = new java.util.ArrayList<>();
                    for(Gob.Overlay ol : gob.ols) {
                        if(ol.spr != null && ol.spr.res != null 
                            && ol.spr.res.name.contains("parchment-decal")
                            && ol.sm instanceof OCache.OlSprite) {
                            decalsToRecreate.add(ol);
                        }
                    }
                    
                    for(Gob.Overlay ol : decalsToRecreate) {
                        OCache.OlSprite os = (OCache.OlSprite) ol.sm;
                        int olid = ol.id;
                        // Remove old overlay
                        ol.remove(false);
                        // Create new overlay with same data - bone offset will be re-evaluated
                        Gob.Overlay newOl = new Gob.Overlay(gob, olid, new OCache.OlSprite(os.res, os.sdt));
                        gob.addol(newOl, false);
                    }
                }
            }
        }
    }

    /**
     * Rebuilds all palisade gobs to apply changed settings (shortPalisades).
     * Updates NCustomScale attribute.
     */
    private void rebuildPalisades() {
        if(NUtils.getGameUI() == null || NUtils.getGameUI().ui == null || NUtils.getGameUI().ui.sess == null) {
            return;
        }
        OCache oc = NUtils.getGameUI().ui.sess.glob.oc;
        synchronized(oc) {
            for(Gob gob : oc) {
                if(gob != null && gob.ngob != null && gob.ngob.name != null
                    && gob.ngob.name.contains("palisade")) {
                    // Update config cache to reflect new settings
                    gob.ngob.updateConfigCache(true);

                    // Update NCustomScale for short palisades
                    if(shortPalisades.a) {
                        if(gob.getattr(nurgling.gattrr.NCustomScale.class) == null) {
                            gob.setattr(new nurgling.gattrr.NCustomScale(gob));
                        }
                    } else {
                        gob.delattr(nurgling.gattrr.NCustomScale.class);
                    }
                }
            }
        }
    }

    /** Re-reads the storage icon flag after its hotkey changed it, so Save doesn't undo that. */
    public void syncStorageIcons() {
        showStorageIcons.a = getBool(NConfig.Key.showStorageIcons);
    }
}
