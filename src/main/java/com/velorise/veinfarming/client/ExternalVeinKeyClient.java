package com.velorise.veinfarming.client;

import com.velorise.veinfarming.ExternalVeinCompat;
import com.velorise.veinfarming.FTBUltimineCompat;
import com.velorise.veinfarming.LiteMinerCompat;
import com.velorise.veinfarming.PlatformBridge;
import com.velorise.veinfarming.VeinFarmingMod;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side Universal Keybind Bridge for popular vein-mining mods.
 * Reads registered KeyMappings directly from Minecraft's Options.keyMappings
 * without fragile reflection on mod-internal classes:
 *  - Ore Excavation (oreexcavation): oreexcavation.key.excavate
 *  - Vein Mining (veinmining): key.veinmining.activate.desc
 *  - VeinMiner Hotkey (veinminer_client): key.veinminer_client.hold, key.veinminer_client.toggle
 *  - Diggus Maximus / Reborn (diggusmaximus): key.diggusmaximus.excavate
 *  - OneKeyMiner (onekeyminer): key.onekeyminer.hold
 *
 * If any of these mods is installed and has a bound keybind, Vein Farming listens to it
 * (and syncs via FarmingKeyPayload). If unbound or not installed, Vein Farming cleanly
 * falls back to Left Shift / ModKeyMappings.KEY_ACTIVATE.
 */
public final class ExternalVeinKeyClient {

    private record ExternalKeySpec(String modId, String displayName, String keyName, boolean isToggle) {}

    private static final List<ExternalKeySpec> SPECS = List.of(
            new ExternalKeySpec(ExternalVeinCompat.ORE_EXCAVATION_MODID, "Ore Excavation", "oreexcavation.key.excavate", false),
            new ExternalKeySpec(ExternalVeinCompat.VEIN_MINING_MODID, "Vein Mining", "key.veinmining.activate.desc", false),
            new ExternalKeySpec(ExternalVeinCompat.VEINMINER_CLIENT_MODID, "VeinMiner Hotkey (Hold)", "key.veinminer_client.hold", false),
            new ExternalKeySpec(ExternalVeinCompat.VEINMINER_CLIENT_MODID, "VeinMiner Hotkey (Toggle)", "key.veinminer_client.toggle", true),
            new ExternalKeySpec(ExternalVeinCompat.DIGGUS_MAXIMUS_MODID, "Diggus Maximus", "key.diggusmaximus.excavate", false),
            new ExternalKeySpec(ExternalVeinCompat.ONE_KEY_MINER_MODID, "OneKeyMiner", "key.onekeyminer.hold", false)
    );

    private static List<KeyMapping> holdMappings = null;
    private static List<KeyMapping> toggleMappings = null;
    private static KeyMapping[] lastOptionsRef = null;
    private static boolean toggleState = false;
    private static boolean lastToggleKeyDown = false;
    private static boolean compatLogged = false;

    private ExternalVeinKeyClient() {}

    private static void ensureResolved(Minecraft mc) {
        if (mc == null || mc.options == null || mc.options.keyMappings == null) {
            return;
        }
        if (holdMappings != null && mc.options.keyMappings == lastOptionsRef) {
            return;
        }
        lastOptionsRef = mc.options.keyMappings;
        List<KeyMapping> holds = new ArrayList<>();
        List<KeyMapping> toggles = new ArrayList<>();

        for (ExternalKeySpec spec : SPECS) {
            if (!PlatformBridge.isModLoaded(spec.modId())) {
                continue;
            }
            for (KeyMapping mapping : mc.options.keyMappings) {
                if (mapping != null && spec.keyName().equals(mapping.getName())) {
                    if (spec.isToggle()) {
                        toggles.add(mapping);
                    } else {
                        holds.add(mapping);
                    }
                    break;
                }
            }
        }

        holdMappings = holds;
        toggleMappings = toggles;
    }

    /**
     * Logs a concise one-shot compatibility report to the client log on the first in-world tick,
     * making it instant to verify whether FTB Ultimine, LiteMiner, or any external vein-mining
     * mod keybind was detected and bound properly.
     */
    public static void logCompatStatusOnce(Minecraft mc) {
        if (compatLogged || mc == null || mc.player == null || mc.options == null || mc.options.keyMappings == null) {
            return;
        }
        compatLogged = true;
        ensureResolved(mc);

        StringBuilder sb = new StringBuilder();
        sb.append("[Vein Farming] Compat Check:");

        boolean anyDetected = false;
        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
            anyDetected = true;
            sb.append("\n  - FTB Ultimine (ftbultimine): ").append(FTBUltimineCompat.getDiagnosticSummary());
        }
        if (LiteMinerCompat.isLiteMinerLoaded()) {
            anyDetected = true;
            sb.append("\n  - LiteMiner (liteminer): ").append(LiteMinerCompat.getDiagnosticSummary());
        }

        for (ExternalKeySpec spec : SPECS) {
            if (!PlatformBridge.isModLoaded(spec.modId())) {
                continue;
            }
            anyDetected = true;
            KeyMapping found = null;
            for (KeyMapping mapping : mc.options.keyMappings) {
                if (mapping != null && spec.keyName().equals(mapping.getName())) {
                    found = mapping;
                    break;
                }
            }
            if (found == null) {
                sb.append("\n  - ").append(spec.displayName()).append(" (").append(spec.modId())
                        .append("): KEY NOT FOUND (expected '").append(spec.keyName()).append("') -> fallback Left Shift");
            } else if (found.isUnbound()) {
                sb.append("\n  - ").append(spec.displayName()).append(" (").append(spec.modId())
                        .append("): UNBOUND ('").append(spec.keyName()).append("') -> fallback Left Shift");
            } else {
                sb.append("\n  - ").append(spec.displayName()).append(" (").append(spec.modId())
                        .append("): OK (key='").append(spec.keyName()).append("', bound=").append(found.saveString()).append(")");
            }
        }

        String activeMode;
        if (LiteMinerCompat.isClientBridgeReady()) {
            activeMode = "LiteMiner";
        } else if (FTBUltimineCompat.isClientBridgeReady()) {
            activeMode = "FTB Ultimine";
        } else if (hasBoundExternalKeybind(mc)) {
            activeMode = "External Keybind Bridge";
        } else {
            String selfKey = ModKeyMappings.KEY_ACTIVATE.isUnbound() ? "Sneak (Left Shift)" : ModKeyMappings.KEY_ACTIVATE.saveString();
            activeMode = "Standalone / Fallback (" + selfKey + ")";
        }

        if (!anyDetected) {
            sb.append(" No external vein-mining mods loaded.");
        }
        sb.append("\n  => Active Activation Mode: ").append(activeMode);

        VeinFarmingMod.LOGGER.info(sb.toString());
    }

    public static void resetToggleState() {
        toggleState = false;
        lastToggleKeyDown = false;
    }

    /**
     * Returns true if at least one supported external vein-mining mod is loaded
     * and has a non-unbound activation keybind configured.
     */
    public static boolean hasBoundExternalKeybind(Minecraft mc) {
        ensureResolved(mc);
        if (holdMappings != null) {
            for (KeyMapping m : holdMappings) {
                if (!m.isUnbound()) {
                    return true;
                }
            }
        }
        if (toggleMappings != null) {
            for (KeyMapping m : toggleMappings) {
                if (!m.isUnbound()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Checks whether any bound external vein-mining keybind is currently active.
     */
    public static boolean isExternalKeyActive(Minecraft mc) {
        ensureResolved(mc);
        if (mc == null || mc.player == null) {
            resetToggleState();
            return false;
        }

        boolean anyToggleDown = false;
        if (toggleMappings != null) {
            for (KeyMapping m : toggleMappings) {
                if (!m.isUnbound() && ModKeyMappings.isKeyPhysicallyDown(mc, m)) {
                    anyToggleDown = true;
                    break;
                }
            }
        }
        if (anyToggleDown && !lastToggleKeyDown) {
            toggleState = !toggleState;
        }
        lastToggleKeyDown = anyToggleDown;

        if (toggleState) {
            return true;
        }

        if (holdMappings != null) {
            for (KeyMapping m : holdMappings) {
                if (!m.isUnbound() && ModKeyMappings.isKeyPhysicallyDown(mc, m)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Unified client-side activation check for StandaloneHighlightRenderer.
     * Uses LiteMiner / FTB Ultimine when their client bridges are ready;
     * otherwise falls back to ModKeyMappings.isKeyActive() (external keybind -> Left Shift).
     */
    public static boolean isClientVeinActive(Player player) {
        if (player == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        logCompatStatusOnce(mc);

        boolean liteReady = LiteMinerCompat.isClientBridgeReady();
        if (liteReady && LiteMinerCompat.isLiteMinerClientActive()) {
            return true;
        }
        boolean ftbReady = FTBUltimineCompat.isClientBridgeReady();
        if (ftbReady && FTBUltimineCompat.isUltimineClientActive()) {
            return true;
        }
        if (!liteReady && !ftbReady) {
            return ModKeyMappings.isKeyActive();
        }
        return false;
    }
}
