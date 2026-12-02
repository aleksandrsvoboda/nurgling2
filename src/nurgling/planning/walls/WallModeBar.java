package nurgling.planning.walls;

import haven.*;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.i18n.L10n;

import java.awt.Color;

/** The small window shown while the Base planner draws a wall: mode buttons, live totals, warnings. */
public class WallModeBar extends Window
{
    private static final Color WARN = new Color(233, 156, 84);
    private static final Color DIM = new Color(170, 180, 180);
    private static final double REFRESH = 0.5;

    private final WallDrawTool tool;
    private final Label mode, totals, warn;
    private double since = REFRESH;

    WallModeBar(WallDrawTool tool)
    {
        super(UI.scale(new Coord(420, 96)), L10n.get("planner.wall.title", tool.kind().name));
        this.tool = tool;
        reqclose(this::done);
        int x = 0;
        Button b = add(new Button(UI.scale(70), L10n.get("planner.wall.wall"), () -> tool.setMode(WallDrawTool.Mode.WALL, 2)), Coord.z);
        x += b.sz.x + UI.scale(4);
        b = add(new Button(UI.scale(70), L10n.get("planner.wall.gate", 2), () -> tool.setMode(WallDrawTool.Mode.GATE, 2)), new Coord(x, 0));
        x += b.sz.x + UI.scale(4);
        if (tool.kind().bigGate != null)
        {
            b = add(new Button(UI.scale(70), L10n.get("planner.wall.gate", 3), () -> tool.setMode(WallDrawTool.Mode.GATE, 3)), new Coord(x, 0));
            x += b.sz.x + UI.scale(4);
        }
        add(new Button(UI.scale(70), L10n.get("planner.wall.done"), this::done), new Coord(x, 0));
        mode = add(new Label(""), new Coord(0, b.sz.y + UI.scale(4)));
        totals = add(new Label(""), mode.pos("bl").adds(0, 2));
        totals.setcolor(DIM);
        warn = add(new Label(""), totals.pos("bl").adds(0, 2));
        warn.setcolor(WARN);
    }

    private void done()
    {
        NGameUI gui = NUtils.getGameUI();
        tool.detach();
        if (gui != null && gui.map != null && gui.map.placing != null)
            gui.map.uimsg("unplace");
    }

    @Override
    public void tick(double dt)
    {
        super.tick(dt);
        NGameUI gui = NUtils.getGameUI();
        if (!tool.stillPlacing() || gui == null || gui.basePlanner == null || !gui.basePlanner.visible())
        {
            tool.detach();
            return;
        }
        if ((since += dt) < REFRESH) return;
        since = 0;
        mode.settext((tool.mode() == WallDrawTool.Mode.GATE)
                ? L10n.get("planner.wall.mode_gate", tool.gateWidth())
                : L10n.get("planner.wall.mode_wall"));
        totals.settext(tool.totals());
        String w = tool.warning();
        warn.settext((w != null) ? w : "");
        pack();
    }
}
