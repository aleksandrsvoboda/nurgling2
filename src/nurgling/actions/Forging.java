package nurgling.actions;

import haven.MenuGrid;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.areas.NContext;
import nurgling.tasks.NTask;
import nurgling.tasks.WaitNoItems;
import nurgling.tools.*;
import nurgling.widgets.NMakewindow;

import java.util.ArrayList;
import java.util.HashSet;

public class Forging implements Action
{
    ArrayList<Container> containers;
    NContext context;
    NMakewindow mwnd;
    public Forging(ArrayList<Container>containers, NContext context) {
        this.containers = containers;
        this.context = context;
    }

    static HashSet<String> targets = new HashSet<>();
    static {
        targets.add("Bloom");
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException
    {

        for(Container cont: containers)
        {
            Container.Space space = ((Container.Space)cont.getattr(Container.Space.class));
            while (space.getMaxSpace()!=space.getFreeSpace())
            {
                new PathFinder(Finder.findGob(cont.gobid)).run(gui);
                new OpenTargetContainer(cont).run(gui);
                new TakeItemsFromContainer(cont,targets,null).run(gui);
                new CloseTargetContainer(cont).run(gui);
                new Drink(0.9, false).run(gui);
                new UseWorkStation(context).run(gui);

                if(NUtils.getGameUI().craftwnd == null || NUtils.getGameUI().craftwnd .makeWidget == null || !NUtils.getGameUI().craftwnd.makeWidget.rcpnm.equals("Wrought Iron")) {
                    for (MenuGrid.Pagina pag : NUtils.getGameUI().menu.paginae) {
                        if (pag.button() != null && pag.button().name().equals("Wrought Iron")) {
                            pag.button().use(new MenuGrid.Interaction(1, 0));
                            break;
                        }
                    }
                    NUtils.addTask(new NTask() {
                        @Override
                        public boolean check() {
                            if (NUtils.getGameUI().craftwnd != null) {
                                mwnd = NUtils.getGameUI().craftwnd.makeWidget;
                                if (mwnd.rcpnm.equals("Wrought Iron"))
                                    return true;
                            }
                            return false;
                        }
                    });
                }
                else
                {
                    mwnd = NUtils.getGameUI().craftwnd.makeWidget;
                }
                String error = craftBlooms(gui);
                if (error != null)
                    return Results.ERROR(error);
            }
        }
        return Results.SUCCESS();
    }

    private static final int MAX_RETRIES = 3;
    private static final int MAX_WAIT_FOR_PROG = 100;
    private static final int MAX_TICKS_AFTER_PROG = 50;

    /**
     * Crafts every Bloom in the bag into Wrought Iron. A "make" sent the moment the recipe
     * window appears can be dropped by the server, so the start and the finish are both
     * bounded and the craft is sent again while Blooms are left. Returns null once the bag
     * has no Blooms, or why it gave up.
     */
    private String craftBlooms(NGameUI gui) throws InterruptedException
    {
        String lastError = null;
        for (int retry = 0; retry < MAX_RETRIES; retry++) {
            NUtils.getUI().dropLastError();
            mwnd.wdgmsg("make", 1);

            final boolean[] started = {false};
            NUtils.addTask(new NTask() {
                int waitTicks = 0;
                @Override
                public boolean check() {
                    if (NUtils.getUI().getLastError() != null)
                        return true;
                    if (gui.prog != null && gui.prog.prog > 0) {
                        started[0] = true;
                        return true;
                    }
                    return ++waitTicks >= MAX_WAIT_FOR_PROG;
                }
            });
            if (!started[0]) {
                lastError = NUtils.getUI().getLastError();
                System.out.println("[Forging] craft didn't start (attempt " + (retry + 1) + ")"
                        + (lastError != null ? ": " + lastError : ""));
                if (!hasBlooms(gui))
                    break;
                continue;
            }

            final WaitNoItems noBlooms = new WaitNoItems(gui.getInventory(), new NAlias("Bloom"));
            NUtils.addTask(new NTask() {
                int ticksAfterProgGone = 0;
                @Override
                public boolean check() {
                    if (NUtils.getUI().getLastError() != null)
                        return true;
                    if (noBlooms.check())
                        return true;
                    if (gui.prog != null && gui.prog.visible) {
                        ticksAfterProgGone = 0;
                        return false;
                    }
                    return ++ticksAfterProgGone >= MAX_TICKS_AFTER_PROG;
                }
            });
            if (!hasBlooms(gui))
                return null;
            lastError = NUtils.getUI().getLastError();
            System.out.println("[Forging] craft stopped with Blooms left (attempt " + (retry + 1) + ")"
                    + (lastError != null ? ": " + lastError : ""));
        }
        if (!hasBlooms(gui))
            return null;
        return "Could not forge the Blooms" + (lastError != null ? ": " + lastError : "");
    }

    private boolean hasBlooms(NGameUI gui) throws InterruptedException
    {
        return !gui.getInventory().getItems(new NAlias("Bloom")).isEmpty();
    }


}
