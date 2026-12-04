package com.velorise.veinfarming;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Handles mass planting operations and planting candidate searches:
 * - Mass planting for seeds and crops with layout algorithms and intercropping
 * - Horizontal mass planting of Cocoa Beans on Jungle wood logs
 * - Breadth-First-Search (BFS) fallback planting candidate searches
 */
public class PlantingManager {

    /**
     * Handles mass planting using positions strictly defined by LiteMiner's Walker or fallback search.
     */
    public static boolean handleMassPlanting(ServerPlayer player, InteractionHand hand, ItemStack seedStack, BlockPos clickedPos) {
        if (PlantClassifier.isCocoaBean(seedStack)) {
            return handleMassPlantingCocoa(player, hand, seedStack, clickedPos);
        }

        Level level = player.level();
        Item seedItem = seedStack.getItem();
        if (!(seedItem instanceof BlockItem blockItem)) {
            return false;
        }

        Block cropBlock = blockItem.getBlock();

        // Determine starting soil pos
        BlockPos startSoilPos = clickedPos;
        BlockState clickedState = level.getBlockState(clickedPos);
        if (!PlantClassifier.isValidSoilForSeed(seedStack, clickedState, level, clickedPos)) {
            if (PlantClassifier.isValidSoilForSeed(seedStack, level.getBlockState(clickedPos.below()), level, clickedPos.below())) {
                startSoilPos = clickedPos.below();
                clickedState = level.getBlockState(startSoilPos);
            } else {
                return false;
            }
        }

        boolean isSmartPlant = FarmingEventHandler.isPlayerSmartPlantEnabled(player.getUUID());

        Collection<BlockPos> selected = FarmingManager.getSelectedPositions(player, startSoilPos);
        if (selected == null || selected.isEmpty()) {
            selected = FarmingManager.getSelectedPositions(player, clickedPos);
        }

        List<BlockPos> sorted;
        if (selected != null && !selected.isEmpty()) {
            Collection<BlockPos> filtered = filterSelectedPlantingPositions(level, selected, startSoilPos, seedStack, isSmartPlant);
            if (filtered == null || filtered.isEmpty()) {
                return false;
            }
            sorted = new ArrayList<>(filtered);
        } else {
            selected = fallbackPlantingSearch(level, startSoilPos, seedStack, false);
            if (selected == null || selected.isEmpty()) {
                return false;
            }
            final BlockPos originSoilPos = startSoilPos;
            sorted = selected.stream()
                    .sorted(Comparator.comparingInt(p -> p.distManhattan(originSoilPos)))
                    .toList();

            if (isSmartPlant) {
                if (PlantClassifier.isCactus(seedStack)) {
                    sorted = PlantingAlgorithms.filterOptimalCactusPositions(level, sorted, originSoilPos);
                } else if (PlantClassifier.isFruitSeed(seedStack) && FarmingConfig.SMART_MELON_PUMPKIN_PLANTING.get()) {
                    sorted = PlantingAlgorithms.filterOptimalFruitStemPositions(level, sorted, originSoilPos);
                } else if (PlantClassifier.isSapling(seedStack) && FarmingConfig.isSmartSaplingEnabled()) {
                    sorted = PlantingAlgorithms.filterSmartSaplingPositions(level, sorted, seedStack, originSoilPos);
                } else if ((PlantClassifier.isFlower(seedStack) || PlantClassifier.isMushroom(seedStack) || PlantClassifier.isChorusFlower(seedStack)) && FarmingConfig.isSmartFlowerEnabled()) {
                    sorted = PlantingAlgorithms.filterAntiOvercrowdedFloraPositions(level, sorted, originSoilPos, seedStack);
                }
                if (sorted == null || sorted.isEmpty()) {
                    return false;
                }
            }
        }

        final BlockPos originSoilPos = startSoilPos;

        int maxLimit = FarmingManager.getEffectiveBlockLimit(player);
        float exhaustion = FarmingManager.getFoodExhaustion(player);

        ItemStack offHandStack = player.getItemInHand(InteractionHand.OFF_HAND);
        boolean isIntercropping = isSmartPlant
                && FarmingConfig.SMART_INTERCROPPING.get()
                && PlantClassifier.isIntercroppableCrop(seedStack)
                && PlantClassifier.isIntercroppableCrop(offHandStack)
                && !seedStack.is(offHandStack.getItem());

        Direction facing = player.getDirection();
        Item mainSeedItem = seedItem;
        Block mainCropBlock = cropBlock;

        Item offSeedItem = isIntercropping ? offHandStack.getItem() : null;
        Block offCropBlock = isIntercropping ? PlantClassifier.getCropBlock(offHandStack) : null;

        boolean evenIsMain = true;
        if (isIntercropping && offCropBlock != null) {
            evenIsMain = PlantingAlgorithms.determineIntercropPhase(level, originSoilPos, facing, mainCropBlock, offCropBlock);
        }

        boolean alternateOnX = (facing.getAxis() == Direction.Axis.Z);

        // For strictly 2x2 saplings (Dark Oak, Pale Oak), only plant complete 4-sapling groups
        // and never leave partial 1-3 sapling groups that can never grow.
        int effectiveMaxLimit = maxLimit;
        if (!isIntercropping && PlantClassifier.isStrictly2x2Sapling(cropBlock)) {
            int available = player.isCreative() ? maxLimit : countAvailableSeeds(player, hand, seedItem);
            effectiveMaxLimit = (Math.min(available, maxLimit) / 4) * 4;
            if (effectiveMaxLimit < 4) {
                return false;
            }
            List<BlockPos> atomicGroups = new ArrayList<>();
            BlockState defaultSaplingState = cropBlock.defaultBlockState();
            for (int i = 0; i + 3 < sorted.size() && atomicGroups.size() + 4 <= effectiveMaxLimit; i += 4) {
                boolean groupValid = true;
                for (int k = 0; k < 4; k++) {
                    BlockPos pPos = sorted.get(i + k);
                    BlockPos pAbove = pPos.above();
                    BlockState pSoil = level.getBlockState(pPos);
                    BlockState pAboveState = level.getBlockState(pAbove);
                    if (!PlantClassifier.isValidSoilForSeed(seedStack, pSoil, level, pPos)
                            || !FarmingEventHandler.canModifyBlock(player, level, pAbove)
                            || (!pAboveState.isAir() && !pAboveState.canBeReplaced())
                            || !defaultSaplingState.canSurvive(level, pAbove)) {
                        groupValid = false;
                        break;
                    }
                }
                if (groupValid) {
                    for (int k = 0; k < 4; k++) {
                        atomicGroups.add(sorted.get(i + k));
                    }
                }
            }
            if (atomicGroups.isEmpty()) {
                return false;
            }
            sorted = atomicGroups;
        }

        int plantedCount = 0;
        BlockSoundCompat.SoundInfo cropSound = null;

        for (BlockPos soilPos : sorted) {
            if (plantedCount >= effectiveMaxLimit) {
                break;
            }

            boolean useMainCrop = true;
            if (isIntercropping && offCropBlock != null) {
                int rowCoord = alternateOnX ? (soilPos.getX() - originSoilPos.getX()) : (soilPos.getZ() - originSoilPos.getZ());
                useMainCrop = (Math.floorMod(rowCoord, 2) == 0) ? evenIsMain : !evenIsMain;
            }

            Item currentSeedItem = useMainCrop ? mainSeedItem : offSeedItem;
            Block currentCropBlock = useMainCrop ? mainCropBlock : offCropBlock;
            InteractionHand currentHand = useMainCrop ? hand : InteractionHand.OFF_HAND;
            ItemStack currentSeedStack = useMainCrop ? seedStack : offHandStack;

            BlockState soilState = level.getBlockState(soilPos);
            if (!PlantClassifier.isValidSoilForSeed(currentSeedStack, soilState, level, soilPos)) {
                continue;
            }

            BlockPos above = soilPos.above();
            if (PlantClassifier.isSugarCane(currentSeedStack)) {
                int stackSafety = 0;
                while (stackSafety < 16 && PlantClassifier.isSugarCane(level.getBlockState(above))) {
                    above = above.above();
                    stackSafety++;
                }
            }
            if (!FarmingEventHandler.canModifyBlock(player, level, above)) {
                continue;
            }
            BlockState aboveState = level.getBlockState(above);

            if (aboveState.isAir() || aboveState.canBeReplaced()) {
                BlockPlaceContext placeContext = new BlockPlaceContext(new UseOnContext(
                        player, currentHand, new BlockHitResult(Vec3.atCenterOf(above), Direction.UP, soilPos, false)
                ));
                BlockState placeState = currentCropBlock.getStateForPlacement(placeContext);
                if (placeState == null) {
                    placeState = currentCropBlock.defaultBlockState();
                }

                if (currentCropBlock instanceof DoublePlantBlock) {
                    BlockPos upper = above.above();
                    BlockState upperState = level.getBlockState(upper);
                    if (!FarmingEventHandler.canModifyBlock(player, level, upper)
                            || (!upperState.isAir() && !upperState.canBeReplaced())) {
                        continue;
                    }
                }

                if (placeState.canSurvive(level, above)) {
                    if (FarmingManager.consumeSeed(player, currentHand, currentSeedItem)) {
                        if (currentCropBlock instanceof DoublePlantBlock) {
                            DoublePlantBlock.placeAt(level, placeState, above, 3);
                        } else {
                            level.setBlock(above, placeState, 3);
                        }
                        level.gameEvent(player, GameEvent.BLOCK_PLACE, above);

                        cropSound = BlockSoundCompat.get(placeState, level, above, player);
                        boolean audioCascade = FarmingConfig.SATISFYING_AUDIO_CASCADE.get();
                        int soundInterval = audioCascade ? 2 : 4;
                        if (plantedCount % soundInterval == 0 && cropSound.placeSound() != null) {
                            float pitch = audioCascade 
                                    ? (0.8F + Math.min(0.45F, (plantedCount / 32.0F) * 0.45F))
                                    : (cropSound.pitch() * 0.8F);
                            level.playSound(null, above, cropSound.placeSound(), SoundSource.BLOCKS,
                                    (cropSound.volume() + 1.0F) / 2.0F, pitch);
                        }

                        if (audioCascade && level instanceof ServerLevel sl) {
                            sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, above.getX() + 0.5, above.getY() + 0.2, above.getZ() + 0.5, 1, 0.2, 0.1, 0.2, 0.02);
                        }

                        plantedCount++;
                        if (!player.isCreative() && exhaustion > 0) {
                            player.causeFoodExhaustion(exhaustion);
                        }
                    } else if (!isIntercropping) {
                        // Out of seeds! Stop planting in single crop mode
                        break;
                    }
                }
            }
        }

        if (plantedCount > 0) {
            if (cropSound != null && cropSound.placeSound() != null) {
                level.playSound(null, startSoilPos.above(), cropSound.placeSound(), SoundSource.BLOCKS,
                        (cropSound.volume() + 1.0F) / 2.0F, cropSound.pitch() * 0.8F);
            }
            player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), true);
            if (FTBUltimineCompat.isFTBUltimineLoaded() && FTBUltimineCompat.isUltimineActive(player)) {
                FTBUltimineCompat.applyPostUltimineCosts(player, plantedCount);
            }
            ModAdvancements.award(player, ModAdvancements.ROOT);
            if (isIntercropping && plantedCount >= 4) {
                ModAdvancements.award(player, ModAdvancements.CROP_ROTATION);
            }
            if (PlantClassifier.isSapling(seedStack) && plantedCount >= 4) {
                ModAdvancements.award(player, ModAdvancements.LORAX);
            }
            return true;
        }

        return false;
    }

    /**
     * Handles mass planting of Cocoa Beans on horizontal faces of Jungle Logs.
     */
    public static boolean handleMassPlantingCocoa(ServerPlayer player, InteractionHand hand, ItemStack seedStack, BlockPos clickedPos) {
        Level level = player.level();
        Collection<BlockPos> selected = FarmingManager.getSelectedPositions(player, clickedPos);
        List<BlockPos> targetPodPositions = new ArrayList<>();

        if (selected != null && !selected.isEmpty()) {
            for (BlockPos pos : selected) {
                BlockState s = level.getBlockState(pos);
                if (PlantClassifier.isJungleLog(s)) {
                    for (Direction dir : Direction.Plane.HORIZONTAL) {
                        BlockPos podPos = pos.relative(dir);
                        BlockState podState = level.getBlockState(podPos);
                        if (podState.isAir() || podState.canBeReplaced()) {
                            Direction facingToLog = dir.getOpposite();
                            BlockState placeState = Blocks.COCOA.defaultBlockState().setValue(CocoaBlock.FACING, facingToLog);
                            if (placeState.canSurvive(level, podPos) && !targetPodPositions.contains(podPos)) {
                                targetPodPositions.add(podPos);
                            }
                        }
                    }
                }
            }
        }

        if (targetPodPositions.isEmpty()) {
            targetPodPositions.addAll(fallbackCocoaPlantingSearch(level, clickedPos));
        }

        if (targetPodPositions.isEmpty()) {
            return false;
        }

        final BlockPos origin = clickedPos;
        targetPodPositions.sort(Comparator.comparingInt(p -> p.distManhattan(origin)));

        int maxLimit = FarmingManager.getEffectiveBlockLimit(player);
        float exhaustion = FarmingManager.getFoodExhaustion(player);
        int plantedCount = 0;

        for (BlockPos podPos : targetPodPositions) {
            if (plantedCount >= maxLimit) break;
            if (!FarmingEventHandler.canModifyBlock(player, level, podPos)) continue;

            BlockState currentAtPod = level.getBlockState(podPos);
            if (!currentAtPod.isAir() && !currentAtPod.canBeReplaced()) {
                continue;
            }

            Direction facingToLog = null;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (PlantClassifier.isJungleLog(level.getBlockState(podPos.relative(d)))) {
                    facingToLog = d;
                    break;
                }
            }
            if (facingToLog == null) {
                continue;
            }

            BlockState placeState = Blocks.COCOA.defaultBlockState()
                    .setValue(CocoaBlock.FACING, facingToLog)
                    .setValue(CocoaBlock.AGE, 0);

            if (!placeState.canSurvive(level, podPos)) {
                continue;
            }

            if (!FarmingManager.consumeSeed(player, hand, Items.COCOA_BEANS)) {
                break;
            }

            level.setBlock(podPos, placeState, 3);
            level.gameEvent(player, GameEvent.BLOCK_PLACE, podPos);

            BlockSoundCompat.SoundInfo cropSound = BlockSoundCompat.get(placeState, level, podPos, player);
            boolean audioCascade = FarmingConfig.SATISFYING_AUDIO_CASCADE.get();
            int soundInterval = audioCascade ? 2 : 4;
            if (plantedCount % soundInterval == 0 && cropSound.placeSound() != null) {
                float pitch = audioCascade 
                        ? (0.8F + Math.min(0.45F, (plantedCount / 32.0F) * 0.45F))
                        : (cropSound.pitch() * 0.8F);
                level.playSound(null, podPos, cropSound.placeSound(), SoundSource.BLOCKS,
                        (cropSound.volume() + 1.0F) / 2.0F, pitch);
            }

            if (audioCascade && level instanceof ServerLevel sl) {
                sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, podPos.getX() + 0.5, podPos.getY() + 0.5, podPos.getZ() + 0.5, 1, 0.2, 0.2, 0.2, 0.02);
            }

            plantedCount++;
            if (!player.isCreative() && exhaustion > 0) {
                player.causeFoodExhaustion(exhaustion);
            }
        }

        if (plantedCount > 0) {
            player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), true);
            if (FTBUltimineCompat.isFTBUltimineLoaded() && FTBUltimineCompat.isUltimineActive(player)) {
                FTBUltimineCompat.applyPostUltimineCosts(player, plantedCount);
            }
            ModAdvancements.award(player, ModAdvancements.ROOT);
            return true;
        }
        return false;
    }

    public static Collection<BlockPos> fallbackCocoaPlantingSearch(Level level, BlockPos startPos) {
        int maxLimit = FarmingConfig.MAX_BLOCKS.get();
        int radius = FarmingConfig.FARMING_RADIUS.get();

        BlockPos startLog = startPos;
        BlockState st = level.getBlockState(startPos);
        if (st.getBlock() instanceof CocoaBlock) {
            startLog = startPos.relative(st.getValue(CocoaBlock.FACING));
        } else if (!PlantClassifier.isJungleLog(st)) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (PlantClassifier.isJungleLog(level.getBlockState(startPos.relative(d)))) {
                    startLog = startPos.relative(d);
                    break;
                }
            }
            if (!PlantClassifier.isJungleLog(level.getBlockState(startLog))) {
                return Collections.emptyList();
            }
        }

        Queue<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visitedLogs = new HashSet<>();
        Set<BlockPos> validPodSet = new LinkedHashSet<>();

        queue.add(startLog);
        visitedLogs.add(startLog);

        while (!queue.isEmpty() && validPodSet.size() < maxLimit) {
            BlockPos logPos = queue.poll();
            if (!level.isLoaded(logPos)) continue;

            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos podPos = logPos.relative(dir);
                BlockState podState = level.getBlockState(podPos);
                if (podState.isAir() || podState.canBeReplaced()) {
                    Direction facingToLog = dir.getOpposite();
                    BlockState placeState = Blocks.COCOA.defaultBlockState().setValue(CocoaBlock.FACING, facingToLog);
                    if (placeState.canSurvive(level, podPos) && validPodSet.add(podPos)) {
                        if (validPodSet.size() >= maxLimit) {
                            break;
                        }
                    }
                }
            }

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos nextLog = logPos.offset(dx, dy, dz);
                        if (visitedLogs.contains(nextLog)) continue;
                        if (Math.abs(nextLog.getX() - startLog.getX()) > radius
                                || Math.abs(nextLog.getZ() - startLog.getZ()) > radius
                                || Math.abs(nextLog.getY() - startLog.getY()) > 16) {
                            continue;
                        }
                        if (PlantClassifier.isJungleLog(level.getBlockState(nextLog))) {
                            visitedLogs.add(nextLog);
                            queue.add(nextLog);
                        }
                    }
                }
            }
        }

        final BlockPos origin = startPos;
        List<BlockPos> validPodSpots = new ArrayList<>(validPodSet);
        validPodSpots.sort(Comparator.comparingInt(p -> p.distManhattan(origin)));
        return validPodSpots;
    }

    public static Collection<BlockPos> fallbackPlantingSearch(Level level, BlockPos startSoilPos, ItemStack seedStack, boolean applySmartPlant) {
        if (PlantClassifier.isCocoaBean(seedStack)) {
            return fallbackCocoaPlantingSearch(level, startSoilPos);
        }

        int maxLimit = FarmingConfig.MAX_BLOCKS.get();
        int radius = FarmingConfig.FARMING_RADIUS.get();
        Queue<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        List<BlockPos> result = new ArrayList<>();

        BlockState startState = level.getBlockState(startSoilPos);
        BlockPos actualSoil = startSoilPos;
        if (!PlantClassifier.isValidSoilForSeed(seedStack, startState, level, startSoilPos)) {
            if (PlantClassifier.isValidSoilForSeed(seedStack, level.getBlockState(startSoilPos.below()), level, startSoilPos.below())) {
                actualSoil = startSoilPos.below();
                startState = level.getBlockState(actualSoil);
            } else {
                return Collections.emptyList();
            }
        }

        boolean isSoulSandTarget = PlantClassifier.isSoulSand(startState);
        boolean isFarmlandTarget = PlantClassifier.isFarmland(startState);
        boolean isSoilTarget = PlantClassifier.isValidSoilForSeed(seedStack, startState, level, actualSoil);

        queue.add(actualSoil);
        visited.add(actualSoil);

        while (!queue.isEmpty() && result.size() < maxLimit) {
            BlockPos current = queue.poll();
            if (!level.isLoaded(current)) continue;

            // If space above is air or replaceable, add to result
            BlockPos above = current.above();
            BlockState aboveState = level.getBlockState(above);
            if (aboveState.isAir() || aboveState.canBeReplaced()) {
                result.add(current);
            }

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos next = current.offset(dx, dy, dz);
                        if (visited.contains(next)) continue;
                        if (Math.abs(next.getX() - actualSoil.getX()) > radius
                                || Math.abs(next.getZ() - actualSoil.getZ()) > radius
                                || Math.abs(next.getY() - actualSoil.getY()) > 2) {
                            continue;
                        }

                        BlockState nextState = level.getBlockState(next);
                        boolean matches = false;
                        if (isSoulSandTarget && PlantClassifier.isSoulSand(nextState)) {
                            matches = true;
                        } else if (isFarmlandTarget && PlantClassifier.isFarmland(nextState)) {
                            matches = true;
                        } else if (isSoilTarget && PlantClassifier.isValidSoilForSeed(seedStack, nextState, level, next)) {
                            if (nextState.is(startState.getBlock())
                                    || (startState.is(BlockTags.DIRT) && nextState.is(BlockTags.DIRT))
                                    || (startState.is(BlockTags.SAND) && nextState.is(BlockTags.SAND))
                                    || (PlantClassifier.isSugarCane(seedStack) && (nextState.is(BlockTags.DIRT) || nextState.is(BlockTags.SAND) || PlantClassifier.isSugarCane(nextState)))
                                    || (seedStack.is(Items.BAMBOO) && nextState.is(BlockTags.SUPPORTS_BAMBOO))
                                    || (PlantClassifier.isChorusFlower(seedStack) && nextState.is(Blocks.END_STONE))
                                    || (PlantClassifier.isMushroom(seedStack) && (nextState.is(BlockTags.DIRT) || nextState.is(BlockTags.NYLIUM) || nextState.is(Blocks.MYCELIUM) || nextState.is(Blocks.PODZOL)))) {
                                matches = true;
                            }
                        }

                        if (matches) {
                            visited.add(next);
                            queue.add(next);
                        }
                    }
                }
            }
        }

        if (applySmartPlant) {
            if (PlantClassifier.isCactus(seedStack)) {
                result = PlantingAlgorithms.filterOptimalCactusPositions(level, result, actualSoil);
            } else if (PlantClassifier.isFruitSeed(seedStack) && FarmingConfig.SMART_MELON_PUMPKIN_PLANTING.get()) {
                result = PlantingAlgorithms.filterOptimalFruitStemPositions(level, result, actualSoil);
            } else if (PlantClassifier.isSapling(seedStack) && FarmingConfig.isSmartSaplingEnabled()) {
                result = PlantingAlgorithms.filterSmartSaplingPositions(level, result, seedStack, actualSoil);
            } else if ((PlantClassifier.isFlower(seedStack) || PlantClassifier.isMushroom(seedStack) || PlantClassifier.isChorusFlower(seedStack)) && FarmingConfig.isSmartFlowerEnabled()) {
                result = PlantingAlgorithms.filterAntiOvercrowdedFloraPositions(level, result, actualSoil, seedStack);
            }
        }

        return result;
    }

    public static Collection<BlockPos> fallbackPlantingSearch(Level level, BlockPos startSoilPos, ItemStack seedStack) {
        return fallbackPlantingSearch(level, startSoilPos, seedStack, true);
    }

    public static Collection<BlockPos> fallbackPlantingSearch(Level level, BlockPos startFarmPos) {
        return fallbackPlantingSearch(level, startFarmPos, ItemStack.EMPTY, true);
    }

    public static Collection<BlockPos> filterSelectedPlantingPositions(
            Level level,
            Collection<BlockPos> candidateBlocks,
            BlockPos clickedSoilPos,
            ItemStack seedStack,
            boolean applySmartPlant
    ) {
        if (candidateBlocks == null || candidateBlocks.isEmpty() || level == null || seedStack.isEmpty()) {
            return Collections.emptyList();
        }

        if (PlantClassifier.isCocoaBean(seedStack)) {
            return filterSelectedCocoaPositions(level, candidateBlocks, clickedSoilPos);
        }

        // 1. Identify valid soil positions within candidateBlocks
        // Companion mods may select either the soil block itself OR the space/plant block above it.
        Set<BlockPos> validSoils = new LinkedHashSet<>();
        for (BlockPos pos : candidateBlocks) {
            BlockState state = level.getBlockState(pos);
            // Case A: pos is the soil itself
            if (PlantClassifier.isValidSoilForSeed(seedStack, state, level, pos)) {
                BlockPos above = pos.above();
                BlockState aboveState = level.getBlockState(above);
                if (aboveState.isAir() || aboveState.canBeReplaced()) {
                    validSoils.add(pos);
                }
            }
            // Case B: pos is the air/plant space above soil
            else if (state.isAir() || state.canBeReplaced()) {
                BlockPos below = pos.below();
                BlockState belowState = level.getBlockState(below);
                if (PlantClassifier.isValidSoilForSeed(seedStack, belowState, level, below)) {
                    validSoils.add(below);
                }
            }
        }

        if (validSoils.isEmpty()) {
            return Collections.emptyList();
        }

        // 2. Sort by distance from origin clicked soil
        List<BlockPos> sorted = new ArrayList<>(validSoils);
        if (clickedSoilPos != null) {
            sorted.sort(Comparator.comparingInt(p -> p.distManhattan(clickedSoilPos)));
        }

        // 3. Apply companion block limit if lower than candidate count
        int maxLimit = LiteMinerCompat.isLiteMinerLoaded()
                ? LiteMinerCompat.getEffectiveBlockLimit()
                : FarmingConfig.MAX_BLOCKS.get();
        if (sorted.size() > maxLimit) {
            sorted = new ArrayList<>(sorted.subList(0, maxLimit));
        }

        // 4. Apply smart planting algorithms if enabled
        if (applySmartPlant) {
            if (PlantClassifier.isCactus(seedStack)) {
                sorted = PlantingAlgorithms.filterOptimalCactusPositions(level, sorted, clickedSoilPos);
            } else if (PlantClassifier.isFruitSeed(seedStack) && FarmingConfig.SMART_MELON_PUMPKIN_PLANTING.get()) {
                sorted = PlantingAlgorithms.filterOptimalFruitStemPositions(level, sorted, clickedSoilPos);
            } else if (PlantClassifier.isSapling(seedStack) && FarmingConfig.isSmartSaplingEnabled()) {
                sorted = PlantingAlgorithms.filterSmartSaplingPositions(level, sorted, seedStack, clickedSoilPos);
            } else if ((PlantClassifier.isFlower(seedStack) || PlantClassifier.isMushroom(seedStack) || PlantClassifier.isChorusFlower(seedStack)) && FarmingConfig.isSmartFlowerEnabled()) {
                sorted = PlantingAlgorithms.filterAntiOvercrowdedFloraPositions(level, sorted, clickedSoilPos, seedStack);
            }
        }

        return sorted != null ? sorted : Collections.emptyList();
    }

    public static Collection<BlockPos> filterSelectedCocoaPositions(Level level, Collection<BlockPos> candidateBlocks, BlockPos clickedPos) {
        List<BlockPos> targetPodPositions = new ArrayList<>();
        for (BlockPos pos : candidateBlocks) {
            BlockState s = level.getBlockState(pos);
            if (PlantClassifier.isJungleLog(s)) {
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    BlockPos podPos = pos.relative(dir);
                    BlockState podState = level.getBlockState(podPos);
                    if (podState.isAir() || podState.canBeReplaced()) {
                        Direction facingToLog = dir.getOpposite();
                        BlockState placeState = Blocks.COCOA.defaultBlockState().setValue(CocoaBlock.FACING, facingToLog);
                        if (placeState.canSurvive(level, podPos) && !targetPodPositions.contains(podPos)) {
                            targetPodPositions.add(podPos);
                        }
                    }
                }
            } else if (s.getBlock() instanceof CocoaBlock) {
                if (!targetPodPositions.contains(pos)) {
                    targetPodPositions.add(pos);
                }
            }
        }
        if (clickedPos != null) {
            targetPodPositions.sort(Comparator.comparingInt(p -> p.distManhattan(clickedPos)));
        }
        int maxLimit = LiteMinerCompat.isLiteMinerLoaded()
                ? LiteMinerCompat.getEffectiveBlockLimit()
                : FarmingConfig.MAX_BLOCKS.get();
        if (targetPodPositions.size() > maxLimit) {
            return targetPodPositions.subList(0, maxLimit);
        }
        return targetPodPositions;
    }

    private static int countAvailableSeeds(ServerPlayer player, InteractionHand hand, Item seedItem) {
        int total = 0;
        ItemStack held = player.getItemInHand(hand);
        if (!held.isEmpty() && held.is(seedItem)) {
            total += held.getCount();
        }
        if (FarmingConfig.PULL_FROM_INVENTORY.get()) {
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack invStack = player.getInventory().getItem(i);
                if (!invStack.isEmpty() && invStack.is(seedItem) && invStack != held) {
                    total += invStack.getCount();
                }
            }
        }
        return total;
    }
}
