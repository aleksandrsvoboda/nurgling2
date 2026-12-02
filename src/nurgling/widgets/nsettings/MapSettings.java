package nurgling.widgets.nsettings;

import haven.*;
import nurgling.NConfig;
import nurgling.NUtils;
import nurgling.i18n.L10n;

public class MapSettings extends Panel {
    // Temporary settings structure
    private static class MapSettingsData {
        boolean showQuestGiverNames;
        boolean questGiverMapStatus;
        boolean questGiverMapDim;
        boolean showThingwallNames;
        boolean showPartyMemberNames;
        boolean trackingVectors;
        boolean pingSound;
    }

    private final MapSettingsData tempSettings = new MapSettingsData();
    
    // Marker name checkboxes
    private CheckBox showQuestGiverNames;
    private CheckBox questGiverMapStatus;
    private CheckBox questGiverMapDim;
    private CheckBox showThingwallNames;
    private CheckBox showPartyMemberNames;
    private CheckBox trackingVectors;
    private CheckBox pingSound;
    
    private Scrollport scrollport;
    private Widget content;

    public MapSettings() {
        super("");
        int margin = UI.scale(10);

        // Create scrollport to contain all settings
        int scrollWidth = UI.scale(560);
        int scrollHeight = UI.scale(550);
        scrollport = add(new Scrollport(new Coord(scrollWidth, scrollHeight)), new Coord(margin, margin));

        // Create main content container
        content = new Widget(new Coord(scrollWidth - UI.scale(20), UI.scale(50))) {
            @Override
            public void pack() {
                resize(contentsz());
            }
        };
        scrollport.cont.add(content, Coord.z);

        int contentMargin = UI.scale(5);
        
        // Marker names section
        Widget prev = content.add(new Label("● " + L10n.get("map.section.markers")), new Coord(contentMargin, contentMargin));
        prev = content.add(new Label(L10n.get("map.markers_desc")), prev.pos("bl").adds(0, 3));
        
        prev = showQuestGiverNames = content.add(new CheckBox(L10n.get("map.quest_giver_names")) {
            public void set(boolean val) {
                tempSettings.showQuestGiverNames = val;
                a = val;
            }
        }, prev.pos("bl").adds(0, 10));

        prev = questGiverMapStatus = content.add(new CheckBox(L10n.get("map.quest_giver_status")) {
            public void set(boolean val) {
                tempSettings.questGiverMapStatus = val;
                a = val;
            }
        }, prev.pos("bl").adds(0, 5));

        prev = questGiverMapDim = content.add(new CheckBox(L10n.get("map.quest_giver_dim")) {
            public void set(boolean val) {
                tempSettings.questGiverMapDim = val;
                a = val;
            }
        }, prev.pos("bl").adds(0, 5));
        
        prev = showThingwallNames = content.add(new CheckBox(L10n.get("map.thingwall_names")) {
            public void set(boolean val) {
                tempSettings.showThingwallNames = val;
                a = val;
            }
        }, prev.pos("bl").adds(0, 5));
        
        prev = showPartyMemberNames = content.add(new CheckBox(L10n.get("map.party_member_names")) {
            public void set(boolean val) {
                tempSettings.showPartyMemberNames = val;
                a = val;
            }
        }, prev.pos("bl").adds(0, 5));
        
        // Tracking vectors section
        prev = content.add(new Label("● " + L10n.get("map.section.tracking")), prev.pos("bl").adds(0, 15));
        
        prev = trackingVectors = content.add(new CheckBox(L10n.get("map.tracking_vectors")) {
            public void set(boolean val) {
                tempSettings.trackingVectors = val;
                a = val;
            }
        }, prev.pos("bl").adds(0, 10));
        
        // Map pings section
        prev = content.add(new Label("\u25CF " + L10n.get("map.section.pings")), prev.pos("bl").adds(0, 15));

        prev = pingSound = content.add(new CheckBox(L10n.get("map.ping_sound")) {
            public void set(boolean val) {
                tempSettings.pingSound = val;
                a = val;
            }
        }, prev.pos("bl").adds(0, 10));

        // Pack content and update scrollbar
        content.pack();
        scrollport.cont.update();
        
        pack();
    }

    @Override
    public void load() {
        // Load marker name settings
        tempSettings.showQuestGiverNames = getBool(NConfig.Key.showQuestGiverNames);
        tempSettings.questGiverMapStatus = getBool(NConfig.Key.questGiverMapStatus);
        tempSettings.questGiverMapDim = getBool(NConfig.Key.questGiverMapDim);
        tempSettings.showThingwallNames = getBool(NConfig.Key.showThingwallNames);
        tempSettings.showPartyMemberNames = getBool(NConfig.Key.showPartyMemberNames);
        tempSettings.trackingVectors = getBool(NConfig.Key.trackingVectors);
        tempSettings.pingSound = getBool(NConfig.Key.pingSound);

        // Update UI components
        showQuestGiverNames.a = tempSettings.showQuestGiverNames;
        questGiverMapStatus.a = tempSettings.questGiverMapStatus;
        questGiverMapDim.a = tempSettings.questGiverMapDim;
        showThingwallNames.a = tempSettings.showThingwallNames;
        showPartyMemberNames.a = tempSettings.showPartyMemberNames;
        trackingVectors.a = tempSettings.trackingVectors;
        pingSound.a = tempSettings.pingSound;
    }

    @Override
    public void save() {
        // Save marker name settings
        NConfig.set(NConfig.Key.showQuestGiverNames, tempSettings.showQuestGiverNames);
        NConfig.set(NConfig.Key.questGiverMapStatus, tempSettings.questGiverMapStatus);
        NConfig.set(NConfig.Key.questGiverMapDim, tempSettings.questGiverMapDim);
        NConfig.set(NConfig.Key.showThingwallNames, tempSettings.showThingwallNames);
        NConfig.set(NConfig.Key.showPartyMemberNames, tempSettings.showPartyMemberNames);
        NConfig.set(NConfig.Key.trackingVectors, tempSettings.trackingVectors);
        NConfig.set(NConfig.Key.pingSound, tempSettings.pingSound);
        NConfig.needUpdate();
    }
    
    private boolean getBool(NConfig.Key key) {
        Object val = NConfig.get(key);
        return val instanceof Boolean ? (Boolean) val : false;
    }
}



