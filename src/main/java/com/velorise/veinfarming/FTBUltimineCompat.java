package com.velorise.veinfarming;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

public class FTBUltimineCompat {
    public static final String FTB_ULTIMINE_MODID = "ftbultimine";

    private static Boolean modLoaded = null;
    private static boolean serverReflInit = false;
    private static boolean serverBridgeReady = false;
    private static Method getInstanceMethod;
    private static Field instanceField;
    private static Method getPlayerDataMethod;
    private static Method isPressedMethod;
    private static Field pressedField;
    private static Method hasCachedMethod;
    private static Method cachedPositionsMethod;
    private static Method updateBlocksMethod;
    private static Method addPendingXPMethod;
    private static Method takePendingXPMethod;
    private static Method getMaxBlocksMethod;
    private static Field preventToolBreakField;
    private static Method preventToolBreakGetMethod;
    private static Method getExhaustionMethod;
    private static Method setCooldownMethod;

    private static boolean clientReflInit = false;
    private static boolean clientBridgeReady = false;
    private static Field clientKeyBindField;

    public static boolean isFTBUltimineLoaded() {
        if (modLoaded == null) {
            modLoaded = PlatformBridge.isModLoaded(FTB_ULTIMINE_MODID);
        }
        return modLoaded;
    }

    public static boolean isServerBridgeReady() {
        if (!isFTBUltimineLoaded()) {
            return false;
        }
        initServerReflection();
        return serverBridgeReady;
    }

    public static boolean isClientBridgeReady() {
        if (!isFTBUltimineLoaded()) {
            return false;
        }
        initClientReflection();
        return clientBridgeReady;
    }

    private static Object resolveUltimineInstance() throws Exception {
        if (getInstanceMethod != null) {
            return getInstanceMethod.invoke(null);
        }
        if (instanceField != null) {
            return instanceField.get(null);
        }
        return null;
    }

    private static boolean resolveIsPressed(Object data) throws Exception {
        if (isPressedMethod != null) {
            return (boolean) isPressedMethod.invoke(data);
        }
        if (pressedField != null) {
            return pressedField.getBoolean(data);
        }
        return false;
    }

    private static synchronized void initServerReflection() {
        if (serverReflInit) return;
        serverReflInit = true;

        Class<?> ftbClass = null;
        try {
            ftbClass = Class.forName("dev.ftb.mods.ftbultimine.FTBUltimine");
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.warn("Vein Farming: FTB Ultimine detected but FTBUltimine class could not be loaded; falling back to default keybind/Sneak.", t);
            return;
        }

        // 1. Instance lookup: getInstance() (1.21.1+ / 26.x) OR static field 'instance' (1.20.1 / older 1.21.1)
        try {
            getInstanceMethod = ftbClass.getMethod("getInstance");
        } catch (Throwable ignored) {
            try {
                instanceField = ftbClass.getDeclaredField("instance");
                instanceField.setAccessible(true);
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.warn("Vein Farming: Could not resolve FTB Ultimine instance accessor; falling back to default keybind/Sneak.", t);
            }
        }

        try {
            getPlayerDataMethod = ftbClass.getMethod("getOrCreatePlayerData", Player.class);
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.warn("Vein Farming: Could not resolve FTBUltimine.getOrCreatePlayerData; falling back to default keybind/Sneak.", t);
        }

        // 2. PlayerData reflection
        Class<?> playerDataClass = null;
        try {
            playerDataClass = Class.forName("dev.ftb.mods.ftbultimine.FTBUltiminePlayerData");
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.warn("Vein Farming: Could not load FTBUltiminePlayerData; falling back to default keybind/Sneak.", t);
        }

        if (playerDataClass != null) {
            try {
                isPressedMethod = playerDataClass.getMethod("isPressed");
            } catch (Throwable ignored) {
                try {
                    pressedField = playerDataClass.getDeclaredField("pressed");
                    pressedField.setAccessible(true);
                } catch (Throwable t) {
                    VeinFarmingMod.LOGGER.warn("Vein Farming: Could not resolve FTBUltiminePlayerData pressed state; falling back to default keybind/Sneak.", t);
                }
            }

            try {
                hasCachedMethod = playerDataClass.getMethod("hasCachedPositions");
                cachedPositionsMethod = playerDataClass.getMethod("cachedPositions");
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.debug("FTB Ultimine cachedPositions reflection note", t);
            }

            try {
                updateBlocksMethod = playerDataClass.getMethod("updateBlocks", ServerPlayer.class, BlockPos.class, Direction.class, boolean.class, int.class);
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.debug("FTB Ultimine updateBlocks reflection note", t);
            }

            try {
                addPendingXPMethod = playerDataClass.getMethod("addPendingXPCost", ServerPlayer.class, int.class);
                takePendingXPMethod = playerDataClass.getMethod("takePendingXP", ServerPlayer.class);
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.debug("FTB Ultimine XP cost reflection note (optional on older versions)", t);
            }
        }

        // 3. ServerConfig reflection (each optional)
        try {
            Class<?> configClass = Class.forName("dev.ftb.mods.ftbultimine.config.FTBUltimineServerConfig");
            try {
                getMaxBlocksMethod = configClass.getMethod("getMaxBlocks", ServerPlayer.class);
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.debug("FTB Ultimine getMaxBlocks reflection note", t);
            }
            try {
                getExhaustionMethod = configClass.getMethod("getExhaustionPerBlock", ServerPlayer.class);
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.debug("FTB Ultimine getExhaustionPerBlock reflection note", t);
            }
            try {
                preventToolBreakField = configClass.getField("PREVENT_TOOL_BREAK");
                Object intVal = preventToolBreakField.get(null);
                if (intVal != null) {
                    preventToolBreakGetMethod = intVal.getClass().getMethod("get");
                }
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.debug("FTB Ultimine PREVENT_TOOL_BREAK reflection note", t);
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.debug("FTB Ultimine ServerConfig reflection note", t);
        }

        // 4. CooldownTracker reflection (optional on older 1.20.1 builds)
        try {
            Class<?> trackerClass = Class.forName("dev.ftb.mods.ftbultimine.CooldownTracker");
            setCooldownMethod = trackerClass.getMethod("setLastUltimineTime", Player.class, long.class);
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.debug("FTB Ultimine CooldownTracker reflection note", t);
        }

        serverBridgeReady = (getInstanceMethod != null || instanceField != null)
                && getPlayerDataMethod != null
                && (isPressedMethod != null || pressedField != null);

        if (!serverBridgeReady) {
            VeinFarmingMod.LOGGER.warn("Vein Farming: FTB Ultimine server bridge unavailable; using default Vein Farming keybind/Sneak fallback.");
        }
    }

    private static synchronized void initClientReflection() {
        if (clientReflInit) return;
        clientReflInit = true;
        try {
            Class<?> clientClass = Class.forName("dev.ftb.mods.ftbultimine.client.FTBUltimineClient");
            // 1.21.1+ / 26.x uses 'keyBindUltimine'; 1.20.1 uses 'keyBinding'
            try {
                clientKeyBindField = clientClass.getField("keyBindUltimine");
            } catch (NoSuchFieldException ignored) {
                clientKeyBindField = clientClass.getField("keyBinding");
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.warn("Vein Farming: FTB Ultimine client keybind reflection failed; falling back to default keybind/Sneak.", t);
        }
        clientBridgeReady = clientKeyBindField != null;
    }

    /**
     * Checks if the player is currently holding the FTB Ultimine activation key.
     * Uses cached reflection for clean soft-dependency without per-frame lookup overhead.
     */
    public static boolean isUltimineActive(Player player) {
        if (!isServerBridgeReady() || player == null) {
            return false;
        }
        try {
            Object instance = resolveUltimineInstance();
            if (instance != null) {
                Object data = getPlayerDataMethod.invoke(instance, player);
                if (data != null) {
                    return resolveIsPressed(data);
                }
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.debug("FTB Ultimine reflection check failed", t);
        }
        return false;
    }

    /**
     * Checks if the client player is pressing the FTB Ultimine keybind.
     */
    public static boolean isUltimineClientActive() {
        if (!isClientBridgeReady()) {
            return false;
        }
        try {
            net.minecraft.client.KeyMapping keyMapping = (net.minecraft.client.KeyMapping) clientKeyBindField.get(null);
            if (keyMapping != null) {
                return keyMapping.isDown();
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.debug("FTB Ultimine client reflection check failed", t);
        }
        return false;
    }

    public static Collection<BlockPos> getClientSelectedBlocks(Player player, BlockPos targetPos) {
        if (!isServerBridgeReady() || player == null || targetPos == null) {
            return Collections.emptyList();
        }
        try {
            if (hasCachedMethod != null && cachedPositionsMethod != null) {
                Object instance = resolveUltimineInstance();
                if (instance != null) {
                    Object data = getPlayerDataMethod.invoke(instance, player);
                    if (data != null && (boolean) hasCachedMethod.invoke(data)) {
                        Object coll = cachedPositionsMethod.invoke(data);
                        if (coll instanceof Collection<?> collection && !collection.isEmpty()) {
                            List<BlockPos> list = new ArrayList<>(collection.size());
                            for (Object obj : collection) {
                                if (obj instanceof BlockPos bp) {
                                    list.add(bp);
                                }
                            }
                            return list;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return Collections.emptyList();
    }

    public static Collection<BlockPos> getSelectedBlocks(ServerPlayer player, BlockPos targetPos) {
        return getSelectedBlocks(player, targetPos, Direction.UP);
    }

    public static Collection<BlockPos> getSelectedBlocks(ServerPlayer player, BlockPos targetPos, Direction face) {
        if (!isServerBridgeReady() || player == null || targetPos == null) {
            return Collections.emptyList();
        }
        try {
            Object instance = resolveUltimineInstance();
            if (instance == null) {
                return Collections.emptyList();
            }
            Object data = getPlayerDataMethod.invoke(instance, player);
            if (data == null || !resolveIsPressed(data)) {
                return Collections.emptyList();
            }

            int maxBlocks = getEffectiveBlockLimit(player);

            if (hasCachedMethod != null && cachedPositionsMethod != null && (boolean) hasCachedMethod.invoke(data)) {
                Object coll = cachedPositionsMethod.invoke(data);
                if (coll instanceof Collection<?> collection && !collection.isEmpty()) {
                    boolean containsTarget = false;
                    for (Object obj : collection) {
                        if (obj instanceof BlockPos bp) {
                            if (bp.equals(targetPos) || bp.equals(targetPos.above()) || bp.equals(targetPos.below())) {
                                containsTarget = true;
                                break;
                            }
                        }
                    }
                    if (containsTarget) {
                        List<BlockPos> result = new ArrayList<>(collection.size());
                        for (Object obj : collection) {
                            if (obj instanceof BlockPos bp) {
                                result.add(bp);
                            }
                        }
                        return result;
                    }
                }
            }

            if (updateBlocksMethod != null && cachedPositionsMethod != null) {
                Direction useFace = face != null ? face : Direction.UP;
                updateBlocksMethod.invoke(data, player, targetPos, useFace, false, maxBlocks);

                Object coll = cachedPositionsMethod.invoke(data);
                if (coll instanceof Collection<?> collection && !collection.isEmpty()) {
                    List<BlockPos> result = new ArrayList<>(collection.size());
                    for (Object obj : collection) {
                        if (obj instanceof BlockPos bp) {
                            result.add(bp);
                        }
                    }
                    return result;
                }
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.debug("FTB Ultimine getSelectedBlocks reflection failed", t);
        }
        return Collections.emptyList();
    }

    public static int getEffectiveBlockLimit(ServerPlayer player) {
        if (isFTBUltimineLoaded() && player != null) {
            initServerReflection();
            try {
                if (getMaxBlocksMethod != null) {
                    return (int) getMaxBlocksMethod.invoke(null, player);
                }
            } catch (Throwable ignored) {
            }
        }
        return FarmingConfig.MAX_BLOCKS.get();
    }

    public static boolean shouldPreventToolBreaking() {
        if (isFTBUltimineLoaded()) {
            initServerReflection();
            try {
                if (preventToolBreakField != null && preventToolBreakGetMethod != null) {
                    Object intVal = preventToolBreakField.get(null);
                    if (intVal != null) {
                        int threshold = (int) preventToolBreakGetMethod.invoke(intVal);
                        return threshold > 0;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return FarmingConfig.PREVENT_TOOL_BREAKING.get();
    }

    public static float getFoodExhaustion(ServerPlayer player) {
        if (isFTBUltimineLoaded() && player != null) {
            initServerReflection();
            try {
                if (getExhaustionMethod != null) {
                    double exhaustion = (double) getExhaustionMethod.invoke(null, player);
                    return (float) exhaustion;
                }
            } catch (Throwable ignored) {
            }
        }
        return FarmingConfig.EXHAUSTION_PER_BLOCK.get().floatValue();
    }

    public static void applyPostUltimineCosts(ServerPlayer player, int count) {
        if (!isServerBridgeReady() || player == null || count <= 0) {
            return;
        }
        try {
            if (setCooldownMethod != null) {
                setCooldownMethod.invoke(null, player, System.currentTimeMillis());
            }
            if (!player.isCreative() && addPendingXPMethod != null && takePendingXPMethod != null) {
                Object instance = resolveUltimineInstance();
                if (instance != null) {
                    Object data = getPlayerDataMethod.invoke(instance, player);
                    if (data != null) {
                        int extraBlocks = Math.max(0, count - 1);
                        addPendingXPMethod.invoke(data, player, extraBlocks);
                        takePendingXPMethod.invoke(data, player);
                    }
                }
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.debug("Failed to apply post FTB Ultimine costs", t);
        }
    }

    public static String getDiagnosticSummary() {
        if (!isFTBUltimineLoaded()) {
            return "not loaded";
        }
        initServerReflection();
        initClientReflection();
        String srvAcc = getInstanceMethod != null ? "getInstance()" : (instanceField != null ? "instance" : "MISSING");
        String cliAcc = clientKeyBindField != null ? clientKeyBindField.getName() : "MISSING";
        String status = (serverBridgeReady && clientBridgeReady) ? "OK" : "FALLBACK";
        return status + " (server=" + srvAcc + ", client=" + cliAcc + ")";
    }
}
