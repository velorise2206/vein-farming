package com.velorise.veinfarming;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;

/**
 * Unified activation resolver for Vein Farming across:
 * 1. Deep companion integrations: LiteMiner, FTB Ultimine (with safe hard-fallback if reflection fails)
 * 2. Popular external vein-mining keybind mods: Ore Excavation, Vein Mining (Illusive Soulworks),
 *    VeinMiner Hotkey (Miraculixx), Diggus Maximus / Reborn, and OneKeyMiner
 * 3. Default Vein Farming keybind (Left Shift / KEY_ACTIVATE) & Sneak fallback
 *
 * Server-safe: never directly references client-only Minecraft classes.
 */
public final class ExternalVeinCompat {

    public static final String ORE_EXCAVATION_MODID = "oreexcavation";
    public static final String VEIN_MINING_MODID = "veinmining";
    public static final String VEINMINER_CLIENT_MODID = "veinminer_client";
    public static final String DIGGUS_MAXIMUS_MODID = "diggusmaximus";
    public static final String ONE_KEY_MINER_MODID = "onekeyminer";

    private static Boolean oneKeyMinerLoaded = null;
    private static boolean oneKeyMinerReflInit = false;
    private static Method oneKeyMinerIsHoldingMethod = null;

    private static Boolean anyExternalKeybindModLoaded = null;

    private static boolean clientKeyActiveReflInit = false;
    private static Method clientKeyActiveMethod = null;

    private ExternalVeinCompat() {}

    public static boolean isOneKeyMinerLoaded() {
        if (oneKeyMinerLoaded == null) {
            oneKeyMinerLoaded = PlatformBridge.isModLoaded(ONE_KEY_MINER_MODID);
        }
        return oneKeyMinerLoaded;
    }

    public static boolean isAnyExternalKeybindModLoaded() {
        if (anyExternalKeybindModLoaded == null) {
            anyExternalKeybindModLoaded = PlatformBridge.isModLoaded(ORE_EXCAVATION_MODID)
                    || PlatformBridge.isModLoaded(VEIN_MINING_MODID)
                    || PlatformBridge.isModLoaded(VEINMINER_CLIENT_MODID)
                    || PlatformBridge.isModLoaded(DIGGUS_MAXIMUS_MODID)
                    || isOneKeyMinerLoaded();
        }
        return anyExternalKeybindModLoaded;
    }

    private static synchronized void initOneKeyMinerServerReflection() {
        if (oneKeyMinerReflInit) return;
        oneKeyMinerReflInit = true;
        try {
            Class<?> mgrClass = Class.forName("org.xiyu.onekeyminer.mining.MiningStateManager");
            oneKeyMinerIsHoldingMethod = mgrClass.getMethod("isHoldingKey", ServerPlayer.class);
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.debug("OneKeyMiner server state reflection note", t);
        }
    }

    /**
     * Checks OneKeyMiner's server-side active state (supports both hold and toggle modes).
     */
    public static boolean isOneKeyMinerServerActive(ServerPlayer player) {
        if (!isOneKeyMinerLoaded() || player == null) {
            return false;
        }
        initOneKeyMinerServerReflection();
        try {
            if (oneKeyMinerIsHoldingMethod != null) {
                return (boolean) oneKeyMinerIsHoldingMethod.invoke(null, player);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isClientFallbackOrExternalActive() {
        if (!clientKeyActiveReflInit) {
            clientKeyActiveReflInit = true;
            try {
                Class<?> kmClass = Class.forName("com.velorise.veinfarming.client.ModKeyMappings");
                clientKeyActiveMethod = kmClass.getMethod("isKeyActive");
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.debug("ModKeyMappings client key reflection note", t);
            }
        }
        if (clientKeyActiveMethod != null) {
            try {
                return (boolean) clientKeyActiveMethod.invoke(null);
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /**
     * Central activation check used by FarmingEventHandler on both client and server.
     * Guarantees hard fallback to KEY_ACTIVATE / Left Shift if LiteMiner or FTB Ultimine
     * reflection ever fails on any MC/mod version, or if an external vein-mining mod has no bound key.
     */
    public static boolean isVeinActive(Player player, Map<UUID, Boolean> activeKeys) {
        if (player == null) {
            return false;
        }

        boolean isServer = player instanceof ServerPlayer;
        boolean liteReady = isServer
                ? LiteMinerCompat.isServerBridgeReady()
                : LiteMinerCompat.isClientBridgeReady();
        if (liteReady) {
            if (isServer) {
                if (LiteMinerCompat.isLiteMinerActive((ServerPlayer) player)) {
                    return true;
                }
            } else {
                if (LiteMinerCompat.isLiteMinerClientActive()) {
                    return true;
                }
            }
        }

        boolean ftbReady = isServer
                ? FTBUltimineCompat.isServerBridgeReady()
                : FTBUltimineCompat.isClientBridgeReady();
        if (ftbReady) {
            if (isServer) {
                if (FTBUltimineCompat.isUltimineActive((ServerPlayer) player)) {
                    return true;
                }
            } else {
                if (FTBUltimineCompat.isUltimineClientActive()) {
                    return true;
                }
            }
        }

        if (isServer && isOneKeyMinerServerActive((ServerPlayer) player)) {
            return true;
        }

        // If neither LiteMiner nor FTB Ultimine has a working bridge, use:
        // - Client: ExternalVeinKeyClient (bound external vein-mining key) -> fallback KEY_ACTIVATE / Left Shift
        // - Server: synced ACTIVE_KEYS (carries external keybind OR KEY_ACTIVATE/Left Shift) + Sneak fallback
        if (!liteReady && !ftbReady) {
            if (!isServer) {
                return isClientFallbackOrExternalActive();
            }
            if (activeKeys != null && activeKeys.getOrDefault(player.getUUID(), false)) {
                return true;
            }
            // Server-side Sneak fallback for vanilla/unsynced clients or standalone mode
            if (!isAnyExternalKeybindModLoaded()) {
                return player.isShiftKeyDown();
            }
        }

        return false;
    }
}
