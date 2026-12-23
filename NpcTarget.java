package pl.example.ktoukradl;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

public final class NpcTarget {
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    private NpcTarget() {
    }

    public static void save(Entity entity) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (entity == null || client.world == null) {
            message("Brak NPC przed celownikiem");
            return;
        }
        Config config = Config.INSTANCE;
        config.npcSaved = true;
        config.npcX = entity.getX();
        config.npcY = entity.getY();
        config.npcZ = entity.getZ();
        config.npcUuid = entity.getUuidAsString();
        config.npcName = entity.getName().getString();
        config.npcDimension = client.world.getRegistryKey().getValue().toString();
        Config.save();
        message("Zapisano NPC: " + config.npcName);
    }

    private static void message(String text) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null) {
            client.player.sendMessage(Text.literal(text), true);
        }
    }

    private static boolean available(MinecraftClient client) {
        return Config.INSTANCE.npcSaved && client.player != null && client.world != null
                && client.world.getRegistryKey().getValue().toString().equals(Config.INSTANCE.npcDimension);
    }

    /** Np. "↗ 12 m", albo informacja, ze celu nie ma. */
    public static String describe(MinecraftClient client) {
        if (!available(client)) {
            return "NPC: brak celu w tym swiecie";
        }
        double dx = Config.INSTANCE.npcX - client.player.getX();
        double dy = Config.INSTANCE.npcY - client.player.getY();
        double dz = Config.INSTANCE.npcZ - client.player.getZ();
        float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float delta = MathHelper.wrapDegrees(targetYaw - client.player.getYaw());
        int index = Math.floorMod(Math.round(delta / 45.0f), 8);
        int distance = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
        return "NPC: " + ARROWS[index] + " " + distance + " m";
    }

    /** Slupek czasteczek nad zapisanym miejscem. */
    public static void mark(MinecraftClient client) {
        if (!Config.INSTANCE.markNpc || !available(client)) {
            return;
        }
        for (int i = 0; i < 6; i++) {
            client.world.addParticle(ParticleTypes.END_ROD,
                    Config.INSTANCE.npcX, Config.INSTANCE.npcY + 2.2 + i * 0.5, Config.INSTANCE.npcZ,
                    0.0, 0.0, 0.0);
        }
    }
}
