package nurgling.widgets;

import haven.*;
import mapv4.StatusWdg;
import nurgling.NConfig;
import nurgling.NGameUI;
import nurgling.NMapView;
import nurgling.NUtils;
import nurgling.i18n.L10n;
import nurgling.render.NGfx;
import nurgling.tools.ExploredArea;

import java.net.MalformedURLException;

public class NMiniMapWnd extends Widget{
    NMapView map;
    public Map miniMap;
    public IButton geoloc;
    public static final KeyBinding kb_night = KeyBinding.get("mwnd_night", KeyMatch.nil);
    public static final KeyBinding kb_fog = KeyBinding.get("mwnd_fog", KeyMatch.nil);
    public static final KeyBinding kb_resourcetimers = KeyBinding.get("mwnd_resourcetimers", KeyMatch.nil);
    public static final KeyBinding kb_routewalker = KeyBinding.get("mwnd_routewalker", KeyMatch.nil);
    public static final KeyBinding kb_minelevel = KeyBinding.get("mwnd_minelevel", KeyMatch.nil);
    public static class NMenuCheckBox extends ICheckBox {
        public NMenuCheckBox(String base, KeyBinding gkey, String tooltip) {
            super(base, "/u", "/d", "/h", "/dh");
            setgkey(gkey);
            settip(tooltip);
        }
    }

    public static class NightVisionButton extends NMenuCheckBox {
        public NightVisionButton() {
            super("nurgling/hud/buttons/toggle_panel/daynight", kb_night, L10n.get("minimap.night_vision"));
            state(() -> usesAutoExposure() ? NGfx.get().autoexp : (Boolean)NConfig.get(NConfig.Key.nightVision));
            set(value -> {
                if(usesAutoExposure()) {
                    NGfx.set(NGfx.get().with("autoexp", value));
                } else {
                    NConfig.set(NConfig.Key.nightVision, value);
                    if(ui != null && ui.sess != null && ui.sess.glob != null)
                        ui.sess.glob.brighten();
                }
            });
        }

        private boolean usesAutoExposure() {
            return ui != null && NGfx.effective(ui.getenv()).enabled;
        }

        @Override
        public Object tooltip(Coord c, Widget prev) {
            return usesAutoExposure() ? L10n.get("gfx.autoexp") : super.tooltip(c, prev);
        }
    }
    
    /**
     * The timers button: opens the timers panel, and carries a count of ready timers plus an orange ring
     * while one is due within five minutes, so the minimap says "something is ready" without a click.
     */
    public static class TimersButton extends NMenuCheckBox {
        private static final long SOON = 5 * 60 * 1000L;
        private int count = 0;
        private boolean soon = false;

        public TimersButton() {
            super("nurgling/hud/buttons/toggle_panel/timer", kb_resourcetimers, L10n.get("minimap.resource_timers"));
        }

        @Override
        public void tick(double dt) {
            super.tick(dt);
            NGameUI gui = NUtils.getGameUI();
            long now = System.currentTimeMillis();
            count = (gui == null || gui.timerStore == null) ? 0 : gui.timerStore.unseenReadyCount(now);
            soon = gui != null && gui.timerStore != null && gui.timerStore.anyDueWithin(now, SOON);
        }

        @Override
        public void draw(GOut g) {
            super.draw(g);
            if (soon && count == 0) {
                g.chcolor(nurgling.NStyle.border);
                g.rect(Coord.z, sz);
                g.chcolor();
            }
            if (count > 0)
                nurgling.widgets.timers.TimerIcons.badge(g, new Coord(sz.x, 0), count);
        }

        @Override
        public Object tooltip(Coord c, Widget prev) {
            if (count > 0)
                return L10n.get("minimap.timers_ready", count);
            return L10n.get("minimap.resource_timers");
        }
    }

    /**
     * Special checkbox for explored area toggle that supports right-click menu
     * for session layer management.
     */
    public class ExploredAreaCheckBox extends NMenuCheckBox {
        private ExploredAreaMenu menu = null;
        
        public ExploredAreaCheckBox(String base, KeyBinding gkey, String tooltip) {
            super(base, gkey, tooltip);
        }
        
        @Override
        public boolean mousedown(MouseDownEvent ev) {
            if (ev.b == 3 && checkhit(ev.c)) {
                // Right-click - show session menu
                showSessionMenu();
                return true;
            }
            return super.mousedown(ev);
        }
        
        private void showSessionMenu() {
            ExploredArea exploredArea = null;
            if (miniMap instanceof NCornerMiniMap) {
                exploredArea = ((NCornerMiniMap) miniMap).exploredArea;
            } else if (miniMap instanceof Map) {
                exploredArea = ((Map) miniMap).exploredArea;
            }
            
            if (exploredArea == null) return;
            
            // Close existing menu if any
            if (menu != null) {
                ui.destroy(menu);
                menu = null;
            }
            
            // Create new menu (always fresh to reflect current session state)
            final ExploredArea ea = exploredArea;
            menu = new ExploredAreaMenu(ea) {
                @Override
                public void destroy() {
                    menu = null;
                    super.destroy();
                }
            };
            
            // Add menu at mouse cursor position
            ui.root.add(menu, ui.mc);
        }
    }
    public ACheckBox nightvision;
    public ACheckBox fog;
    public ACheckBox natura;
    public ACheckBox minesup;
    public ACheckBox togglesShown;
    ACheckBox map_box;
    Widget toggle_panel;
    /* Every button of the toggle panel in display order, collapse control
     * first. Hidden ones stay in the list (and in the widget tree) so that
     * expanding restores them. */
    final java.util.List<Widget> buttons = new java.util.ArrayList<>();
    public StatusWdg swdg;
    public static final IBox pbox = Window.wbox;
    public static final KeyBinding kb_eye = KeyBinding.get("ol-eye", KeyMatch.nil);
    public static final KeyBinding kb_grid = KeyBinding.get("ol-mgrid", KeyMatch.nil);
    public static final KeyBinding kb_path = KeyBinding.get("ol-mgrid", KeyMatch.nil);
    public static final KeyBinding kb_hidenature = KeyBinding.get("ol-hidenature", KeyMatch.nil);
    public static final KeyBinding kb_minesup = KeyBinding.get("ol-minesup", KeyMatch.nil);
    public static final KeyBinding kb_toggles = KeyBinding.get("mwnd_toggles", KeyMatch.nil);
    final Coord marg = UI.scale(new Coord(5,5));
    public NMiniMapWnd(String name, NMapView map, MapFile file) {
        super(new Coord(UI.scale(133),UI.scale(133)));
        this.map = map;
        ResCache mapstore = ResCache.global;
        if(MapFile.mapbase.get() != null) {
            try {
                mapstore = HashDirCache.get(String.valueOf(MapFile.mapbase.get().toURL()));
            } catch (MalformedURLException e) {
                throw new RuntimeException(e);
            }
        }
        if(mapstore != null) {
//            try {
//
//            } catch (java.io.IOException e) {
//                /* XXX: Not quite sure what to do here. It's
//                 * certainly not obvious that overwriting the
//                 * existing mapfile with a new one is better. */
//                throw (new RuntimeException("failed to load mapfile", e));
//            }

            miniMap = add(new Map(new Coord(UI.scale(133), UI.scale(133)), file, map));
            miniMap.lower();
        }

        toggle_panel = new Widget();

        togglesShown = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/collapse", kb_toggles, L10n.get("minimap.toggle_buttons"));
        togglesShown.changed(a -> {
            NConfig.set(NConfig.Key.minimapTogglesShown, a);
            NConfig.needUpdate();
            applyToggleVisibility();
        });
        togglesShown.a = (Boolean) NConfig.get(NConfig.Key.minimapTogglesShown);
        buttons.add(togglesShown);

        ACheckBox first = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/claim", GameUI.kb_claim, L10n.get("minimap.personal_claims"));
        first.changed(a -> switchStatus("cplot", a));
        first.a = (Boolean) NConfig.get(NConfig.Key.claimol);
        switchStatus("cplot", first.a);
        buttons.add(first);

        ACheckBox vilol = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/vil", GameUI.kb_vil, L10n.get("minimap.village_claims"));
        vilol.changed(a -> switchStatus("vlg", a));
        vilol.a = (Boolean) NConfig.get(NConfig.Key.vilol);
        switchStatus("vlg", vilol.a);
        buttons.add(vilol);

        ACheckBox realmol = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/rlm", GameUI.kb_rlm, L10n.get("minimap.realms"));
        realmol.changed(a -> switchStatus("realm", a));
        realmol.a = (Boolean) NConfig.get(NConfig.Key.realmol);
        switchStatus("realm", realmol.a);
        buttons.add(realmol);

        ACheckBox ico = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/ico", GameUI.kb_ico, L10n.get("minimap.icon_settings"));
        ico.state(() -> NMiniMapWnd.this.ui.gui.wndstate(NMiniMapWnd.this.ui.gui.iconwnd));
        ico.click(() -> {
            GameUI gui = NUtils.getGameUI();
            if(gui == null || gui.iconconf == null)
                return;
            if(gui.iconwnd == null) {
                // reqclose: hafen replaced GameUI's wdgmsg("close") router with
                // per-window callbacks, so the window's X must destroy it here.
                gui.iconwnd = new GobIcon.SettingsWindow(gui.iconconf).reqclose(() -> {
                    if(gui.iconwnd != null)
                        gui.iconwnd.reqdestroy();
                    gui.iconwnd = null;
                });
                gui.fitwdg(gui.add(gui.iconwnd, Utils.getprefc("wndc-icon", new Coord(200, 200))));
            } else {
                gui.iconwnd.reqdestroy();
                gui.iconwnd = null;
            }
        });
        buttons.add(ico);

        ACheckBox eye = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/vis", kb_eye, L10n.get("minimap.vision_area"));
        eye.changed(a -> switchStatus("eye", a));
        eye.a = (Boolean)NConfig.get(NConfig.Key.showView);
        buttons.add(eye);

        ACheckBox grid = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/grid", kb_grid, L10n.get("minimap.grid"));
        /* Read from the setting rather than kept in the button: the map window has a grid button too. */
        grid.state(() -> (Boolean) NConfig.get(NConfig.Key.showGrid));
        grid.set(a -> switchStatus("grid", a));
        buttons.add(grid);

        minesup = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/minesup", kb_minesup, L10n.get("minimap.mining_overlay"));
        minesup.changed(a -> switchStatus("miningol", a));
        minesup.a = (Boolean) NConfig.get(NConfig.Key.miningol);
        buttons.add(minesup);

        ACheckBox mineLevel = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/minelevel", kb_minelevel, L10n.get("minimap.mine_level"));
        /* Read from the setting rather than kept in the button: QoL has the same checkbox. */
        mineLevel.state(() -> (Boolean) NConfig.get(NConfig.Key.showMineLevel));
        mineLevel.set(a -> {
            NConfig.set(NConfig.Key.showMineLevel, a);
            NConfig.needUpdate();
        });
        buttons.add(mineLevel);

        geoloc = new IButton(Resource.loadsimg("nurgling/hud/buttons/toggle_panel/geoloc/d"), Resource.loadsimg("nurgling/hud/buttons/toggle_panel/geoloc/u"), Resource.loadsimg("nurgling/hud/buttons/toggle_panel/geoloc/h"), new Runnable() {
            @Override
            public void run() {
                NUtils.getUI().core.mappingClient.OpenMap();
            }
        });
        buttons.add(geoloc);

        natura = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/natura", NMapView.kb_togglenature, L10n.get("minimap.natural_objects"));
        natura.changed(a -> switchStatus("natura", !a));
        natura.a = !nurgling.tools.GobHide.isEnabled();
        buttons.add(natura);

        nightvision = new NightVisionButton();
        buttons.add(nightvision);

        fog = new ExploredAreaCheckBox("nurgling/hud/buttons/toggle_panel/fog", kb_fog, L10n.get("minimap.explored_area"));
        fog.changed(a -> {
            NConfig.set(NConfig.Key.exploredAreaEnable, a);
            NConfig.needUpdate();
        });
        fog.a = (Boolean) NConfig.get(NConfig.Key.exploredAreaEnable);
        buttons.add(fog);

        ACheckBox timer = new TimersButton();
        timer.state(() -> {
            NGameUI gui = NUtils.getGameUI();
            return gui != null && gui.timersPanel != null && gui.timersPanel.visible();
        });
        timer.click(() -> {
            NGameUI gui = NUtils.getGameUI();
            if (gui != null) {
                gui.toggleTimersPanel();
            }
        });
        buttons.add(timer);

        // ChunkNav exploration overlay toggle
        /* Right-click opens the ChunkNav map window. */
        ACheckBox chunkNav = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/gridnav", kb_grid, L10n.get("minimap.chunknav")) {
            @Override
            public boolean mousedown(MouseDownEvent ev) {
                if (ev.b == 3 && checkhit(ev.c)) {
                    nurgling.widgets.chunknav.ChunkNavWindow.open(ui.gui);
                    return true;
                }
                return super.mousedown(ev);
            }
        };
        chunkNav.changed(a -> {
            NConfig.set(NConfig.Key.chunkNavOverlay, a);
            NConfig.needUpdate();
        });
        chunkNav.a = (Boolean) NConfig.get(NConfig.Key.chunkNavOverlay);
        buttons.add(chunkNav);

        // Route Walker: pick a saved forager route and just walk it (no foraging).
        ACheckBox routeWalker = new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/path", kb_routewalker, L10n.get("minimap.route_walker"));
        routeWalker.state(() -> {
            NGameUI gui = NUtils.getGameUI();
            return gui != null && gui.routeWalkerWindow != null && gui.routeWalkerWindow.visible();
        });
        routeWalker.click(RouteWalkerWindow::toggle);
        buttons.add(routeWalker);

        // Layout buttons with wrapping, honouring the collapsed state
        applyToggleVisibility();
        add(toggle_panel);
        
        map_box = add(new NMenuCheckBox("nurgling/hud/buttons/toggle_panel/map", GameUI.kb_map, L10n.get("minimap.map")), miniMap.sz.x-(first.sz.x), 0).state(() -> NMiniMapWnd.this.ui.gui.wndstate(NMiniMapWnd.this.ui.gui.mapfile)).click(() -> {
            NUtils.getGameUI().togglewnd(NUtils.getGameUI().mapfile);
            if(NUtils.getGameUI().mapfile != null)
                Utils.setprefb("wndvis-map", NUtils.getGameUI().mapfile.visible());
        });
        swdg = add(new StatusWdg(UI.scale(32,32)), UI.scale(4,4));
        pack();
    }

    public void switchStatus(String val, Boolean a) {
        switch (val){
            case "cplot": {
                NUtils.getGameUI().toggleol("cplot", a);
                NConfig.set(NConfig.Key.claimol,a);
                break;
            }
            case "vlg": {
                NUtils.getGameUI().toggleol("vlg", a);
                NConfig.set(NConfig.Key.vilol,a);
                break;
            }
            case "realm": {
                NUtils.getGameUI().toggleol("realm", a);
                NConfig.set(NConfig.Key.realmol,a);
                break;
            }
            case "eye": {
                NConfig.set(NConfig.Key.showView,a);
                break;
            }
            case "grid": {
                NConfig.set(NConfig.Key.showGrid,a);
                break;
            }
            case "miningol": {
                NConfig.set(NConfig.Key.miningol,a);
                
                // Sync with QoL panel
                if (NUtils.getGameUI() != null && NUtils.getGameUI().opts != null && NUtils.getGameUI().opts.nqolwnd instanceof OptWnd.NSettingsPanel) {
                    OptWnd.NSettingsPanel panel = (OptWnd.NSettingsPanel) NUtils.getGameUI().opts.nqolwnd;
                    if (panel.settingsWindow != null && panel.settingsWindow.qol != null) {
                        panel.settingsWindow.qol.syncMiningOverlay();
                    }
                }
                
                break;
            }
            case "natura": {
                // `a` is "hide objects" - the checkbox itself is inverted (it reads "show nature").
                nurgling.tools.GobHide.setEnabled(a);
                break;
            }
            case "night":
            {
                nightvision.set(a);
                break;
            }
        }
    }

    public void draw(GOut g, boolean strict)
    {
        drawWidget(g,strict,miniMap);
        boolean flat = nurgling.styles.UITheme.on();
        if(!flat)
            pbox.draw(g, miniMap.c.sub(marg), miniMap.sz.add(marg.mul(2)));
        drawWidget(g,strict,toggle_panel);
        drawWidget(g,strict,map_box);
        drawWidget(g,strict,swdg);
        // New UI: keep every edge inside the clipped map bounds, above the map and its controls.
        if(flat)
            pbox.draw(g, miniMap.c, miniMap.sz);
    }

    void drawWidget(GOut g, boolean strict, Widget wdg)
    {
        Coord cc = xlate(wdg.c, true);
        GOut g2;
        if(strict)
            g2 = g.reclip(cc, wdg.sz);
        else
            g2 = g.reclipl(cc, wdg.sz);
        wdg.draw(g2);
    }

    public static class Map extends NCornerMiniMap {
        NMapView map;
        public Map(Coord sz, MapFile file,NMapView map) {
            super(sz, file);
            follow(new MapLocator(map));
            c = new Coord(0,0);
            this.map = map;
            levelSource = () -> {
                nurgling.minelevel.MineLevelTracker t = tracker();
                return((t == null) ? null : t.status());
            };
        }

        /** Just left of the button that opens the big map, level with it. */
        @Override
        protected Coord levelBadgeAnchor() {
            ACheckBox b = (parent instanceof NMiniMapWnd) ? ((NMiniMapWnd) parent).map_box : null;
            if(b == null)
                return(super.levelBadgeAnchor());
            return(Coord.of(b.c.x - c.x - UI.scale(3), b.c.y - c.y + b.sz.y / 2));
        }

        private nurgling.minelevel.MineLevelTracker tracker() {
            return(((ui != null) && (ui.gui instanceof NGameUI)) ? ((NGameUI) ui.gui).mineLevel : null);
        }

        @Override
        public boolean mousedown(MouseDownEvent ev) {
            if((ev.b == 3) && (levelBadge.area != null) && levelBadge.area.contains(ev.c)) {
                openLevelMenu();
                return(true);
            }
            return(super.mousedown(ev));
        }

        /** Right-click on the badge: the player sets the level of the grid they stand on. */
        private void openLevelMenu() {
            nurgling.minelevel.MineLevelTracker t = tracker();
            if((t == null) || (t.status() == null))
                return;
            String[] opts = new String[9];
            for(int i = 0; i < opts.length; i++)
                opts[i] = L10n.get("minelevel.set", i + 1);
            nurgling.NFlowerMenu menu = new nurgling.NFlowerMenu(opts) {
                public boolean mousedown(MouseDownEvent ev) {
                    if(super.mousedown(ev))
                        nchoose(null);
                    return(true);
                }

                @Override
                public void nchoose(NPetal option) {
                    if(option != null)
                        t.setLevel(option.num + 1);
                    uimsg("cancel");
                }
            };
            ui.root.add(menu, ui.mc);
        }

        public boolean dragp(int button) {
            return(false);
        }

        public boolean clickmarker(DisplayMarker mark, Location loc, int button, boolean press) {
            // Shift+right-click on a resource marker sets its timer
            if(button == 3 && ui.modshift && NMiniMap.isTimerResource(mark.m)) {
                NGameUI gui = (NGameUI) NUtils.getGameUI();
                if(gui != null && gui.timerStore != null) {
                    if(press) {
                        MapFile.SMarker smarker = (MapFile.SMarker) mark.m;
                        String name = (smarker.nm != null) ? smarker.nm : smarker.res.name;
                        gui.showTimerPopover(nurgling.widgets.timers.TimerPopover.forResource(gui, smarker, name));
                    }
                    return true;
                }
            }
            
            if(mark.m instanceof MapFile.SMarker) {
                Gob gob = MarkerID.find(ui.sess.glob.oc, mark.m);
                if(gob != null)
                    mvclick(map, null, loc, gob, button);
            }
            return(false);
        }

        public boolean clickicon(DisplayIcon icon, Location loc, int button, boolean press) {
            if(press) {
                mvclick(map, null, loc, icon.gob, button);
                return(true);
            }
            return(false);
        }

        public boolean clickloc(Location loc, int button, boolean press) {
            // Handle alt+left-click for waypoint queueing; shift is excluded because
            // alt+shift+left-click is the map ping (NMiniMap.sendPointPing)
            if(!press && button == 1 && ui.modmeta && !ui.modshift && sessloc != null && loc.seg.id == sessloc.seg.id) {
                NGameUI gui = (NGameUI) NUtils.getGameUI();
                if(gui != null && gui.waypointMovementService != null) {
                    gui.waypointMovementService.addWaypoint(loc, sessloc);
                    return true;
                }
            }

            // Right-click to clear waypoint queue
            if(!press && button == 3) {
                NGameUI gui = (NGameUI) NUtils.getGameUI();
                if(gui != null && gui.waypointMovementService != null) {
                    gui.waypointMovementService.clearQueue();
                }
            }

            // Handle press events normally
            if(press) {
                mvclick(map, null, loc, null, button);
                return(true);
            }
            return(false);
        }

        public void draw(GOut g) {
            super.draw(g);
        }

        protected boolean allowzoomout() {
            if(zoomlevel >= 5)
                return(false);
            return(super.allowzoomout());
        }

    }

    /** Adds a button to the end of the toggle panel (for plugins); it wraps, and hides with the collapse control, like the built-in ones. */
    public void addToggle(Widget btn) {
        if(buttons.contains(btn))
            return;
        buttons.add(btn);
        applyToggleVisibility();
    }

    /* Show or hide everything but the collapse control itself. */
    private void applyToggleVisibility() {
        for(Widget btn : buttons) {
            if(btn != togglesShown)
                btn.show(togglesShown.a);
        }
        relayoutPanel();
    }

    private void relayoutPanel() {
        layoutButtons();
        toggle_panel.pack();
        toggle_panel.move(new Coord(0, miniMap.sz.y - toggle_panel.sz.y));
    }

    private void layoutButtons() {
        if(buttons.isEmpty()) return;

        // Positions are assigned by re-adding, so detach everything first.
        for(Widget btn : buttons) {
            if(btn.parent != null)
                btn.unlink();
        }

        int btnSpacing = UI.scale(3);
        int maxWidth = miniMap.sz.x;
        int currentX = 0;
        int currentY = 0;
        int rowHeight = 0;

        for(Widget btn : buttons) {
            // Hidden buttons take no space but stay in the tree.
            if(!btn.visible) {
                toggle_panel.add(btn, Coord.z);
                continue;
            }

            // Check if button fits in current row
            if(currentX > 0 && currentX + btn.sz.x > maxWidth) {
                // Move to next row
                currentX = 0;
                currentY += rowHeight + btnSpacing;
                rowHeight = 0;
            }

            toggle_panel.add(btn, currentX, currentY);

            currentX += btn.sz.x + btnSpacing;
            rowHeight = Math.max(rowHeight, btn.sz.y);
        }
    }

    @Override
    public void resize(Coord sz) {
        super.resize(sz);
        miniMap.resize(sz.x, sz.y);

        // Re-layout buttons when resizing
        if(toggle_panel != null)
            relayoutPanel();

        map_box.move(new Coord(miniMap.sz.x-(map_box.sz.x), 0));
    }
}
