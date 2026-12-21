package nurgling.widgets.nsettings;

import haven.*;
import nurgling.NConfig;
import nurgling.i18n.L10n;

/** Finery forge bot: the energy below which it finishes the batch at hand and starts no new one. */
public class FineryForgeSettings extends Panel {
    private final TextEntry minEnergyEntry;

    public FineryForgeSettings() {
        super(L10n.get("fforge.settings_title"));

        int margin = UI.scale(10);
        int labelWidth = UI.scale(220);
        int entryWidth = UI.scale(80);
        int y = UI.scale(40);

        add(new Label(L10n.get("fforge.min_energy_desc")), new Coord(margin, y));
        y += UI.scale(28);

        add(new Label(L10n.get("fforge.min_energy")), new Coord(margin, y));
        minEnergyEntry = add(new TextEntry(entryWidth, ""), new Coord(margin + labelWidth, y));
        add(new Label(L10n.get("autologout.energy_unit")), new Coord(margin + labelWidth + entryWidth + UI.scale(5), y));
        y += UI.scale(28);

        add(new Label(L10n.get("fforge.min_energy_note")), new Coord(margin, y));
    }

    @Override
    public void load() {
        minEnergyEntry.settext(String.valueOf(minEnergy()));
    }

    @Override
    public void save() {
        int val;
        try {
            val = Math.max(0, Integer.parseInt(minEnergyEntry.text().trim()));
        } catch (NumberFormatException e) {
            val = minEnergy();
        }
        NConfig.set(NConfig.Key.ffMinEnergy, val);
        NConfig.needUpdate();
    }

    /** The saved stop level, 0 to 10000; 0 turns the check off. */
    public static int minEnergy() {
        Object val = NConfig.get(NConfig.Key.ffMinEnergy);
        return (val instanceof Number) ? ((Number) val).intValue() : 3000;
    }
}
