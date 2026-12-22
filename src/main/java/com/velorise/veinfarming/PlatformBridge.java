//? if fabric && >=26.3 {
package com.velorise.veinfarming;

import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.PlayerInventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
//? if <26.4 {
import net.minecraft.world.level.block.SoundType;
//?}
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

public final class PlatformBridge {
    private static final TagKey<Item> C_HOES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/hoes"));

    private PlatformBridge() {}

    public static boolean isModLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    public static boolean isDirectWaterBucket(ItemStack stack) {
        return stack.is(Items.WATER_BUCKET) || stack.is(PlantClassifier.C_WATER_BUCKETS);
    }

    public static boolean hasFluidWater(ItemStack stack) {
        try {
            var storage = FluidStorage.ITEM.find(stack, ContainerItemContext.withConstant(stack));
            if (storage != null) {
                for (var view : storage) {
                    if (view.getResource().isOf(Fluids.WATER) && view.getAmount() >= FluidConstants.BUCKET) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static int getWaterBuckets(ItemStack stack) {
        if (isDirectWaterBucket(stack)) {
            return stack.getCount();
        }
        int count = 0;
        try {
            var storage = FluidStorage.ITEM.find(stack, ContainerItemContext.withConstant(stack));
            if (storage != null) {
                for (var view : storage) {
                    if (view.getResource().isOf(Fluids.WATER)) {
                        count += (int) (view.getAmount() / FluidConstants.BUCKET);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return count;
    }

    public static boolean drainOneFluidWaterOffhand(Player player, ItemStack stack) {
        if (isDirectWaterBucket(stack)) return false;
        try {
            var context = ContainerItemContext.ofPlayerHand(player, InteractionHand.OFF_HAND);
            var storage = FluidStorage.ITEM.find(stack, context);
            if (storage != null) {
                try (Transaction tx = Transaction.openOuter()) {
                    long extracted = storage.extract(FluidVariant.of(Fluids.WATER), FluidConstants.BUCKET, tx);
                    if (extracted >= FluidConstants.BUCKET) {
                        tx.commit();
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean drainOneFluidWaterSlot(Player player, int slotIndex, ItemStack stack) {
        if (isDirectWaterBucket(stack)) return false;
        try {
            var slot = PlayerInventoryStorage.of(player).getSlot(slotIndex);
            var context = ContainerItemContext.ofPlayerSlot(player, slot);
            var storage = FluidStorage.ITEM.find(stack, context);
            if (storage != null) {
                try (Transaction tx = Transaction.openOuter()) {
                    long extracted = storage.extract(FluidVariant.of(Fluids.WATER), FluidConstants.BUCKET, tx);
                    if (extracted >= FluidConstants.BUCKET) {
                        tx.commit();
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean isHoe(ItemStack stack) {
        return stack.is(ItemTags.HOES) || stack.is(C_HOES);
    }

    public static BlockState getTilledState(Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state) {
        if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.DIRT_PATH)) {
            return Blocks.FARMLAND.defaultBlockState();
        }
        if (state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT)) {
            return Blocks.DIRT.defaultBlockState();
        }
        return null;
    }

    public static boolean applyBoneMeal(ItemStack stack, Level level, BlockPos pos, Player player) {
        return BoneMealItem.growCrop(stack, level, pos);
    }

//? if <26.4 {
    public static SoundType getSoundType(BlockState state, Level level, BlockPos pos, Entity entity) {
        return state.getSoundType();
    }
//?}
}
//?} elif fabric {
//package com.velorise.veinfarming;
//
//import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
//import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
//import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
//import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
//import net.fabricmc.fabric.api.transfer.v1.item.PlayerInventoryStorage;
//import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
//import net.fabricmc.loader.api.FabricLoader;
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.registries.Registries;
//import net.minecraft.resources.Identifier;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.tags.TagKey;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.BoneMealItem;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.item.Item;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.level.block.SoundType;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.world.level.material.Fluids;
//
//public final class PlatformBridge {
//    private static final TagKey<Item> C_HOES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/hoes"));
//
//    private PlatformBridge() {}
//
//    public static boolean isModLoaded(String modId) {
//        return FabricLoader.getInstance().isModLoaded(modId);
//    }
//
//    public static boolean isDirectWaterBucket(ItemStack stack) {
//        return stack.is(Items.WATER_BUCKET) || stack.is(PlantClassifier.C_WATER_BUCKETS);
//    }
//
//    public static boolean hasFluidWater(ItemStack stack) {
//        try {
//            var storage = FluidStorage.ITEM.find(stack, ContainerItemContext.withConstant(stack));
//            if (storage != null) {
//                for (var view : storage) {
//                    if (view.getResource().isOf(Fluids.WATER) && view.getAmount() >= FluidConstants.BUCKET) {
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static int getWaterBuckets(ItemStack stack) {
//        if (isDirectWaterBucket(stack)) {
//            return stack.getCount();
//        }
//        int count = 0;
//        try {
//            var storage = FluidStorage.ITEM.find(stack, ContainerItemContext.withConstant(stack));
//            if (storage != null) {
//                for (var view : storage) {
//                    if (view.getResource().isOf(Fluids.WATER)) {
//                        count += (int) (view.getAmount() / FluidConstants.BUCKET);
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return count;
//    }
//
//    public static boolean drainOneFluidWaterOffhand(Player player, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            var context = ContainerItemContext.ofPlayerHand(player, InteractionHand.OFF_HAND);
//            var storage = FluidStorage.ITEM.find(stack, context);
//            if (storage != null) {
//                try (Transaction tx = Transaction.openOuter()) {
//                    long extracted = storage.extract(FluidVariant.of(Fluids.WATER), FluidConstants.BUCKET, tx);
//                    if (extracted >= FluidConstants.BUCKET) {
//                        tx.commit();
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static boolean drainOneFluidWaterSlot(Player player, int slotIndex, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            var slot = PlayerInventoryStorage.of(player).getSlot(slotIndex);
//            var context = ContainerItemContext.ofPlayerSlot(player, slot);
//            var storage = FluidStorage.ITEM.find(stack, context);
//            if (storage != null) {
//                try (Transaction tx = Transaction.openOuter()) {
//                    long extracted = storage.extract(FluidVariant.of(Fluids.WATER), FluidConstants.BUCKET, tx);
//                    if (extracted >= FluidConstants.BUCKET) {
//                        tx.commit();
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        return stack.getItem() instanceof HoeItem || stack.is(ItemTags.HOES) || stack.is(C_HOES);
//    }
//
//    public static BlockState getTilledState(Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state) {
//        if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.DIRT_PATH)) {
//            return Blocks.FARMLAND.defaultBlockState();
//        }
//        if (state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT)) {
//            return Blocks.DIRT.defaultBlockState();
//        }
//        return null;
//    }
//
//    public static boolean applyBoneMeal(ItemStack stack, Level level, BlockPos pos, Player player) {
//        return BoneMealItem.growCrop(stack, level, pos);
//    }
//
//    public static SoundType getSoundType(BlockState state, Level level, BlockPos pos, Entity entity) {
//        return state.getSoundType();
//    }
//}
//?} elif neoforge && >=26.4 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.BoneMealItem;
//import net.minecraft.core.registries.Registries;
//import net.minecraft.resources.Identifier;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.tags.TagKey;
//import net.minecraft.world.item.Item;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.item.context.UseOnContext;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.world.level.material.Fluids;
//import net.minecraft.world.phys.BlockHitResult;
//import net.minecraft.world.phys.Vec3;
//import net.neoforged.fml.ModList;
//import net.neoforged.neoforge.capabilities.Capabilities;
//import net.neoforged.neoforge.transfer.ResourceHandler;
//import net.neoforged.neoforge.transfer.access.ItemAccess;
//import net.neoforged.neoforge.transfer.fluid.FluidResource;
//import net.neoforged.neoforge.transfer.item.PlayerInventoryWrapper;
//import net.neoforged.neoforge.transfer.transaction.Transaction;
//
//public final class PlatformBridge {
//    private static final int BUCKET_VOLUME = 1000;
//
//    private PlatformBridge() {}
//
//    public static boolean isModLoaded(String modId) {
//        return ModList.get().isLoaded(modId);
//    }
//
//    public static boolean isDirectWaterBucket(ItemStack stack) {
//        return stack.is(Items.WATER_BUCKET) || stack.is(PlantClassifier.C_WATER_BUCKETS);
//    }
//
//    public static boolean hasFluidWater(ItemStack stack) {
//        if (stack == null || stack.isEmpty()) return false;
//        try {
//            ResourceHandler<FluidResource> fluidHandler = ItemAccess.forStack(stack).getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                FluidResource water = FluidResource.of(Fluids.WATER);
//                for (int i = 0; i < fluidHandler.size(); i++) {
//                    if (water.equals(fluidHandler.getResource(i)) && fluidHandler.getAmountAsLong(i) >= BUCKET_VOLUME) {
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static int getWaterBuckets(ItemStack stack) {
//        if (stack == null || stack.isEmpty()) return 0;
//        if (isDirectWaterBucket(stack)) {
//            return stack.getCount();
//        }
//        int count = 0;
//        try {
//            ResourceHandler<FluidResource> fluidHandler = ItemAccess.forStack(stack).getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                FluidResource water = FluidResource.of(Fluids.WATER);
//                for (int i = 0; i < fluidHandler.size(); i++) {
//                    if (water.equals(fluidHandler.getResource(i))) {
//                        count += (int) (fluidHandler.getAmountAsLong(i) / BUCKET_VOLUME);
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return count;
//    }
//
//    public static boolean drainOneFluidWaterOffhand(Player player, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            ItemAccess access = ItemAccess.forPlayerInteraction(player, InteractionHand.OFF_HAND).oneByOne();
//            ResourceHandler<FluidResource> fluidHandler = access.getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                try (Transaction tx = Transaction.openRoot()) {
//                    int extracted = fluidHandler.extract(FluidResource.of(Fluids.WATER), BUCKET_VOLUME, tx);
//                    if (extracted >= BUCKET_VOLUME) {
//                        tx.commit();
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static boolean drainOneFluidWaterSlot(Player player, int slotIndex, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            ItemAccess access = ItemAccess.forHandlerIndex(PlayerInventoryWrapper.of(player), slotIndex).oneByOne();
//            ResourceHandler<FluidResource> fluidHandler = access.getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                try (Transaction tx = Transaction.openRoot()) {
//                    int extracted = fluidHandler.extract(FluidResource.of(Fluids.WATER), BUCKET_VOLUME, tx);
//                    if (extracted >= BUCKET_VOLUME) {
//                        tx.commit();
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    private static final TagKey<Item> C_HOES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/hoes"));
//
//    public static boolean isHoe(ItemStack stack) {
//        return stack.is(ItemTags.HOES) || stack.is(C_HOES);
//    }
//
//    public static BlockState getTilledState(Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state) {
//        if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.DIRT_PATH)) {
//            return Blocks.FARMLAND.defaultBlockState();
//        }
//        if (state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT)) {
//            return Blocks.DIRT.defaultBlockState();
//        }
//        return null;
//    }
//
//    public static boolean applyBoneMeal(ItemStack stack, Level level, BlockPos pos, Player player) {
//        return BoneMealItem.applyBonemeal(stack, level, pos, player);
//    }
//}
//?} elif neoforge && >=26.3 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.BoneMealItem;
//import net.minecraft.core.registries.Registries;
//import net.minecraft.resources.Identifier;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.tags.TagKey;
//import net.minecraft.world.item.Item;
//import net.minecraft.world.level.block.Blocks;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.item.context.UseOnContext;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.SoundType;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.world.level.material.Fluids;
//import net.minecraft.world.phys.BlockHitResult;
//import net.minecraft.world.phys.Vec3;
//import net.neoforged.fml.ModList;
//import net.neoforged.neoforge.capabilities.Capabilities;
//import net.neoforged.neoforge.fluids.FluidType;
//import net.neoforged.neoforge.transfer.ResourceHandler;
//import net.neoforged.neoforge.transfer.access.ItemAccess;
//import net.neoforged.neoforge.transfer.fluid.FluidResource;
//import net.neoforged.neoforge.transfer.item.PlayerInventoryWrapper;
//import net.neoforged.neoforge.transfer.transaction.Transaction;
//
//public final class PlatformBridge {
//    private PlatformBridge() {}
//
//    public static boolean isModLoaded(String modId) {
//        return ModList.get().isLoaded(modId);
//    }
//
//    public static boolean isDirectWaterBucket(ItemStack stack) {
//        return stack.is(Items.WATER_BUCKET) || stack.is(PlantClassifier.C_WATER_BUCKETS);
//    }
//
//    public static boolean hasFluidWater(ItemStack stack) {
//        if (stack == null || stack.isEmpty()) return false;
//        try {
//            ResourceHandler<FluidResource> fluidHandler = ItemAccess.forStack(stack).getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                FluidResource water = FluidResource.of(Fluids.WATER);
//                for (int i = 0; i < fluidHandler.size(); i++) {
//                    if (water.equals(fluidHandler.getResource(i)) && fluidHandler.getAmountAsLong(i) >= FluidType.BUCKET_VOLUME) {
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static int getWaterBuckets(ItemStack stack) {
//        if (stack == null || stack.isEmpty()) return 0;
//        if (isDirectWaterBucket(stack)) {
//            return stack.getCount();
//        }
//        int count = 0;
//        try {
//            ResourceHandler<FluidResource> fluidHandler = ItemAccess.forStack(stack).getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                FluidResource water = FluidResource.of(Fluids.WATER);
//                for (int i = 0; i < fluidHandler.size(); i++) {
//                    if (water.equals(fluidHandler.getResource(i))) {
//                        count += (int) (fluidHandler.getAmountAsLong(i) / FluidType.BUCKET_VOLUME);
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return count;
//    }
//
//    public static boolean drainOneFluidWaterOffhand(Player player, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            ItemAccess access = ItemAccess.forPlayerInteraction(player, InteractionHand.OFF_HAND).oneByOne();
//            ResourceHandler<FluidResource> fluidHandler = access.getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                try (Transaction tx = Transaction.openRoot()) {
//                    int extracted = fluidHandler.extract(FluidResource.of(Fluids.WATER), FluidType.BUCKET_VOLUME, tx);
//                    if (extracted >= FluidType.BUCKET_VOLUME) {
//                        tx.commit();
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static boolean drainOneFluidWaterSlot(Player player, int slotIndex, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            ItemAccess access = ItemAccess.forHandlerIndex(PlayerInventoryWrapper.of(player), slotIndex).oneByOne();
//            ResourceHandler<FluidResource> fluidHandler = access.getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                try (Transaction tx = Transaction.openRoot()) {
//                    int extracted = fluidHandler.extract(FluidResource.of(Fluids.WATER), FluidType.BUCKET_VOLUME, tx);
//                    if (extracted >= FluidType.BUCKET_VOLUME) {
//                        tx.commit();
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    private static final TagKey<Item> C_HOES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/hoes"));
//
//    public static boolean isHoe(ItemStack stack) {
//        return stack.is(ItemTags.HOES) || stack.is(C_HOES);
//    }
//
//    public static BlockState getTilledState(Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state) {
//        if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.DIRT_PATH)) {
//            return Blocks.FARMLAND.defaultBlockState();
//        }
//        if (state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT)) {
//            return Blocks.DIRT.defaultBlockState();
//        }
//        return null;
//    }
//
//    public static boolean applyBoneMeal(ItemStack stack, Level level, BlockPos pos, Player player) {
//        return BoneMealItem.applyBonemeal(stack, level, pos, player);
//    }
//
//    public static SoundType getSoundType(BlockState state, Level level, BlockPos pos, Entity entity) {
//        if (level != null && pos != null) {
//            return state.getSoundType(level, pos, entity);
//        }
//        return state.getSoundType();
//    }
//}
//?} elif neoforge && >=1.21.11 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.BoneMealItem;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.item.context.UseOnContext;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.SoundType;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.world.level.material.Fluids;
//import net.minecraft.world.phys.BlockHitResult;
//import net.minecraft.world.phys.Vec3;
//import net.neoforged.fml.ModList;
//import net.neoforged.neoforge.capabilities.Capabilities;
//import net.neoforged.neoforge.common.ItemAbilities;
//import net.neoforged.neoforge.fluids.FluidType;
//import net.neoforged.neoforge.transfer.ResourceHandler;
//import net.neoforged.neoforge.transfer.access.ItemAccess;
//import net.neoforged.neoforge.transfer.fluid.FluidResource;
//import net.neoforged.neoforge.transfer.item.PlayerInventoryWrapper;
//import net.neoforged.neoforge.transfer.transaction.Transaction;
//
//public final class PlatformBridge {
//    private PlatformBridge() {}
//
//    public static boolean isModLoaded(String modId) {
//        return ModList.get().isLoaded(modId);
//    }
//
//    public static boolean isDirectWaterBucket(ItemStack stack) {
//        return stack.is(Items.WATER_BUCKET) || stack.is(PlantClassifier.C_WATER_BUCKETS);
//    }
//
//    public static boolean hasFluidWater(ItemStack stack) {
//        if (stack == null || stack.isEmpty()) return false;
//        try {
//            ResourceHandler<FluidResource> fluidHandler = ItemAccess.forStack(stack).getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                FluidResource water = FluidResource.of(Fluids.WATER);
//                for (int i = 0; i < fluidHandler.size(); i++) {
//                    if (water.equals(fluidHandler.getResource(i)) && fluidHandler.getAmountAsLong(i) >= FluidType.BUCKET_VOLUME) {
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static int getWaterBuckets(ItemStack stack) {
//        if (stack == null || stack.isEmpty()) return 0;
//        if (isDirectWaterBucket(stack)) {
//            return stack.getCount();
//        }
//        int count = 0;
//        try {
//            ResourceHandler<FluidResource> fluidHandler = ItemAccess.forStack(stack).getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                FluidResource water = FluidResource.of(Fluids.WATER);
//                for (int i = 0; i < fluidHandler.size(); i++) {
//                    if (water.equals(fluidHandler.getResource(i))) {
//                        count += (int) (fluidHandler.getAmountAsLong(i) / FluidType.BUCKET_VOLUME);
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return count;
//    }
//
//    public static boolean drainOneFluidWaterOffhand(Player player, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            ItemAccess access = ItemAccess.forPlayerInteraction(player, InteractionHand.OFF_HAND).oneByOne();
//            ResourceHandler<FluidResource> fluidHandler = access.getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                try (Transaction tx = Transaction.openRoot()) {
//                    int extracted = fluidHandler.extract(FluidResource.of(Fluids.WATER), FluidType.BUCKET_VOLUME, tx);
//                    if (extracted >= FluidType.BUCKET_VOLUME) {
//                        tx.commit();
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static boolean drainOneFluidWaterSlot(Player player, int slotIndex, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            ItemAccess access = ItemAccess.forHandlerIndex(PlayerInventoryWrapper.of(player), slotIndex).oneByOne();
//            ResourceHandler<FluidResource> fluidHandler = access.getCapability(Capabilities.Fluid.ITEM);
//            if (fluidHandler != null) {
//                try (Transaction tx = Transaction.openRoot()) {
//                    int extracted = fluidHandler.extract(FluidResource.of(Fluids.WATER), FluidType.BUCKET_VOLUME, tx);
//                    if (extracted >= FluidType.BUCKET_VOLUME) {
//                        tx.commit();
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        return stack.canPerformAction(ItemAbilities.HOE_TILL) || stack.getItem() instanceof HoeItem;
//    }
//
//    public static BlockState getTilledState(Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state) {
//        UseOnContext context = new UseOnContext(player, hand, new BlockHitResult(
//                Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false
//        ));
//        return state.getToolModifiedState(context, ItemAbilities.HOE_TILL, false);
//    }
//
//    public static boolean applyBoneMeal(ItemStack stack, Level level, BlockPos pos, Player player) {
//        return BoneMealItem.applyBonemeal(stack, level, pos, player);
//    }
//
//    public static SoundType getSoundType(BlockState state, Level level, BlockPos pos, Entity entity) {
//        if (level != null && pos != null) {
//            return state.getSoundType(level, pos, entity);
//        }
//        return state.getSoundType();
//    }
//}
//?} elif neoforge {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.BoneMealItem;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.item.context.UseOnContext;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.SoundType;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.world.level.material.Fluids;
//import net.minecraft.world.phys.BlockHitResult;
//import net.minecraft.world.phys.Vec3;
//import net.neoforged.fml.ModList;
//import net.neoforged.neoforge.capabilities.Capabilities;
//import net.neoforged.neoforge.common.ItemAbilities;
//import net.neoforged.neoforge.fluids.capability.IFluidHandler;
//
//public final class PlatformBridge {
//    private PlatformBridge() {}
//
//    public static boolean isModLoaded(String modId) {
//        return ModList.get().isLoaded(modId);
//    }
//
//    public static boolean isDirectWaterBucket(ItemStack stack) {
//        return stack.is(Items.WATER_BUCKET) || stack.is(PlantClassifier.C_WATER_BUCKETS);
//    }
//
//    public static boolean hasFluidWater(ItemStack stack) {
//        var fluidHandler = stack.getCapability(Capabilities.FluidHandler.ITEM);
//        if (fluidHandler != null) {
//            for (int i = 0; i < fluidHandler.getTanks(); i++) {
//                var fluidStack = fluidHandler.getFluidInTank(i);
//                if (!fluidStack.isEmpty() && fluidStack.getFluid().isSame(Fluids.WATER) && fluidStack.getAmount() >= 1000) {
//                    return true;
//                }
//            }
//        }
//        return false;
//    }
//
//    public static int getWaterBuckets(ItemStack stack) {
//        if (isDirectWaterBucket(stack)) {
//            return stack.getCount();
//        }
//        var fluidHandler = stack.getCapability(Capabilities.FluidHandler.ITEM);
//        int count = 0;
//        if (fluidHandler != null) {
//            for (int t = 0; t < fluidHandler.getTanks(); t++) {
//                var fluid = fluidHandler.getFluidInTank(t);
//                if (!fluid.isEmpty() && fluid.getFluid().isSame(Fluids.WATER)) {
//                    count += fluid.getAmount() / 1000;
//                }
//            }
//        }
//        return count;
//    }
//
//    public static boolean drainOneFluidWaterOffhand(Player player, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        var fluidHandler = stack.getCapability(Capabilities.FluidHandler.ITEM);
//        if (fluidHandler != null) {
//            var drained = fluidHandler.drain(1000, IFluidHandler.FluidAction.EXECUTE);
//            if (!drained.isEmpty() && drained.getAmount() >= 1000) {
//                player.setItemInHand(InteractionHand.OFF_HAND, fluidHandler.getContainer());
//                return true;
//            }
//        }
//        return false;
//    }
//
//    public static boolean drainOneFluidWaterSlot(Player player, int slotIndex, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        var fluidHandler = stack.getCapability(Capabilities.FluidHandler.ITEM);
//        if (fluidHandler != null) {
//            var drained = fluidHandler.drain(1000, IFluidHandler.FluidAction.EXECUTE);
//            if (!drained.isEmpty() && drained.getAmount() >= 1000) {
//                player.getInventory().setItem(slotIndex, fluidHandler.getContainer());
//                return true;
//            }
//        }
//        return false;
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        return stack.canPerformAction(ItemAbilities.HOE_TILL) || stack.getItem() instanceof HoeItem;
//    }
//
//    public static BlockState getTilledState(Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state) {
//        UseOnContext context = new UseOnContext(player, hand, new BlockHitResult(
//                Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false
//        ));
//        return state.getToolModifiedState(context, ItemAbilities.HOE_TILL, false);
//    }
//
//    public static boolean applyBoneMeal(ItemStack stack, Level level, BlockPos pos, Player player) {
//        return BoneMealItem.applyBonemeal(stack, level, pos, player);
//    }
//
//    public static SoundType getSoundType(BlockState state, Level level, BlockPos pos, Entity entity) {
//        if (level != null && pos != null) {
//            return state.getSoundType(level, pos, entity);
//        }
//        return state.getSoundType();
//    }
//}
//?} elif forge && >=1.21.11 {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.registries.Registries;
//import net.minecraft.resources.Identifier;
//import net.minecraft.tags.ItemTags;
//import net.minecraft.tags.TagKey;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.BoneMealItem;
//import net.minecraft.world.item.Item;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.Blocks;
////? if <26.4 {
//import net.minecraft.world.level.block.SoundType;
////?}
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.world.level.material.Fluids;
//import net.minecraftforge.common.capabilities.ForgeCapabilities;
//import net.minecraftforge.fluids.capability.IFluidHandler;
//import net.minecraftforge.fml.ModList;
//
//public final class PlatformBridge {
//    private static final TagKey<Item> C_HOES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/hoes"));
//
//    private PlatformBridge() {}
//
//    public static boolean isModLoaded(String modId) {
//        return ModList.isLoaded(modId);
//    }
//
//    public static boolean isDirectWaterBucket(ItemStack stack) {
//        return stack.is(Items.WATER_BUCKET) || stack.is(PlantClassifier.C_WATER_BUCKETS);
//    }
//
//    public static boolean hasFluidWater(ItemStack stack) {
//        if (stack == null || stack.isEmpty()) return false;
//        try {
//            var fluidHandler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).orElse(null);
//            if (fluidHandler != null) {
//                for (int i = 0; i < fluidHandler.getTanks(); i++) {
//                    var fluidStack = fluidHandler.getFluidInTank(i);
//                    //? if >=26.4 {
//                    //if (!fluidStack.isEmpty() && fluidStack.getFluid() == Fluids.WATER && fluidStack.getAmount() >= 1000) {
//                    //?} else {
//                    if (!fluidStack.isEmpty() && fluidStack.getFluid().isSame(Fluids.WATER) && fluidStack.getAmount() >= 1000) {
//                    //?}
//                        return true;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static int getWaterBuckets(ItemStack stack) {
//        if (stack == null || stack.isEmpty()) return 0;
//        if (isDirectWaterBucket(stack)) {
//            return stack.getCount();
//        }
//        int count = 0;
//        try {
//            var fluidHandler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).orElse(null);
//            if (fluidHandler != null) {
//                for (int t = 0; t < fluidHandler.getTanks(); t++) {
//                    var fluid = fluidHandler.getFluidInTank(t);
//                    //? if >=26.4 {
//                    //if (!fluid.isEmpty() && fluid.getFluid() == Fluids.WATER) {
//                    //?} else {
//                    if (!fluid.isEmpty() && fluid.getFluid().isSame(Fluids.WATER)) {
//                    //?}
//                        count += fluid.getAmount() / 1000;
//                    }
//                }
//            }
//        } catch (Throwable ignored) {}
//        return count;
//    }
//
//    public static boolean drainOneFluidWaterOffhand(Player player, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            var fluidHandler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).orElse(null);
//            if (fluidHandler != null) {
//                var drained = fluidHandler.drain(1000, IFluidHandler.FluidAction.EXECUTE);
//                if (!drained.isEmpty() && drained.getAmount() >= 1000) {
//                    player.setItemInHand(InteractionHand.OFF_HAND, fluidHandler.getContainer());
//                    return true;
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static boolean drainOneFluidWaterSlot(Player player, int slotIndex, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        try {
//            var fluidHandler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).orElse(null);
//            if (fluidHandler != null) {
//                var drained = fluidHandler.drain(1000, IFluidHandler.FluidAction.EXECUTE);
//                if (!drained.isEmpty() && drained.getAmount() >= 1000) {
//                    player.getInventory().setItem(slotIndex, fluidHandler.getContainer());
//                    return true;
//                }
//            }
//        } catch (Throwable ignored) {}
//        return false;
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        return stack.is(ItemTags.HOES) || stack.is(C_HOES);
//    }
//
//    public static BlockState getTilledState(Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state) {
//        if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.DIRT_PATH)) {
//            return Blocks.FARMLAND.defaultBlockState();
//        }
//        if (state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT)) {
//            return Blocks.DIRT.defaultBlockState();
//        }
//        return null;
//    }
//
//    public static boolean applyBoneMeal(ItemStack stack, Level level, BlockPos pos, Player player) {
//        return BoneMealItem.applyBonemeal(stack, level, pos, player);
//    }
//
//    //? if <26.4 {
//    public static SoundType getSoundType(BlockState state, Level level, BlockPos pos, Entity entity) {
//        if (level != null && pos != null) {
//            return state.getSoundType(level, pos, entity);
//        }
//        return state.getSoundType();
//    }
//    //?}
//}
//?} else {
//package com.velorise.veinfarming;
//
//import net.minecraft.core.BlockPos;
//import net.minecraft.core.Direction;
//import net.minecraft.world.InteractionHand;
//import net.minecraft.world.entity.Entity;
//import net.minecraft.world.entity.player.Player;
//import net.minecraft.world.item.BoneMealItem;
//import net.minecraft.world.item.HoeItem;
//import net.minecraft.world.item.ItemStack;
//import net.minecraft.world.item.Items;
//import net.minecraft.world.item.context.UseOnContext;
//import net.minecraft.world.level.Level;
//import net.minecraft.world.level.block.SoundType;
//import net.minecraft.world.level.block.state.BlockState;
//import net.minecraft.world.level.material.Fluids;
//import net.minecraft.world.phys.BlockHitResult;
//import net.minecraft.world.phys.Vec3;
//import net.minecraftforge.common.ToolActions;
//import net.minecraftforge.common.capabilities.ForgeCapabilities;
//import net.minecraftforge.fluids.capability.IFluidHandler;
//import net.minecraftforge.fml.ModList;
//
//public final class PlatformBridge {
//    private PlatformBridge() {}
//
//    public static boolean isModLoaded(String modId) {
//        return ModList.get().isLoaded(modId);
//    }
//
//    public static boolean isDirectWaterBucket(ItemStack stack) {
//        return stack.is(Items.WATER_BUCKET) || stack.is(PlantClassifier.C_WATER_BUCKETS);
//    }
//
//    public static boolean hasFluidWater(ItemStack stack) {
//        var fluidHandler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).orElse(null);
//        if (fluidHandler != null) {
//            for (int i = 0; i < fluidHandler.getTanks(); i++) {
//                var fluidStack = fluidHandler.getFluidInTank(i);
//                if (!fluidStack.isEmpty() && fluidStack.getFluid().isSame(Fluids.WATER) && fluidStack.getAmount() >= 1000) {
//                    return true;
//                }
//            }
//        }
//        return false;
//    }
//
//    public static int getWaterBuckets(ItemStack stack) {
//        if (isDirectWaterBucket(stack)) {
//            return stack.getCount();
//        }
//        var fluidHandler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).orElse(null);
//        int count = 0;
//        if (fluidHandler != null) {
//            for (int t = 0; t < fluidHandler.getTanks(); t++) {
//                var fluid = fluidHandler.getFluidInTank(t);
//                if (!fluid.isEmpty() && fluid.getFluid().isSame(Fluids.WATER)) {
//                    count += fluid.getAmount() / 1000;
//                }
//            }
//        }
//        return count;
//    }
//
//    public static boolean drainOneFluidWaterOffhand(Player player, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        var fluidHandler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).orElse(null);
//        if (fluidHandler != null) {
//            var drained = fluidHandler.drain(1000, IFluidHandler.FluidAction.EXECUTE);
//            if (!drained.isEmpty() && drained.getAmount() >= 1000) {
//                player.setItemInHand(InteractionHand.OFF_HAND, fluidHandler.getContainer());
//                return true;
//            }
//        }
//        return false;
//    }
//
//    public static boolean drainOneFluidWaterSlot(Player player, int slotIndex, ItemStack stack) {
//        if (isDirectWaterBucket(stack)) return false;
//        var fluidHandler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).orElse(null);
//        if (fluidHandler != null) {
//            var drained = fluidHandler.drain(1000, IFluidHandler.FluidAction.EXECUTE);
//            if (!drained.isEmpty() && drained.getAmount() >= 1000) {
//                player.getInventory().setItem(slotIndex, fluidHandler.getContainer());
//                return true;
//            }
//        }
//        return false;
//    }
//
//    public static boolean isHoe(ItemStack stack) {
//        return stack.canPerformAction(ToolActions.HOE_TILL) || stack.getItem() instanceof HoeItem;
//    }
//
//    public static BlockState getTilledState(Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state) {
//        UseOnContext context = new UseOnContext(player, hand, new BlockHitResult(
//                Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false
//        ));
//        return state.getToolModifiedState(context, ToolActions.HOE_TILL, false);
//    }
//
//    public static boolean applyBoneMeal(ItemStack stack, Level level, BlockPos pos, Player player) {
//        return BoneMealItem.applyBonemeal(stack, level, pos, player);
//    }
//
//    public static SoundType getSoundType(BlockState state, Level level, BlockPos pos, Entity entity) {
//        if (level != null && pos != null) {
//            return state.getSoundType(level, pos, entity);
//        }
//        return state.getSoundType();
//    }
//}
//?}
