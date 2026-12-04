//? if neoforge && >=1.21.11 {
//package com.velorise.veinfarming.client;
//
//import com.velorise.veinfarming.VeinFarmingMod;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.ChatFormatting;
//import net.minecraft.client.Minecraft;
//import net.minecraft.network.chat.Component;
//import net.neoforged.api.distmarker.Dist;
//import net.neoforged.bus.api.SubscribeEvent;
//import net.neoforged.fml.common.EventBusSubscriber;
//import net.neoforged.neoforge.client.event.ClientTickEvent;
//import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
//import net.neoforged.neoforge.client.network.ClientPacketDistributor;
//
//@EventBusSubscriber(modid = VeinFarmingMod.MODID, value = Dist.CLIENT)
//public class ClientEventHandler {
//
//    private static boolean lastKeyActive = false;
//
//    @SubscribeEvent
//    public static void onClientTick(ClientTickEvent.Post event) {
//        Minecraft mc = Minecraft.getInstance();
//        if (mc.player == null) {
//            lastKeyActive = false;
//            return;
//        }
//
//        while (ModKeyMappings.KEY_TOGGLE_SMART_PLANT.consumeClick()) {
//            boolean newState = !ModKeyMappings.isSmartPlantEnabled();
//            ModKeyMappings.setSmartPlantEnabled(newState);
//            ClientPacketDistributor.sendToServer(new ToggleSmartPlantPayload(newState));
//
//            Component msg = newState
//                    ? Component.translatable("message.vein_farming.smart_plant.enabled").withStyle(ChatFormatting.GREEN)
//                    : Component.translatable("message.vein_farming.smart_plant.disabled").withStyle(ChatFormatting.RED);
//            mc.player.sendOverlayMessage(msg);
//        }
//
//        boolean currentActive = ModKeyMappings.isKeyActive();
//        if (currentActive != lastKeyActive) {
//            lastKeyActive = currentActive;
//            ClientPacketDistributor.sendToServer(new FarmingKeyPayload(currentActive));
//        }
//    }
//
//    @SubscribeEvent
//    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
//        event.registerCategory(ModKeyMappings.CATEGORY);
//        event.register(ModKeyMappings.KEY_ACTIVATE);
//        event.register(ModKeyMappings.KEY_TOGGLE_SMART_PLANT);
//    }
//}
//?} elif neoforge {
//package com.velorise.veinfarming.client;
//
//import com.velorise.veinfarming.VeinFarmingMod;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.ChatFormatting;
//import net.minecraft.client.Minecraft;
//import net.minecraft.network.chat.Component;
//import net.neoforged.api.distmarker.Dist;
//import net.neoforged.bus.api.SubscribeEvent;
//import net.neoforged.fml.common.EventBusSubscriber;
//import net.neoforged.neoforge.client.event.ClientTickEvent;
//import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
//import net.neoforged.neoforge.network.PacketDistributor;
//
///**
// * Handles client-side keybind detection, toggle events, and network syncing.
// */
//@EventBusSubscriber(modid = VeinFarmingMod.MODID, value = Dist.CLIENT)
//public class ClientEventHandler {
//
//    private static boolean lastKeyActive = false;
//
//    @SubscribeEvent
//    public static void onClientTick(ClientTickEvent.Post event) {
//        Minecraft mc = Minecraft.getInstance();
//        if (mc.player == null) {
//            lastKeyActive = false;
//            return;
//        }
//
//        // 1. Check toggle smart plant key
//        while (ModKeyMappings.KEY_TOGGLE_SMART_PLANT.consumeClick()) {
//            boolean newState = !ModKeyMappings.isSmartPlantEnabled();
//            ModKeyMappings.setSmartPlantEnabled(newState);
//            PacketDistributor.sendToServer(new ToggleSmartPlantPayload(newState));
//
//            Component msg = newState
//                    ? Component.translatable("message.vein_farming.smart_plant.enabled").withStyle(ChatFormatting.GREEN)
//                    : Component.translatable("message.vein_farming.smart_plant.disabled").withStyle(ChatFormatting.RED);
//            mc.player.displayClientMessage(msg, true);
//        }
//
//        // 2. Check activation key state changes to sync with server
//        boolean currentActive = ModKeyMappings.isKeyActive();
//        if (currentActive != lastKeyActive) {
//            lastKeyActive = currentActive;
//            PacketDistributor.sendToServer(new FarmingKeyPayload(currentActive));
//        }
//    }
//
//    @EventBusSubscriber(modid = VeinFarmingMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
//    public static class ModBusEvents {
//        @SubscribeEvent
//        public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
//            event.register(ModKeyMappings.KEY_ACTIVATE);
//            event.register(ModKeyMappings.KEY_TOGGLE_SMART_PLANT);
//        }
//    }
//}
//?} elif forge && >=1.21.11 {
//package com.velorise.veinfarming.client;
//
//import com.velorise.veinfarming.VeinFarmingMod;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.ChatFormatting;
//import net.minecraft.client.Minecraft;
//import net.minecraft.network.chat.Component;
//import net.minecraftforge.client.ConfigScreenHandler;
//import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
//import net.minecraftforge.client.event.RenderHighlightEvent;
//import net.minecraftforge.event.TickEvent;
//import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
//import net.minecraftforge.network.PacketDistributor;
//
//public class ClientEventHandler {
//
//    private static boolean lastKeyActive = false;
//
//    public static void initClient(FMLJavaModLoadingContext context) {
//        context.registerExtensionPoint(
//                ConfigScreenHandler.ConfigScreenFactory.class,
//                () -> new ConfigScreenHandler.ConfigScreenFactory(
//                        (mc, screen) -> new FarmingConfigScreen(screen)
//                )
//        );
//        RegisterKeyMappingsEvent.BUS.addListener(ClientEventHandler::registerKeyMappings);
//        TickEvent.ClientTickEvent.Post.BUS.addListener(ClientEventHandler::onClientTick);
//        RenderHighlightEvent.Block.BUS.addListener(StandaloneHighlightRenderer::onExtractBlockOutline);
//    }
//
//    private static void onClientTick(TickEvent.ClientTickEvent.Post event) {
//        Minecraft mc = Minecraft.getInstance();
//        if (mc.player == null) {
//            lastKeyActive = false;
//            return;
//        }
//
//        while (ModKeyMappings.KEY_TOGGLE_SMART_PLANT.consumeClick()) {
//            boolean newState = !ModKeyMappings.isSmartPlantEnabled();
//            ModKeyMappings.setSmartPlantEnabled(newState);
//            VeinFarmingMod.CHANNEL.send(new ToggleSmartPlantPayload(newState), PacketDistributor.SERVER.noArg());
//
//            Component msg = newState
//                    ? Component.translatable("message.vein_farming.smart_plant.enabled").withStyle(ChatFormatting.GREEN)
//                    : Component.translatable("message.vein_farming.smart_plant.disabled").withStyle(ChatFormatting.RED);
//            mc.player.sendOverlayMessage(msg);
//        }
//
//        boolean currentActive = ModKeyMappings.isKeyActive();
//        if (currentActive != lastKeyActive) {
//            lastKeyActive = currentActive;
//            VeinFarmingMod.CHANNEL.send(new FarmingKeyPayload(currentActive), PacketDistributor.SERVER.noArg());
//        }
//    }
//
//    private static void registerKeyMappings(RegisterKeyMappingsEvent event) {
//        event.register(ModKeyMappings.KEY_ACTIVATE);
//        event.register(ModKeyMappings.KEY_TOGGLE_SMART_PLANT);
//    }
//}
//?} elif forge && >=1.21.1 {
//package com.velorise.veinfarming.client;
//
//import com.velorise.veinfarming.VeinFarmingMod;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.ChatFormatting;
//import net.minecraft.client.Minecraft;
//import net.minecraft.network.chat.Component;
//import net.minecraftforge.api.distmarker.Dist;
//import net.minecraftforge.client.ConfigScreenHandler;
//import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
//import net.minecraftforge.common.MinecraftForge;
//import net.minecraftforge.event.TickEvent;
//import net.minecraftforge.eventbus.api.SubscribeEvent;
//import net.minecraftforge.fml.common.Mod;
//import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
//import net.minecraftforge.network.PacketDistributor;
//
//@Mod.EventBusSubscriber(modid = VeinFarmingMod.MODID, value = Dist.CLIENT)
//public class ClientEventHandler {
//
//    private static boolean lastKeyActive = false;
//
//    public static void initClient(FMLJavaModLoadingContext context) {
//        MinecraftForge.EVENT_BUS.register(new StandaloneHighlightRenderer());
//        context.registerExtensionPoint(
//                ConfigScreenHandler.ConfigScreenFactory.class,
//                () -> new ConfigScreenHandler.ConfigScreenFactory(
//                        (mc, screen) -> new FarmingConfigScreen(screen)
//                )
//        );
//    }
//
//    @SubscribeEvent
//    public static void onClientTick(TickEvent.ClientTickEvent.Post event) {
//        Minecraft mc = Minecraft.getInstance();
//        if (mc.player == null) {
//            lastKeyActive = false;
//            return;
//        }
//
//        while (ModKeyMappings.KEY_TOGGLE_SMART_PLANT.consumeClick()) {
//            boolean newState = !ModKeyMappings.isSmartPlantEnabled();
//            ModKeyMappings.setSmartPlantEnabled(newState);
//            VeinFarmingMod.CHANNEL.send(new ToggleSmartPlantPayload(newState), PacketDistributor.SERVER.noArg());
//
//            Component msg = newState
//                    ? Component.translatable("message.vein_farming.smart_plant.enabled").withStyle(ChatFormatting.GREEN)
//                    : Component.translatable("message.vein_farming.smart_plant.disabled").withStyle(ChatFormatting.RED);
//            mc.player.displayClientMessage(msg, true);
//        }
//
//        boolean currentActive = ModKeyMappings.isKeyActive();
//        if (currentActive != lastKeyActive) {
//            lastKeyActive = currentActive;
//            VeinFarmingMod.CHANNEL.send(new FarmingKeyPayload(currentActive), PacketDistributor.SERVER.noArg());
//        }
//    }
//
//    @Mod.EventBusSubscriber(modid = VeinFarmingMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
//    public static class ModBusEvents {
//        @SubscribeEvent
//        public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
//            event.register(ModKeyMappings.KEY_ACTIVATE);
//            event.register(ModKeyMappings.KEY_TOGGLE_SMART_PLANT);
//        }
//    }
//}
//?} elif forge {
//package com.velorise.veinfarming.client;
//
//import com.velorise.veinfarming.VeinFarmingMod;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.ChatFormatting;
//import net.minecraft.client.Minecraft;
//import net.minecraft.network.chat.Component;
//import net.minecraftforge.api.distmarker.Dist;
//import net.minecraftforge.client.ConfigScreenHandler;
//import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
//import net.minecraftforge.common.MinecraftForge;
//import net.minecraftforge.event.TickEvent;
//import net.minecraftforge.eventbus.api.SubscribeEvent;
//import net.minecraftforge.fml.ModLoadingContext;
//import net.minecraftforge.fml.common.Mod;
//
///**
// * Handles client-side keybind detection, toggle events, config screen registration, and network syncing.
// */
//@Mod.EventBusSubscriber(modid = VeinFarmingMod.MODID, value = Dist.CLIENT)
//public class ClientEventHandler {
//
//    private static boolean lastKeyActive = false;
//
//    public static void initClient() {
//        MinecraftForge.EVENT_BUS.register(new StandaloneHighlightRenderer());
//        ModLoadingContext.get().registerExtensionPoint(
//                ConfigScreenHandler.ConfigScreenFactory.class,
//                () -> new ConfigScreenHandler.ConfigScreenFactory(
//                        (mc, screen) -> new FarmingConfigScreen(screen)
//                )
//        );
//    }
//
//    @SubscribeEvent
//    public static void onClientTick(TickEvent.ClientTickEvent event) {
//        if (event.phase != TickEvent.Phase.END) {
//            return;
//        }
//        Minecraft mc = Minecraft.getInstance();
//        if (mc.player == null) {
//            lastKeyActive = false;
//            return;
//        }
//
//        // 1. Check toggle smart plant key
//        while (ModKeyMappings.KEY_TOGGLE_SMART_PLANT.consumeClick()) {
//            boolean newState = !ModKeyMappings.isSmartPlantEnabled();
//            ModKeyMappings.setSmartPlantEnabled(newState);
//            VeinFarmingMod.CHANNEL.sendToServer(new ToggleSmartPlantPayload(newState));
//
//            Component msg = newState
//                    ? Component.translatable("message.vein_farming.smart_plant.enabled").withStyle(ChatFormatting.GREEN)
//                    : Component.translatable("message.vein_farming.smart_plant.disabled").withStyle(ChatFormatting.RED);
//            mc.player.displayClientMessage(msg, true);
//        }
//
//        // 2. Check activation key state changes to sync with server
//        boolean currentActive = ModKeyMappings.isKeyActive();
//        if (currentActive != lastKeyActive) {
//            lastKeyActive = currentActive;
//            VeinFarmingMod.CHANNEL.sendToServer(new FarmingKeyPayload(currentActive));
//        }
//    }
//
//    @Mod.EventBusSubscriber(modid = VeinFarmingMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
//    public static class ModBusEvents {
//        @SubscribeEvent
//        public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
//            event.register(ModKeyMappings.KEY_ACTIVATE);
//            event.register(ModKeyMappings.KEY_TOGGLE_SMART_PLANT);
//        }
//    }
//}
//?}
