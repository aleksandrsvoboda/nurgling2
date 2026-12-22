package nurgling.music;

import haven.Coord;
import haven.WItem;
import nurgling.NGItem;
import nurgling.NGameUI;
import nurgling.NInventory;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Equip;
import nurgling.actions.EquipFromInventory;
import nurgling.actions.Results;
import nurgling.tasks.WaitUntilTime;
import nurgling.tools.NAlias;
import nurgling.widgets.NEquipory;

import java.util.ArrayList;
import java.util.List;

/**
 * Gets the instrument keyboard open: takes an instrument into the hands (from the inventory, else the belt) if none is
 * held, then right-clicks it. Leaves the open keyboard in {@link #keyboard}.
 */
public class OpenKeyboard implements Action {
    private static final double OPEN_TIMEOUT = 5.0;

    /** An instrument name, or {@link Instruments#ANY}. */
    private final String wanted;
    public Keyboard keyboard = null;
    /** Why the keyboard didn't open, in a few words for the stage, or null. */
    public String problem = null;

    public OpenKeyboard(String wanted) {
        this.wanted = (wanted == null || wanted.isEmpty()) ? Instruments.ANY : wanted;
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        keyboard = Keyboard.find(gui);
        if (keyboard != null && fits(keyboard.title()))
            return Results.SUCCESS();
        if (keyboard != null) {
            keyboard.close();
            keyboard = null;
        }

        WItem held = heldInstrument();
        if (held == null) {
            String name = findInBags(gui);
            if (name == null) {
                problem = Instruments.ANY.equals(wanted) ? "no instrument" : "no " + wanted;
                return Results.ERROR(Instruments.ANY.equals(wanted)
                        ? "No instrument in the hands, inventory or belt."
                        : "No " + wanted + " in the hands, inventory or belt.");
            }
            NAlias alias = exactAlias(name);
            Results r = gui.getInventory().getItem(alias) != null
                    ? new EquipFromInventory(alias).run(gui)
                    : new Equip(alias).run(gui);
            if (!r.IsSuccess()) {
                problem = "can't take the " + name;
                return r;
            }
            held = heldInstrument();
            if (held == null) {
                problem = "can't take the " + name;
                return Results.ERROR("Could not take the " + name + " into the hands.");
            }
        }

        held.item.wdgmsg("iact", Coord.z, 0);
        NUtils.addTask(new WaitUntilTime(Keyboard.now() + OPEN_TIMEOUT, () -> Keyboard.find(gui) == null));
        keyboard = Keyboard.find(gui);
        if (keyboard == null) {
            problem = "keyboard didn't open (Music skill?)";
            return Results.ERROR("The instrument's keyboard did not open. Playing needs the Music skill.");
        }
        System.out.println("[Bard] keyboard open: '" + keyboard.title() + "', " + keyboard.maxPoly + " note(s) at once");
        return Results.SUCCESS();
    }

    private boolean fits(String name) {
        return Instruments.ANY.equals(wanted) || wanted.equals(name);
    }

    private WItem heldInstrument() throws InterruptedException {
        NEquipory eq = NUtils.getEquipment();
        if (eq == null)
            return null;
        for (NEquipory.Slots s : new NEquipory.Slots[]{NEquipory.Slots.HAND_LEFT, NEquipory.Slots.HAND_RIGHT}) {
            WItem w = eq.findItem(s.idx);
            if (w != null && Instruments.isInstrument(name(w)) && fits(name(w)))
                return w;
        }
        return null;
    }

    /** The name of an instrument we may use, found in the inventory or the belt; inventory first. */
    private String findInBags(NGameUI gui) throws InterruptedException {
        String found = first(gui.getInventory());
        if (found != null)
            return found;
        WItem belt = NUtils.getEquipment() == null ? null : NUtils.getEquipment().findItem(NEquipory.Slots.BELT.idx);
        if (belt != null && belt.item.contents instanceof NInventory)
            return first((NInventory) belt.item.contents);
        return null;
    }

    private String first(NInventory inv) throws InterruptedException {
        if (inv == null)
            return null;
        for (WItem w : inv.getItems(new NAlias(new ArrayList<>(Instruments.NAMES)))) {
            String n = name(w);
            if (Instruments.isInstrument(n) && fits(n))
                return n;
        }
        return null;
    }

    private static String name(WItem w) {
        return ((NGItem) w.item).name();
    }

    /** Item names match by "contains", and "Flute" contains "Lute": rule the longer names out. */
    static NAlias exactAlias(String name) {
        List<String> except = new ArrayList<>();
        for (String other : Instruments.NAMES)
            if (!other.equals(name) && other.toLowerCase().contains(name.toLowerCase()))
                except.add(other);
        return new NAlias(List.of(name), except);
    }
}
