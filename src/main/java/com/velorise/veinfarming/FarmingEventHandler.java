//? if fabric && >=26.3 {
package com.velorise.veinfarming;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public class FarmingEventHandler {

    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, Flan, OPAC, etc.)
     * by invoking PlayerBlockBreakEvents.BEFORE with re-entrancy guard enabled.
     */
    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
        if (player == null || level == null || pos == null) {
            return false;
        }
        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
            return false;
        }
        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
            return true;
        }
        boolean prev = IS_HANDLING_BREAK.get();
        IS_HANDLING_BREAK.set(true);
        try {
            return net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.invoker()
                    .beforeBlockBreak(level, serverPlayer, pos, level.getBlockState(pos), level.getBlockEntity(pos));
        } finally {
            IS_HANDLING_BREAK.set(prev);
        }
    }


    public static boolean onBlockBreak(Level level, Player player, BlockPos pos, BlockState state, BlockEntity blockEntity) {
        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
            return true;
        }

        if (IS_HANDLING_BREAK.get()) {
            return true;
        }

        if (!(player instanceof ServerPlayer serverPlayer)) {
            return true;
        }

        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
        if (!FarmingManager.isHarvestablePlant(state)) {
            return true;
        }

        if (!isVeinActive(serverPlayer)) {
            return true;
        }

        try {
            IS_HANDLING_BREAK.set(true);
            InteractionHand hand = InteractionHand.MAIN_HAND;
            ItemStack heldItem = serverPlayer.getItemInHand(hand);
            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, pos, state);
            if (handled) {
                return false; // Cancels normal vanilla block break event
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
        } finally {
            IS_HANDLING_BREAK.set(false);
        }
        return true;
    }

    public static InteractionResult onRightClickBlock(Player player, Level level, InteractionHand hand, BlockHitResult hitResult) {
        if (IS_HANDLING_RIGHT_CLICK.get()) {
            return InteractionResult.PASS;
        }

        ItemStack heldItem = player.getItemInHand(hand);
        BlockPos clickedPos = hitResult.getBlockPos();
        Direction clickedFace = hitResult.getDirection();
        if (clickedFace == Direction.DOWN) {
            return InteractionResult.PASS;
        }

        BlockState clickedState = level.getBlockState(clickedPos);

        // Bedrock-style single-click flower bone meal (works even without vein key active)
        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
            if (level.isClientSide()) {
                player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
                return InteractionResult.SUCCESS;
            }
            if (player instanceof ServerPlayer serverPlayer) {
                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
                if (sprouted) {
                    if (!serverPlayer.isCreative()) {
                        heldItem.shrink(1);
                    }
                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
                    serverPlayer.swing(hand, serverPlayer.getItemInHand(hand).getInteractAnimation(), true);
                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
                    return InteractionResult.SUCCESS;
                }
            }
        }

        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
        if (!isVeinActive(player)) {
            return InteractionResult.PASS;
        }

        // On client side: cancel event if it's an active farming target to prevent ghost prediction
        if (level.isClientSide()) {
            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
                player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }

        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }

        // Fast-click debounce check (server-side):
        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
        long currentTick = level.getGameTime();
        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
        if (lastTick != null && currentTick - lastTick < 2) {
            return InteractionResult.PASS;
        }

        try {
            IS_HANDLING_RIGHT_CLICK.set(true);

            // 0. Batch Composter (1-Click mass composting)
            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
                if (handled) {
                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
                    return InteractionResult.SUCCESS;
                }
            }

            // 1. Mass Harvesting (AOE Harvest & Replant)
            if (!heldItem.is(Items.BONE_MEAL)) {
                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));

                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);

                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
                    if (handled) {
                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
                        return InteractionResult.SUCCESS;
                    }
                }
            }

            // If hand is empty and harvest didn't trigger, nothing more to do
            if (heldItem.isEmpty()) {
                return InteractionResult.PASS;
            }

            // 1. Hoe Interaction (Mass Tilling)
            if (isHoe(heldItem)) {
                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
                if (handled) {
                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
                    return InteractionResult.SUCCESS;
                }
                return InteractionResult.PASS;
            }

            // 2. Planting Interaction (Mass Planting)
            if (FarmingManager.isPlantableSeed(heldItem)) {
                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
                if (handled) {
                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
                    return InteractionResult.SUCCESS;
                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
                    // If smart sapling planting could not find enough space to plant a group/grove,
                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
                    return InteractionResult.FAIL;
                }
                return InteractionResult.PASS;
            }

            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
            if (heldItem.is(Items.BONE_MEAL)) {
                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
                        || FarmingManager.isBonemealCrop(clickedState)
                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
                        || FarmingManager.isSmallFlower(clickedState);
                if (!isFarmTarget) {
                    return InteractionResult.PASS; // Do NOT trigger mass bone meal on wild grass blocks!
                }

                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
                if (handled) {
                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
                    return InteractionResult.SUCCESS;
                }

                // If bone meal could not fertilize anything (all mature), harvest them
                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
                boolean isFarmland = FarmingManager.isFarmland(clickedState);
                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
                if (isDirectCrop || isFarmland || isAboveCrop) {
                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
                    if (harvestHandled) {
                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
                        return InteractionResult.SUCCESS;
                    }
                }
                return InteractionResult.PASS;
            }
        } catch (Throwable t) {
            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
        } finally {
            IS_HANDLING_RIGHT_CLICK.set(false);
        }
        return InteractionResult.PASS;
    }

    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
        BlockPos targetHoePos = clickedPos;
        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
            targetHoePos = targetHoePos.below();
        }
        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
            return true;
        }
        if (heldItem.is(Items.BONE_MEAL)) {
            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
                    || FarmingManager.isBonemealCrop(clickedState)
                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
                    || FarmingManager.isSmallFlower(clickedState);
        }
        if (FarmingManager.isPlantableSeed(heldItem)) {
            if (PlantClassifier.isCocoaBean(heldItem)) {
                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
                    return true;
                }
            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
                return true;
            }
        }
        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
            return true;
        }
        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
        return isDirectCrop || isSoilUnderCrop;
    }

    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();

    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
        if (active) {
            ACTIVE_KEYS.put(uuid, true);
        } else {
            ACTIVE_KEYS.remove(uuid);
        }
    }

    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
        SMART_PLANT_ENABLED.put(uuid, enabled);
    }

    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
    }

    public static void onPlayerLoggedOut(java.util.UUID uuid) {
        ACTIVE_KEYS.remove(uuid);
        SMART_PLANT_ENABLED.remove(uuid);
        LAST_RIGHT_CLICK_TICK.remove(uuid);
    }

    public static boolean isHoe(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.is(ItemTags.HOES)
                || stack.is(TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/hoes")));
    }

    public static boolean isVeinActive(Player player) {
        if (player == null) {
            return false;
        }
        if (LiteMinerCompat.isLiteMinerLoaded()) {
            if (player instanceof ServerPlayer sp) {
                if (LiteMinerCompat.isLiteMinerActive(sp)) {
                    return true;
                }
            } else {
                if (LiteMinerCompat.isLiteMinerClientActive()) {
                    return true;
                }
            }
        }
        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
            if (player instanceof ServerPlayer sp) {
                if (FTBUltimineCompat.isUltimineActive(sp)) {
                    return true;
                }
            } else {
                if (FTBUltimineCompat.isUltimineClientActive()) {
                    return true;
                }
            }
        }
        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
                return true;
            }
            return player.isShiftKeyDown();
        }
        return false;
    }
}
//?} elif fabric {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.core.registries.Registries;
//import net.minecraft.resources.Identifier;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraft.sounds.SoundEvents;
//import net.minecraft.sounds.SoundSource;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.tags.TagKey;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.InteractionResult;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.entity.BlockEntity;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.world.phys.BlockHitResult;
//
//public class FarmingEventHandler {
//
//    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
//    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
//    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();
//
//    /**
//     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, Flan, OPAC, etc.)
//     * by invoking PlayerBlockBreakEvents.BEFORE with re-entrancy guard enabled.
//     */
//    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
//        if (player == null || level == null || pos == null) {
//            return false;
//        }
//        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
//            return false;
//        }
//        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//        boolean prev = IS_HANDLING_BREAK.get();
//        IS_HANDLING_BREAK.set(true);
//        try {
//            return net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.invoker()
//                    .beforeBlockBreak(level, serverPlayer, pos, level.getBlockState(pos), level.getBlockEntity(pos));
//        } finally {
//            IS_HANDLING_BREAK.set(prev);
//        }
//    }
//
//
//    public static boolean onBlockBreak(Level level, Player player, BlockPos pos, BlockState state, BlockEntity blockEntity) {
//        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
//            return true;
//        }
//
//        if (IS_HANDLING_BREAK.get()) {
//            return true;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//
//        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
//        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
//        if (!FarmingManager.isHarvestablePlant(state)) {
//            return true;
//        }
//
//        if (!isVeinActive(serverPlayer)) {
//            return true;
//        }
//
//        try {
//            IS_HANDLING_BREAK.set(true);
//            InteractionHand hand = InteractionHand.MAIN_HAND;
//            ItemStack heldItem = serverPlayer.getItemInHand(hand);
//            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, pos, state);
//            if (handled) {
//                return false; // Cancels normal vanilla block break event
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
//        } finally {
//            IS_HANDLING_BREAK.set(false);
//        }
//        return true;
//    }
//
//    public static InteractionResult onRightClickBlock(Player player, Level level, InteractionHand hand, BlockHitResult hitResult) {
//        if (IS_HANDLING_RIGHT_CLICK.get()) {
//            return InteractionResult.PASS;
//        }
//
//        ItemStack heldItem = player.getItemInHand(hand);
//        BlockPos clickedPos = hitResult.getBlockPos();
//        Direction clickedFace = hitResult.getDirection();
//        if (clickedFace == Direction.DOWN) {
//            return InteractionResult.PASS;
//        }
//
//        BlockState clickedState = level.getBlockState(clickedPos);
//
//        // Bedrock-style single-click flower bone meal (works even without vein key active)
//        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
//            if (level.isClientSide()) {
//                player.swing(hand);
//                return InteractionResult.SUCCESS;
//            }
//            if (player instanceof ServerPlayer serverPlayer) {
//                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
//                if (sprouted) {
//                    if (!serverPlayer.isCreative()) {
//                        heldItem.shrink(1);
//                    }
//                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
//                    serverPlayer.swing(hand, true);
//                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
//                    return InteractionResult.SUCCESS;
//                }
//            }
//        }
//
//        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
//        if (!isVeinActive(player)) {
//            return InteractionResult.PASS;
//        }
//
//        // On client side: cancel event if it's an active farming target to prevent ghost prediction
//        if (level.isClientSide()) {
//            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
//                player.swing(hand);
//                return InteractionResult.SUCCESS;
//            }
//            return InteractionResult.PASS;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return InteractionResult.PASS;
//        }
//
//        // Fast-click debounce check (server-side):
//        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
//        long currentTick = level.getGameTime();
//        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
//        if (lastTick != null && currentTick - lastTick < 2) {
//            return InteractionResult.PASS;
//        }
//
//        try {
//            IS_HANDLING_RIGHT_CLICK.set(true);
//
//            // 0. Batch Composter (1-Click mass composting)
//            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    return InteractionResult.SUCCESS;
//                }
//            }
//
//            // 1. Mass Harvesting (AOE Harvest & Replant)
//            if (!heldItem.is(Items.BONE_MEAL)) {
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//
//                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
//                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
//                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);
//
//                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (handled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        return InteractionResult.SUCCESS;
//                    }
//                }
//            }
//
//            // If hand is empty and harvest didn't trigger, nothing more to do
//            if (heldItem.isEmpty()) {
//                return InteractionResult.PASS;
//            }
//
//            // 1. Hoe Interaction (Mass Tilling)
//            if (isHoe(heldItem)) {
//                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    return InteractionResult.SUCCESS;
//                }
//                return InteractionResult.PASS;
//            }
//
//            // 2. Planting Interaction (Mass Planting)
//            if (FarmingManager.isPlantableSeed(heldItem)) {
//                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    return InteractionResult.SUCCESS;
//                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
//                    // If smart sapling planting could not find enough space to plant a group/grove,
//                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
//                    return InteractionResult.FAIL;
//                }
//                return InteractionResult.PASS;
//            }
//
//            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
//            if (heldItem.is(Items.BONE_MEAL)) {
//                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                        || FarmingManager.isBonemealCrop(clickedState)
//                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isSmallFlower(clickedState);
//                if (!isFarmTarget) {
//                    return InteractionResult.PASS; // Do NOT trigger mass bone meal on wild grass blocks!
//                }
//
//                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    return InteractionResult.SUCCESS;
//                }
//
//                // If bone meal could not fertilize anything (all mature), harvest them
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
//                boolean isFarmland = FarmingManager.isFarmland(clickedState);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
//                if (isDirectCrop || isFarmland || isAboveCrop) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (harvestHandled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        return InteractionResult.SUCCESS;
//                    }
//                }
//                return InteractionResult.PASS;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
//        } finally {
//            IS_HANDLING_RIGHT_CLICK.set(false);
//        }
//        return InteractionResult.PASS;
//    }
//
//    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
//        BlockPos targetHoePos = clickedPos;
//        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
//            targetHoePos = targetHoePos.below();
//        }
//        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
//            return true;
//        }
//        if (heldItem.is(Items.BONE_MEAL)) {
//            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                    || FarmingManager.isBonemealCrop(clickedState)
//                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                    || FarmingManager.isSmallFlower(clickedState);
//        }
//        if (FarmingManager.isPlantableSeed(heldItem)) {
//            if (PlantClassifier.isCocoaBean(heldItem)) {
//                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
//                    return true;
//                }
//            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
//                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
//                return true;
//            }
//        }
//        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//            return true;
//        }
//        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
//        return isDirectCrop || isSoilUnderCrop;
//    }
//
//    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
//    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();
//
//    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
//        if (active) {
//            ACTIVE_KEYS.put(uuid, true);
//        } else {
//            ACTIVE_KEYS.remove(uuid);
//        }
//    }
//
//    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
//        SMART_PLANT_ENABLED.put(uuid, enabled);
//    }
//
//    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
//        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
//    }
//
//    public static void onPlayerLoggedOut(java.util.UUID uuid) {
//        ACTIVE_KEYS.remove(uuid);
//        SMART_PLANT_ENABLED.remove(uuid);
//        LAST_RIGHT_CLICK_TICK.remove(uuid);
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        if (stack.isEmpty()) {
//            return false;
//        }
//        return stack.getItem() instanceof HoeItem
//                || stack.is(ItemTags.HOES)
//                || stack.is(TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/hoes")));
//    }
//
//    public static boolean isVeinActive(Player player) {
//        if (player == null) {
//            return false;
//        }
//        if (LiteMinerCompat.isLiteMinerLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (LiteMinerCompat.isLiteMinerActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (LiteMinerCompat.isLiteMinerClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (FTBUltimineCompat.isUltimineActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (FTBUltimineCompat.isUltimineClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
//                return true;
//            }
//            return player.isShiftKeyDown();
//        }
//        return false;
//    }
//}
//?} elif neoforge && >=26.3 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraft.sounds.SoundEvents;
//import net.minecraft.sounds.SoundSource;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.InteractionResult;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.LivingEntity;
//import net.minecraft.world.phys.AABB;
//import net.minecraft.util.Mth;
//import net.neoforged.bus.api.EventPriority;
//import net.neoforged.bus.api.SubscribeEvent;
//import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
//import net.neoforged.neoforge.event.level.BlockEvent;
//import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
//import net.neoforged.neoforge.event.tick.EntityTickEvent;
//
//public class FarmingEventHandler {
//
//    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
//    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
//    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();
//
//    /**
//     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, OPAC, etc.)
//     * by firing BlockEvent.BreakEvent with re-entrancy guard enabled.
//     */
//    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
//        if (player == null || level == null || pos == null) {
//            return false;
//        }
//        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
//            return false;
//        }
//        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//        boolean prev = IS_HANDLING_BREAK.get();
//        IS_HANDLING_BREAK.set(true);
//        try {
//            BreakBlockEvent checkEvent = new BreakBlockEvent(level, pos, level.getBlockState(pos), serverPlayer);
//            return !net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(checkEvent).isCanceled();
//        } finally {
//            IS_HANDLING_BREAK.set(prev);
//        }
//    }
//
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
//        if (FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            event.setCanceled(true);
//        }
//    }
//
//    /**
//     * Universal Farmland Anti-Trample Fall Cushion:
//     * Many modded farmlands (such as Regions Unexplored's Peat/Silt Farmland) override fallOn()
//     * and bypass NeoForge's FarmlandTrampleEvent by calling turnToDirt() directly.
//     * When an entity falls onto ANY farmland (vanilla or modded), this listener resets the fall
//     * distance right before impact, eliminating trample damage across all modded farmlands.
//     */
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onEntityTick(EntityTickEvent.Pre event) {
//        if (!FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            return;
//        }
//
//        Entity entity = event.getEntity();
//        if (entity.level().isClientSide()) {
//            return;
//        }
//
//        if (entity instanceof LivingEntity living && living.fallDistance > 0.0F && living.getDeltaMovement().y < -0.05) {
//            Level level = living.level();
//            double checkDepth = Math.max(0.6, -living.getDeltaMovement().y + 0.2);
//            AABB box = living.getBoundingBox().expandTowards(0, -checkDepth, 0);
//            int minX = Mth.floor(box.minX);
//            int maxX = Mth.floor(box.maxX);
//            int minY = Mth.floor(box.minY);
//            int maxY = Mth.floor(box.maxY);
//            int minZ = Mth.floor(box.minZ);
//            int maxZ = Mth.floor(box.maxZ);
//
//            boolean landsOnFarmland = false;
//            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
//            for (int y = minY; y <= maxY && !landsOnFarmland; y++) {
//                for (int x = minX; x <= maxX && !landsOnFarmland; x++) {
//                    for (int z = minZ; z <= maxZ; z++) {
//                        BlockState state = level.getBlockState(mutablePos.set(x, y, z));
//                        if (PlantClassifier.isFarmland(state)) {
//                            landsOnFarmland = true;
//                            break;
//                        }
//                    }
//                }
//            }
//
//            if (landsOnFarmland) {
//                living.resetFallDistance();
//            }
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onBlockBreak(BreakBlockEvent event) {
//        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
//            return;
//        }
//
//        if (IS_HANDLING_BREAK.get()) {
//            return;
//        }
//
//        if (!(event.getPlayer() instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        BlockPos clickedPos = event.getPos();
//        BlockState clickedState = event.getState();
//
//        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
//        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
//        if (!FarmingManager.isHarvestablePlant(clickedState)) {
//            return;
//        }
//
//        if (!isVeinActive(serverPlayer)) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_BREAK.set(true);
//            InteractionHand hand = InteractionHand.MAIN_HAND;
//            ItemStack heldItem = serverPlayer.getItemInHand(hand);
//            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, clickedPos, clickedState);
//            if (handled) {
//                event.setCanceled(true);
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
//        } finally {
//            IS_HANDLING_BREAK.set(false);
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
//        if (IS_HANDLING_RIGHT_CLICK.get()) {
//            return;
//        }
//
//        Level level = event.getLevel();
//        Player player = event.getEntity();
//        InteractionHand hand = event.getHand();
//        ItemStack heldItem = player.getItemInHand(hand);
//
//        BlockPos clickedPos = event.getPos();
//        Direction clickedFace = event.getFace();
//        if (clickedFace == Direction.DOWN) {
//            return;
//        }
//
//        BlockState clickedState = level.getBlockState(clickedPos);
//
//        // Bedrock-style single-click flower bone meal (works even without vein key active)
//        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
//            if (level.isClientSide()) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
//                return;
//            }
//            if (player instanceof ServerPlayer serverPlayer) {
//                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
//                if (sprouted) {
//                    if (!serverPlayer.isCreative()) {
//                        heldItem.shrink(1);
//                    }
//                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
//                    serverPlayer.swing(hand, serverPlayer.getItemInHand(hand).getInteractAnimation(), true);
//                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//        }
//
//        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
//        if (!isVeinActive(player)) {
//            return;
//        }
//
//        // On client side: cancel event if it's an active farming target to prevent ghost prediction
//        if (level.isClientSide()) {
//            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
//            }
//            return;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        // Fast-click debounce check (server-side):
//        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
//        long currentTick = level.getGameTime();
//        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
//        if (lastTick != null && currentTick - lastTick < 2) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_RIGHT_CLICK.set(true);
//
//            // 0. Batch Composter (1-Click mass composting)
//            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//
//            // 1. Mass Harvesting (AOE Harvest & Replant)
//            if (!heldItem.is(Items.BONE_MEAL)) {
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//
//                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
//                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
//                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);
//
//                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (handled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                        return;
//                    }
//                }
//            }
//
//            // If hand is empty and harvest didn't trigger, nothing more to do
//            if (heldItem.isEmpty()) {
//                return;
//            }
//
//            // 1. Hoe Interaction (Mass Tilling)
//            if (isHoe(heldItem)) {
//                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 2. Planting Interaction (Mass Planting)
//            if (FarmingManager.isPlantableSeed(heldItem)) {
//                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
//                    // If smart sapling planting could not find enough space to plant a group/grove,
//                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
//                    event.setCancellationResult(InteractionResult.FAIL);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
//            if (heldItem.is(Items.BONE_MEAL)) {
//                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                        || FarmingManager.isBonemealCrop(clickedState)
//                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isSmallFlower(clickedState);
//                if (!isFarmTarget) {
//                    return; // Do NOT trigger mass bone meal on wild grass blocks!
//                }
//
//                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//
//                // If bone meal could not fertilize anything (all mature), harvest them
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
//                boolean isFarmland = FarmingManager.isFarmland(clickedState);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
//                if (isDirectCrop || isFarmland || isAboveCrop) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (harvestHandled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                    }
//                }
//                return;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
//        } finally {
//            IS_HANDLING_RIGHT_CLICK.set(false);
//        }
//    }
//
//    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
//        BlockPos targetHoePos = clickedPos;
//        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
//            targetHoePos = targetHoePos.below();
//        }
//        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
//            return true;
//        }
//        if (heldItem.is(Items.BONE_MEAL)) {
//            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                    || FarmingManager.isBonemealCrop(clickedState)
//                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                    || FarmingManager.isSmallFlower(clickedState);
//        }
//        if (FarmingManager.isPlantableSeed(heldItem)) {
//            if (PlantClassifier.isCocoaBean(heldItem)) {
//                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
//                    return true;
//                }
//            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
//                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
//                return true;
//            }
//        }
//        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//            return true;
//        }
//        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
//        return isDirectCrop || isSoilUnderCrop;
//    }
//
//    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
//    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();
//
//    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
//        if (active) {
//            ACTIVE_KEYS.put(uuid, true);
//        } else {
//            ACTIVE_KEYS.remove(uuid);
//        }
//    }
//
//    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
//        SMART_PLANT_ENABLED.put(uuid, enabled);
//    }
//
//    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
//        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
//    }
//
//    @SubscribeEvent
//    public void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
//        ACTIVE_KEYS.remove(event.getEntity().getUUID());
//        SMART_PLANT_ENABLED.remove(event.getEntity().getUUID());
//        LAST_RIGHT_CLICK_TICK.remove(event.getEntity().getUUID());
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        if (stack.isEmpty()) {
//            return false;
//        }
//        return PlatformBridge.isHoe(stack);
//    }
//
//    public static boolean isVeinActive(Player player) {
//        if (player == null) {
//            return false;
//        }
//        if (LiteMinerCompat.isLiteMinerLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (LiteMinerCompat.isLiteMinerActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (LiteMinerCompat.isLiteMinerClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (FTBUltimineCompat.isUltimineActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (FTBUltimineCompat.isUltimineClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
//                return true;
//            }
//            return player.isShiftKeyDown();
//        }
//        return false;
//    }
//}
//?} elif neoforge && >=26.1 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraft.sounds.SoundEvents;
//import net.minecraft.sounds.SoundSource;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.InteractionResult;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.LivingEntity;
//import net.minecraft.world.phys.AABB;
//import net.minecraft.util.Mth;
//import net.neoforged.bus.api.EventPriority;
//import net.neoforged.bus.api.SubscribeEvent;
//import net.neoforged.neoforge.common.ItemAbilities;
//import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
//import net.neoforged.neoforge.event.level.BlockEvent;
//import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
//import net.neoforged.neoforge.event.tick.EntityTickEvent;
//
//public class FarmingEventHandler {
//
//    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
//    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
//    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();
//
//    /**
//     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, OPAC, etc.)
//     * by firing BlockEvent.BreakEvent with re-entrancy guard enabled.
//     */
//    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
//        if (player == null || level == null || pos == null) {
//            return false;
//        }
//        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
//            return false;
//        }
//        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//        boolean prev = IS_HANDLING_BREAK.get();
//        IS_HANDLING_BREAK.set(true);
//        try {
//            BreakBlockEvent checkEvent = new BreakBlockEvent(level, pos, level.getBlockState(pos), serverPlayer);
//            return !net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(checkEvent).isCanceled();
//        } finally {
//            IS_HANDLING_BREAK.set(prev);
//        }
//    }
//
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
//        if (FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            event.setCanceled(true);
//        }
//    }
//
//    /**
//     * Universal Farmland Anti-Trample Fall Cushion:
//     * Many modded farmlands (such as Regions Unexplored's Peat/Silt Farmland) override fallOn()
//     * and bypass NeoForge's FarmlandTrampleEvent by calling turnToDirt() directly.
//     * When an entity falls onto ANY farmland (vanilla or modded), this listener resets the fall
//     * distance right before impact, eliminating trample damage across all modded farmlands.
//     */
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onEntityTick(EntityTickEvent.Pre event) {
//        if (!FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            return;
//        }
//
//        Entity entity = event.getEntity();
//        if (entity.level().isClientSide()) {
//            return;
//        }
//
//        if (entity instanceof LivingEntity living && living.fallDistance > 0.0F && living.getDeltaMovement().y < -0.05) {
//            Level level = living.level();
//            double checkDepth = Math.max(0.6, -living.getDeltaMovement().y + 0.2);
//            AABB box = living.getBoundingBox().expandTowards(0, -checkDepth, 0);
//            int minX = Mth.floor(box.minX);
//            int maxX = Mth.floor(box.maxX);
//            int minY = Mth.floor(box.minY);
//            int maxY = Mth.floor(box.maxY);
//            int minZ = Mth.floor(box.minZ);
//            int maxZ = Mth.floor(box.maxZ);
//
//            boolean landsOnFarmland = false;
//            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
//            for (int y = minY; y <= maxY && !landsOnFarmland; y++) {
//                for (int x = minX; x <= maxX && !landsOnFarmland; x++) {
//                    for (int z = minZ; z <= maxZ; z++) {
//                        BlockState state = level.getBlockState(mutablePos.set(x, y, z));
//                        if (PlantClassifier.isFarmland(state)) {
//                            landsOnFarmland = true;
//                            break;
//                        }
//                    }
//                }
//            }
//
//            if (landsOnFarmland) {
//                living.resetFallDistance();
//            }
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onBlockBreak(BreakBlockEvent event) {
//        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
//            return;
//        }
//
//        if (IS_HANDLING_BREAK.get()) {
//            return;
//        }
//
//        if (!(event.getPlayer() instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        BlockPos clickedPos = event.getPos();
//        BlockState clickedState = event.getState();
//
//        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
//        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
//        if (!FarmingManager.isHarvestablePlant(clickedState)) {
//            return;
//        }
//
//        if (!isVeinActive(serverPlayer)) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_BREAK.set(true);
//            InteractionHand hand = InteractionHand.MAIN_HAND;
//            ItemStack heldItem = serverPlayer.getItemInHand(hand);
//            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, clickedPos, clickedState);
//            if (handled) {
//                event.setCanceled(true);
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
//        } finally {
//            IS_HANDLING_BREAK.set(false);
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
//        if (IS_HANDLING_RIGHT_CLICK.get()) {
//            return;
//        }
//
//        Level level = event.getLevel();
//        Player player = event.getEntity();
//        InteractionHand hand = event.getHand();
//        ItemStack heldItem = player.getItemInHand(hand);
//
//        BlockPos clickedPos = event.getPos();
//        Direction clickedFace = event.getFace();
//        if (clickedFace == Direction.DOWN) {
//            return;
//        }
//
//        BlockState clickedState = level.getBlockState(clickedPos);
//
//        // Bedrock-style single-click flower bone meal (works even without vein key active)
//        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
//            if (level.isClientSide()) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand);
//                return;
//            }
//            if (player instanceof ServerPlayer serverPlayer) {
//                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
//                if (sprouted) {
//                    if (!serverPlayer.isCreative()) {
//                        heldItem.shrink(1);
//                    }
//                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
//                    serverPlayer.swing(hand, true);
//                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//        }
//
//        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
//        if (!isVeinActive(player)) {
//            return;
//        }
//
//        // On client side: cancel event if it's an active farming target to prevent ghost prediction
//        if (level.isClientSide()) {
//            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand);
//            }
//            return;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        // Fast-click debounce check (server-side):
//        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
//        long currentTick = level.getGameTime();
//        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
//        if (lastTick != null && currentTick - lastTick < 2) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_RIGHT_CLICK.set(true);
//
//            // 0. Batch Composter (1-Click mass composting)
//            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//
//            // 1. Mass Harvesting (AOE Harvest & Replant)
//            if (!heldItem.is(Items.BONE_MEAL)) {
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//
//                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
//                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
//                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);
//
//                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (handled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                        return;
//                    }
//                }
//            }
//
//            // If hand is empty and harvest didn't trigger, nothing more to do
//            if (heldItem.isEmpty()) {
//                return;
//            }
//
//            // 1. Hoe Interaction (Mass Tilling)
//            if (isHoe(heldItem)) {
//                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 2. Planting Interaction (Mass Planting)
//            if (FarmingManager.isPlantableSeed(heldItem)) {
//                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
//                    // If smart sapling planting could not find enough space to plant a group/grove,
//                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
//                    event.setCancellationResult(InteractionResult.FAIL);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
//            if (heldItem.is(Items.BONE_MEAL)) {
//                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                        || FarmingManager.isBonemealCrop(clickedState)
//                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isSmallFlower(clickedState);
//                if (!isFarmTarget) {
//                    return; // Do NOT trigger mass bone meal on wild grass blocks!
//                }
//
//                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//
//                // If bone meal could not fertilize anything (all mature), harvest them
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
//                boolean isFarmland = FarmingManager.isFarmland(clickedState);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
//                if (isDirectCrop || isFarmland || isAboveCrop) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (harvestHandled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                    }
//                }
//                return;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
//        } finally {
//            IS_HANDLING_RIGHT_CLICK.set(false);
//        }
//    }
//
//    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
//        BlockPos targetHoePos = clickedPos;
//        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
//            targetHoePos = targetHoePos.below();
//        }
//        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
//            return true;
//        }
//        if (heldItem.is(Items.BONE_MEAL)) {
//            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                    || FarmingManager.isBonemealCrop(clickedState)
//                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                    || FarmingManager.isSmallFlower(clickedState);
//        }
//        if (FarmingManager.isPlantableSeed(heldItem)) {
//            if (PlantClassifier.isCocoaBean(heldItem)) {
//                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
//                    return true;
//                }
//            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
//                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
//                return true;
//            }
//        }
//        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//            return true;
//        }
//        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
//        return isDirectCrop || isSoilUnderCrop;
//    }
//
//    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
//    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();
//
//    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
//        if (active) {
//            ACTIVE_KEYS.put(uuid, true);
//        } else {
//            ACTIVE_KEYS.remove(uuid);
//        }
//    }
//
//    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
//        SMART_PLANT_ENABLED.put(uuid, enabled);
//    }
//
//    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
//        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
//    }
//
//    @SubscribeEvent
//    public void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
//        ACTIVE_KEYS.remove(event.getEntity().getUUID());
//        SMART_PLANT_ENABLED.remove(event.getEntity().getUUID());
//        LAST_RIGHT_CLICK_TICK.remove(event.getEntity().getUUID());
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        if (stack.isEmpty()) {
//            return false;
//        }
//        return stack.canPerformAction(ItemAbilities.HOE_TILL)
//                || stack.getItem() instanceof HoeItem
//                || stack.is(ItemTags.HOES);
//    }
//
//    public static boolean isVeinActive(Player player) {
//        if (player == null) {
//            return false;
//        }
//        if (LiteMinerCompat.isLiteMinerLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (LiteMinerCompat.isLiteMinerActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (LiteMinerCompat.isLiteMinerClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (FTBUltimineCompat.isUltimineActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (FTBUltimineCompat.isUltimineClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
//                return true;
//            }
//            return player.isShiftKeyDown();
//        }
//        return false;
//    }
//}
//?} elif neoforge {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraft.sounds.SoundEvents;
//import net.minecraft.sounds.SoundSource;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.InteractionResult;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.LivingEntity;
//import net.minecraft.world.phys.AABB;
//import net.minecraft.util.Mth;
//import net.neoforged.bus.api.EventPriority;
//import net.neoforged.bus.api.SubscribeEvent;
//import net.neoforged.neoforge.common.ItemAbilities;
//import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
//import net.neoforged.neoforge.event.level.BlockEvent;
//import net.neoforged.neoforge.event.tick.EntityTickEvent;
//
//public class FarmingEventHandler {
//
//    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
//    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
//    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();
//
//    /**
//     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, OPAC, etc.)
//     * by firing BlockEvent.BreakEvent with re-entrancy guard enabled.
//     */
//    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
//        if (player == null || level == null || pos == null) {
//            return false;
//        }
//        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
//            return false;
//        }
//        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//        boolean prev = IS_HANDLING_BREAK.get();
//        IS_HANDLING_BREAK.set(true);
//        try {
//            BlockEvent.BreakEvent checkEvent = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), serverPlayer);
//            return !net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(checkEvent).isCanceled();
//        } finally {
//            IS_HANDLING_BREAK.set(prev);
//        }
//    }
//
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
//        if (FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            event.setCanceled(true);
//        }
//    }
//
//    /**
//     * Universal Farmland Anti-Trample Fall Cushion:
//     * Many modded farmlands (such as Regions Unexplored's Peat/Silt Farmland) override fallOn()
//     * and bypass NeoForge's FarmlandTrampleEvent by calling turnToDirt() directly.
//     * When an entity falls onto ANY farmland (vanilla or modded), this listener resets the fall
//     * distance right before impact, eliminating trample damage across all modded farmlands.
//     */
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onEntityTick(EntityTickEvent.Pre event) {
//        if (!FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            return;
//        }
//
//        Entity entity = event.getEntity();
//        if (entity.level().isClientSide()) {
//            return;
//        }
//
//        if (entity instanceof LivingEntity living && living.fallDistance > 0.0F && living.getDeltaMovement().y < -0.05) {
//            Level level = living.level();
//            double checkDepth = Math.max(0.6, -living.getDeltaMovement().y + 0.2);
//            AABB box = living.getBoundingBox().expandTowards(0, -checkDepth, 0);
//            int minX = Mth.floor(box.minX);
//            int maxX = Mth.floor(box.maxX);
//            int minY = Mth.floor(box.minY);
//            int maxY = Mth.floor(box.maxY);
//            int minZ = Mth.floor(box.minZ);
//            int maxZ = Mth.floor(box.maxZ);
//
//            boolean landsOnFarmland = false;
//            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
//            for (int y = minY; y <= maxY && !landsOnFarmland; y++) {
//                for (int x = minX; x <= maxX && !landsOnFarmland; x++) {
//                    for (int z = minZ; z <= maxZ; z++) {
//                        BlockState state = level.getBlockState(mutablePos.set(x, y, z));
//                        if (PlantClassifier.isFarmland(state)) {
//                            landsOnFarmland = true;
//                            break;
//                        }
//                    }
//                }
//            }
//
//            if (landsOnFarmland) {
//                living.resetFallDistance();
//            }
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onBlockBreak(BlockEvent.BreakEvent event) {
//        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
//            return;
//        }
//
//        if (IS_HANDLING_BREAK.get()) {
//            return;
//        }
//
//        if (!(event.getPlayer() instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        BlockPos clickedPos = event.getPos();
//        BlockState clickedState = event.getState();
//
//        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
//        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
//        if (!FarmingManager.isHarvestablePlant(clickedState)) {
//            return;
//        }
//
//        if (!isVeinActive(serverPlayer)) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_BREAK.set(true);
//            InteractionHand hand = InteractionHand.MAIN_HAND;
//            ItemStack heldItem = serverPlayer.getItemInHand(hand);
//            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, clickedPos, clickedState);
//            if (handled) {
//                event.setCanceled(true);
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
//        } finally {
//            IS_HANDLING_BREAK.set(false);
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
//        if (IS_HANDLING_RIGHT_CLICK.get()) {
//            return;
//        }
//
//        Level level = event.getLevel();
//        Player player = event.getEntity();
//        InteractionHand hand = event.getHand();
//        ItemStack heldItem = player.getItemInHand(hand);
//
//        BlockPos clickedPos = event.getPos();
//        Direction clickedFace = event.getFace();
//        if (clickedFace == Direction.DOWN) {
//            return;
//        }
//
//        BlockState clickedState = level.getBlockState(clickedPos);
//
//        // Bedrock-style single-click flower bone meal (works even without vein key active)
//        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
//            if (level.isClientSide()) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand);
//                return;
//            }
//            if (player instanceof ServerPlayer serverPlayer) {
//                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
//                if (sprouted) {
//                    if (!serverPlayer.isCreative()) {
//                        heldItem.shrink(1);
//                    }
//                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
//                    serverPlayer.swing(hand, true);
//                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//        }
//
//        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
//        if (!isVeinActive(player)) {
//            return;
//        }
//
//        // On client side: cancel event if it's an active farming target to prevent ghost prediction
//        if (level.isClientSide()) {
//            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand);
//            }
//            return;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        // Fast-click debounce check (server-side):
//        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
//        long currentTick = level.getGameTime();
//        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
//        if (lastTick != null && currentTick - lastTick < 2) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_RIGHT_CLICK.set(true);
//
//            // 0. Batch Composter (1-Click mass composting)
//            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//
//            // 1. Mass Harvesting (AOE Harvest & Replant)
//            if (!heldItem.is(Items.BONE_MEAL)) {
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//
//                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
//                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
//                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);
//
//                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (handled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                        return;
//                    }
//                }
//            }
//
//            // If hand is empty and harvest didn't trigger, nothing more to do
//            if (heldItem.isEmpty()) {
//                return;
//            }
//
//            // 1. Hoe Interaction (Mass Tilling)
//            if (isHoe(heldItem)) {
//                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 2. Planting Interaction (Mass Planting)
//            if (FarmingManager.isPlantableSeed(heldItem)) {
//                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
//                    // If smart sapling planting could not find enough space to plant a group/grove,
//                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
//                    event.setCancellationResult(InteractionResult.FAIL);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
//            if (heldItem.is(Items.BONE_MEAL)) {
//                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                        || FarmingManager.isBonemealCrop(clickedState)
//                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isSmallFlower(clickedState);
//                if (!isFarmTarget) {
//                    return; // Do NOT trigger mass bone meal on wild grass blocks!
//                }
//
//                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//
//                // If bone meal could not fertilize anything (all mature), harvest them
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
//                boolean isFarmland = FarmingManager.isFarmland(clickedState);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
//                if (isDirectCrop || isFarmland || isAboveCrop) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (harvestHandled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                    }
//                }
//                return;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
//        } finally {
//            IS_HANDLING_RIGHT_CLICK.set(false);
//        }
//    }
//
//    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
//        BlockPos targetHoePos = clickedPos;
//        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
//            targetHoePos = targetHoePos.below();
//        }
//        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
//            return true;
//        }
//        if (heldItem.is(Items.BONE_MEAL)) {
//            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                    || FarmingManager.isBonemealCrop(clickedState)
//                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                    || FarmingManager.isSmallFlower(clickedState);
//        }
//        if (FarmingManager.isPlantableSeed(heldItem)) {
//            if (PlantClassifier.isCocoaBean(heldItem)) {
//                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
//                    return true;
//                }
//            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
//                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
//                return true;
//            }
//        }
//        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//            return true;
//        }
//        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
//        return isDirectCrop || isSoilUnderCrop;
//    }
//
//    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
//    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();
//
//    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
//        if (active) {
//            ACTIVE_KEYS.put(uuid, true);
//        } else {
//            ACTIVE_KEYS.remove(uuid);
//        }
//    }
//
//    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
//        SMART_PLANT_ENABLED.put(uuid, enabled);
//    }
//
//    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
//        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
//    }
//
//    @SubscribeEvent
//    public void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
//        ACTIVE_KEYS.remove(event.getEntity().getUUID());
//        SMART_PLANT_ENABLED.remove(event.getEntity().getUUID());
//        LAST_RIGHT_CLICK_TICK.remove(event.getEntity().getUUID());
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        if (stack.isEmpty()) {
//            return false;
//        }
//        return stack.canPerformAction(ItemAbilities.HOE_TILL)
//                || stack.getItem() instanceof HoeItem
//                || stack.is(ItemTags.HOES);
//    }
//
//    public static boolean isVeinActive(Player player) {
//        if (player == null) {
//            return false;
//        }
//        if (LiteMinerCompat.isLiteMinerLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (LiteMinerCompat.isLiteMinerActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (LiteMinerCompat.isLiteMinerClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (FTBUltimineCompat.isUltimineActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (FTBUltimineCompat.isUltimineClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
//                return true;
//            }
//            return player.isShiftKeyDown();
//        }
//        return false;
//    }
//}
//?} elif forge && >=26.3 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraft.sounds.SoundEvents;
//import net.minecraft.sounds.SoundSource;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.InteractionResult;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.LivingEntity;
//import net.minecraft.world.phys.AABB;
//import net.minecraft.util.Mth;
//import net.minecraftforge.eventbus.api.listener.Priority;
//import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
//import net.minecraftforge.event.entity.player.PlayerInteractEvent;
//import net.minecraftforge.event.level.BlockEvent;
//import net.minecraftforge.event.entity.living.LivingEvent;
//
//public class FarmingEventHandler {
//
//    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
//    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
//    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();
//
//    /**
//     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, OPAC, etc.)
//     * by firing BlockEvent.BreakEvent with re-entrancy guard enabled.
//     */
//    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
//        if (player == null || level == null || pos == null) {
//            return false;
//        }
//        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
//            return false;
//        }
//        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//        boolean prev = IS_HANDLING_BREAK.get();
//        IS_HANDLING_BREAK.set(true);
//        try {
//            BlockEvent.BreakEvent checkEvent = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), serverPlayer, net.minecraftforge.common.util.Result.DEFAULT);
//            return !BlockEvent.BreakEvent.BUS.post(checkEvent);
//        } finally {
//            IS_HANDLING_BREAK.set(prev);
//        }
//    }
//
//
//    @SubscribeEvent(priority = Priority.HIGH)
//    public boolean onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
//        return FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get();
//    }
//
//    /**
//     * Universal Farmland Anti-Trample Fall Cushion:
//     * Many modded farmlands (such as Regions Unexplored's Peat/Silt Farmland) override fallOn()
//     * and bypass NeoForge's FarmlandTrampleEvent by calling turnToDirt() directly.
//     * When an entity falls onto ANY farmland (vanilla or modded), this listener resets the fall
//     * distance right before impact, eliminating trample damage across all modded farmlands.
//     */
//    @SubscribeEvent(priority = Priority.HIGHEST)
//    public void onLivingTick(LivingEvent.LivingTickEvent event) {
//        if (!FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            return;
//        }
//
//        LivingEntity living = event.getEntity();
//        if (living.level().isClientSide()) {
//            return;
//        }
//
//        if (living.fallDistance > 0.0F && living.getDeltaMovement().y < -0.05) {
//            Level level = living.level();
//            double checkDepth = Math.max(0.6, -living.getDeltaMovement().y + 0.2);
//            AABB box = living.getBoundingBox().expandTowards(0, -checkDepth, 0);
//            int minX = Mth.floor(box.minX);
//            int maxX = Mth.floor(box.maxX);
//            int minY = Mth.floor(box.minY);
//            int maxY = Mth.floor(box.maxY);
//            int minZ = Mth.floor(box.minZ);
//            int maxZ = Mth.floor(box.maxZ);
//
//            boolean landsOnFarmland = false;
//            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
//            for (int y = minY; y <= maxY && !landsOnFarmland; y++) {
//                for (int x = minX; x <= maxX && !landsOnFarmland; x++) {
//                    for (int z = minZ; z <= maxZ; z++) {
//                        BlockState state = level.getBlockState(mutablePos.set(x, y, z));
//                        if (PlantClassifier.isFarmland(state)) {
//                            landsOnFarmland = true;
//                            break;
//                        }
//                    }
//                }
//            }
//
//            if (landsOnFarmland) {
//                living.resetFallDistance();
//            }
//        }
//    }
//
//    @SubscribeEvent(priority = Priority.HIGHEST)
//    public boolean onBlockBreak(BlockEvent.BreakEvent event) {
//        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
//            return false;
//        }
//
//        if (IS_HANDLING_BREAK.get()) {
//            return false;
//        }
//
//        if (!(event.getPlayer() instanceof ServerPlayer serverPlayer)) {
//            return false;
//        }
//
//        BlockPos clickedPos = event.getPos();
//        BlockState clickedState = event.getState();
//
//        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
//        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
//        if (!FarmingManager.isHarvestablePlant(clickedState)) {
//            return false;
//        }
//
//        if (!isVeinActive(serverPlayer)) {
//            return false;
//        }
//
//        try {
//            IS_HANDLING_BREAK.set(true);
//            InteractionHand hand = InteractionHand.MAIN_HAND;
//            ItemStack heldItem = serverPlayer.getItemInHand(hand);
//            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, clickedPos, clickedState);
//            if (handled) {
//                return true;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
//        } finally {
//            IS_HANDLING_BREAK.set(false);
//        }
//            return false;
//    }
//
//    @SubscribeEvent(priority = Priority.HIGH)
//    public boolean onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
//        if (IS_HANDLING_RIGHT_CLICK.get()) {
//            return false;
//        }
//
//        Level level = event.getLevel();
//        Player player = event.getEntity();
//        InteractionHand hand = event.getHand();
//        ItemStack heldItem = player.getItemInHand(hand);
//
//        BlockPos clickedPos = event.getPos();
//        Direction clickedFace = event.getFace();
//        if (clickedFace == Direction.DOWN) {
//            return false;
//        }
//
//        BlockState clickedState = level.getBlockState(clickedPos);
//
//        // Bedrock-style single-click flower bone meal (works even without vein key active)
//        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
//            if (level.isClientSide()) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
//                return true;
//            }
//            if (player instanceof ServerPlayer serverPlayer) {
//                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
//                if (sprouted) {
//                    if (!serverPlayer.isCreative()) {
//                        heldItem.shrink(1);
//                    }
//                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
//                    serverPlayer.swing(hand, serverPlayer.getItemInHand(hand).getInteractAnimation(), true);
//                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                }
//            }
//        }
//
//        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
//        if (!isVeinActive(player)) {
//            return false;
//        }
//
//        // On client side: cancel event if it's an active farming target to prevent ghost prediction
//        if (level.isClientSide()) {
//            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
//                return true;
//            }
//            return false;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return false;
//        }
//
//        // Fast-click debounce check (server-side):
//        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
//        long currentTick = level.getGameTime();
//        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
//        if (lastTick != null && currentTick - lastTick < 2) {
//            return false;
//        }
//
//        try {
//            IS_HANDLING_RIGHT_CLICK.set(true);
//
//            // 0. Batch Composter (1-Click mass composting)
//            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                }
//            }
//
//            // 1. Mass Harvesting (AOE Harvest & Replant)
//            if (!heldItem.is(Items.BONE_MEAL)) {
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//
//                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
//                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
//                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);
//
//                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (handled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        return true;
//                    }
//                }
//            }
//
//            // If hand is empty and harvest didn't trigger, nothing more to do
//            if (heldItem.isEmpty()) {
//                return false;
//            }
//
//            // 1. Hoe Interaction (Mass Tilling)
//            if (isHoe(heldItem)) {
//                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                }
//                return false;
//            }
//
//            // 2. Planting Interaction (Mass Planting)
//            if (FarmingManager.isPlantableSeed(heldItem)) {
//                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
//                    // If smart sapling planting could not find enough space to plant a group/grove,
//                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
//                    event.setCancellationResult(InteractionResult.FAIL);
//                    return true;
//                }
//                return false;
//            }
//
//            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
//            if (heldItem.is(Items.BONE_MEAL)) {
//                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                        || FarmingManager.isBonemealCrop(clickedState)
//                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isSmallFlower(clickedState);
//                if (!isFarmTarget) {
//                    return false; // Do NOT trigger mass bone meal on wild grass blocks!
//                }
//
//                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                }
//
//                // If bone meal could not fertilize anything (all mature), harvest them
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
//                boolean isFarmland = FarmingManager.isFarmland(clickedState);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
//                if (isDirectCrop || isFarmland || isAboveCrop) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (harvestHandled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        return true;
//                    }
//                }
//                return false;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
//        } finally {
//            IS_HANDLING_RIGHT_CLICK.set(false);
//        }
//            return false;
//    }
//
//    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
//        BlockPos targetHoePos = clickedPos;
//        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
//            targetHoePos = targetHoePos.below();
//        }
//        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
//            return true;
//        }
//        if (heldItem.is(Items.BONE_MEAL)) {
//            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                    || FarmingManager.isBonemealCrop(clickedState)
//                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                    || FarmingManager.isSmallFlower(clickedState);
//        }
//        if (FarmingManager.isPlantableSeed(heldItem)) {
//            if (PlantClassifier.isCocoaBean(heldItem)) {
//                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
//                    return true;
//                }
//            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
//                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
//                return true;
//            }
//        }
//        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//            return true;
//        }
//        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
//        return isDirectCrop || isSoilUnderCrop;
//    }
//
//    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
//    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();
//
//    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
//        if (active) {
//            ACTIVE_KEYS.put(uuid, true);
//        } else {
//            ACTIVE_KEYS.remove(uuid);
//        }
//    }
//
//    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
//        SMART_PLANT_ENABLED.put(uuid, enabled);
//    }
//
//    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
//        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
//    }
//
//    @SubscribeEvent
//    public void onPlayerLoggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
//        ACTIVE_KEYS.remove(event.getEntity().getUUID());
//        SMART_PLANT_ENABLED.remove(event.getEntity().getUUID());
//        LAST_RIGHT_CLICK_TICK.remove(event.getEntity().getUUID());
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        if (stack.isEmpty()) {
//            return false;
//        }
//        return PlatformBridge.isHoe(stack);
//    }
//
//    public static boolean isVeinActive(Player player) {
//        if (player == null) {
//            return false;
//        }
//        if (LiteMinerCompat.isLiteMinerLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (LiteMinerCompat.isLiteMinerActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (LiteMinerCompat.isLiteMinerClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (FTBUltimineCompat.isUltimineActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (FTBUltimineCompat.isUltimineClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
//                return true;
//            }
//            return player.isShiftKeyDown();
//        }
//        return false;
//    }
//}
//?} elif forge && >=1.21.11 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraft.sounds.SoundEvents;
//import net.minecraft.sounds.SoundSource;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.InteractionResult;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.LivingEntity;
//import net.minecraft.world.phys.AABB;
//import net.minecraft.util.Mth;
//import net.minecraftforge.eventbus.api.listener.Priority;
//import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
//import net.minecraftforge.event.entity.player.PlayerInteractEvent;
//import net.minecraftforge.event.level.BlockEvent;
//import net.minecraftforge.event.entity.living.LivingEvent;
//
//public class FarmingEventHandler {
//
//    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
//    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
//    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();
//
//    /**
//     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, OPAC, etc.)
//     * by firing BlockEvent.BreakEvent with re-entrancy guard enabled.
//     */
//    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
//        if (player == null || level == null || pos == null) {
//            return false;
//        }
//        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
//            return false;
//        }
//        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//        boolean prev = IS_HANDLING_BREAK.get();
//        IS_HANDLING_BREAK.set(true);
//        try {
//            BlockEvent.BreakEvent checkEvent = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), serverPlayer, net.minecraftforge.common.util.Result.DEFAULT);
//            return !BlockEvent.BreakEvent.BUS.post(checkEvent);
//        } finally {
//            IS_HANDLING_BREAK.set(prev);
//        }
//    }
//
//
//    @SubscribeEvent(priority = Priority.HIGH)
//    public boolean onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
//        return FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get();
//    }
//
//    /**
//     * Universal Farmland Anti-Trample Fall Cushion:
//     * Many modded farmlands (such as Regions Unexplored's Peat/Silt Farmland) override fallOn()
//     * and bypass NeoForge's FarmlandTrampleEvent by calling turnToDirt() directly.
//     * When an entity falls onto ANY farmland (vanilla or modded), this listener resets the fall
//     * distance right before impact, eliminating trample damage across all modded farmlands.
//     */
//    @SubscribeEvent(priority = Priority.HIGHEST)
//    public void onLivingTick(LivingEvent.LivingTickEvent event) {
//        if (!FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            return;
//        }
//
//        LivingEntity living = event.getEntity();
//        if (living.level().isClientSide()) {
//            return;
//        }
//
//        if (living.fallDistance > 0.0F && living.getDeltaMovement().y < -0.05) {
//            Level level = living.level();
//            double checkDepth = Math.max(0.6, -living.getDeltaMovement().y + 0.2);
//            AABB box = living.getBoundingBox().expandTowards(0, -checkDepth, 0);
//            int minX = Mth.floor(box.minX);
//            int maxX = Mth.floor(box.maxX);
//            int minY = Mth.floor(box.minY);
//            int maxY = Mth.floor(box.maxY);
//            int minZ = Mth.floor(box.minZ);
//            int maxZ = Mth.floor(box.maxZ);
//
//            boolean landsOnFarmland = false;
//            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
//            for (int y = minY; y <= maxY && !landsOnFarmland; y++) {
//                for (int x = minX; x <= maxX && !landsOnFarmland; x++) {
//                    for (int z = minZ; z <= maxZ; z++) {
//                        BlockState state = level.getBlockState(mutablePos.set(x, y, z));
//                        if (PlantClassifier.isFarmland(state)) {
//                            landsOnFarmland = true;
//                            break;
//                        }
//                    }
//                }
//            }
//
//            if (landsOnFarmland) {
//                living.resetFallDistance();
//            }
//        }
//    }
//
//    @SubscribeEvent(priority = Priority.HIGHEST)
//    public boolean onBlockBreak(BlockEvent.BreakEvent event) {
//        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
//            return false;
//        }
//
//        if (IS_HANDLING_BREAK.get()) {
//            return false;
//        }
//
//        if (!(event.getPlayer() instanceof ServerPlayer serverPlayer)) {
//            return false;
//        }
//
//        BlockPos clickedPos = event.getPos();
//        BlockState clickedState = event.getState();
//
//        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
//        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
//        if (!FarmingManager.isHarvestablePlant(clickedState)) {
//            return false;
//        }
//
//        if (!isVeinActive(serverPlayer)) {
//            return false;
//        }
//
//        try {
//            IS_HANDLING_BREAK.set(true);
//            InteractionHand hand = InteractionHand.MAIN_HAND;
//            ItemStack heldItem = serverPlayer.getItemInHand(hand);
//            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, clickedPos, clickedState);
//            if (handled) {
//                return true;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
//        } finally {
//            IS_HANDLING_BREAK.set(false);
//        }
//            return false;
//    }
//
//    @SubscribeEvent(priority = Priority.HIGH)
//    public boolean onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
//        if (IS_HANDLING_RIGHT_CLICK.get()) {
//            return false;
//        }
//
//        Level level = event.getLevel();
//        Player player = event.getEntity();
//        InteractionHand hand = event.getHand();
//        ItemStack heldItem = player.getItemInHand(hand);
//
//        BlockPos clickedPos = event.getPos();
//        Direction clickedFace = event.getFace();
//        if (clickedFace == Direction.DOWN) {
//            return false;
//        }
//
//        BlockState clickedState = level.getBlockState(clickedPos);
//
//        // Bedrock-style single-click flower bone meal (works even without vein key active)
//        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
//            if (level.isClientSide()) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                player.swing(hand);
//                return true;
//            }
//            if (player instanceof ServerPlayer serverPlayer) {
//                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
//                if (sprouted) {
//                    if (!serverPlayer.isCreative()) {
//                        heldItem.shrink(1);
//                    }
//                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
//                    serverPlayer.swing(hand, true);
//                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                }
//            }
//        }
//
//        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
//        if (!isVeinActive(player)) {
//            return false;
//        }
//
//        // On client side: cancel event if it's an active farming target to prevent ghost prediction
//        if (level.isClientSide()) {
//            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                player.swing(hand);
//                return true;
//            }
//            return false;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return false;
//        }
//
//        // Fast-click debounce check (server-side):
//        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
//        long currentTick = level.getGameTime();
//        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
//        if (lastTick != null && currentTick - lastTick < 2) {
//            return false;
//        }
//
//        try {
//            IS_HANDLING_RIGHT_CLICK.set(true);
//
//            // 0. Batch Composter (1-Click mass composting)
//            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                }
//            }
//
//            // 1. Mass Harvesting (AOE Harvest & Replant)
//            if (!heldItem.is(Items.BONE_MEAL)) {
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//
//                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
//                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
//                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);
//
//                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (handled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        return true;
//                    }
//                }
//            }
//
//            // If hand is empty and harvest didn't trigger, nothing more to do
//            if (heldItem.isEmpty()) {
//                return false;
//            }
//
//            // 1. Hoe Interaction (Mass Tilling)
//            if (isHoe(heldItem)) {
//                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                }
//                return false;
//            }
//
//            // 2. Planting Interaction (Mass Planting)
//            if (FarmingManager.isPlantableSeed(heldItem)) {
//                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
//                    // If smart sapling planting could not find enough space to plant a group/grove,
//                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
//                    event.setCancellationResult(InteractionResult.FAIL);
//                    return true;
//                }
//                return false;
//            }
//
//            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
//            if (heldItem.is(Items.BONE_MEAL)) {
//                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                        || FarmingManager.isBonemealCrop(clickedState)
//                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isSmallFlower(clickedState);
//                if (!isFarmTarget) {
//                    return false; // Do NOT trigger mass bone meal on wild grass blocks!
//                }
//
//                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    return true;
//                }
//
//                // If bone meal could not fertilize anything (all mature), harvest them
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
//                boolean isFarmland = FarmingManager.isFarmland(clickedState);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
//                if (isDirectCrop || isFarmland || isAboveCrop) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (harvestHandled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        return true;
//                    }
//                }
//                return false;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
//        } finally {
//            IS_HANDLING_RIGHT_CLICK.set(false);
//        }
//            return false;
//    }
//
//    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
//        BlockPos targetHoePos = clickedPos;
//        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
//            targetHoePos = targetHoePos.below();
//        }
//        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
//            return true;
//        }
//        if (heldItem.is(Items.BONE_MEAL)) {
//            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                    || FarmingManager.isBonemealCrop(clickedState)
//                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                    || FarmingManager.isSmallFlower(clickedState);
//        }
//        if (FarmingManager.isPlantableSeed(heldItem)) {
//            if (PlantClassifier.isCocoaBean(heldItem)) {
//                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
//                    return true;
//                }
//            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
//                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
//                return true;
//            }
//        }
//        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//            return true;
//        }
//        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
//        return isDirectCrop || isSoilUnderCrop;
//    }
//
//    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
//    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();
//
//    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
//        if (active) {
//            ACTIVE_KEYS.put(uuid, true);
//        } else {
//            ACTIVE_KEYS.remove(uuid);
//        }
//    }
//
//    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
//        SMART_PLANT_ENABLED.put(uuid, enabled);
//    }
//
//    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
//        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
//    }
//
//    @SubscribeEvent
//    public void onPlayerLoggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
//        ACTIVE_KEYS.remove(event.getEntity().getUUID());
//        SMART_PLANT_ENABLED.remove(event.getEntity().getUUID());
//        LAST_RIGHT_CLICK_TICK.remove(event.getEntity().getUUID());
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        if (stack.isEmpty()) {
//            return false;
//        }
//        return stack.canPerformAction(net.minecraftforge.common.ToolActions.HOE_TILL)
//                || stack.getItem() instanceof HoeItem
//                || stack.is(ItemTags.HOES);
//    }
//
//    public static boolean isVeinActive(Player player) {
//        if (player == null) {
//            return false;
//        }
//        if (LiteMinerCompat.isLiteMinerLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (LiteMinerCompat.isLiteMinerActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (LiteMinerCompat.isLiteMinerClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (FTBUltimineCompat.isUltimineActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (FTBUltimineCompat.isUltimineClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
//                return true;
//            }
//            return player.isShiftKeyDown();
//        }
//        return false;
//    }
//}
//?} elif forge && >=1.21.1 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraft.sounds.SoundEvents;
//import net.minecraft.sounds.SoundSource;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.InteractionResult;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.LivingEntity;
//import net.minecraft.world.phys.AABB;
//import net.minecraft.util.Mth;
//import net.minecraftforge.eventbus.api.EventPriority;
//import net.minecraftforge.eventbus.api.SubscribeEvent;
//import net.minecraftforge.event.entity.player.PlayerInteractEvent;
//import net.minecraftforge.event.level.BlockEvent;
//import net.minecraftforge.event.entity.living.LivingEvent;
//
//public class FarmingEventHandler {
//
//    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
//    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
//    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();
//
//    /**
//     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, OPAC, etc.)
//     * by firing BlockEvent.BreakEvent with re-entrancy guard enabled.
//     */
//    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
//        if (player == null || level == null || pos == null) {
//            return false;
//        }
//        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
//            return false;
//        }
//        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//        boolean prev = IS_HANDLING_BREAK.get();
//        IS_HANDLING_BREAK.set(true);
//        try {
//            BlockEvent.BreakEvent checkEvent = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), serverPlayer);
//            return !net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(checkEvent);
//        } finally {
//            IS_HANDLING_BREAK.set(prev);
//        }
//    }
//
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
//        if (FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            event.setCanceled(true);
//        }
//    }
//
//    /**
//     * Universal Farmland Anti-Trample Fall Cushion:
//     * Many modded farmlands (such as Regions Unexplored's Peat/Silt Farmland) override fallOn()
//     * and bypass NeoForge's FarmlandTrampleEvent by calling turnToDirt() directly.
//     * When an entity falls onto ANY farmland (vanilla or modded), this listener resets the fall
//     * distance right before impact, eliminating trample damage across all modded farmlands.
//     */
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onLivingTick(LivingEvent.LivingTickEvent event) {
//        if (!FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            return;
//        }
//
//        LivingEntity living = event.getEntity();
//        if (living.level().isClientSide()) {
//            return;
//        }
//
//        if (living.fallDistance > 0.0F && living.getDeltaMovement().y < -0.05) {
//            Level level = living.level();
//            double checkDepth = Math.max(0.6, -living.getDeltaMovement().y + 0.2);
//            AABB box = living.getBoundingBox().expandTowards(0, -checkDepth, 0);
//            int minX = Mth.floor(box.minX);
//            int maxX = Mth.floor(box.maxX);
//            int minY = Mth.floor(box.minY);
//            int maxY = Mth.floor(box.maxY);
//            int minZ = Mth.floor(box.minZ);
//            int maxZ = Mth.floor(box.maxZ);
//
//            boolean landsOnFarmland = false;
//            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
//            for (int y = minY; y <= maxY && !landsOnFarmland; y++) {
//                for (int x = minX; x <= maxX && !landsOnFarmland; x++) {
//                    for (int z = minZ; z <= maxZ; z++) {
//                        BlockState state = level.getBlockState(mutablePos.set(x, y, z));
//                        if (PlantClassifier.isFarmland(state)) {
//                            landsOnFarmland = true;
//                            break;
//                        }
//                    }
//                }
//            }
//
//            if (landsOnFarmland) {
//                living.resetFallDistance();
//            }
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onBlockBreak(BlockEvent.BreakEvent event) {
//        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
//            return;
//        }
//
//        if (IS_HANDLING_BREAK.get()) {
//            return;
//        }
//
//        if (!(event.getPlayer() instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        BlockPos clickedPos = event.getPos();
//        BlockState clickedState = event.getState();
//
//        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
//        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
//        if (!FarmingManager.isHarvestablePlant(clickedState)) {
//            return;
//        }
//
//        if (!isVeinActive(serverPlayer)) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_BREAK.set(true);
//            InteractionHand hand = InteractionHand.MAIN_HAND;
//            ItemStack heldItem = serverPlayer.getItemInHand(hand);
//            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, clickedPos, clickedState);
//            if (handled) {
//                event.setCanceled(true);
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
//        } finally {
//            IS_HANDLING_BREAK.set(false);
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
//        if (IS_HANDLING_RIGHT_CLICK.get()) {
//            return;
//        }
//
//        Level level = event.getLevel();
//        Player player = event.getEntity();
//        InteractionHand hand = event.getHand();
//        ItemStack heldItem = player.getItemInHand(hand);
//
//        BlockPos clickedPos = event.getPos();
//        Direction clickedFace = event.getFace();
//        if (clickedFace == Direction.DOWN) {
//            return;
//        }
//
//        BlockState clickedState = level.getBlockState(clickedPos);
//
//        // Bedrock-style single-click flower bone meal (works even without vein key active)
//        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
//            if (level.isClientSide()) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand);
//                return;
//            }
//            if (player instanceof ServerPlayer serverPlayer) {
//                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
//                if (sprouted) {
//                    if (!serverPlayer.isCreative()) {
//                        heldItem.shrink(1);
//                    }
//                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
//                    serverPlayer.swing(hand, true);
//                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//        }
//
//        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
//        if (!isVeinActive(player)) {
//            return;
//        }
//
//        // On client side: cancel event if it's an active farming target to prevent ghost prediction
//        if (level.isClientSide()) {
//            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand);
//            }
//            return;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        // Fast-click debounce check (server-side):
//        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
//        long currentTick = level.getGameTime();
//        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
//        if (lastTick != null && currentTick - lastTick < 2) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_RIGHT_CLICK.set(true);
//
//            // 0. Batch Composter (1-Click mass composting)
//            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//
//            // 1. Mass Harvesting (AOE Harvest & Replant)
//            if (!heldItem.is(Items.BONE_MEAL)) {
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//
//                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
//                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
//                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);
//
//                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (handled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                        return;
//                    }
//                }
//            }
//
//            // If hand is empty and harvest didn't trigger, nothing more to do
//            if (heldItem.isEmpty()) {
//                return;
//            }
//
//            // 1. Hoe Interaction (Mass Tilling)
//            if (isHoe(heldItem)) {
//                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 2. Planting Interaction (Mass Planting)
//            if (FarmingManager.isPlantableSeed(heldItem)) {
//                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
//                    // If smart sapling planting could not find enough space to plant a group/grove,
//                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
//                    event.setCancellationResult(InteractionResult.FAIL);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
//            if (heldItem.is(Items.BONE_MEAL)) {
//                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                        || FarmingManager.isBonemealCrop(clickedState)
//                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isSmallFlower(clickedState);
//                if (!isFarmTarget) {
//                    return; // Do NOT trigger mass bone meal on wild grass blocks!
//                }
//
//                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//
//                // If bone meal could not fertilize anything (all mature), harvest them
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
//                boolean isFarmland = FarmingManager.isFarmland(clickedState);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
//                if (isDirectCrop || isFarmland || isAboveCrop) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (harvestHandled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                    }
//                }
//                return;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
//        } finally {
//            IS_HANDLING_RIGHT_CLICK.set(false);
//        }
//    }
//
//    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
//        BlockPos targetHoePos = clickedPos;
//        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
//            targetHoePos = targetHoePos.below();
//        }
//        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
//            return true;
//        }
//        if (heldItem.is(Items.BONE_MEAL)) {
//            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                    || FarmingManager.isBonemealCrop(clickedState)
//                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                    || FarmingManager.isSmallFlower(clickedState);
//        }
//        if (FarmingManager.isPlantableSeed(heldItem)) {
//            if (PlantClassifier.isCocoaBean(heldItem)) {
//                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
//                    return true;
//                }
//            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
//                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
//                return true;
//            }
//        }
//        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//            return true;
//        }
//        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
//        return isDirectCrop || isSoilUnderCrop;
//    }
//
//    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
//    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();
//
//    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
//        if (active) {
//            ACTIVE_KEYS.put(uuid, true);
//        } else {
//            ACTIVE_KEYS.remove(uuid);
//        }
//    }
//
//    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
//        SMART_PLANT_ENABLED.put(uuid, enabled);
//    }
//
//    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
//        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
//    }
//
//    @SubscribeEvent
//    public void onPlayerLoggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
//        ACTIVE_KEYS.remove(event.getEntity().getUUID());
//        SMART_PLANT_ENABLED.remove(event.getEntity().getUUID());
//        LAST_RIGHT_CLICK_TICK.remove(event.getEntity().getUUID());
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        if (stack.isEmpty()) {
//            return false;
//        }
//        return stack.canPerformAction(net.minecraftforge.common.ToolActions.HOE_TILL)
//                || stack.getItem() instanceof HoeItem
//                || stack.is(ItemTags.HOES);
//    }
//
//    public static boolean isVeinActive(Player player) {
//        if (player == null) {
//            return false;
//        }
//        if (LiteMinerCompat.isLiteMinerLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (LiteMinerCompat.isLiteMinerActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (LiteMinerCompat.isLiteMinerClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (FTBUltimineCompat.isUltimineActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (FTBUltimineCompat.isUltimineClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
//                return true;
//            }
//            return player.isShiftKeyDown();
//        }
//        return false;
//    }
//}
//?} else {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraft.sounds.SoundEvents;
//import net.minecraft.sounds.SoundSource;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.InteractionResult;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.LivingEntity;
//import net.minecraft.world.phys.AABB;
//import net.minecraft.util.Mth;
//import net.minecraftforge.eventbus.api.EventPriority;
//import net.minecraftforge.eventbus.api.SubscribeEvent;
//import net.minecraftforge.common.ToolActions;
//import net.minecraftforge.event.entity.living.LivingEvent;
//import net.minecraftforge.event.entity.player.PlayerEvent;
//import net.minecraftforge.event.entity.player.PlayerInteractEvent;
//import net.minecraftforge.event.level.BlockEvent;
//
//public class FarmingEventHandler {
//
//    private static final ThreadLocal<Boolean> IS_HANDLING_BREAK = ThreadLocal.withInitial(() -> false);
//    private static final ThreadLocal<Boolean> IS_HANDLING_RIGHT_CLICK = ThreadLocal.withInitial(() -> false);
//    private static final java.util.Map<java.util.UUID, Long> LAST_RIGHT_CLICK_TICK = new java.util.concurrent.ConcurrentHashMap<>();
//
//    /**
//     * Checks chunk loaded state, vanilla spawn protection, and mod claim protection (FTB Chunks, OPAC, etc.)
//     * by firing BlockEvent.BreakEvent with re-entrancy guard enabled.
//     */
//    public static boolean canModifyBlock(Player player, Level level, BlockPos pos) {
//        if (player == null || level == null || pos == null) {
//            return false;
//        }
//        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
//            return false;
//        }
//        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
//            return true;
//        }
//        boolean prev = IS_HANDLING_BREAK.get();
//        IS_HANDLING_BREAK.set(true);
//        try {
//            BlockEvent.BreakEvent checkEvent = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), serverPlayer);
//            return !net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(checkEvent);
//        } finally {
//            IS_HANDLING_BREAK.set(prev);
//        }
//    }
//
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
//        if (FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            event.setCanceled(true);
//        }
//    }
//
//    /**
//     * Universal Farmland Anti-Trample Fall Cushion:
//     * Many modded farmlands (such as Regions Unexplored's Peat/Silt Farmland) override fallOn()
//     * and bypass NeoForge's FarmlandTrampleEvent by calling turnToDirt() directly.
//     * When an entity falls onto ANY farmland (vanilla or modded), this listener resets the fall
//     * distance right before impact, eliminating trample damage across all modded farmlands.
//     */
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onLivingTick(LivingEvent.LivingTickEvent event) {
//        if (!FarmingConfig.PREVENT_FARMLAND_TRAMPLE.get()) {
//            return;
//        }
//
//        LivingEntity living = event.getEntity();
//        if (living.level().isClientSide()) {
//            return;
//        }
//
//        if (living.fallDistance > 0.0F && living.getDeltaMovement().y < -0.05) {
//            Level level = living.level();
//            double checkDepth = Math.max(0.6, -living.getDeltaMovement().y + 0.2);
//            AABB box = living.getBoundingBox().expandTowards(0, -checkDepth, 0);
//            int minX = Mth.floor(box.minX);
//            int maxX = Mth.floor(box.maxX);
//            int minY = Mth.floor(box.minY);
//            int maxY = Mth.floor(box.maxY);
//            int minZ = Mth.floor(box.minZ);
//            int maxZ = Mth.floor(box.maxZ);
//
//            boolean landsOnFarmland = false;
//            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
//            for (int y = minY; y <= maxY && !landsOnFarmland; y++) {
//                for (int x = minX; x <= maxX && !landsOnFarmland; x++) {
//                    for (int z = minZ; z <= maxZ; z++) {
//                        BlockState state = level.getBlockState(mutablePos.set(x, y, z));
//                        if (PlantClassifier.isFarmland(state)) {
//                            landsOnFarmland = true;
//                            break;
//                        }
//                    }
//                }
//            }
//
//            if (landsOnFarmland) {
//                living.resetFallDistance();
//            }
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGHEST)
//    public void onBlockBreak(BlockEvent.BreakEvent event) {
//        if (!FarmingConfig.ENABLE_MASS_HARVEST.get()) {
//            return;
//        }
//
//        if (IS_HANDLING_BREAK.get()) {
//            return;
//        }
//
//        if (!(event.getPlayer() instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        BlockPos clickedPos = event.getPos();
//        BlockState clickedState = event.getState();
//
//        // Left-click mass destruction strictly ONLY targets harvestable agricultural crops/plants!
//        // Regular blocks (Stone, Dirt, Wood, Ores, etc.) are strictly left to other vein miner mods or vanilla!
//        if (!FarmingManager.isHarvestablePlant(clickedState)) {
//            return;
//        }
//
//        if (!isVeinActive(serverPlayer)) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_BREAK.set(true);
//            InteractionHand hand = InteractionHand.MAIN_HAND;
//            ItemStack heldItem = serverPlayer.getItemInHand(hand);
//            boolean handled = FarmingManager.handleMassDestroy(serverPlayer, hand, heldItem, clickedPos, clickedState);
//            if (handled) {
//                event.setCanceled(true);
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during block break handling", t);
//        } finally {
//            IS_HANDLING_BREAK.set(false);
//        }
//    }
//
//    @SubscribeEvent(priority = EventPriority.HIGH)
//    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
//        if (IS_HANDLING_RIGHT_CLICK.get()) {
//            return;
//        }
//
//        Level level = event.getLevel();
//        Player player = event.getEntity();
//        InteractionHand hand = event.getHand();
//        ItemStack heldItem = player.getItemInHand(hand);
//
//        BlockPos clickedPos = event.getPos();
//        Direction clickedFace = event.getFace();
//        if (clickedFace == Direction.DOWN) {
//            return;
//        }
//
//        BlockState clickedState = level.getBlockState(clickedPos);
//
//        // Bedrock-style single-click flower bone meal (works even without vein key active)
//        if (heldItem.is(Items.BONE_MEAL) && FarmingManager.isSmallFlower(clickedState) && !isVeinActive(player)) {
//            if (level.isClientSide()) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand);
//                return;
//            }
//            if (player instanceof ServerPlayer serverPlayer) {
//                boolean sprouted = FarmingManager.applyFlowerBoneMeal(level, clickedPos, clickedState, serverPlayer);
//                if (sprouted) {
//                    if (!serverPlayer.isCreative()) {
//                        heldItem.shrink(1);
//                    }
//                    level.playSound(null, clickedPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
//                    serverPlayer.swing(hand, true);
//                    ModAdvancements.award(serverPlayer, ModAdvancements.BEDROCK_FLOWER);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//        }
//
//        // Check if activation condition is met (LiteMiner, FTB Ultimine, or Sneak fallback)
//        if (!isVeinActive(player)) {
//            return;
//        }
//
//        // On client side: cancel event if it's an active farming target to prevent ghost prediction
//        if (level.isClientSide()) {
//            if (isFarmingTarget(level, player, hand, clickedPos, clickedState, heldItem)) {
//                event.setCancellationResult(InteractionResult.SUCCESS);
//                event.setCanceled(true);
//                player.swing(hand);
//            }
//            return;
//        }
//
//        if (!(player instanceof ServerPlayer serverPlayer)) {
//            return;
//        }
//
//        // Fast-click debounce check (server-side):
//        // Prevents duplicate packet spam (autoclickers) and dual-wield (main-hand + off-hand) re-triggering within the same tick.
//        long currentTick = level.getGameTime();
//        Long lastTick = LAST_RIGHT_CLICK_TICK.get(player.getUUID());
//        if (lastTick != null && currentTick - lastTick < 2) {
//            return;
//        }
//
//        try {
//            IS_HANDLING_RIGHT_CLICK.set(true);
//
//            // 0. Batch Composter (1-Click mass composting)
//            if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//                boolean handled = FarmingManager.handleBatchCompost(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//            }
//
//            // 1. Mass Harvesting (AOE Harvest & Replant)
//            if (!heldItem.is(Items.BONE_MEAL)) {
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//                boolean isSoil = FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//
//                // If player clicks empty soil (or soil with replaceable foliage) while holding seeds, prioritize mass planting over harvesting
//                BlockState aboveSoilState = level.getBlockState(clickedPos.above());
//                boolean plantingOnEmptySoil = isSoil && (aboveSoilState.isAir() || aboveSoilState.canBeReplaced()) && FarmingManager.isPlantableSeed(heldItem);
//
//                if (!plantingOnEmptySoil && (isDirectCrop || isSoil || isAboveCrop)) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean handled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (handled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                        return;
//                    }
//                }
//            }
//
//            // If hand is empty and harvest didn't trigger, nothing more to do
//            if (heldItem.isEmpty()) {
//                return;
//            }
//
//            // 1. Hoe Interaction (Mass Tilling)
//            if (isHoe(heldItem)) {
//                boolean handled = FarmingManager.handleMassHoe(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 2. Planting Interaction (Mass Planting)
//            if (FarmingManager.isPlantableSeed(heldItem)) {
//                boolean handled = FarmingManager.handleMassPlanting(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                } else if (FarmingManager.isSapling(heldItem) && FarmingConfig.isSmartSaplingEnabled()) {
//                    // If smart sapling planting could not find enough space to plant a group/grove,
//                    // cancel the event so vanilla does NOT sneak-place a single lonely sapling!
//                    event.setCancellationResult(InteractionResult.FAIL);
//                    event.setCanceled(true);
//                }
//                return;
//            }
//
//            // 3. Bone Meal Interaction (AOE Fertilizing, strictly on farm targets)
//            if (heldItem.is(Items.BONE_MEAL)) {
//                boolean isFarmTarget = FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                        || FarmingManager.isBonemealCrop(clickedState)
//                        || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isSmallFlower(clickedState);
//                if (!isFarmTarget) {
//                    return; // Do NOT trigger mass bone meal on wild grass blocks!
//                }
//
//                boolean handled = FarmingManager.handleMassBoneMeal(serverPlayer, hand, heldItem, clickedPos);
//                if (handled) {
//                    LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                    event.setCancellationResult(InteractionResult.SUCCESS);
//                    event.setCanceled(true);
//                    return;
//                }
//
//                // If bone meal could not fertilize anything (all mature), harvest them
//                boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState);
//                boolean isFarmland = FarmingManager.isFarmland(clickedState);
//                boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                        || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()));
//                if (isDirectCrop || isFarmland || isAboveCrop) {
//                    BlockPos targetCrop = isDirectCrop ? clickedPos : clickedPos.above();
//                    boolean harvestHandled = FarmingManager.handleMassHarvest(serverPlayer, hand, heldItem, targetCrop);
//                    if (harvestHandled) {
//                        LAST_RIGHT_CLICK_TICK.put(player.getUUID(), currentTick);
//                        event.setCancellationResult(InteractionResult.SUCCESS);
//                        event.setCanceled(true);
//                    }
//                }
//                return;
//            }
//        } catch (Throwable t) {
//            VeinFarmingMod.LOGGER.error("Vein Farming: Error during right-click interaction handling", t);
//        } finally {
//            IS_HANDLING_RIGHT_CLICK.set(false);
//        }
//    }
//
//    public static boolean isFarmingTarget(Level level, Player player, InteractionHand hand, BlockPos clickedPos, BlockState clickedState, ItemStack heldItem) {
//        BlockPos targetHoePos = clickedPos;
//        if (PlantClassifier.isFoliageOrPlant(clickedState) && FarmingManager.isTillable(level, player, hand, targetHoePos.below())) {
//            targetHoePos = targetHoePos.below();
//        }
//        if (isHoe(heldItem) && FarmingManager.isTillable(level, player, hand, targetHoePos)) {
//            return true;
//        }
//        if (heldItem.is(Items.BONE_MEAL)) {
//            return FarmingManager.isCrop(clickedState) || FarmingManager.isFarmland(clickedState)
//                    || FarmingManager.isBonemealCrop(clickedState)
//                    || FarmingManager.isBonemealCrop(level.getBlockState(clickedPos.above()))
//                    || FarmingManager.isSmallFlower(clickedState);
//        }
//        if (FarmingManager.isPlantableSeed(heldItem)) {
//            if (PlantClassifier.isCocoaBean(heldItem)) {
//                if (PlantClassifier.isJungleLog(clickedState) || clickedState.getBlock() instanceof net.minecraft.world.level.block.CocoaBlock) {
//                    return true;
//                }
//            } else if (FarmingManager.isValidSoilForSeed(heldItem, clickedState, level, clickedPos)
//                    || FarmingManager.isValidSoilForSeed(heldItem, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
//                return true;
//            }
//        }
//        if (clickedState.is(Blocks.COMPOSTER) && FarmingConfig.BATCH_COMPOSTER.get() && FarmingManager.isCompostable(heldItem)) {
//            return true;
//        }
//        boolean isDirectCrop = FarmingManager.isCrop(clickedState) || FarmingManager.isColumnCrop(clickedState) || FarmingManager.isFruitCrop(clickedState) || FarmingManager.isChorus(clickedState);
//        boolean isAboveCrop = FarmingManager.isCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isColumnCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isFruitCrop(level.getBlockState(clickedPos.above()))
//                || FarmingManager.isChorus(level.getBlockState(clickedPos.above()));
//        boolean isSoilUnderCrop = (FarmingManager.isFarmland(clickedState) || FarmingManager.isSoulSand(clickedState) || clickedState.is(Blocks.END_STONE)) && isAboveCrop;
//        return isDirectCrop || isSoilUnderCrop;
//    }
//
//    private static final java.util.Map<java.util.UUID, Boolean> ACTIVE_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
//    private static final java.util.Map<java.util.UUID, Boolean> SMART_PLANT_ENABLED = new java.util.concurrent.ConcurrentHashMap<>();
//
//    public static void setPlayerKeyActive(java.util.UUID uuid, boolean active) {
//        if (active) {
//            ACTIVE_KEYS.put(uuid, true);
//        } else {
//            ACTIVE_KEYS.remove(uuid);
//        }
//    }
//
//    public static void setPlayerSmartPlantEnabled(java.util.UUID uuid, boolean enabled) {
//        SMART_PLANT_ENABLED.put(uuid, enabled);
//    }
//
//    public static boolean isPlayerSmartPlantEnabled(java.util.UUID uuid) {
//        return SMART_PLANT_ENABLED.getOrDefault(uuid, true);
//    }
//
//    @SubscribeEvent
//    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
//        ACTIVE_KEYS.remove(event.getEntity().getUUID());
//        SMART_PLANT_ENABLED.remove(event.getEntity().getUUID());
//        LAST_RIGHT_CLICK_TICK.remove(event.getEntity().getUUID());
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        if (stack.isEmpty()) {
//            return false;
//        }
//        return stack.canPerformAction(ToolActions.HOE_TILL)
//                || stack.getItem() instanceof HoeItem
//                || stack.is(ItemTags.HOES);
//    }
//
//    public static boolean isVeinActive(Player player) {
//        if (player == null) {
//            return false;
//        }
//        if (LiteMinerCompat.isLiteMinerLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (LiteMinerCompat.isLiteMinerActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (LiteMinerCompat.isLiteMinerClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (player instanceof ServerPlayer sp) {
//                if (FTBUltimineCompat.isUltimineActive(sp)) {
//                    return true;
//                }
//            } else {
//                if (FTBUltimineCompat.isUltimineClientActive()) {
//                    return true;
//                }
//            }
//        }
//        if (!LiteMinerCompat.isLiteMinerLoaded() && !FTBUltimineCompat.isFTBUltimineLoaded()) {
//            if (ACTIVE_KEYS.getOrDefault(player.getUUID(), false)) {
//                return true;
//            }
//            return player.isShiftKeyDown();
//        }
//        return false;
//    }
//}
//?}
