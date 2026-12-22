package nurgling;

import haven.*;
import nurgling.areas.*;
import nurgling.conf.*;
import nurgling.conf.QuickActionPreset;
import nurgling.profiles.ProfileManager;
import nurgling.scenarios.Scenario;
import nurgling.sessions.SessionContext;
import nurgling.sessions.SessionManager;
import nurgling.sessions.ThreadLocalUI;
import nurgling.tools.NFileUtils;
import nurgling.widgets.NCornerMiniMap;
import org.json.*;

import java.awt.*;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.text.ParseException;
import java.util.*;
import java.util.stream.*;

public class NConfig
{
    public static NCore.BotmodSettings botmod = null;

    public enum Key
    {
        vilol, claimol, realmol,
        minimapVilol, minimapClaimol, minimapRealmol,
        mapClaimsShown,
        showThingwallLinks,
        selectedWorld,
        charlistSort,
        showVarity,
        autoSplitter,
        showGilding,
        showStackOverlay,
        autoDropper,
        is_real_time,
        baseurl,
        credentials,
        dragprop,
        numbelts,
        toolbelts,
        resizeprop,
        showCropStage,
        showCheeseRackTrays,
        showStorageIcons,
        nightVision,
        nightVisionBrightness,
        showBB,
        nextflatsurface,
        flatsurface,
        nextshowCSprite,
        showCSprite,
        // Legacy, migration-only: folded into hideConf on load (see read()). Kept as a constant
        // purely so old config files still parse into something we can migrate from.
        hideNature,
        hideEarthworm,
        hideConf,
        /** Per-resource display settings from the gob "Configure" window; see nurgling.tools.GobCustomize. */
        gobConf,
        hideBoxFillColor,
        hideBoxEdgeColor,
        hideBoxLineWidth,
        hideBoxDisplayMode,
        invert_hor,
        invert_ver,
        kinprop,
        show_drag_menu,
        cowsprop,
        horseprop,
        goatsprop,
        chopperprop,
        blueprintplanterprop,
        autofloweractionprop,
        carrierprop,
        liftSeen,
        areamoverprop,
        prepblockprop,
        prepboardprop,
        sheepsprop,
        pigsprop,
        discordNotification,
        discordWebhookUrl,
        showGrid,
        graphics,
        showView,
        disableWinAnim,
        disableMenugridKeys,
        crime,
        tracking,
        swimming,
        debug,
        botFavourites,
        claydiggerprop,
        miningol,
        minesweeperol,
        showMineLevel,
        levelOverlay,
        levelOverlayOpacity,
        levelOverlayMarks,
        miningoverlaymemory,
        masterminerprop,
        masterminermarkingconfig,
        q_pattern,
        q_range,
        q_visitor,
        q_door,
        q_presets,
        q_current_preset,
        petals,
        singlePetal,
        asenable,
        autoMapper,
        endpoint,
        automaptrack,
        unloadgreen,
        sendOverlays,
        kamiCompatMapper,
        showInventoryNums,
        hidecredo,
        autoDrink,
        autoDrinkThreshold,
        autoSaveTableware,
        chipperprop,
        drinkerprop,
        animalrad,
        smokeprop,
        worldexplorerprop,
        riverexplorerprop,
        questNotified, lpassistent, fishingsettings, boatfishingsettings,
        serverNode, serverUser, serverPass, postgresMaxConnections, ndbenable, shareHearthSecret, autoHearthSecret, sharePosition, showPeerPositions, todoNotify, dbGrantRole, dbStatsOverlay, mapShareMarkers, harvestautorefill, cleanupQContainers, qfarmerStashScythe, autoEquipTravellersSacks, qualityGrindSeedingPatter, postgres, sqlite, dbFilePath, simplecrops,
        temsmarktime, exploredAreaEnable, chunkNavOverlay, navMapNew, navMapShadow, navMapPause, pfFast, pfShadow, minimapTogglesShown, player_box, player_fov, temsmarkdist, tempmark, tempmarkIgnoreDist, gridbox, gridWallColor, gridDiagonals, gridDiagonalColor, useGlobalPf, allowCarts, useHFinGlobalPF, boxFillColor, boxEdgeColor, boxLineWidth, ropeAfterFeeding, ropeAfterTaiming, eatingConf, deersprop,dropConf, printpfmap, fonts,
        areaRankPresets,  // Map of areaId -> Map of animalType -> presetName
        shortCupboards,
        shortPalisades,
        shortWalls,
        hideStockpileScale,
        decalsOnTop,
        lockDecals,
        fillCompostWithSwill,
        ignoreStrawInFarmers,
        persistentBarrelLabels,
        uniformBiomeColors,
        reliefMap,           // minimap/map window: shaded relief from the saved heights
        reliefStrength,      // relief shading strength, percent (100 = normal)
        levelPlanWorldBorder, // leveling plans: draw each plan's border on the ground in the world
        inventoryRightPanelShow,
        craftUseStorage,     // craft window: autocraft may fetch inputs with no area from the Storage Items index
        inventoryRightPanelMode,
        showTerrainName,
        validateAllCropsBeforeHarvest,
        skipButcherInKFC,
        skipPluckingCocksInKFC,
        skipButcherInDuck,
        skipPluckingDrakesInDuck,
        studyDeskLayout,
        studyReportGhosts,   // per-character study report slot history, drawn as ghosts (NStudyInventory)
        showStudyReportGhosts,
        curioFinishedSound,
        milestones,          // MilestoneRegistry's persisted gobHash -> {location, destinations[]} map
        milestoneTracking,   // Whether MilestoneTracker passively records signpost/milestone travel
        kinOnlineSound,      // Whether the "X is now online." kin message plays its chime
        roadTags,            // RoadTags' private per-post road labels shown in milestone windows
        tunnelingBot,        // TunnelingDialog's last choices (direction, support, sides, wings, road, ore stop)
        waypointRetryOnStuck,
        holdToMove,
        verboseCal,
        pluginsAllowUnsigned,  // Dev only: load external plugin jars without signature verification
        pluginsDir,            // Optional override for the plugin drop-folder (default: "plugins")
        highlightRockTiles,
        preferredMovementSpeed,
        preferredHorseSpeed,
        uiOpacity,
        useSolidBackground,
        windowBackgroundColor,
        picklingBeetroots,
        sync_camera,
        picklingCarrots,
        picklingEggs,
        picklingHerring,
        picklingOlives,
        picklingCucumbers,
        picklingRedOnion,
        picklingYellowOnion,
        openInventoryOnLogin,
        autoShowSiegeEngines,
        bbDisplayMode,
        showCritterCircles,
        critterCircleSettings,
        showBeehiveRadius,
        showTroughRadius,
        showMoundBedRadius,
        showMineSupportRadius,
        showDamageShields,
        disableTileSmoothing,
        disableTileTransitions,
        disableCloudShadows,
        darkenDeepOcean,
        disableDrugEffects,
        showFishNodes,
        showFishWorldIcons,
        fishNodeLink,
        rememberedGround,
        rememberedGroundRange,
        rememberedGroundWash,
        rememberedGroundDetail,
        disableEasterEggs,
        easterEggSeen,
        simpleInspect,
        localResTracking,
        showSpeedometer,
        showPathLine,
        squadPathfind,
        squadStopBots,
        squadFormation,
        squadGroups,
        squadAutoView,
        commanderEdgeScroll,
        commanderQuickBar,
        commanderLayout,
        decoupledRender,
        plagueSkin,
        nurglingify,
        charselSmoke,
        charselArt,
        pathLineWidth,
        pathLineColor,
        parasiteBotEnabled,
        leechAction,
        tickAction,
        autoHearthOnUnknown,
        autoLogoutOnUnknown,
        alarmDelayFrames,
        alwaysObfuscate,
        boughbeeprop,
        questtrackerprop,
        foragerprop,
        trufflepigprop,
        buttonStyle,
        newUi,
        showQuestGiverNames,
        questGiverMapStatus,
        questGiverMapDim,
        showThingwallNames,
        showPartyMemberNames,
        trackingVectors,
        // Combat HUD (FightBuffsInfo / FightActions panels)
        combatShowOpeningsAsLetters,
        combatShowHotkeys,
        combatShowDamagePrediction,
        combatSingleRowMoves,
        combatShowEstimatedAgility,
        combatShowHealthBar,
        combatShowStaminaBar,
        combatShowCreatureHp,
        combatIncludeHHPText,
        combatColorOffbalance,
        combatColorReeling,
        combatColorCornered,
        combatColorDizzy,
        combatColorMyIP,
        combatColorEnemyIP,
        randomAreaColor,
        treeScaleDisableZoomHide,
        treeScaleMinThreshold,
        treeHarvestOverlay,
        treeHarvestSeeds,
        treeHarvestLeaves,
        treeHarvestBoughs,
        treeHarvestBark,
        bushHarvestOverlay,
        logHarvestOverlay,
        stoneHarvestOverlay,
        oldtrunkHarvestOverlay,
        treeDisplayScale,
        thinOutlines,
        itemQualityOverlay,
        stackQualityOverlay,
        amountOverlay,
        studyInfoOverlay,
        progressOverlay,
        volumeOverlay,
        equipProxySlots,
        equipmentBotConfig,
        // Starvation alert settings
        starvationAlertEnabled,
        starvationPopup1Threshold,
        starvationPopup2Threshold,
        starvationVignetteStartThreshold,
        starvationVignetteCriticalThreshold,
        starvationSoundThreshold,
        starvationSoundInterval,
        // Timer notifications
        timerSoundResource,
        timerSoundPin,
        timerSoundReminder,
        timerFlashTaskbar,
        timerCombatQuiet,
        timerMyCharacters,
        taskHeadsUpMinutes,
        taskNotifyDone,
        // Auto-logout settings
        autoLogoutEnabled,
        autoLogoutThreshold,
        autoLogoutCountdown,
        autoLogoutDelay,
        // Finery forge bot: no new batch below this energy (0 = off)
        ffMinEnergy,
        // Bot path display
        showBotPathOnMinimap,
        showBotPathOnGround,
        // Route Walker: the route picked last, so the window reopens on it
        routeWalkerLast,
        // Movement waypoints (alt+click) drawn in the 3D world
        showWaypointsInWorld,
        pingSound,
        waypointColorActive,
        waypointColorQueued,
        // Ground trail to containers matching the item search
        showStorageTrail,
        storageTrailColor,
        storageTrailMax,
        // Storage Items window: only show containers in the village (ChunkNavGraph.pieceWithMostAreas)
        storageOnlyVillage,
        recipeSearchAsItemSearch,
        // Map tools panel
        showTreeIcons,
        showFishIcons,
        clusterMinedMarks,
        prospectMarks,
        // Forage finds: picked forageables with their quality
        showForageFinds,
        recordForageFinds,
        forageMinQuality,
        // Localization
        language,
        // Calculators window: cheese rack calculator rows and stage-hour overrides (JSON string)
        cheeseRackCalculator,
        // Bard bot: last song, part ("" = auto melody, "*" = all parts), instrument, transpose ("auto" or semitones), tempo %, loop, play all songs
        bardSong,
        bardPart,
        bardInstrument,
        bardTranspose,
        bardTempo,
        bardLoop,
        bardPlayAll,
        // Acid: this client's instrument plays as a 303 for Nurgling listeners; sequencer patterns (JSON) and tempo
        acidInstruments,
        acidPatterns,
        acidBpm,
        acidKnobs,
        acidChain,
        // Music: saved synth presets (JSON) and the Track studio's last project
        acidPresets,
        musicProject,
        drumKnobs
    }

    public enum BBDisplayMode
    {
        FILLED,           // Fill and outline both with depth test (both hidden behind objects)
        FILLED_ALWAYS,    // Fill with depth test (hidden), outline without depth test (always visible)
        OUTLINE,          // Outline only with depth test (hidden behind objects)
        OUTLINE_ALWAYS,   // Outline only without depth test (always visible)
        OFF               // Disabled
    }


    public NConfig() {
        this(null);
    }

    public NConfig(String genus) {
        this.genus = genus;
        if (genus != null && !genus.isEmpty()) {
            this.profileManager = new ProfileManager(genus);
            this.profileManager.ensureProfileExists();
        }
        conf = new ConfMap();

        conf.put(Key.vilol, false);
        conf.put(Key.claimol, false);
        conf.put(Key.realmol, false);
        conf.put(Key.minimapVilol, false);
        conf.put(Key.minimapClaimol, false);
        conf.put(Key.minimapRealmol, false);
        conf.put(Key.mapClaimsShown, true);
        conf.put(Key.showThingwallLinks, false);
        conf.put(Key.selectedWorld, null);
        conf.put(Key.charlistSort, "played");
        conf.put(Key.showVarity, false);
        conf.put(Key.autoSplitter, false);
        conf.put(Key.showGilding, false);
        conf.put(Key.showStackOverlay, true);
        conf.put(Key.autoDropper, false);
        conf.put(Key.dropConf, new JSONArray());
        conf.put(Key.is_real_time, true);
        conf.put(Key.numbelts, 3);
        conf.put(Key.showCropStage, false);
        conf.put(Key.showCheeseRackTrays, true);
        conf.put(Key.showStorageIcons, true);
        conf.put(Key.nightVision, false);
        conf.put(Key.nightVisionBrightness, 0.65);
        conf.put(Key.showBB, false);
        conf.put(Key.bbDisplayMode, "FILLED");
        conf.put(Key.nextflatsurface, false);
        conf.put(Key.flatsurface, false);
        conf.put(Key.nextshowCSprite, false);
        conf.put(Key.showCSprite, true);
        conf.put(Key.hideEarthworm, true);  // true = show earthworms (checkbox unchecked by default)
        conf.put(Key.hideConf, nurgling.tools.GobHide.defaults());
        conf.put(Key.gobConf, new HashMap<String, Object>());
        // Hidden-object boxes are styled independently of the general showBB boxes; these defaults
        // match the old shared values so upgrading users see no visual change.
        conf.put(Key.hideBoxFillColor, new Color(227, 28, 1, 195));
        conf.put(Key.hideBoxEdgeColor, new Color(224, 193, 79, 255));
        conf.put(Key.hideBoxLineWidth, 4);
        conf.put(Key.hideBoxDisplayMode, "FILLED");
        conf.put(Key.pluginsAllowUnsigned, false);  // default: only load signed plugins
        conf.put(Key.invert_hor, false);
        conf.put(Key.invert_ver, false);
        conf.put(Key.show_drag_menu, true);
        conf.put(Key.discordWebhookUrl, "");
        conf.put(Key.cheeseRackCalculator, "");
        conf.put(Key.bardSong, "");
        conf.put(Key.bardPart, "");
        conf.put(Key.bardInstrument, "Any");
        conf.put(Key.bardTranspose, "auto");
        conf.put(Key.bardTempo, 100);
        conf.put(Key.bardLoop, false);
        conf.put(Key.bardPlayAll, false);
        conf.put(Key.acidInstruments, false);
        conf.put(Key.acidPatterns, "");
        conf.put(Key.acidBpm, 125);
        conf.put(Key.acidKnobs, "");
        conf.put(Key.acidChain, "");
        conf.put(Key.acidPresets, "");
        conf.put(Key.musicProject, "");
        conf.put(Key.drumKnobs, "");
        conf.put(Key.showGrid, false);
        conf.put(Key.showView, false);
        conf.put(Key.showTreeIcons, true);
        conf.put(Key.showFishIcons, true);
        conf.put(Key.clusterMinedMarks, true);
        conf.put(Key.showForageFinds, true);
        conf.put(Key.recordForageFinds, false);
        conf.put(Key.forageMinQuality, 0);
        conf.put(Key.prospectMarks, new ProspectMarkSettings());
        conf.put(Key.disableWinAnim, true);
        conf.put(Key.disableMenugridKeys, false);
        conf.put(Key.baseurl, "https://raw.githubusercontent.com/aleksandrsvoboda/nurgling-release/stable/ver");
        conf.put(Key.miningol, true);
        conf.put(Key.minesweeperol, true);
        conf.put(Key.showMineLevel, true);
        conf.put(Key.levelOverlay, -1);        // Big map: the level drawn over the shown one; -1 = none
        conf.put(Key.levelOverlayOpacity, 50); // Percent, 10-90
        conf.put(Key.levelOverlayMarks, true);
        conf.put(Key.miningoverlaymemory, new ArrayList<NMiningOverlayMemory>());
        conf.put(Key.masterminerprop, new ArrayList<NMasterMinerProp>());
        conf.put(Key.masterminermarkingconfig, new ArrayList<NMasterMinerMarkingConfig>());
        conf.put(Key.crime, false);
        conf.put(Key.tracking, false);
        conf.put(Key.swimming, false);
        conf.put(Key.debug, false);
        conf.put(Key.botFavourites, new ArrayList<HashMap<String, Object>>());
        conf.put(Key.hidecredo, true);
        conf.put(Key.q_visitor, false);
        conf.put(Key.q_door, true);
        conf.put(Key.q_range, 2);
        conf.put(Key.q_current_preset, "Default");
        conf.put(Key.singlePetal, false);
        conf.put(Key.asenable, true);
        conf.put(Key.autoMapper, false);
        conf.put(Key.automaptrack, false);
        conf.put(Key.unloadgreen, false);
        conf.put(Key.sendOverlays, false);
        conf.put(Key.kamiCompatMapper, false);
        conf.put(Key.showInventoryNums, true);
        conf.put(Key.autoDrink, false);
        conf.put(Key.autoDrinkThreshold, 50);  // Stamina % at or below which auto-drink triggers (10-95)
        conf.put(Key.autoSaveTableware, true);
        conf.put(Key.endpoint, "");
        conf.put(Key.questNotified, false);
        conf.put(Key.lpassistent, false);
        conf.put(Key.simplecrops, true);
        conf.put(Key.simpleInspect, false);
        conf.put(Key.localResTracking, true);
        conf.put(Key.ndbenable, false);
        conf.put(Key.shareHearthSecret, true);
        /* Live position markers are on out of the box: everyone sharing a database has already
         * been let in, and the feature is worthless unless most of them are publishing. Both halves
         * are separately switchable in Database settings. */
        conf.put(Key.sharePosition, true);
        conf.put(Key.showPeerPositions, true);
        conf.put(Key.todoNotify, true);
        conf.put(Key.autoHearthSecret, true);
        conf.put(Key.dbGrantRole, "PUBLIC");
        conf.put(Key.dbStatsOverlay, false);
        conf.put(Key.harvestautorefill, false);
        conf.put(Key.cleanupQContainers, false);
        conf.put(Key.qfarmerStashScythe, false);
        conf.put(Key.autoEquipTravellersSacks, false);
        conf.put(Key.qualityGrindSeedingPatter, "4x1");
        conf.put(Key.useGlobalPf, false);
        conf.put(Key.allowCarts, false);
        conf.put(Key.useHFinGlobalPF, false);
        conf.put(Key.sqlite, false);
        conf.put(Key.postgres, false);
        conf.put(Key.mapShareMarkers, true);
        conf.put(Key.postgresMaxConnections, 5);
        conf.put(Key.dbFilePath, "");
        conf.put(Key.serverNode, "");
        conf.put(Key.serverPass, "");
        conf.put(Key.serverUser, "");
        conf.put(Key.exploredAreaEnable, false);
        conf.put(Key.chunkNavOverlay, false);
        // Navigation map: false = classic (chunknav/), true = new (chunknav3/). Shadow = also record the new one while classic is used.
        conf.put(Key.navMapNew, true);
        conf.put(Key.navMapShadow, false);
        conf.put(Key.navMapPause, false);
        // Pathfinder search: fast (FastSearch, same paths as the classic Graph) or classic; shadow = run both and log the comparison.
        conf.put(Key.pfFast, false);
        conf.put(Key.pfShadow, false);
        conf.put(Key.minimapTogglesShown, true);
        conf.put(Key.player_box, false);
        conf.put(Key.player_fov, false);
        conf.put(Key.gridbox, false);
        conf.put(Key.gridDiagonals, false);
        conf.put(Key.tempmark, false);
        conf.put(Key.tempmarkIgnoreDist, false);
        conf.put(Key.temsmarkdist, 4);
        conf.put(Key.temsmarktime, 3);
        conf.put(Key.fonts, new FontSettings());
        conf.put(Key.ropeAfterFeeding, false);
        conf.put(Key.ropeAfterTaiming, true);
        conf.put(Key.shortCupboards, false);
        conf.put(Key.shortPalisades, true);
        conf.put(Key.shortWalls, false);
        conf.put(Key.hideStockpileScale, 50);  // Hide stockpile display size percentage (25-100)
        conf.put(Key.decalsOnTop, false);
        conf.put(Key.lockDecals, false);
        conf.put(Key.fillCompostWithSwill, false);
        conf.put(Key.ignoreStrawInFarmers, false);
        conf.put(Key.skipButcherInKFC, false);
        conf.put(Key.skipPluckingCocksInKFC, false);
        conf.put(Key.skipButcherInDuck, false);
        conf.put(Key.skipPluckingDrakesInDuck, false);
        conf.put(Key.printpfmap, false);
        conf.put(Key.boxLineWidth, 4);
        conf.put(Key.persistentBarrelLabels, false);
        conf.put(Key.uniformBiomeColors, false);
        conf.put(Key.reliefMap, true);
        conf.put(Key.reliefStrength, 100);
        conf.put(Key.levelPlanWorldBorder, true);
        conf.put(Key.inventoryRightPanelShow, false);
        conf.put(Key.craftUseStorage, false);
        conf.put(Key.inventoryRightPanelMode, "EXPANDED");
        conf.put(Key.showTerrainName, false);
        conf.put(Key.validateAllCropsBeforeHarvest, false);
        conf.put(Key.studyDeskLayout, "");
        conf.put(Key.studyReportGhosts, "");
        conf.put(Key.showStudyReportGhosts, true);
        conf.put(Key.curioFinishedSound, true);
        conf.put(Key.milestones, "");
        conf.put(Key.milestoneTracking, true);
        conf.put(Key.kinOnlineSound, true);
        conf.put(Key.roadTags, "");
        conf.put(Key.tunnelingBot, "");
        conf.put(Key.waypointRetryOnStuck, true);
        conf.put(Key.holdToMove, false);
        conf.put(Key.verboseCal, false);
        conf.put(Key.highlightRockTiles, true);
        conf.put(Key.showSpeedometer, false);
        conf.put(Key.showPathLine, false);
        conf.put(Key.squadPathfind, true);
        conf.put(Key.squadStopBots, false);
        conf.put(Key.squadFormation, "GRID");
        conf.put(Key.squadGroups, "");
        conf.put(Key.squadAutoView, true);
        conf.put(Key.commanderEdgeScroll, true);
        conf.put(Key.commanderQuickBar, "");
        conf.put(Key.commanderLayout, "");
        conf.put(Key.decoupledRender, false);
        conf.put(Key.plagueSkin, false);
        conf.put(Key.nurglingify, false);
        conf.put(Key.charselSmoke, true);
        conf.put(Key.charselArt, 0);
        conf.put(Key.pathLineWidth, 4);
        conf.put(Key.pathLineColor, new Color(255, 255, 0));  // Yellow

        ArrayList<HashMap<String, Object>> qpattern = new ArrayList<>();
        HashMap<String, Object> res1 = new HashMap<>();
        res1.put("type", "NPattern");
        res1.put("name", ".*cart");
        res1.put("enabled", true);
        qpattern.add(res1);
        HashMap<String, Object> res2 = new HashMap<>();
        res2.put("type", "NPattern");
        res2.put("name", "gfx/kritter/.*");
        res2.put("enabled", true);
        qpattern.add(res2);
        HashMap<String, Object> res3 = new HashMap<>();
        res3.put("type", "NPattern");
        res3.put("name", "gfx/terobjs/herbs.*");
        res3.put("enabled", true);
        qpattern.add(res3);
        conf.put(Key.q_pattern, qpattern);

        // Quick Action Presets
        ArrayList<QuickActionPreset> qpresets = new ArrayList<>();
        qpresets.add(QuickActionPreset.createDefault());
        conf.put(Key.q_presets, qpresets);

        ArrayList<HashMap<String, Object>> petal = new ArrayList<>();
        HashMap<String, Object> pres1 = new HashMap<>();
        pres1.put("type", "NPetal");
        pres1.put("name", "Giddyup!");
        pres1.put("enabled", true);
        petal.add(pres1);
        conf.put(Key.petals, petal);

        ArrayList<NDragProp> dragprop = new ArrayList<>();
        dragprop.add(new NDragProp(new Coord(570, 108), false, true, "Fightview"));
        dragprop.add(new NDragProp(new Coord(549, -12), false, true, "minimap"));
        dragprop.add(new NDragProp(new Coord(524, 84), false, true, "quests"));
        dragprop.add(new NDragProp(new Coord(493, 441), false, true, "menugrid"));
        dragprop.add(new NDragProp(new Coord(-4, 84), false, true, "speedmeter"));
        dragprop.add(new NDragProp(new Coord(-4, 400), false, true, "ChatUI"));
        dragprop.add(new NDragProp(new Coord(-4, 348), false, true, "belt0"));
        dragprop.add(new NDragProp(new Coord(-4, 318), false, true, "belt1"));
        dragprop.add(new NDragProp(new Coord(-4, 288), false, true, "belt2"));
        dragprop.add(new NDragProp(new Coord(508, 396), false, true, "mainmenu"));
        dragprop.add(new NDragProp(new Coord(-4, 124), false, true, "metergfx/hud/meter/hp"));
        dragprop.add(new NDragProp(new Coord(-4, 164), false, true, "metergfx/hud/meter/stam"));
        dragprop.add(new NDragProp(new Coord(-4, 204), false, true, "metergfx/hud/meter/nrj"));
        dragprop.add(new NDragProp(new Coord(-4, 244), false, true, "botsmenu"));
        dragprop.add(new NDragProp(new Coord(-4, 300), false, true, "EquipProxy"));
        dragprop.add(new NDragProp(new Coord(620, 212), false, true, "alarm"));
        dragprop.add(new NDragProp(new Coord(156, -4), false, true, "Calendar"));
        dragprop.add(new NDragProp(new Coord(428, -4), false, true, "bufflist"));
        dragprop.add(new NDragProp(new Coord(60, 244), false, true, "party"));
        dragprop.add(new NDragProp(new Coord(300, 550), false, true, "BeltProxy"));
        conf.put(Key.dragprop, dragprop);

        ArrayList<NAreaRad> arearadprop = new ArrayList<>();
        arearadprop.add(new NAreaRad("gfx/kritter/bat/bat", 50));
        arearadprop.add(new NAreaRad("gfx/kritter/boar/boar", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/bear/bear", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/bear/polarbear", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/adder/adder", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/goat/wildgoat", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/badger/badger", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/lynx/lynx", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/mammoth/mammoth", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/moose/moose", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/wolf/wolf", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/walrus/walrus", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/orca/orca", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/wolverine/wolverine", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/eagleowl/eagleowl", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/goldeneagle/goldeneagle", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/goat/goat", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/troll/troll", 200));
        NAreaRad ratRad = new NAreaRad("gfx/kritter/rat/rat", 200);
        // Plain Rat isn't dangerous - explicit here so a brand-new config's default animal list starts correct.
        ratRad.dangerous = false;
        arearadprop.add(ratRad);
        arearadprop.add(new NAreaRad("gfx/kritter/eagle/eagle", 200));
        arearadprop.add(new NAreaRad("gfx/kritter/cavelouse/cavelouse", 200));
        arearadprop.add(new NAreaRad("gfx/kritter/boreworm/boreworm", 200));
        arearadprop.add(new NAreaRad("gfx/kritter/woodscorpion/woodscorpion", 30));
        arearadprop.add(new NAreaRad("gfx/kritter/rat/caverat", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/ooze/greenooze", 100));
        arearadprop.add(new NAreaRad("gfx/kritter/caveangler/caveangler", 100));
        conf.put(Key.animalrad, arearadprop);

        // Movement speed setting (0=Crawl, 1=Walk, 2=Run, 3=Sprint)
        conf.put(Key.preferredMovementSpeed, 2);  // Default to Run (unchanged)
        conf.put(Key.preferredHorseSpeed, 2);     // Default to Run for horses (unchanged)

        // UI Opacity settings
        conf.put(Key.uiOpacity, 1.0f);  // Default to fully opaque
        conf.put(Key.useSolidBackground, false);  // Default to texture mode
        conf.put(Key.windowBackgroundColor, new java.awt.Color(0x1C, 0x25, 0x26));  // #1C2526
        conf.put(Key.buttonStyle, "tbtn");  // Default button style
        conf.put(Key.newUi, true);  // New look by default; Options > Interface > New UI turns it off

        // Pickling settings
        conf.put(Key.picklingBeetroots, true);
        conf.put(Key.picklingCarrots, true);
        conf.put(Key.picklingEggs, true);
        conf.put(Key.picklingHerring, true);
        conf.put(Key.picklingOlives, true);
        conf.put(Key.picklingCucumbers, true);
        conf.put(Key.picklingRedOnion, true);
        conf.put(Key.picklingYellowOnion, true);

        // Login settings
        conf.put(Key.openInventoryOnLogin, false);  // Default to closed (current behavior)
        conf.put(Key.autoShowSiegeEngines, true);   // Default to on per user request

        // Critter circles - colored discs under small critters for easier clicking
        conf.put(Key.showCritterCircles, true);
        conf.put(Key.critterCircleSettings, nurgling.overlays.NCritterCircle.buildDefaultConfigs());

        // Object radius overlays - simple boolean flags
        conf.put(Key.showBeehiveRadius, false);
        conf.put(Key.showTroughRadius, false);
        conf.put(Key.showMoundBedRadius, false);
        conf.put(Key.showMineSupportRadius, false);

        // Damage shields display
        conf.put(Key.showDamageShields, true);

        // Terrain tile rendering settings
        conf.put(Key.disableTileSmoothing, false);
        conf.put(Key.disableTileTransitions, false);
        conf.put(Key.disableCloudShadows, false);
        conf.put(Key.darkenDeepOcean, false);
        conf.put(Key.disableDrugEffects, true);  // Default to disabled for better performance
        conf.put(Key.showFishNodes, false);
        conf.put(Key.showFishWorldIcons, false);
        conf.put(Key.fishNodeLink, 14);  // Splash points this close (tiles) belong to one fish node
        // Remembered ground: explored terrain drawn past the live area, from the map file
        conf.put(Key.rememberedGround, false);
        conf.put(Key.rememberedGroundRange, 8);     // grids around the character
        conf.put(Key.rememberedGroundWash, 50);     // percent toward grey
        conf.put(Key.rememberedGroundDetail, 100);  // percent: how far each level of detail reaches
        conf.put(Key.disableEasterEggs, false);
        conf.put(Key.easterEggSeen, false);
        
        // Parasite bot settings
        conf.put(Key.parasiteBotEnabled, false);
        conf.put(Key.leechAction, "ground");  // "nothing", "ground" or "inventory"
        conf.put(Key.tickAction, "ground");   // "nothing", "ground" or "inventory"
        
        // Safety settings - auto hearth/logout on unknown players
        conf.put(Key.autoHearthOnUnknown, false);
        conf.put(Key.autoLogoutOnUnknown, false);
        conf.put(Key.alarmDelayFrames, 20);  // Delay before unknown player triggers alarm
        
        // Auth obfuscation - bypass firewall blocks
        conf.put(Key.alwaysObfuscate, false);
        
        // Map marker name display settings
        conf.put(Key.showQuestGiverNames, true);
        conf.put(Key.questGiverMapStatus, true);
        conf.put(Key.questGiverMapDim, true);
        conf.put(Key.showThingwallNames, true);
        conf.put(Key.showPartyMemberNames, true);
        
        // Map tracking vectors
        conf.put(Key.trackingVectors, false);
        
        // Combat HUD
        conf.put(Key.combatShowOpeningsAsLetters, false);
        conf.put(Key.combatShowHotkeys, true);
        conf.put(Key.combatShowDamagePrediction, true);
        conf.put(Key.combatSingleRowMoves, false);
        conf.put(Key.combatShowEstimatedAgility, true);
        conf.put(Key.combatShowHealthBar, true);
        conf.put(Key.combatShowStaminaBar, true);
        conf.put(Key.combatShowCreatureHp, true);
        conf.put(Key.combatIncludeHHPText, false);
        conf.put(Key.combatColorOffbalance, nurgling.conf.NCombatData.DEF_GREEN);
        conf.put(Key.combatColorReeling, nurgling.conf.NCombatData.DEF_YELLOW);
        conf.put(Key.combatColorCornered, nurgling.conf.NCombatData.DEF_RED);
        conf.put(Key.combatColorDizzy, nurgling.conf.NCombatData.DEF_BLUE);
        conf.put(Key.combatColorMyIP, nurgling.conf.NCombatData.DEF_MYIP);
        conf.put(Key.combatColorEnemyIP, nurgling.conf.NCombatData.DEF_ENEMYIP);

        // Random area color on creation
        conf.put(Key.randomAreaColor, false);
        
        // Tree scale overlay settings
        conf.put(Key.treeScaleDisableZoomHide, false);  // If true, always show full label (don't hide on zoom out)
        conf.put(Key.treeScaleMinThreshold, 0);  // Minimum growth % to display tree scale (0 = show all)
        conf.put(Key.treeHarvestOverlay, false);  // Show harvest icons on mature trees (master toggle)
        conf.put(Key.treeHarvestSeeds, true);     // Sub-filter: show seed/fruit icons
        conf.put(Key.treeHarvestLeaves, true);    // Sub-filter: show leaf icons
        conf.put(Key.treeHarvestBoughs, true);    // Sub-filter: show bough icons
        conf.put(Key.treeHarvestBark, true);      // Sub-filter: show bark icons
        conf.put(Key.bushHarvestOverlay, false);  // Show harvest icons on mature bushes
        conf.put(Key.logHarvestOverlay, false);   // Show harvest icons on felled logs (Board/Block)
        conf.put(Key.stoneHarvestOverlay, false); // Show harvest icons on mineable stones
        conf.put(Key.oldtrunkHarvestOverlay, false); // Show harvest icons on old trunks
        conf.put(Key.treeDisplayScale, 100);       // Tree display size percentage (25-100)

        // Outline rendering settings
        conf.put(Key.thinOutlines, false);  // If true, use thinner object outlines

        // Item quality overlay settings
        conf.put(Key.itemQualityOverlay, new ItemQualityOverlaySettings());
        // Stack quality overlay settings
        ItemQualityOverlaySettings stackDefaults = new ItemQualityOverlaySettings();
        stackDefaults.corner = ItemQualityOverlaySettings.Corner.TOP_LEFT;
        conf.put(Key.stackQualityOverlay, stackDefaults);
        // Amount overlay settings
        ItemQualityOverlaySettings amountDefaults = new ItemQualityOverlaySettings();
        amountDefaults.corner = ItemQualityOverlaySettings.Corner.BOTTOM_RIGHT;
        amountDefaults.useThresholds = false;
        conf.put(Key.amountOverlay, amountDefaults);
        // Study info overlay settings
        ItemQualityOverlaySettings studyDefaults = new ItemQualityOverlaySettings();
        studyDefaults.corner = ItemQualityOverlaySettings.Corner.BOTTOM_LEFT;
        studyDefaults.useThresholds = false;
        studyDefaults.defaultColor = new java.awt.Color(255, 255, 50);
        conf.put(Key.studyInfoOverlay, studyDefaults);
        // Progress/meter overlay settings
        ItemQualityOverlaySettings progressDefaults = new ItemQualityOverlaySettings();
        progressDefaults.corner = ItemQualityOverlaySettings.Corner.BOTTOM_LEFT;
        progressDefaults.useThresholds = false;
        progressDefaults.defaultColor = new java.awt.Color(234, 164, 101);
        progressDefaults.showBackground = true;
        conf.put(Key.progressOverlay, progressDefaults);
        // Volume overlay settings (CustomName - kg/l)
        ItemQualityOverlaySettings volumeDefaults = new ItemQualityOverlaySettings();
        volumeDefaults.corner = ItemQualityOverlaySettings.Corner.TOP_LEFT;
        volumeDefaults.useThresholds = false;
        volumeDefaults.defaultColor = new java.awt.Color(65, 255, 115);
        volumeDefaults.showBackground = true;
        conf.put(Key.volumeOverlay, volumeDefaults);

        // Equipment proxy slots - default to Left Hand, Right Hand, Belt
        ArrayList<Integer> defaultEquipProxySlots = new ArrayList<>();
        defaultEquipProxySlots.add(6);  // HAND_LEFT
        defaultEquipProxySlots.add(7);  // HAND_RIGHT
        defaultEquipProxySlots.add(5);  // BELT
        conf.put(Key.equipProxySlots, defaultEquipProxySlots);

        // Starvation alert settings
        conf.put(Key.starvationAlertEnabled, true);
        conf.put(Key.starvationPopup1Threshold, 2700);  // First warning popup (0 to disable)
        conf.put(Key.starvationPopup2Threshold, 2500);  // Critical warning popup (0 to disable)
        conf.put(Key.starvationVignetteStartThreshold, 2300);  // Vignette starts (0 to disable)
        conf.put(Key.starvationVignetteCriticalThreshold, 2000);  // Vignette intensifies (0 to disable)
        conf.put(Key.starvationSoundThreshold, 2000);  // Sound alarm threshold (0 to disable)
        conf.put(Key.starvationSoundInterval, 10000);  // Sound interval in milliseconds

        // Timer notifications: alarm resource per kind ("none" = silent)
        conf.put(Key.timerSoundResource, "alarm/question");
        conf.put(Key.timerSoundPin, "alarm/quest");
        conf.put(Key.timerSoundReminder, "alarm/quest");
        conf.put(Key.timerFlashTaskbar, true);   // flash the taskbar button when the game is in the background
        conf.put(Key.timerCombatQuiet, true);    // hold banners and sound until a fight ends
        conf.put(Key.timerMyCharacters, "");     // alts that count as "me", comma separated
        conf.put(Key.taskHeadsUpMinutes, 60);    // heads-up banner this long before a task is due; 0 = off
        conf.put(Key.taskNotifyDone, true);      // banner when someone finishes a task I created

        // Auto-logout settings
        conf.put(Key.autoLogoutEnabled, false);
        conf.put(Key.autoLogoutThreshold, 0);    // Energy threshold (0 = disabled)
        conf.put(Key.autoLogoutCountdown, 30);   // Countdown seconds before logout
        conf.put(Key.autoLogoutDelay, 60);       // Delay seconds when user clicks delay

        // Finery forge bot: no new batch below this energy (0 = off)
        conf.put(Key.ffMinEnergy, 3000);

        // Bot path display
        conf.put(Key.showBotPathOnMinimap, false);
        conf.put(Key.showBotPathOnGround, false);
        conf.put(Key.routeWalkerLast, "");
        conf.put(Key.showWaypointsInWorld, true);
        conf.put(Key.pingSound, true);

        // Ground trail to containers matching the item search
        conf.put(Key.showStorageTrail, true);
        conf.put(Key.storageTrailMax, 3);
        conf.put(Key.storageOnlyVillage, true);
        conf.put(Key.recipeSearchAsItemSearch, false);
    }


    ConfMap conf = new ConfMap();

    /* Config values are read per gob per frame from parallel tick threads,
     * so reads must not share a lock (a synchronized HashMap parked frame
     * threads for 10+ ms). A ConcurrentHashMap gives lock-free reads; it
     * can't hold nulls, so null values are stored as a sentinel. Writers
     * still synchronize on the map for their compound updates. */
    static final class ConfMap extends AbstractMap<Key, Object> {
        private static final Object NULL = new Object();
        private final java.util.concurrent.ConcurrentHashMap<Key, Object> m = new java.util.concurrent.ConcurrentHashMap<>();

        private static Object wrap(Object v) {return (v == null) ? NULL : v;}
        private static Object unwrap(Object v) {return (v == NULL) ? null : v;}

        @Override public Object get(Object key) {return (key == null) ? null : unwrap(m.get(key));}
        @Override public boolean containsKey(Object key) {return (key != null) && m.containsKey(key);}
        @Override public Object put(Key key, Object val) {return unwrap(m.put(key, wrap(val)));}
        @Override public Object remove(Object key) {return (key == null) ? null : unwrap(m.remove(key));}
        @Override public int size() {return m.size();}
        @Override public void clear() {m.clear();}

        @Override public Set<Entry<Key, Object>> entrySet() {
            return new AbstractSet<Entry<Key, Object>>() {
                public int size() {return m.size();}
                public Iterator<Entry<Key, Object>> iterator() {
                    Iterator<Entry<Key, Object>> it = m.entrySet().iterator();
                    return new Iterator<Entry<Key, Object>>() {
                        public boolean hasNext() {return it.hasNext();}
                        public Entry<Key, Object> next() {
                            Entry<Key, Object> e = it.next();
                            return new SimpleEntry<>(e.getKey(), unwrap(e.getValue()));
                        }
                        public void remove() {it.remove();}
                    };
                }
            };
        }
    }

    private boolean isUpd = false;
    private boolean isExploredUpd = false;
    private long lastExploredChangeTime = 0;
    private long exploredRevision, exploredSaveAttempt;
    private boolean exploredSavePending;
    private static final long EXPLORED_DEBOUNCE_MS = 5000; // 5 seconds debounce for explored area changes
    private boolean isRoutesUpd = false;
    private boolean isScenariosUpd = false;
    String path = NUtils.getDataFile("nconfig.nurgling.json");

    public boolean isUpdated()
    {
        return isUpd;
    }

    public boolean isRoutesUpdated() {
        return isRoutesUpd;
    }

    public boolean isScenariosUpdated() {
        return isScenariosUpd;
    }

    public synchronized boolean isExploredUpdated() {
        // Only return true if explored area changed AND debounce period has passed
        // This batches multiple rapid changes into a single file update
        if (!exploredSavePending && isExploredUpd && lastExploredChangeTime > 0 &&
                System.currentTimeMillis() - exploredSaveAttempt >= EXPLORED_DEBOUNCE_MS) {
            long elapsed = System.currentTimeMillis() - lastExploredChangeTime;
            return elapsed >= EXPLORED_DEBOUNCE_MS;
        }
        return false;
    }

    private synchronized void exploredChanged(long now) {
        isExploredUpd = true;
        lastExploredChangeTime = now;
        exploredRevision++;
    }

    /**
     * Resolves the correct NConfig instance for the current thread's session.
     * Uses ThreadLocalUI to find the session context, falls back to global current.
     */
    private static NConfig resolveConfig() {
        NUI boundUI = ThreadLocalUI.get();
        if (boundUI != null) {
            // Fast path: use cached config on NUI (no locks needed)
            if (boundUI.sessionConfig != null) {
                return boundUI.sessionConfig;
            }
            // Lazy-init: create session config on first access
            NGameUI gui = boundUI.gui instanceof NGameUI ? (NGameUI) boundUI.gui : null;
            if (gui != null && gui.getGenus() != null) {
                boundUI.sessionConfig = createForSession(gui.getGenus());
                return boundUI.sessionConfig;
            }
        }
        return current;
    }

    public static Object get(Key key)
    {
        NConfig cfg = resolveConfig();
        if (cfg == null)
            return null;
        return cfg.conf.get(key);
    }

    /** Coerces a config value that may be a Map or a raw JSON String into Map&lt;String,Object&gt;; empty map if neither. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> getAsMap(Key key)
    {
        Object existingData = get(key);
        if (existingData instanceof Map) {
            return (Map<String, Object>) existingData;
        } else if (existingData instanceof String && !((String) existingData).isEmpty()) {
            return new JSONObject((String) existingData).toMap();
        }
        return new HashMap<>();
    }

    /**
     * Get a value directly from the global config, bypassing session resolution.
     * Use for settings where reads and writes must always target the same instance
     * regardless of which thread (tick vs mouse event) is calling.
     */
    public static Object getGlobal(Key key) {
        NConfig cur = current;
        if (cur == null) return null;
        return cur.conf.get(key);
    }

    public static void set(Key key, Object val)
    {
        // Set on global config
        NConfig cur = current;
        if (cur != null)
        {
            synchronized (cur.conf) {
                cur.conf.put(key, val);
            }
            cur.isUpd = true;
        }
        // Propagate to all session configs so every session sees the same value
        for (SessionContext ctx : SessionManager.getInstance().getAllSessions())
        {
            if (ctx.config != null)
            {
                synchronized (ctx.config.conf) {
                    ctx.config.conf.put(key, val);
                }
                // ctx.config is a separate per-genus profile instance from current/sessionConfig - must mark it dirty too or its own save loop never persists this.
                ctx.config.isUpd = true;
            }
            NConfig sc = (ctx.ui != null) ? ctx.ui.sessionConfig : null;
            if (sc != null)
            {
                synchronized (sc.conf) {
                    sc.conf.put(key, val);
                }
                sc.isUpd = true;
            }
        }
    }


    public static void needUpdate()
    {
        // A get()-then-mutate-in-place caller only touches the resolved session config, not current - mirror its map into the per-genus profile instance NCore's save loop actually checks, then mark that dirty too.
        NConfig resolved = resolveConfig();
        if (resolved != null)
        {
            resolved.isUpd = true;
            String genus = resolved.getGenus();
            if (genus != null && !genus.isEmpty())
            {
                NConfig profile = getProfileInstance(genus);
                if (profile != null && profile != resolved)
                {
                    Map<Key, Object> snapshot;
                    synchronized (resolved.conf) {
                        snapshot = new HashMap<>(resolved.conf);
                    }
                    synchronized (profile.conf) {
                        profile.conf.putAll(snapshot);
                    }
                    profile.isUpd = true;
                }
            }
        }
        if (current != null)
        {
            current.isUpd = true;
        }
    }

    public static void needAreasUpdate()
    {
        // Mark the EDITING session's own areas map as dirty. The flag lives on
        // the per-session MCache (glob.map), not on the genus-shared NConfig, so
        // that same-world sessions in one client don't clear each other's save
        // trigger and strand edits before they reach the DB.
        try {
            if (nurgling.NUtils.getGameUI() != null && nurgling.NUtils.getGameUI().map != null) {
                haven.MCache mc = ((nurgling.NMapView) nurgling.NUtils.getGameUI().map).glob.map;
                if (mc != null) mc.markAreasDirty();
            }
        } catch (Exception e) {
            // No session UI available - nothing to mark.
        }
        // Notify sync layer that the local user is actively editing so it can
        // bias pull cadence / surface presence info (Phase 5).
        try {
            if (nurgling.NCore.databaseManager != null
                && nurgling.NCore.databaseManager.getAreaService() != null) {
                nurgling.NCore.databaseManager.getAreaService().markLocalEdit();
            }
        } catch (Exception ignore) {
        }
    }



    public static void needExploredUpdate()
    {
        // Only update profile-specific config (explored area is per-world)
        // Record timestamp for debouncing - actual save happens after EXPLORED_DEBOUNCE_MS of inactivity
        long now = System.currentTimeMillis();
        try {
            if (nurgling.NUtils.getGameUI() != null && nurgling.NUtils.getUI() != null && nurgling.NUtils.getUI().core != null) {
                nurgling.NUtils.getUI().core.config.exploredChanged(now);
            }
        } catch (Exception e) {
            // Fallback to global config if profile config not available
            if (current != null)
            {
                current.exploredChanged(now);
            }
        }
    }

    // Area rank preset bindings - stored separately from areas (which sync from DB)
    @SuppressWarnings("unchecked")
    public static String getAreaRankPreset(int areaId, String animalType) {
        Map<Integer, Map<String, String>> presets = (Map<Integer, Map<String, String>>) get(Key.areaRankPresets);
        if (presets == null) return null;
        Map<String, String> areaPresets = presets.get(areaId);
        if (areaPresets == null) return null;
        return areaPresets.get(animalType);
    }

    @SuppressWarnings("unchecked")
    public static void setAreaRankPreset(int areaId, String animalType, String presetName) {
        Map<Integer, Map<String, String>> presets = (Map<Integer, Map<String, String>>) get(Key.areaRankPresets);
        if (presets == null) {
            presets = new HashMap<>();
        }
        Map<String, String> areaPresets = presets.computeIfAbsent(areaId, k -> new HashMap<>());
        if (presetName == null || presetName.isEmpty()) {
            areaPresets.remove(animalType);
            if (areaPresets.isEmpty()) {
                presets.remove(areaId);
            }
        } else {
            areaPresets.put(animalType, presetName);
        }
        set(Key.areaRankPresets, presets);
    }

    /**
     * Get all area IDs that have a rank preset configured for a specific animal type
     * @param animalType Animal type (cows, goats, sheeps, pigs, horses, deers)
     * @return Set of area IDs with configured presets
     */
    @SuppressWarnings("unchecked")
    public static Set<Integer> getAreasWithRankPreset(String animalType) {
        Set<Integer> result = new HashSet<>();
        Map<Integer, Map<String, String>> presets = (Map<Integer, Map<String, String>>) get(Key.areaRankPresets);
        if (presets == null) return result;
        for (Map.Entry<Integer, Map<String, String>> entry : presets.entrySet()) {
            if (entry.getValue() != null && entry.getValue().containsKey(animalType)) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    public static volatile NConfig current;

    // Profile management - World-specific configurations
    private static final Map<String, NConfig> profileInstances = new HashMap<>();
    private ProfileManager profileManager;
    private String genus;

    /**
     * Creates an independent NConfig instance for a session.
     * Unlike getProfileInstance(), this does NOT share the instance
     * between sessions on the same world, and does NOT set the global current.
     */
    public static NConfig createForSession(String genus) {
        if (genus == null || genus.isEmpty()) {
            return new NConfig();
        }
        NConfig cfg = new NConfig(genus);
        NConfig prev = current;
        cfg.read();
        current = prev;
        return cfg;
    }

    /**
     * Gets a profile-specific NConfig instance for the given genus
     */
    public static NConfig getProfileInstance(String genus) {
        if (genus == null || genus.isEmpty()) {
            return getGlobalInstance();
        }

        synchronized (profileInstances) {
            return profileInstances.computeIfAbsent(genus, g -> new NConfig(g));
        }
    }

    /**
     * Gets the global (non-profiled) NConfig instance
     */
    public static NConfig getGlobalInstance() {
        if (current == null) {
            current = new NConfig();
        }
        return current;
    }

    /**
     * Gets the current genus for this config instance
     */
    public String getGenus() {
        return genus;
    }

    /**
     * Helper method for profile-aware path resolution
     * Public to allow other components (like NCharacterInfo) to use profile paths
     */
    public String getProfileAwarePath(String filename) {
        if (profileManager != null) {
            return profileManager.getConfigPathString(filename);
        }
        return NUtils.getDataFile(filename);
    }

    /**
     * Gets the dynamic path for areas configuration file
     */
    public String getAreasPath() {
        return getProfileAwarePath("areas.nurgling.json");
    }

    /**
     * Gets the dynamic path for routes configuration file
     */
    public String getRoutesPath() {
        return getProfileAwarePath("routes.nurgling.json");
    }

    /**
     * Gets the dynamic path for explored configuration file
     */
    public String getExploredPath() {
        return getProfileAwarePath("explored.nurgling.json");
    }

    /**
     * Gets the dynamic path for session explored configuration file
     */
    public String getSessionExploredPath() {
        return getProfileAwarePath("session_explored.nurgling.json");
    }

    /**
     * Gets the dynamic path for cheese orders configuration file
     */
    public String getCheeseOrdersPath() {
        return getProfileAwarePath("cheese_orders.nurgling.json");
    }

    /**
     * Gets the dynamic path for the Storage Items window's stash tab layout
     */
    public String getStorageTabsPath() {
        return getProfileAwarePath("storage_tabs.nurgling.json");
    }

    /**
     * Gets the dynamic path for planning layer ghosts configuration file
     */
    public String getPlanningLayerPath() {
        return getProfileAwarePath("planning_layer.nurgling.json");
    }

    /**
     * Gets the dynamic path for the local-only Base planner view state
     * (active layer + per-user visibility map). Written in both file mode
     * and DB mode because visibility is never synced.
     */
    public String getPlanningViewPath() {
        return getProfileAwarePath("planning_view.nurgling.json");
    }

    /**
     * Gets the dynamic path for fish locations configuration file
     */
    public String getFishLocationsPath() {
        return getProfileAwarePath("fish_locations.nurgling.json");
    }

    /**
     * Gets the dynamic path for tree locations configuration file
     */
    public String getTreeLocationsPath() {
        return getProfileAwarePath("tree_locations.nurgling.json");
    }
    
    /**
     * Gets the dynamic path for labeled marks configuration file
     * (water/soil quality marks from Checker bots)
     */
    public String getLabeledMarksPath() {
        return getProfileAwarePath("labeled_marks.nurgling.json");
    }

    /**
     * Gets the dynamic path for resource timers configuration file
     */
    public String getResourceTimersPath() {
        return getProfileAwarePath("resource_timers.nurgling.json");
    }

    /**
     * Gets the dynamic path for the forage finds file
     */
    public String getForageFindsPath() {
        return getProfileAwarePath("forage_finds.nurgling.json");
    }

    /** Localized resource qualities kept while no database is connected, and where node timers came from. */
    public String getLocalResPath() {
        return getProfileAwarePath("localres.nurgling.json");
    }

    /**
     * Gets the dynamic path for the leveling plans file
     */
    public String getLevelPlansPath() {
        return getProfileAwarePath("level_plans.nurgling.json");
    }

    public String getMineLevelsPath() {
        return getProfileAwarePath("mine_levels.nurgling.json");
    }

    /**
     * Gets the dynamic path for scenarios configuration file
     * Note: scenarios are always stored globally, not per-profile
     */
    public String getScenariosPath() {
        return NUtils.getDataFile("scenarios.nurgling.json");
    }

    /**
     * Gets the dynamic path for equipment presets configuration file
     * Note: equipment presets are always stored globally, not per-profile
     */
    public String getEquipmentPresetsPath() {
        return NUtils.getDataFile("equipment_presets.nurgling.json");
    }

    /**
     * Gets the dynamic path for craft presets configuration file
     * Note: craft presets are always stored globally, not per-profile
     */
    public String getCraftPresetsPath() {
        return NUtils.getDataFile("craft_presets.nurgling.json");
    }

    /**
     * Gets the dynamic path for custom icons configuration file
     * Note: custom icons are always stored globally, not per-profile
     */
    public String getCustomIconsPath() {
        return ((HashDirCache) ResCache.global).base + "\\..\\" + "custom_icons.nurgling.json";
    }

    @SuppressWarnings("unchecked")
    private ArrayList<Object> readArray(ArrayList<HashMap<String, Object>> objs)
    {
        if (objs.size() > 0)
        {
            ArrayList<Object> res = new ArrayList<>();

            for (Object jobj : objs) {
                if (jobj instanceof HashMap) {
                    HashMap<String, Object> obj = (HashMap<String, Object>) jobj;
                    if(obj.get("type")!=null) {
                        switch ((String) obj.get("type")) {
                            case "NLoginData":
                                res.add(new NLoginData(obj));
                                break;
                            case "NDragProp":
                                res.add(new NDragProp(obj));
                                break;
                            case "NResizeProp":
                                res.add(new NResizeProp(obj));
                                break;
                            case "NKinProp":
                                res.add(new NKinProp(obj));
                                break;
                            case "NToolBeltProp":
                                res.add(new NToolBeltProp(obj));
                                break;
                            case "NDiscordNotification":
                                res.add(new NDiscordNotification(obj));
                                break;
                            case "CowsHerd":
                                res.add(new CowsHerd(obj));
                                break;
                            case "DeersHerd":
                                res.add(new TeimDeerHerd(obj));
                                break;
                            case "HorseHerd":
                                res.add(new HorseHerd(obj));
                                break;
                            case "GoatsHerd":
                                res.add(new GoatsHerd(obj));
                                break;
                            case "SheepsHerd":
                                res.add(new SheepsHerd(obj));
                                break;
                            case "PigsHerd":
                                res.add(new PigsHerd(obj));
                                break;
                            case "NChopperProp":
                                res.add(new NChopperProp(obj));
                                break;
                            case "NBoughBeeProp":
                                res.add(new NBoughBeeProp(obj));
                                break;
                            case "NQuestTrackerProp":
                                res.add(new NQuestTrackerProp(obj));
                                break;
                            case "NForagerProp":
                                res.add(new NForagerProp(obj));
                                break;
                            case "NTrufflePigProp":
                                res.add(new NTrufflePigProp(obj));
                                break;
                            case "NBlueprintPlanterProp":
                                res.add(new NBlueprintPlanterProp(obj));
                                break;
                            case "NAutoFlowerActionProp":
                                res.add(new NAutoFlowerActionProp(obj));
                                break;
                            case "NChipperProp":
                                res.add(new NChipperProp(obj));
                                break;
                            case "NDrinkerProp":
                                res.add(new NDrinkerProp(obj));
                                break;
                            case "NPrepBProp":
                                res.add(new NPrepBlocksProp(obj));
                                break;
                            case "NPrepBoardProp":
                                res.add(new NPrepBoardsProp(obj));
                                break;
                            case "NClayDiggerProp":
                                res.add(new NClayDiggerProp(obj));
                                break;
                            case "NAreaRad":
                                res.add(new NAreaRad(obj));
                                break;
                            case "NCritterCircleConf":
                                res.add(new nurgling.conf.NCritterCircleConf(obj));
                                break;
                            case "NSmokeProp":
                                res.add(new NSmokProp(obj));
                                break;
                            case "NWorldExplorer":
                                res.add(new NWorldExplorerProp(obj));
                                break;
                            case "NRiverExplorer":
                                res.add(new nurgling.conf.NRiverExplorerProp(obj));
                                break;
                            case "NMiningOverlayMemory":
                                res.add(new NMiningOverlayMemory(obj));
                                break;
                            case "NMasterMinerProp":
                                res.add(new NMasterMinerProp(obj));
                                break;
                            case "NMasterMinerMarkingConfig":
                                res.add(new NMasterMinerMarkingConfig(obj));
                                break;
                            case "NFishingSettings":
                                res.add(new NFishingSettings(obj));
                                break;
                            case "NBoatFishingSettings":
                                res.add(new nurgling.conf.NBoatFishingSettings(obj));
                                break;
                            case "NCarrierProp":
                                res.add(new NCarrierProp(obj));
                                break;
                            case "NAreaMoverProp":
                                res.add(new NAreaMoverProp(obj));
                                break;
                            case "QuickActionPreset":
                                res.add(new QuickActionPreset(obj));
                                break;

                            default:
                                res.add(obj);
                        }
                    }
                    else
                    {
                        res.add(obj);
                    }
                }
                else if (jobj instanceof String) {
                    res.addAll(objs);
                    break;
                }
                else if (jobj instanceof Number) {
                    // Handle arrays of numbers (integers, longs, etc.)
                    res.addAll(objs);
                    break;
                }
            }
            return res;
        }
        return new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    public void read() {
        // NOTE: do NOT publish `current = this` here. Publishing a half-built
        // instance (constructor defaults only, before the file is parsed) opened
        // a race: a concurrent NConfig.set() from another thread would mark this
        // defaults-only instance dirty and the tick-thread write() would flush it
        // to disk, erasing keys that hadn't been loaded yet (e.g. dropConf). We
        // now publish `current` only once `conf` is fully populated (see below).
        String content = NFileUtils.readWithBackupFallback(path);

        // The constructor already seeded a default hideConf, so "does conf contain it" cannot tell
        // us whether the user's file had one. Track what the file actually carried instead.
        boolean fileHadHideConf = false;
        boolean hadConfigFile = (content != null && !content.isEmpty());

        if (hadConfigFile)
        {
            JSONObject main;
            try {
                main = new JSONObject(content);
            } catch (org.json.JSONException e) {
                System.err.println("[NConfig] Failed to parse config file (corrupt JSON), using defaults: " + path);
                current = this;
                return;
            }
            fileHadHideConf = main.has(Key.hideConf.name());
            Map<String, Object> map = main.toMap();
            for (Map.Entry<String, Object> entry : map.entrySet())
            {
                try {
                    if (entry.getValue() instanceof HashMap<?, ?>) {
                        HashMap<String, Object> hobj = ((HashMap<String, Object>) entry.getValue());
                        String type;
                        if ((type = (String) hobj.get("type")) != null) {
                            switch (type) {
                                case "NLoginData":
                                    conf.put(Key.valueOf(entry.getKey()), new NLoginData(hobj));
                                    break;
                                case "FontSettings":
                                    conf.put(Key.fonts, new FontSettings(hobj));
                                    break;
                                case "ItemQualityOverlaySettings":
                                    conf.put(Key.valueOf(entry.getKey()), new ItemQualityOverlaySettings(hobj));
                                    break;
                                case "ProspectMarkSettings":
                                    conf.put(Key.valueOf(entry.getKey()), new ProspectMarkSettings(hobj));
                                    break;
                                case "Color":
                                    try {
                                        int red = ((Number) hobj.get("red")).intValue();
                                        int green = ((Number) hobj.get("green")).intValue();
                                        int blue = ((Number) hobj.get("blue")).intValue();
                                        int alpha = ((Number) hobj.get("alpha")).intValue();
                                        Color col = new Color(red, green, blue, alpha);
                                        conf.put(Key.valueOf(entry.getKey()), col);
                                    } catch (Exception e) {
                                        conf.put(Key.valueOf(entry.getKey()), entry.getValue());
                                    }
                                    break;
                                default:
                                    conf.put(Key.valueOf(entry.getKey()), entry.getValue());
                                    break;
                            }
                        } else if (entry.getKey().equals(Key.areaRankPresets.name())) {
                            // Special handling for areaRankPresets: convert String keys to Integer
                            Map<Integer, Map<String, String>> converted = new HashMap<>();
                            for (Map.Entry<String, Object> areaEntry : hobj.entrySet()) {
                                try {
                                    int areaId = Integer.parseInt(areaEntry.getKey());
                                    if (areaEntry.getValue() instanceof Map) {
                                        Map<String, String> animalPresets = new HashMap<>();
                                        Map<String, Object> rawPresets = (Map<String, Object>) areaEntry.getValue();
                                        for (Map.Entry<String, Object> presetEntry : rawPresets.entrySet()) {
                                            if (presetEntry.getValue() instanceof String) {
                                                animalPresets.put(presetEntry.getKey(), (String) presetEntry.getValue());
                                            }
                                        }
                                        converted.put(areaId, animalPresets);
                                    }
                                } catch (NumberFormatException ignore) {}
                            }
                            conf.put(Key.areaRankPresets, converted);
                        } else {
                            conf.put(Key.valueOf(entry.getKey()), entry.getValue());
                        }
                    } else if (Key.valueOf(entry.getKey()) != null && entry.getValue() instanceof ArrayList<?>) {
                        conf.put(Key.valueOf(entry.getKey()), readArray((ArrayList<HashMap<String, Object>>) entry.getValue()));
                    } else {
                        conf.put(Key.valueOf(entry.getKey()), entry.getValue());
                    }
                }catch (IllegalArgumentException ignore)
                {}
            }
        }

        // Migration: Ensure new config keys have default values if not present in loaded config
        if (!conf.containsKey(Key.showSpeedometer)) {
            conf.put(Key.showSpeedometer, true);
        }

        // Migration: fold the legacy inverted `hideNature` flag into the categorised hideConf.
        // Only for configs that predate hideConf - a fresh install keeps the constructor defaults.
        if (hadConfigFile && !fileHadHideConf) {
            Object legacy = conf.get(Key.hideNature);
            // Inverted semantics: hideNature == false meant nature was hidden.
            boolean natureWasHidden = (legacy instanceof Boolean) && !((Boolean) legacy);
            conf.put(Key.hideConf, nurgling.tools.GobHide.legacyMigration(natureWasHidden));
            System.out.println("[NConfig] Migrated hideNature into hideConf (hiding was "
                    + (natureWasHidden ? "enabled" : "disabled") + ")");

            // Hidden-object boxes used to share the general bounding-box style. Seed the new keys
            // from whatever the user already had, so upgrading changes nothing on screen until they
            // deliberately give the two styles different values. The depth-tested/always-visible
            // distinction is not carried over: the hidden-box mode only has FILLED and OUTLINE.
            if (conf.get(Key.bbDisplayMode) instanceof String) {
                String mode = ((String) conf.get(Key.bbDisplayMode));
                conf.put(Key.hideBoxDisplayMode, mode.startsWith("OUTLINE") ? "OUTLINE" : "FILLED");
            }
            if (conf.get(Key.boxFillColor) != null)
                conf.put(Key.hideBoxFillColor, conf.get(Key.boxFillColor));
            if (conf.get(Key.boxEdgeColor) != null)
                conf.put(Key.hideBoxEdgeColor, conf.get(Key.boxEdgeColor));
            if (conf.get(Key.boxLineWidth) instanceof Number)
                conf.put(Key.hideBoxLineWidth, conf.get(Key.boxLineWidth));

            isUpd = true;
        }
        conf.remove(Key.hideNature);

        // Migration: Replace old Katodiy baseurl with new aleksandrsvoboda URL
        if (conf.containsKey(Key.baseurl)) {
            String currentUrl = (String) conf.get(Key.baseurl);
            if (currentUrl != null && currentUrl.toLowerCase().contains("katodiy")) {
                conf.put(Key.baseurl, "https://raw.githubusercontent.com/aleksandrsvoboda/nurgling-release/stable/ver");
                isUpd = true; // Mark config as updated so it gets saved
                System.out.println("[NConfig] Migrated baseurl from Katodiy to aleksandrsvoboda");
            }
        }

        // Migration: Ensure new animal radii entries are present in existing configs
        if (conf.containsKey(Key.animalrad)) {
            ArrayList<NAreaRad> savedRads = (ArrayList<NAreaRad>) conf.get(Key.animalrad);
            java.util.Set<String> existingNames = new java.util.HashSet<>();
            for (NAreaRad r : savedRads) existingNames.add(r.name);

            // New animals to add if missing
            String[][] newAnimals = {
                {"gfx/kritter/bear/polarbear", "100"},
                {"gfx/kritter/woodscorpion/woodscorpion", "30"},
                {"gfx/kritter/rat/caverat", "100"},
                {"gfx/kritter/ooze/greenooze", "100"},
                {"gfx/kritter/caveangler/caveangler", "100"},
            };
            for (String[] entry : newAnimals) {
                if (!existingNames.contains(entry[0])) {
                    savedRads.add(new NAreaRad(entry[0], Integer.parseInt(entry[1])));
                    isUpd = true;
                }
            }

            // Migration: the wildgoat entry shipped with a resource path that no gob ever has
            // ("gfx/kritter/wildgoat/wildgoat"); the real one is "gfx/kritter/goat/wildgoat".
            // Rename in place so the user's own vis/radius choices survive.
            for (Iterator<NAreaRad> i = savedRads.iterator(); i.hasNext(); ) {
                NAreaRad r = i.next();
                if (r.name.equals("gfx/kritter/wildgoat/wildgoat")) {
                    if (existingNames.contains("gfx/kritter/goat/wildgoat")) {
                        i.remove();
                    } else {
                        r.name = "gfx/kritter/goat/wildgoat";
                        existingNames.add(r.name);
                    }
                    isUpd = true;
                }
            }
            if (!existingNames.contains("gfx/kritter/goat/wildgoat")) {
                savedRads.add(new NAreaRad("gfx/kritter/goat/wildgoat", 100));
                isUpd = true;
            }
        }

        conf.put(Key.showCSprite,conf.get(Key.nextshowCSprite));
        // Flat surface applies live now (see nurgling.tools.FlatWorld), which keeps both keys
        // equal, so this only still does anything for a config where an older build staged a
        // change that its restart never picked up.
        conf.put(Key.flatsurface,conf.get(Key.nextflatsurface));

        // Publish only now that conf is fully populated, so no other thread can
        // observe (and flush) a partially-loaded config as the global current.
        current = this;
    }

    @SuppressWarnings("unchecked")
    private ArrayList<Object> prepareArray(ArrayList<Object> objs)
    {
        // A get()-then-mutate-in-place caller isn't covered by set()'s concurrency guarantee - snapshot defensively to avoid a ConcurrentModificationException/IndexOutOfBounds crashing the UI thread.
        objs = snapshotList(objs);
        if (objs.size() > 0)
        {
            ArrayList<Object> res = new ArrayList<>();
            if (objs.get(0) instanceof JConf)
            {
                for (Object obj : objs)
                {
                    res.add(((JConf) obj).toJson());
                }
            }
            else if (objs.get(0) instanceof ArrayList<?>)
            {
                for (Object obj : objs)
                {
                    res.add(prepareArray((ArrayList<Object>) obj));
                }
            }
            else
            {
                res.addAll(objs);
            }
            return res;
        }
        return objs;
    }

    private static ArrayList<Object> snapshotList(ArrayList<Object> objs) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return new ArrayList<>(objs);
            } catch (ConcurrentModificationException ignored) {
                // Another thread structurally changed it mid-copy - retry before giving up.
            }
        }
        return new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    public void write()
    {
        // Snapshot under lock so we never iterate the map while another thread
        // mutates it via set(); serialization/IO then happens off the lock.
        Map<Key, Object> snapshot;
        synchronized (conf) {
            snapshot = new HashMap<>(conf);
        }
        Map<String, Object> prep = new HashMap<>();
        for (Map.Entry<Key, Object> entry : snapshot.entrySet())
        {
            if (entry.getValue() instanceof JConf)
            {
                prep.put(entry.getKey().toString(), ((JConf) entry.getValue()).toJson());
            }
            else if (entry.getValue() instanceof ArrayList<?>)
            {
                prep.put(entry.getKey().toString(), prepareArray((ArrayList<Object>) entry.getValue()));
            }
            else if (entry.getValue() instanceof Color)
            {
                // Convert Color objects back to Map format for JSON serialization
                Color color = (Color) entry.getValue();
                Map<String, Object> colorMap = new HashMap<>();
                colorMap.put("type", "Color");
                colorMap.put("red", color.getRed());
                colorMap.put("green", color.getGreen());
                colorMap.put("blue", color.getBlue());
                colorMap.put("alpha", color.getAlpha());
                prep.put(entry.getKey().toString(), colorMap);
            }
            else
            {
                prep.put(entry.getKey().toString(), entry.getValue());
            }
        }

        JSONObject main = new JSONObject(prep);
        try
        {
            NFileUtils.writeAtomically(path, main.toString());
            this.isUpd = false;
        }
        catch (IOException e)
        {
            // Don't crash the UI thread — isUpd stays true so we retry next tick
            System.err.println("[NConfig] Warning: failed to save config, will retry: " + e.getMessage());
        }
    }


    public void writeAreas(String customPath)
    {
        if(NUtils.getGameUI()!=null && NUtils.getGameUI().map!=null)
        {
            // If customPath is provided, write to file (for manual export only)
            if (customPath != null) {
                writeAreasToFile(customPath);
                return;
            }

            // Area-save dirty state lives on the per-session MCache, not on this
            // (genus-shared) NConfig - so same-world sessions don't clobber each
            // other's save trigger.
            final haven.MCache mcache = ((NMapView)NUtils.getGameUI().map).glob.map;

            // If DB is enabled - ONLY use DB, never fallback to file
            if ((Boolean) NConfig.get(NConfig.Key.ndbenable)) {
                // Clear optimistically to prevent repeated calls; re-armed on failure.
                mcache.clearAreasDirty();

                if (NCore.databaseManager != null && NCore.databaseManager.isReady()) {
                    try {
                        String profile = NUtils.getGameUI().getGenus();
                        if (profile == null || profile.isEmpty()) {
                            profile = "global";
                        }
                        java.util.Map<Integer, NArea> areas = mcache.areas;
                        NCore.databaseManager.getAreaService().exportAreasToDatabaseAsync(areas, profile)
                            .thenAccept(count -> {
                                // Silent save - no spam
                            })
                            .exceptionally(e -> {
                                System.err.println("Failed to save areas to database: " + e.getMessage());
                                if (e.getCause() != null) {
                                    e.getCause().printStackTrace();
                                }
                                // Re-arm so the save retries on a later tick.
                                mcache.markAreasDirty();
                                return null;
                            });
                    } catch (Exception e) {
                        System.err.println("Failed to save areas to database: " + e.getMessage());
                        mcache.markAreasDirty();
                    }
                }
                // DB enabled but not ready - just skip, will retry on next tick
                return;
            }

            // DB not enabled - write to file
            String areasPath = getAreasPath();
            writeAreasToFile(areasPath);
            mcache.clearAreasDirty();
            // Record the mtime we just wrote so our own write isn't mistaken for
            // another session's edit on the next reload check.
            try { mcache.areasFileMtime = new java.io.File(areasPath).lastModified(); }
            catch (Exception e) { /* leave mtime as-is */ }
        }
    }

    private void writeAreasToFile(String path) {
        JSONObject main = new JSONObject();
        JSONArray jareas = new JSONArray();
        for(NArea area : ((NMapView)NUtils.getGameUI().map).glob.map.areas.values())
        {
            jareas.put(area.toJson());
        }
        main.put("areas",jareas);
        try
        {
            NFileUtils.writeAtomically(path, main.toString());
        }
        catch (IOException e)
        {
            throw new RuntimeException(e);
        }
    }

    public void writeExploredArea(String customPath)
    {
        if(NUtils.getGameUI()!=null && NUtils.getGameUI().map!=null)
        {
            try
            {
                String filePath = customPath == null ? getExploredPath() : customPath;
                nurgling.tools.ExploredArea area = ((NCornerMiniMap)NUtils.getGameUI().mmap).exploredArea;
                final long revision;
                synchronized(this) {
                    if(exploredSavePending) return;
                    exploredSavePending = true;
                    exploredSaveAttempt = System.currentTimeMillis();
                    revision = exploredRevision;
                }
                area.saveAsync(filePath).whenComplete((unused, failure) -> {
                    synchronized(this) {
                        exploredSavePending = false;
                        if(failure == null && revision == exploredRevision) {
                            isExploredUpd = false;
                            lastExploredChangeTime = 0;
                        }
                    }
                    if(failure != null) System.err.println("Error saving explored area: " + failure.getMessage());
                });
            }
            catch (Exception e)
            {
                synchronized(this) {exploredSavePending = false;}
                // Log error but don't crash
                System.err.println("Error saving explored area: " + e.getMessage());
            }
        }
    }


    /**
     * Merge areas - duplicate strategy (rename conflicts with "Other_" prefix)
     */
    public void mergeAreas(File file) {
        StringBuilder contentBuilder = new StringBuilder();
        try (Stream<String> stream = Files.lines(Paths.get(file.getAbsolutePath()), StandardCharsets.UTF_8))
        {
            stream.forEach(s -> contentBuilder.append(s).append("\n"));
        }
        catch (IOException ignore)
        {
        }

        if (!contentBuilder.toString().isEmpty()) {
            JSONObject main = new JSONObject(contentBuilder.toString());
            JSONArray array = (JSONArray) main.get("areas");
            for (int i = 0; i < array.length(); i++) {
                NArea a = new NArea((JSONObject) array.get(i));
                int id = 1;
                for (NArea area : ((NMapView) NUtils.getGameUI().map).glob.map.areas.values()) {
                    if (area.name.equals(a.name)) {
                        a.name = "Other_" + a.name;
                    }
                    if (area.id >= id) {
                        id = area.id + 1;
                    }
                }
                a.id = id;
                ((NMapView) NUtils.getGameUI().map).glob.map.areas.put(a.id, a);
            }
        }
    }
    
    /**
     * Replace areas - full replace strategy (delete all old, add new)
     */
    public void replaceAreas(File file) {
        StringBuilder contentBuilder = new StringBuilder();
        try (Stream<String> stream = Files.lines(Paths.get(file.getAbsolutePath()), StandardCharsets.UTF_8))
        {
            stream.forEach(s -> contentBuilder.append(s).append("\n"));
        }
        catch (IOException ignore)
        {
        }

        if (!contentBuilder.toString().isEmpty()) {
            // Remove all existing areas and their overlays
            NMapView mapView = (NMapView) NUtils.getGameUI().map;
            synchronized (mapView.glob.map.areas) {
                // Remove overlays for all areas
                for (Integer areaId : new java.util.ArrayList<>(mapView.glob.map.areas.keySet())) {
                    if (mapView.nols.containsKey(areaId)) {
                        mapView.nols.get(areaId).remove();
                        mapView.nols.remove(areaId);
                    }
                    NArea area = mapView.glob.map.areas.get(areaId);
                    if (area != null) {
                        synchronized (mapView.dummys) {
                            Gob dummy = mapView.dummys.get(area.gid);
                            if (dummy != null) {
                                mapView.glob.oc.remove(dummy);
                                mapView.dummys.remove(area.gid);
                            }
                        }
                    }
                }
                // Clear all areas
                mapView.glob.map.areas.clear();
            }
            
            // Add new areas from file
            JSONObject main = new JSONObject(contentBuilder.toString());
            JSONArray array = (JSONArray) main.get("areas");
            for (int i = 0; i < array.length(); i++) {
                NArea a = new NArea((JSONObject) array.get(i));
                a.id = i + 1;
                ((NMapView) NUtils.getGameUI().map).glob.map.areas.put(a.id, a);
            }
        }
    }
    
    /**
     * Overwrite areas - replace areas with same name, add new ones
     */
    public void overwriteAreas(File file) {
        StringBuilder contentBuilder = new StringBuilder();
        try (Stream<String> stream = Files.lines(Paths.get(file.getAbsolutePath()), StandardCharsets.UTF_8))
        {
            stream.forEach(s -> contentBuilder.append(s).append("\n"));
        }
        catch (IOException ignore)
        {
        }

        if (!contentBuilder.toString().isEmpty()) {
            NMapView mapView = (NMapView) NUtils.getGameUI().map;
            JSONObject main = new JSONObject(contentBuilder.toString());
            JSONArray array = (JSONArray) main.get("areas");
            
            for (int i = 0; i < array.length(); i++) {
                NArea newArea = new NArea((JSONObject) array.get(i));
                
                // Find existing area with same name
                NArea existingArea = null;
                for (NArea area : mapView.glob.map.areas.values()) {
                    if (area.name.equals(newArea.name)) {
                        existingArea = area;
                        break;
                    }
                }
                
                if (existingArea != null) {
                    // Remove old area's overlays
                    if (mapView.nols.containsKey(existingArea.id)) {
                        mapView.nols.get(existingArea.id).remove();
                        mapView.nols.remove(existingArea.id);
                    }
                    synchronized (mapView.dummys) {
                        Gob dummy = mapView.dummys.get(existingArea.gid);
                        if (dummy != null) {
                            mapView.glob.oc.remove(dummy);
                            mapView.dummys.remove(existingArea.gid);
                        }
                    }
                    
                    // Replace with new area using same id
                    newArea.id = existingArea.id;
                    mapView.glob.map.areas.put(newArea.id, newArea);
                } else {
                    // Add as new area with new id. Stay above the DB's own
                    // watermark too - tombstoned rows keep their ids and the
                    // sync would delete an imported area that reused one.
                    int maxId = NMapView.maxKnownDbAreaId();
                    for (NArea area : mapView.glob.map.areas.values()) {
                        if (area.id > maxId) {
                            maxId = area.id;
                        }
                    }
                    newArea.id = maxId + 1;
                    mapView.glob.map.areas.put(newArea.id, newArea);
                }
            }
        }
    }

    public void writeScenarios(String customPath) {
        if (NUtils.getGameUI() != null && NUtils.getGameUI().map != null) {
            JSONObject main = new JSONObject();
            JSONArray jscenarios = new JSONArray();

            for (Scenario scenario : NUtils.getUI().core.scenarioManager.getScenarios().values()) {
                jscenarios.put(scenario.toJson());
            }
            main.put("scenarios", jscenarios);

            try {
                NFileUtils.writeAtomically(customPath == null ? getScenariosPath() : customPath, main.toString());
                current.isScenariosUpd = false;
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }


    public static Set<NPathVisualizer.PathCategory> getPathCategories() {
        HashSet<NPathVisualizer.PathCategory> res = new HashSet<>();
        res.add(NPathVisualizer.PathCategory.ME);
        res.add(NPathVisualizer.PathCategory.FOE);
        res.add(NPathVisualizer.PathCategory.OTHER);
        res.add(NPathVisualizer.PathCategory.FRIEND);
        res.add(NPathVisualizer.PathCategory.GPF);
        res.add(NPathVisualizer.PathCategory.QUEUED);
        res.add(NPathVisualizer.PathCategory.PF);
        res.add(NPathVisualizer.PathCategory.BOT_COURSE);
        return res;
    }

    public static void enableBotMod(String path) {
        try {
            String jsonString = new String(Files.readAllBytes(Paths.get(path)), "UTF-8");

            JSONObject jsonObject = new JSONObject(jsonString);
            // No password: log in with the token saved for this user. No scenario: a "cartTest" may say what to run instead.
            botmod = new NCore.BotmodSettings((String) jsonObject.get("user"), jsonObject.optString("password", null), (String) jsonObject.get("character"), jsonObject.has("scenarioId") ? jsonObject.getInt("scenarioId") : null);
            if (jsonObject.has("cartTest")) {
                JSONObject ct = jsonObject.getJSONObject("cartTest");
                botmod.cartTest = true;
                botmod.cartTestFrom = ct.optString("from", null);
                botmod.cartTestTo = ct.optString("to", null);
                botmod.cartTestLaps = ct.optInt("laps", 2);
                botmod.cartTestRandom = ct.optBoolean("random", false);
                botmod.cartTestMinutes = ct.optInt("minutes", 20);
                botmod.cartTestMaxHops = ct.optInt("maxHops", 4);
                botmod.cartTestSeed = ct.optLong("seed", 1);
                botmod.cartTestStayOpen = ct.optBoolean("stayOpen", false);
                botmod.cartTestMounted = ct.optBoolean("mounted", false);
                botmod.cartTestOpenPiles = ct.optInt("openPiles", 0);
                botmod.cartTestHouseTrip = ct.optBoolean("houseTrip", false);
                botmod.cartTestDumpPortals = ct.optBoolean("dumpPortals", false);
            }

            // Set stack trace file if provided (for autorunner debugging)
            if (jsonObject.has("stackTraceFile")) {
                botmod.stackTraceFile = jsonObject.getString("stackTraceFile");
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

    }

    public static boolean isBotMod() {
        return botmod != null;
    }

    public static Color getColor(Key key, Color defaultColor) {
        Object colorObj = get(key);
        if (colorObj instanceof Color) {
            return (Color) colorObj;
        } else if (colorObj instanceof Map) {
            Map<String, Object> colorMap = (Map<String, Object>) colorObj;
            try {
                return new Color(
                        ((Number)colorMap.get("red")).intValue(),
                        ((Number)colorMap.get("green")).intValue(),
                        ((Number)colorMap.get("blue")).intValue(),
                        ((Number)colorMap.get("alpha")).intValue()
                );
        } catch (Exception e) {
                return defaultColor;
            }
        }
        return defaultColor;
    }

    public static void setColor(Key key, Color color) {
        Map<String, Object> colorMap = new HashMap<>();
        colorMap.put("type", "Color");
        colorMap.put("red", color.getRed());
        colorMap.put("green", color.getGreen());
        colorMap.put("blue", color.getBlue());
        colorMap.put("alpha", color.getAlpha());
        set(key, colorMap);
    }

}
