package nurgling.actions.bots;

import nurgling.NGameUI;
import nurgling.actions.Action;
import nurgling.actions.FreeInventory2;
import nurgling.actions.Results;
import nurgling.areas.NContext;

public class FreeInvBot implements Action {

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        FreeInventory2 free = new FreeInventory2(new NContext(gui));
        free.useTrash = true;
        free.run(gui);
        return Results.SUCCESS();
    }
}
