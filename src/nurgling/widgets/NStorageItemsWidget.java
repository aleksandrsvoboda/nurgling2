package nurgling.widgets;

import haven.*;
import haven.Button;
import haven.Label;
import haven.Window;
import nurgling.*;
import nurgling.actions.bots.FetchStorageItemBot;
import nurgling.db.dao.StorageItemDao;
import nurgling.db.service.StorageItemService;
import nurgling.i18n.L10n;
import nurgling.sessions.BotExecutor;
import nurgling.widgets.storage.StashView;
import nurgling.widgets.storage.VillageStorage;

import java.awt.Color;
import java.sql.SQLException;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Widget for displaying all storage items from the database.
 * Two views: tabs of item slots by category ({@link StashView}, the default) and this list.
 * List features:
 * - Sorting by clicking on column headers (Name, Quality, Count)
 * - Grouping modes: None, Quality, Q1, Q5, Q10 (like NInventory)
 * - Min quality filter
 * - Pagination for large item sets
 * - Only items in your village (see {@link nurgling.navigation.ChunkNavGraph#pieceWithMostAreas}), so storage
 *   seen in another village or at a bot's spot stays out
 */
public class NStorageItemsWidget extends Window {

    private static final int PAGE_SIZE = 25;
    private static final Color ON_CHARACTER = new Color(224, 168, 74);
    private static final int WINDOW_WIDTH = 550;
    private static final int WINDOW_HEIGHT = 500;

    // Column positions
    private static final int COL_NAME = UI.scale(10);
    private static final int COL_QUALITY = UI.scale(320);
    private static final int COL_COUNT = UI.scale(420);

    private int currentPage = 0;
    private List<GroupedItem> allItems = new ArrayList<>();
    private List<GroupedItem> displayedItems = new ArrayList<>();
    
    // Sorting
    private SortColumn currentSortColumn = SortColumn.QUALITY;
    private boolean sortDescending = true;
    
    // Grouping modes (like NInventory)
    public enum Grouping {
        NONE("Type"),
        Q("Quality"),
        Q5("Q 5"),
        Q10("Q 10");
        
        public final String displayName;
        
        Grouping(String displayName) {
            this.displayName = displayName;
        }
    }
    
    public enum SortColumn {
        NAME, QUALITY, COUNT
    }

    private StorageItemsList itemsList;
    private Label pageLabel;
    private Label totalLabel;
    private Dropbox<Grouping> groupingDropbox;
    private TextEntry searchField;
    private TextEntry qualityFilterEntry;
    private String searchText = "";
    private Double minQualityFilter = null;
    private Grouping currentGrouping = Grouping.Q;
    private boolean isLoading = false;
    private CheckBox onlyVillageBox;
    private Label hiddenLabel;
    /** Hides rows whose container isn't in the village, or has no location at all. */
    private boolean onlyVillage = true;
    /** Recorded chunks of the village, worked out on each load; empty when there's nothing to go by. */
    private volatile Set<Long> villageChunks = Collections.emptySet();
    
    // Clickable column headers
    private Label nameHeaderLabel;
    private Label qualityHeaderLabel;
    private Label countHeaderLabel;

    // Tab view and the list-only widgets it replaces
    private StashView stashView;
    private Button modeButton;
    private Button prevPageButton;
    private Button nextPageButton;
    /** The window's views, in the order the mode button cycles through them. */
    private enum Mode { TABS, LIST, BEST }
    private Mode mode = Mode.TABS;
    private nurgling.widgets.storage.BestSeenView bestView;
    /** The search was filled in by clicking a slot, so going back to the tabs clears it. */
    private boolean searchFromSlot = false;
    private Runnable pendingMenu;

    /**
     * Grouped item representation for display
     */
    public static class GroupedItem {
        public final String name;
        public final double quality; // -1 for type-only grouping (will show range), 0 for unknown
        public final double minQuality; // over the items whose quality is known
        public final double maxQuality;
        public final boolean hasUnknownQuality; // stockpile items show no quality
        public final String bulkUnit; // "l", "seeds"... for barrel/cistern groups, null for items
        public final double bulkAmount;
        public final int count;
        public final List<StorageItemDao.StorageItemData> items;
        /** The character carrying the group's items; null for items in storage. Such groups can't be fetched. */
        public final String holder;

        public GroupedItem(String name, double quality, int count, List<StorageItemDao.StorageItemData> items) {
            this.name = name;
            this.quality = quality;
            this.minQuality = items.stream().filter(StorageItemDao.StorageItemData::hasQuality)
                    .mapToDouble(StorageItemDao.StorageItemData::getQuality).min().orElse(0);
            this.maxQuality = items.stream().filter(StorageItemDao.StorageItemData::hasQuality)
                    .mapToDouble(StorageItemDao.StorageItemData::getQuality).max().orElse(0);
            this.hasUnknownQuality = items.stream().anyMatch(i -> !i.hasQuality());
            this.bulkUnit = items.isEmpty() ? null : items.get(0).getBulkUnit();
            this.bulkAmount = items.stream().mapToDouble(StorageItemDao.StorageItemData::getBulkAmount).sum();
            this.count = count;
            this.items = items;
            this.holder = items.isEmpty() ? null : items.get(0).getCharacter();
        }

        /** Whether a stored item belongs to this group. */
        public boolean matches(StorageItemDao.StorageItemData data) {
            if (!data.getName().equals(name) || data.isBulk() != (bulkUnit != null)
                    || !Objects.equals(data.getCharacter(), holder))
                return false;
            if (!data.hasQuality())
                return hasUnknownQuality;
            return data.getQuality() >= minQuality && data.getQuality() <= maxQuality;
        }

        public String getQualityDisplay() {
            if (quality > 0) {
                return Utils.odformat2(quality, 2);
            } else if (quality == 0 || maxQuality <= 0) {
                return "?";
            } else {
                // Range display for type-only grouping
                String range = (minQuality == maxQuality) ? Utils.odformat2(minQuality, 2)
                        : Utils.odformat2(minQuality, 2) + "-" + Utils.odformat2(maxQuality, 2);
                return hasUnknownQuality ? range + ", ?" : range;
            }
        }

        public String getCountDisplay() {
            return (bulkUnit != null) ? Utils.odformat2(bulkAmount, 2) + " " + bulkUnit : String.valueOf(count);
        }
    }

    public NStorageItemsWidget() {
        super(UI.scale(new Coord(WINDOW_WIDTH, WINDOW_HEIGHT)), L10n.get("storage.window_title"));

        int y = UI.scale(5);
        int margin = UI.scale(10);

        // Row 1: Search field + Grouping dropdown
        prev = add(new Label(L10n.get("storage.search")), new Coord(margin, y + UI.scale(3)));
        searchField = add(new TextEntry(UI.scale(120), "") {
            @Override
            public boolean keydown(KeyDownEvent e) {
                boolean res = super.keydown(e);
                searchText = text().toLowerCase();
                searchFromSlot = false;
                applyFiltersAndSort();
                if (stashView != null)
                    stashView.setSearch(searchText);
                if (bestView != null)
                    bestView.setSearch(searchText);
                return res;
            }
        }, new Coord(UI.scale(60), y));

        // Grouping dropdown
        int groupingX = UI.scale(195);
        groupingDropbox = add(new Dropbox<Grouping>(UI.scale(80), Grouping.values().length, UI.scale(16)) {
            @Override
            protected Grouping listitem(int i) {
                return Grouping.values()[i];
            }

            @Override
            protected int listitems() {
                return Grouping.values().length;
            }

            @Override
            protected void drawitem(GOut g, Grouping item, int i) {
                g.text(item.displayName, Coord.z);
            }

            @Override
            public void change(Grouping item) {
                super.change(item);
                currentGrouping = item;
                processItems();
            }
        }, new Coord(groupingX, y));
        // Don't call change() here - it triggers processItems before all widgets are created
        // Set selection directly instead
        groupingDropbox.sel = currentGrouping;
        groupingDropbox.settip(L10n.get("storage.grouping_tip"));

        // Quality filter
        int qualityX = UI.scale(290);
        add(new Label("Q>="), new Coord(qualityX, y + UI.scale(3)));
        qualityFilterEntry = add(new TextEntry(UI.scale(40), "") {
            @Override
            public void changed() {
                super.changed();
                parseQualityFilter();
                applyFiltersAndSort();
                if (stashView != null)
                    stashView.setMinQ(minQualityFilter);
                if (bestView != null)
                    bestView.setMinQ(minQualityFilter);
            }
        }, new Coord(qualityX + UI.scale(28), y));
        qualityFilterEntry.settip(L10n.get("storage.quality_filter_tip"));

        // Refresh button
        add(new Button(UI.scale(70), L10n.get("storage.refresh")) {
            @Override
            public void click() {
                loadItems();
            }
        }, new Coord(UI.scale(WINDOW_WIDTH - 90), y));

        modeButton = add(new Button(UI.scale(80), L10n.get("storage.view_list")) {
            @Override
            public void click() {
                setMode(Mode.values()[(mode.ordinal() + 1) % Mode.values().length]);
            }
        }, new Coord(UI.scale(370), y));

        y += UI.scale(30);

        onlyVillage = VillageStorage.onlyVillage();
        onlyVillageBox = add(new CheckBox(L10n.get("storage.only_village")) {
            @Override
            public void changed(boolean val) {
                onlyVillage = val;
                NConfig.set(NConfig.Key.storageOnlyVillage, val);
                applyAreaFilter();
            }
        }, new Coord(margin, y));
        onlyVillageBox.a = onlyVillage;
        onlyVillageBox.settip(L10n.get("storage.only_village_tip"));
        hiddenLabel = add(new Label(""), onlyVillageBox.pos("ur").adds(UI.scale(10), 0));

        y += UI.scale(22);

        // Column headers (clickable for sorting)
        int headerY = y;
        nameHeaderLabel = add(new Label(L10n.get("storage.col_name") + " ▼") {
            @Override
            public boolean mousedown(MouseDownEvent ev) {
                if (ev.b == 1) {
                    toggleSort(SortColumn.NAME);
                    return true;
                }
                return super.mousedown(ev);
            }
        }, new Coord(COL_NAME, headerY));
        
        qualityHeaderLabel = add(new Label(L10n.get("storage.col_quality") + " ▼") {
            @Override
            public boolean mousedown(MouseDownEvent ev) {
                if (ev.b == 1) {
                    toggleSort(SortColumn.QUALITY);
                    return true;
                }
                return super.mousedown(ev);
            }
        }, new Coord(COL_QUALITY, headerY));
        
        countHeaderLabel = add(new Label(L10n.get("storage.col_count") + " ▼") {
            @Override
            public boolean mousedown(MouseDownEvent ev) {
                if (ev.b == 1) {
                    toggleSort(SortColumn.COUNT);
                    return true;
                }
                return super.mousedown(ev);
            }
        }, new Coord(COL_COUNT, headerY));
        
        updateHeaderLabels();

        y += UI.scale(20);

        // Items list
        itemsList = add(new StorageItemsList(UI.scale(new Coord(WINDOW_WIDTH - 20, WINDOW_HEIGHT - 142))),
                new Coord(UI.scale(5), y));

        // Pagination controls at bottom
        int bottomY = UI.scale(WINDOW_HEIGHT - 45);

        prevPageButton = add(new Button(UI.scale(50), "<<") {
            @Override
            public void click() {
                if (currentPage > 0) {
                    currentPage--;
                    updateDisplayedItems();
                }
            }
        }, new Coord(UI.scale(WINDOW_WIDTH / 2 - 80), bottomY));

        pageLabel = add(new Label(""), new Coord(UI.scale(WINDOW_WIDTH / 2 - 20), bottomY + UI.scale(5)));

        nextPageButton = add(new Button(UI.scale(50), ">>") {
            @Override
            public void click() {
                int maxPage = getMaxPage();
                if (currentPage < maxPage) {
                    currentPage++;
                    updateDisplayedItems();
                }
            }
        }, new Coord(UI.scale(WINDOW_WIDTH / 2 + 30), bottomY));

        totalLabel = add(new Label(""), new Coord(UI.scale(10), bottomY + UI.scale(5)));

        // The tab view starts below the toolbar's tallest control and fills the rest of the window
        int stashY = Math.max(onlyVillageBox.c.y + onlyVillageBox.sz.y,
                Math.max(modeButton.c.y + modeButton.sz.y, searchField.c.y + searchField.sz.y)) + UI.scale(6);
        stashView = add(new StashView(new Coord(UI.scale(WINDOW_WIDTH - 10), UI.scale(WINDOW_HEIGHT - 5) - stashY), this::openInList),
                new Coord(UI.scale(5), stashY));
        stashView.setSearch(searchText);
        stashView.setMinQ(minQualityFilter);
        bestView = add(new nurgling.widgets.storage.BestSeenView(stashView.sz), stashView.c);
        setMode(Mode.TABS);

        pack();
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        if (pendingMenu != null) {
            Runnable r = pendingMenu;
            pendingMenu = null;
            r.run();
        }
    }

    private void setMode(Mode m) {
        mode = m;
        boolean tabs = m == Mode.TABS, list = m == Mode.LIST, best = m == Mode.BEST;
        if (tabs && searchFromSlot) {
            searchFromSlot = false;
            searchField.settext("");
            searchText = "";
            applyFiltersAndSort();
            stashView.setSearch(searchText);
        }
        stashView.show(tabs);
        bestView.show(best);
        for (Widget w : new Widget[] {groupingDropbox, nameHeaderLabel, qualityHeaderLabel, countHeaderLabel,
                itemsList, prevPageButton, nextPageButton, pageLabel, totalLabel})
            w.show(list);
        // Records belong to no place, so the village filter has nothing to do there
        onlyVillageBox.show(!best);
        hiddenLabel.show(!best);
        // The button names the view it switches to
        modeButton.change(L10n.get(tabs ? "storage.view_list" : list ? "storage.view_best" : "storage.view_tabs"));
    }

    /** A slot was clicked in the tab view: show that item's quality groups in the list. */
    private void openInList(String name) {
        searchField.settext(name);
        searchText = name.toLowerCase();
        searchFromSlot = true;
        stashView.setSearch(searchText);
        applyFiltersAndSort();
        setMode(Mode.LIST);
    }
    
    private void toggleSort(SortColumn column) {
        if (currentSortColumn == column) {
            sortDescending = !sortDescending;
        } else {
            currentSortColumn = column;
            sortDescending = true;
        }
        updateHeaderLabels();
        applyFiltersAndSort();
    }
    
    private void updateHeaderLabels() {
        if (nameHeaderLabel == null || qualityHeaderLabel == null || countHeaderLabel == null) {
            return; // Not yet initialized
        }
        
        String nameText = L10n.get("storage.col_name");
        String qualityText = L10n.get("storage.col_quality");
        String countText = L10n.get("storage.col_count");
        
        String arrow = sortDescending ? " ▼" : " ▲";
        
        nameHeaderLabel.settext(nameText + (currentSortColumn == SortColumn.NAME ? arrow : ""));
        qualityHeaderLabel.settext(qualityText + (currentSortColumn == SortColumn.QUALITY ? arrow : ""));
        countHeaderLabel.settext(countText + (currentSortColumn == SortColumn.COUNT ? arrow : ""));
    }
    
    private void parseQualityFilter() {
        if (qualityFilterEntry == null) {
            minQualityFilter = null;
            return;
        }
        String text = qualityFilterEntry.text().trim();
        if (text.isEmpty()) {
            minQualityFilter = null;
            return;
        }
        try {
            minQualityFilter = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            minQualityFilter = null;
        }
    }

    private int getMaxPage() {
        return Math.max(0, (displayedItems.size() + PAGE_SIZE - 1) / PAGE_SIZE - 1);
    }

    private void updatePageLabel() {
        if (pageLabel == null || totalLabel == null) {
            return; // Not yet initialized
        }
        int maxPage = getMaxPage();
        pageLabel.settext((currentPage + 1) + " / " + (maxPage + 1));
        totalLabel.settext(L10n.get("storage.total_items", displayedItems.size()));
    }

    @Override
    public boolean show(boolean show) {
        if (show && (Boolean) NConfig.get(NConfig.Key.ndbenable) &&
                ui != null && ui.core != null && ui.core.databaseManager != null &&
                ui.core.databaseManager.isReady()) {
            loadItems();
        }
        return super.show(show);
    }

    private void loadItems() {
        if (isLoading) return;
        if (ui == null || ui.core == null || ui.core.databaseManager == null ||
                !ui.core.databaseManager.isReady()) {
            NUtils.getGameUI().msg(L10n.get("storage.db_not_ready"), Color.RED);
            return;
        }

        isLoading = true;
        // Read on the UI thread; the village is worked out with the items, off it
        VillageStorage storage = VillageStorage.snapshot(NUtils.getGameUI());
        StorageItemService storageService = new StorageItemService(ui.core.databaseManager);

        loadRecords();
        if (ui.core.databaseManager.getStationQualityService() != null)
            ui.core.databaseManager.getStationQualityService().reloadAsync();
        storageService.loadAllStorageItemsAsync()
            .thenAccept(items -> {
                villageChunks = storage.village();
                processLoadedItems(VillageStorage.valid(items));
                isLoading = false;
            })
            .exceptionally(e -> {
                e.printStackTrace();
                isLoading = false;
                return null;
            });
    }

    /** The best-quality records for the Best seen view, off the UI thread. */
    private void loadRecords() {
        if (bestView == null)
            return;
        nurgling.db.service.ItemRecordService records = ui.core.databaseManager.getItemRecordService();
        if (records == null) {
            bestView.setRecords(null, L10n.get("records.unavailable"));
            return;
        }
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return records.loadAll();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }).thenAccept(r -> bestView.setRecords(r, null))
          .exceptionally(e -> {
              e.printStackTrace();
              bestView.setRecords(null, L10n.get("records.unavailable"));
              return null;
          });
    }

    private void processLoadedItems(List<StorageItemDao.StorageItemData> items) {
        this.loadedItems = items;
        applyAreaFilter();
    }

    /** Everything the database returned; rawItems is what the filter lets through. */
    private List<StorageItemDao.StorageItemData> loadedItems = new ArrayList<>();
    private List<StorageItemDao.StorageItemData> rawItems = new ArrayList<>();

    private void applyAreaFilter() {
        List<StorageItemDao.StorageItemData> visible = onlyVillage ? VillageStorage.inVillage(loadedItems, villageChunks) : loadedItems;
        int hiddenCount = loadedItems.size() - visible.size();
        if (hiddenLabel != null)
            hiddenLabel.settext(hiddenCount > 0 ? L10n.get("storage.hidden_items", hiddenCount) : "");
        this.rawItems = visible;
        if (stashView != null) {
            stashView.setItems(visible);
            Set<Long> village = villageChunks;
            boolean filter = onlyVillage;
            stashView.setStationFilter(g -> !filter || VillageStorage.inVillage(g, village));
        }
        if (bestView != null)
            bestView.setStored(visible);
        processItems();
    }

    private void processItems() {
        if (rawItems == null || rawItems.isEmpty()) {
            allItems = new ArrayList<>();
            applyFiltersAndSort();
            return;
        }

        java.util.function.Function<StorageItemDao.StorageItemData, String> key;

        switch (currentGrouping) {
            case Q:
                // Group by name + exact quality (rounded to 2 decimals)
                key = item -> item.getName() + "|" + String.format("%.2f", item.getQuality());
                break;
            case Q5:
                // Group by name + quality rounded to 5
                key = item -> item.getName() + "|" + ((int) Math.floor(item.getQuality() / 5) * 5);
                break;
            case Q10:
                // Group by name + quality rounded to 10
                key = item -> item.getName() + "|" + ((int) Math.floor(item.getQuality() / 10) * 10);
                break;
            case NONE:
            default:
                // Group only by name
                key = StorageItemDao.StorageItemData::getName;
        }

        // Keep barrel/cistern amounts apart from countable items of the same name
        java.util.function.Function<StorageItemDao.StorageItemData, String> baseKey = key;
        Map<String, List<StorageItemDao.StorageItemData>> grouped = rawItems.stream()
                .collect(Collectors.groupingBy(item -> (item.isBulk() ? "#" + item.getBulkUnit() + "|" : "")
                        + (item.isOnCharacter() ? item.getContainer() + "|" : "") + baseKey.apply(item)));

        List<GroupedItem> result = new ArrayList<>();

        for (Map.Entry<String, List<StorageItemDao.StorageItemData>> entry : grouped.entrySet()) {
            List<StorageItemDao.StorageItemData> itemGroup = entry.getValue();
            if (itemGroup.isEmpty()) continue;

            StorageItemDao.StorageItemData first = itemGroup.get(0);
            
            // For non-exact grouping, use -1 to indicate range display
            double quality;
            if (currentGrouping == Grouping.NONE) {
                quality = -1;
            } else if (currentGrouping == Grouping.Q) {
                quality = first.getQuality();
            } else {
                // For Q1, Q5, Q10 - show range
                quality = -1;
            }

            result.add(new GroupedItem(
                    first.getName(),
                    quality,
                    itemGroup.size(),
                    itemGroup
            ));
        }

        allItems = result;
        applyFiltersAndSort();
    }

    private void applyFiltersAndSort() {
        // Apply search filter
        List<GroupedItem> filtered = allItems;
        
        if (searchText != null && !searchText.isEmpty()) {
            filtered = filtered.stream()
                    .filter(item -> item.name.toLowerCase().contains(searchText))
                    .collect(Collectors.toList());
        }
        
        // Apply quality filter
        if (minQualityFilter != null) {
            filtered = filtered.stream()
                    .filter(item -> item.maxQuality >= minQualityFilter)
                    .collect(Collectors.toList());
        }
        
        displayedItems = new ArrayList<>(filtered);

        // Sort
        Comparator<GroupedItem> comparator;
        switch (currentSortColumn) {
            case NAME:
                comparator = Comparator.comparing(a -> a.name.toLowerCase());
                break;
            case COUNT:
                comparator = Comparator.comparingInt(a -> a.count);
                break;
            case QUALITY:
            default:
                comparator = Comparator.comparingDouble(a -> a.quality >= 0 ? a.quality : a.maxQuality);
                break;
        }
        
        if (sortDescending) {
            comparator = comparator.reversed();
        }
        
        displayedItems.sort(comparator);

        currentPage = 0;
        updateDisplayedItems();
    }

    private void updateDisplayedItems() {
        if (itemWidgets == null) {
            return; // Not yet initialized
        }
        
        int startIdx = currentPage * PAGE_SIZE;
        int endIdx = Math.min(startIdx + PAGE_SIZE, displayedItems.size());

        itemWidgets.clear();
        for (int i = startIdx; i < endIdx; i++) {
            itemWidgets.add(new StorageItemWidget(displayedItems.get(i)));
        }

        updatePageLabel();
    }

    private final ArrayList<StorageItemWidget> itemWidgets = new ArrayList<>();

    /**
     * Widget for displaying a single grouped item
     */
    public class StorageItemWidget extends Widget {
        private final GroupedItem item;

        public StorageItemWidget(GroupedItem item) {
            this.item = item;
            sz = UI.scale(new Coord(WINDOW_WIDTH - 40, 20));

            if (item.holder == null) {
                add(new Label(truncateName(item.name, 38)), new Coord(COL_NAME, 0));
            } else {
                Label name = add(new Label(truncateName(item.name, 24)), new Coord(COL_NAME, 0));
                Label tag = add(new Label(L10n.get("storage.on_character", item.holder)), name.pos("ur").adds(6, 0));
                tag.setcolor(ON_CHARACTER);
            }
            add(new Label(item.getQualityDisplay()), new Coord(COL_QUALITY, 0));
            add(new Label(item.getCountDisplay()), new Coord(COL_COUNT, 0));
        }

        private String truncateName(String name, int maxLen) {
            if (name == null) return "";
            if (name.length() <= maxLen) return name;
            return name.substring(0, maxLen - 3) + "...";
        }

        @Override
        public void draw(GOut g) {
            super.draw(g);
        }

        @Override
        public boolean mousedown(MouseDownEvent ev) {
            if (ev.b == 1) {
                showItemDetails();
                return true;
            } else if (ev.b == 3) {
                // Right click - show flower menu
                // Next tick: the window raises itself after this click and would cover the menu
                pendingMenu = () -> showTakeMenu(ev.c);
                return true;
            }
            return super.mousedown(ev);
        }

        private void showItemDetails() {
            StringBuilder sb = new StringBuilder();
            sb.append(item.name).append("\n");
            sb.append(L10n.get("storage.quality")).append(": ").append(item.getQualityDisplay()).append("\n");
            sb.append(L10n.get("storage.count")).append(": ").append(item.getCountDisplay());
            if (item.holder != null) {
                Set<String> where = new TreeSet<>();
                for (StorageItemDao.StorageItemData d : item.items)
                    if (d.getWhere() != null)
                        where.add(d.getWhere());
                sb.append("\n").append(L10n.get("storage.on_character", item.holder));
                if (!where.isEmpty())
                    sb.append(": ").append(String.join(", ", where));
            }
            NUtils.getGameUI().msg(sb.toString());
        }
        
        private NFlowerMenu menu;
        
        private void showTakeMenu(Coord c) {
            if (menu != null) {
                menu.destroy();
                menu = null;
            }
            
            String[] opts = new String[] { L10n.get("storage.menu_take") };
            menu = new NFlowerMenu(opts) {
                @Override
                public boolean mousedown(MouseDownEvent ev) {
                    if (super.mousedown(ev)) {
                        nchoose(null);
                    }
                    return true;
                }
                
                @Override
                public void destroy() {
                    menu = null;
                    super.destroy();
                }
                
                @Override
                public void nchoose(NPetal option) {
                    if (option != null && option.name.equals(L10n.get("storage.menu_take"))) {
                        showQuantitySelector();
                    }
                    destroy();
                }
            };
            
            // Add menu to UI at cursor position
            NUtils.getGameUI().add(menu, NUtils.getGameUI().ui.mc.sub(menu.sz.div(2)));
        }
        
        private void showQuantitySelector() {
            requestTake(item, rawItems);
        }
    }

    /**
     * Asks how many of a group to take, then sends the fetch bot.
     * @param candidates stored rows to fetch from; only those the group matches are used
     */
    public static void requestTake(GroupedItem item, List<StorageItemDao.StorageItemData> candidates) {
        if (item.holder != null) {
            NUtils.getGameUI().msg(L10n.get("storage.char_not_fetchable", item.holder), Color.YELLOW);
            return;
        }
        if (item.bulkUnit != null) {
            // A liquid needs a container in hand; the fetch bot only carries items
            NUtils.getGameUI().msg(L10n.get("storage.fetch_bulk_unsupported"), Color.YELLOW);
            return;
        }
        if (item.count <= 1) {
            // Only one item, fetch directly
            startFetchBot(item, 1, candidates);
        } else {
            // Show quantity selection dialog
            NQuantitySelector selector = new NQuantitySelector(
                L10n.get("storage.select_quantity"),
                item.count,
                (selectedCount) -> startFetchBot(item, selectedCount, candidates)
            );
            NUtils.getGameUI().add(selector, NUtils.getGameUI().sz.div(2).sub(selector.sz.div(2)));
        }
    }

    private static void startFetchBot(GroupedItem item, int count, List<StorageItemDao.StorageItemData> candidates) {
        List<StorageItemDao.StorageItemData> matchingItems = candidates.stream()
            .filter(item::matches)
            .collect(Collectors.toList());

        FetchStorageItemBot bot = new FetchStorageItemBot(item, count, matchingItems);
        BotExecutor.runAsync("FetchStorageItemBot", bot);
    }

    /**
     * List widget for displaying storage items
     */
    public class StorageItemsList extends SListBox<StorageItemWidget, Widget> {
        private final Color bg = new Color(30, 40, 40, 160);

        public StorageItemsList(Coord sz) {
            super(sz, UI.scale(22));
        }

        @Override
        protected List<StorageItemWidget> items() {
            synchronized (itemWidgets) {
                return itemWidgets;
            }
        }

        @Override
        protected Widget makeitem(StorageItemWidget item, int idx, Coord sz) {
            return new ItemWidget<StorageItemWidget>(this, sz, item) {
                {
                    add(item);
                }

                @Override
                public boolean mousedown(MouseDownEvent ev) {
                    super.mousedown(ev);
                    return super.mousedown(ev);
                }
            };
        }

        @Override
        public void draw(GOut g) {
            g.chcolor(bg);
            g.frect(Coord.z, g.sz());
            g.chcolor();
            super.draw(g);
        }
    }

    @Override
    public void wdgmsg(Widget sender, String msg, Object... args) {
        if (msg.equals("close")) {
            hide();
        } else {
            super.wdgmsg(sender, msg, args);
        }
    }
}
