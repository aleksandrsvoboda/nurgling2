package nurgling.tools;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StorageToolsCategoryTest {
    @Test
    void toolsAndBowsAreTools() {
        for (String n : List.of("Pickaxe", "Metal Axe", "Stone Axe", "Tinker's Throwing Axe", "Butcher's Cleaver",
                "Bronze Sword", "Hirdsman's Sword", "Woodsman's Axe", "Obsidian Dagger", "Flint Knife",
                "Ceramic Knife", "Smithy's Hammer", "Glass Blowing Rod", "Frying Pan", "Hunter's Bow", "Ranger's Bow"))
            assertEquals(StorageClassifier.Category.TOOLS, StorageClassifier.classify(n), n);
    }

    @Test
    void stationsAreNotTools() {
        for (String n : List.of("Loom", "Anvil", "Spinning Wheel", "Potter's Wheel", "Coinpress"))
            assertNotEquals(StorageClassifier.Category.TOOLS, StorageClassifier.classify(n), n);
    }

    @Test
    void presetTabSlotsAreAllTools() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/nurgling/widgets/storage/storage-tabs-default.json")) {
            assertNotNull(in);
            JSONArray tabs = new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getJSONArray("tabs");
            JSONObject tools = null;
            for (int i = 0; i < tabs.length(); i++)
                if ("tools".equals(tabs.getJSONObject(i).optString("autoFill")))
                    tools = tabs.getJSONObject(i);
            assertNotNull(tools);
            assertEquals("tools@1", tools.getString("preset"));
            int slots = 0;
            JSONArray secs = tools.getJSONArray("sections");
            for (int i = 0; i < secs.length(); i++) {
                JSONArray s = secs.getJSONObject(i).getJSONArray("slots");
                for (int j = 0; j < s.length(); j++, slots++)
                    assertEquals(StorageClassifier.Category.TOOLS, StorageClassifier.classify(s.getJSONObject(j).getString("name")));
            }
            assertEquals(16, slots);
        }
    }
}
