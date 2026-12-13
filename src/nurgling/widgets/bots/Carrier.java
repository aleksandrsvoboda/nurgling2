package nurgling.widgets.bots;

import haven.*;
import nurgling.NUtils;
import nurgling.conf.NCarrierProp;
import nurgling.i18n.L10n;
import nurgling.tools.LiftKinds;

public class Carrier extends Window implements Checkable {

    TextEntry textEntry;
    LiftKindGrid grid;
    Label pickedLabel;
    // Null when the window is opened by a bot that does not place objects
    TextEntry spreadEntry = null;

    public Carrier() {
        this(false);
    }

    public Carrier(boolean withSpread) {
        super(new Coord(200,200), L10n.get("carrier.wnd_title"));
        NCarrierProp startprop = NCarrierProp.get(NUtils.getUI().sessInfo);
        prev = add(grid = new LiftKindGrid(startprop == null ? null : startprop.kinds, this::updatePicked));
        prev = add(new Label(L10n.get("carrier.object_name")), prev.pos("bl").add(UI.scale(0, 8)));
        prev = add(textEntry = new TextEntry(grid.sz.x, startprop == null || startprop.object == null ? "" : startprop.object) {
            @Override
            protected void changed() {
                super.changed();
                updatePicked();
            }
        }, prev.pos("bl").add(UI.scale(0,5)));
        prev = add(new Label(L10n.get("carrier.hint")), prev.pos("bl").add(UI.scale(0, 2)));
        if (withSpread) {
            prev = add(new Label(L10n.get("carrier.spread")), prev.pos("bl").add(UI.scale(0, 10)));
            prev = add(spreadEntry = new TextEntry(UI.scale(60), String.valueOf(startprop == null ? 0 : startprop.spread)), prev.pos("bl").add(UI.scale(0, 5)));
            prev = add(new Label(L10n.get("carrier.spread_hint")), prev.pos("bl").add(UI.scale(0, 2)));
        }
        prev = add(pickedLabel = new Label(""), prev.pos("bl").add(UI.scale(0, 8)));
        pickedLabel.setcolor(nurgling.NStyle.border);
        updatePicked();
        prev = add(new Button(UI.scale(150), L10n.get("botwnd.start")){
            @Override
            public void click() {
                super.click();
                prop = NCarrierProp.get(NUtils.getUI().sessInfo);
                if (prop != null) {
                    prop.object = textEntry.text();
                    prop.kinds = new java.util.ArrayList<>(grid.picked());
                    if (spreadEntry != null)
                        prop.spread = parseSpread(spreadEntry.text());
                    NCarrierProp.set(prop);
                }
                isReady = true;
            }
        }, prev.pos("bl").add(UI.scale(0,5)));
        pack();
    }

    /** Repeats the pick in words above Start, so nothing hides behind a dimmed icon. */
    private void updatePicked() {
        if (pickedLabel == null)
            return;
        java.util.List<String> names = LiftKinds.labels(grid.picked(), textEntry.text());
        String what;
        if (names.isEmpty())
            what = L10n.get("carrier.picked_everything");
        else if (names.size() > 4)
            what = String.join(", ", names.subList(0, 3)) + " +" + (names.size() - 3);
        else
            what = String.join(", ", names);
        pickedLabel.settext(what);
    }

    private static int parseSpread(String txt) {
        try {
            return Math.max(0, Integer.parseInt(txt.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Override
    public boolean check() {
        return isReady;
    }

    boolean isReady = false;

    @Override
    public void wdgmsg(String msg, Object... args) {
        if(msg.equals("close")) {
            isReady = true;
            hide();
        }
        super.wdgmsg(msg, args);
    }
    public NCarrierProp prop = null;
}
