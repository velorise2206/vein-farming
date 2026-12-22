package com.velorise.veinfarming;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class LiteMinerCompat {
    public static final String LITEMINER_MODID = "liteminer";

    private static Boolean modLoaded = null;
    private static boolean serverReflInit = false;
    private static boolean serverBridgeReady = false;
    private static Field instanceField;
    private static Method getPlayerStateMethod;
    private static Method getKeymappingStateMethod;
    private static Method getShapeMethod;
    private static Field walkersField;
    private static Method shapesByIndexMethod;
    private static Field configField;
    private static Field blockBreakLimitField;
    private static Method blockBreakLimitGetMethod;
    private static Field preventToolBreakingField;
    private static Method preventToolBreakingGetMethod;
    private static Field foodExhaustionEnabledField;
    private static Method foodExhaustionEnabledGetMethod;
    private static Field foodExhaustionField;
    private static Method foodExhaustionGetMethod;

    private static boolean clientReflInit = false;
    private static boolean clientBridgeReady = false;
    private static Method isVeinMiningMethod;
    private static Field clientKeyField;
    private static Field selectedBlocksField;

    public static boolean isLiteMinerLoaded() {
        if (modLoaded == null) {
            modLoaded = PlatformBridge.isModLoaded(LITEMINER_MODID);
        }
        return modLoaded;
    }

    public static boolean isServerBridgeReady() {
        if (!isLiteMinerLoaded()) {
            return false;
        }
        initServerReflection();
        return serverBridgeReady;
    }

    public static boolean isClientBridgeReady() {
        if (!isLiteMinerLoaded()) {
            return false;
        }
        initClientReflection();
        return clientBridgeReady;
    }

    private static synchronized void initServerReflection() {
        if (serverReflInit) return;
        serverReflInit = true;

        Class<?> liteminerClass = null;
        try {
            liteminerClass = Class.forName("com.iamkaf.liteminer.Liteminer");
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.warn("Vein Farming: LiteMiner detected but Liteminer class could not be loaded; falling back to default keybind/Sneak.", t);
            return;
        }

        try {
            instanceField = liteminerClass.getField("instance");
            getPlayerStateMethod = liteminerClass.getMethod("getPlayerState", ServerPlayer.class);
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.warn("Vein Farming: LiteMiner server state reflection failed; falling back to default keybind/Sneak.", t);
        }

        // Shape walkers: legacy Liteminer.WALKERS OR LiteMiner 4.10+ LiteminerShapes.byIndex(int)
        try {
            walkersField = liteminerClass.getField("WALKERS");
        } catch (Throwable ignored) {
            try {
                Class<?> shapesClass = Class.forName("com.iamkaf.liteminer.api.shape.LiteminerShapes");
                shapesByIndexMethod = shapesClass.getMethod("byIndex", int.class);
            } catch (Throwable t) {
                VeinFarmingMod.LOGGER.debug("LiteMiner shape walker reflection note", t);
            }
        }

        // Config fields (isolated so walker API changes never break config sync)
        try {
            configField = liteminerClass.getField("CONFIG");
            Object config = configField.get(null);
            if (config != null) {
                try {
                    blockBreakLimitField = config.getClass().getField("blockBreakLimit");
                    Object limitObj = blockBreakLimitField.get(config);
                    if (limitObj != null) blockBreakLimitGetMethod = limitObj.getClass().getMethod("get");
                } catch (Throwable ignored) {}

                try {
                    preventToolBreakingField = config.getClass().getField("preventToolBreaking");
                    Object ptbObj = preventToolBreakingField.get(config);
                    if (ptbObj != null) preventToolBreakingGetMethod = ptbObj.getClass().getMethod("get");
                } catch (Throwable ignored) {}

                try {
                    foodExhaustionEnabledField = config.getClass().getField("foodExhaustionEnabled");
                    Object feeObj = foodExhaustionEnabledField.get(config);
                    if (feeObj != null) foodExhaustionEnabledGetMethod = feeObj.getClass().getMethod("get");
                } catch (Throwable ignored) {}

                try {
                    foodExhaustionField = config.getClass().getField("foodExhaustion");
                    Object feObj = foodExhaustionField.get(config);
                    if (feObj != null) foodExhaustionGetMethod = feObj.getClass().getMethod("get");
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.debug("LiteMiner config reflection note", t);
        }

        serverBridgeReady = instanceField != null && getPlayerStateMethod != null;
    }

    private static synchronized void initClientReflection() {
        if (clientReflInit) return;
        clientReflInit = true;
        try {
            Class<?> clientClass = Class.forName("com.iamkaf.liteminer.LiteminerClient");
            try {
                isVeinMiningMethod = clientClass.getMethod("isVeinMining");
            } catch (Throwable ignored) {}
            try {
                clientKeyField = clientClass.getField("KEY_MAPPING");
            } catch (Throwable ignored) {}
            try {
                selectedBlocksField = clientClass.getField("selectedBlocks");
            } catch (Throwable ignored) {}
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.warn("Vein Farming: LiteMiner client reflection failed; falling back to default keybind/Sneak.", t);
        }
        clientBridgeReady = isVeinMiningMethod != null || clientKeyField != null;
    }

    public static boolean isLiteMinerActive(ServerPlayer player) {
        if (!isServerBridgeReady() || player == null) {
            return false;
        }
        try {
            Object instance = instanceField.get(null);
            if (instance != null) {
                Object state = getPlayerStateMethod.invoke(instance, player);
                if (state != null) {
                    if (getKeymappingStateMethod == null) {
                        getKeymappingStateMethod = state.getClass().getMethod("getKeymappingState");
                    }
                    return (boolean) getKeymappingStateMethod.invoke(state);
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static boolean isLiteMinerClientActive() {
        if (!isClientBridgeReady()) {
            return false;
        }
        try {
            if (isVeinMiningMethod != null && (boolean) isVeinMiningMethod.invoke(null)) {
                return true;
            }
            if (clientKeyField != null) {
                net.minecraft.client.KeyMapping keyMapping = (net.minecraft.client.KeyMapping) clientKeyField.get(null);
                return keyMapping != null && keyMapping.isDown();
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static Collection<BlockPos> getClientSelectedBlocks(Level level, Player player, BlockPos targetPos) {
        if (!isClientBridgeReady()) {
            return Collections.emptyList();
        }
        try {
            if (selectedBlocksField != null) {
                Collection<?> set = (Collection<?>) selectedBlocksField.get(null);
                if (set != null && !set.isEmpty()) {
                    List<BlockPos> list = new ArrayList<>(set.size());
                    for (Object o : set) {
                        if (o instanceof BlockPos bp) list.add(bp);
                    }
                    return list;
                }
            }
        } catch (Throwable ignored) {
        }
        return Collections.emptyList();
    }

    public static Collection<BlockPos> getSelectedBlocks(ServerPlayer player, BlockPos targetPos) {
        if (!isServerBridgeReady() || player == null || targetPos == null) {
            return Collections.emptyList();
        }
        try {
            Object instance = instanceField.get(null);
            if (instance != null) {
                Object state = getPlayerStateMethod.invoke(instance, player);
                if (state != null) {
                    if (getShapeMethod == null) {
                        getShapeMethod = state.getClass().getMethod("getShape");
                    }
                    int shapeIndex = (int) getShapeMethod.invoke(state);
                    Object walkerTarget = null;

                    if (walkersField != null) {
                        List<?> walkers = (List<?>) walkersField.get(null);
                        if (walkers != null && shapeIndex >= 0 && shapeIndex < walkers.size()) {
                            walkerTarget = walkers.get(shapeIndex);
                        }
                    } else if (shapesByIndexMethod != null) {
                        Object opt = shapesByIndexMethod.invoke(null, shapeIndex);
                        if (opt instanceof Optional<?> optional && optional.isPresent()) {
                            walkerTarget = optional.get();
                        }
                    }

                    if (walkerTarget != null) {
                        Method walkMethod = walkerTarget.getClass().getMethod("walk", Level.class, Player.class, BlockPos.class);
                        Object walked = walkMethod.invoke(walkerTarget, player.level(), player, targetPos);
                        if (walked instanceof Collection<?> col) {
                            List<BlockPos> list = new ArrayList<>(col.size());
                            for (Object o : col) {
                                if (o instanceof BlockPos bp) list.add(bp);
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

    public static int getEffectiveBlockLimit() {
        if (isLiteMinerLoaded()) {
            initServerReflection();
            try {
                if (configField != null && blockBreakLimitField != null && blockBreakLimitGetMethod != null) {
                    Object config = configField.get(null);
                    if (config != null) {
                        Object limitObj = blockBreakLimitField.get(config);
                        return (int) blockBreakLimitGetMethod.invoke(limitObj);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return FarmingConfig.MAX_BLOCKS.get();
    }

    public static boolean shouldPreventToolBreaking() {
        if (isLiteMinerLoaded()) {
            initServerReflection();
            try {
                if (configField != null && preventToolBreakingField != null && preventToolBreakingGetMethod != null) {
                    Object config = configField.get(null);
                    if (config != null) {
                        Object obj = preventToolBreakingField.get(config);
                        return (boolean) preventToolBreakingGetMethod.invoke(obj);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return FarmingConfig.PREVENT_TOOL_BREAKING.get();
    }

    public static float getFoodExhaustion() {
        if (isLiteMinerLoaded()) {
            initServerReflection();
            try {
                if (configField != null && foodExhaustionEnabledField != null && foodExhaustionEnabledGetMethod != null
                        && foodExhaustionField != null && foodExhaustionGetMethod != null) {
                    Object config = configField.get(null);
                    if (config != null) {
                        Object enabledObj = foodExhaustionEnabledField.get(config);
                        if ((boolean) foodExhaustionEnabledGetMethod.invoke(enabledObj)) {
                            Object exhaustObj = foodExhaustionField.get(config);
                            return ((Number) foodExhaustionGetMethod.invoke(exhaustObj)).floatValue();
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return FarmingConfig.EXHAUSTION_PER_BLOCK.get().floatValue();
    }

    public static String getDiagnosticSummary() {
        if (!isLiteMinerLoaded()) {
            return "not loaded";
        }
        initServerReflection();
        initClientReflection();
        String walkersAcc = walkersField != null ? "WALKERS" : (shapesByIndexMethod != null ? "LiteminerShapes" : "none");
        String cliAcc = isVeinMiningMethod != null ? "isVeinMining()" : (clientKeyField != null ? "KEY_MAPPING" : "MISSING");
        String status = (serverBridgeReady && clientBridgeReady) ? "OK" : "FALLBACK";
        return status + " (server=" + (serverBridgeReady ? "OK" : "MISSING") + ", shapes=" + walkersAcc + ", client=" + cliAcc + ")";
    }
}
