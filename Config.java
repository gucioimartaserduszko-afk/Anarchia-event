package pl.example.ktoukradl;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("ktoukradlhud.json");

    public static Config INSTANCE = new Config();

    public boolean showHud = true;
    public boolean bowAlert = true;
    public boolean showArrow = true;
    public boolean markNpc = false;

    public boolean npcSaved = false;
    public double npcX;
    public double npcY;
    public double npcZ;
    public String npcUuid = "";
    public String npcName = "";
    public String npcDimension = "";

    public static void load() {
        if (!Files.exists(FILE)) {
            return;
        }
        try {
            Config loaded = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), Config.class);
            if (loaded != null) {
                INSTANCE = loaded;
            }
        } catch (IOException | RuntimeException e) {
            HudClient.LOGGER.warn("Nie udalo sie wczytac configu", e);
        }
    }

    public static void save() {
        try {
            Files.writeString(FILE, GSON.toJson(INSTANCE), StandardCharsets.UTF_8);
        } catch (IOException e) {
            HudClient.LOGGER.warn("Nie udalo sie zapisac configu", e);
        }
    }
}
