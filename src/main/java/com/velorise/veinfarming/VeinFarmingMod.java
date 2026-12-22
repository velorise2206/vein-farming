//? if fabric && >=1.21.1 {
package com.velorise.veinfarming;

import com.velorise.veinfarming.network.FarmingKeyPayload;
import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VeinFarmingMod implements ModInitializer {
    public static final String MODID = "vein_farming";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    @Override
    public void onInitialize() {
        FarmingConfig.load();

        // Register custom networking payloads (C2S)
        PayloadTypeRegistry.serverboundPlay().register(FarmingKeyPayload.TYPE, FarmingKeyPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ToggleSmartPlantPayload.TYPE, ToggleSmartPlantPayload.STREAM_CODEC);

        // Server-side network receivers
        ServerPlayNetworking.registerGlobalReceiver(FarmingKeyPayload.TYPE, (payload, context) -> {
            context.server().execute(() -> {
                FarmingEventHandler.setPlayerKeyActive(context.player().getUUID(), payload.active());
            });
        });
        ServerPlayNetworking.registerGlobalReceiver(ToggleSmartPlantPayload.TYPE, (payload, context) -> {
            context.server().execute(() -> {
                FarmingEventHandler.setPlayerSmartPlantEnabled(context.player().getUUID(), payload.enabled());
            });
        });

        // Register game event callbacks
        UseBlockCallback.EVENT.register(FarmingEventHandler::onRightClickBlock);
        PlayerBlockBreakEvents.BEFORE.register(FarmingEventHandler::onBlockBreak);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            FarmingEventHandler.onPlayerLoggedOut(handler.getPlayer().getUUID());
        });

        preloadClasses();

        LOGGER.info("Vein Farming: Universal Crop Harvester (Fabric) initialized successfully!");
    }

    private static void preloadClasses() {
        Class<?>[] classes = new Class<?>[]{
                FarmingConfig.class,
                PlantClassifier.class,
                PlantingAlgorithms.class,
                HarvestManager.class,
                PlantingManager.class,
                TillingAndFertilizingManager.class,
                FarmingManager.class,
                ModAdvancements.class,
                LiteMinerCompat.class,
                FTBUltimineCompat.class,
                ExternalVeinCompat.class,
                FarmingEventHandler.class
        };
        for (Class<?> clazz : classes) {
            try {
                Class.forName(clazz.getName(), true, VeinFarmingMod.class.getClassLoader());
            } catch (Throwable t) {
                LOGGER.warn("Vein Farming: Preloading class {} encountered note: {}", clazz.getName(), t.getMessage());
            }
        }
    }
}
//?} elif fabric {
//package com.velorise.veinfarming;
//
//import net.fabricmc.api.ModInitializer;
//import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
//import net.fabricmc.fabric.api.event.player.UseBlockCallback;
//import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
//import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
//import net.minecraft.resources.ResourceLocation;
//import org.slf4j.Logger;
//import org.slf4j.LoggerFactory;
//
//public class VeinFarmingMod implements ModInitializer {
//    public static final String MODID = "vein_farming";
//    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);
//
//    public static final ResourceLocation KEY_STATE_PACKET = new ResourceLocation(MODID, "key_state");
//    public static final ResourceLocation TOGGLE_SMART_PLANT_PACKET = new ResourceLocation(MODID, "toggle_smart_plant");
//
//    @Override
//    public void onInitialize() {
//        FarmingConfig.load();
//
//        ServerPlayNetworking.registerGlobalReceiver(KEY_STATE_PACKET, (server, player, handler, buf, responseSender) -> {
//            boolean active = buf.readBoolean();
//            server.execute(() -> FarmingEventHandler.setPlayerKeyActive(player.getUUID(), active));
//        });
//
//        ServerPlayNetworking.registerGlobalReceiver(TOGGLE_SMART_PLANT_PACKET, (server, player, handler, buf, responseSender) -> {
//            boolean enabled = buf.readBoolean();
//            server.execute(() -> FarmingEventHandler.setPlayerSmartPlantEnabled(player.getUUID(), enabled));
//        });
//
//        UseBlockCallback.EVENT.register(FarmingEventHandler::onRightClickBlock);
//        PlayerBlockBreakEvents.BEFORE.register(FarmingEventHandler::onBlockBreak);
//        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
//                FarmingEventHandler.onPlayerLoggedOut(handler.getPlayer().getUUID()));
//
//        LOGGER.info("Vein Farming: Universal Crop Harvester (Fabric 1.20.1) initialized successfully!");
//    }
//}
//?} elif neoforge && >=1.21.11 {
//package com.velorise.veinfarming;
//
//import com.velorise.veinfarming.client.FarmingConfigScreen;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.server.level.ServerPlayer;
//import net.neoforged.api.distmarker.Dist;
//import net.neoforged.bus.api.IEventBus;
//import net.neoforged.fml.ModContainer;
//import net.neoforged.fml.common.Mod;
//import net.neoforged.fml.config.ModConfig;
//import net.neoforged.fml.loading.FMLEnvironment;
//import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
//import net.neoforged.neoforge.common.NeoForge;
//import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
//import net.neoforged.neoforge.network.registration.PayloadRegistrar;
//import org.slf4j.Logger;
//import org.slf4j.LoggerFactory;
//
//@Mod(VeinFarmingMod.MODID)
//public class VeinFarmingMod {
//    public static final String MODID = "vein_farming";
//    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);
//
//    public VeinFarmingMod(IEventBus modBus, ModContainer modContainer) {
//        modContainer.registerConfig(ModConfig.Type.LOCAL, FarmingConfig.SPEC);
//        modBus.addListener(VeinFarmingMod::registerPayloads);
//        NeoForge.EVENT_BUS.register(new FarmingEventHandler());
//
//        if (FMLEnvironment.getDist() == Dist.CLIENT) {
//            modContainer.registerExtensionPoint(IConfigScreenFactory.class,
//                    (container, parent) -> new FarmingConfigScreen(parent));
//        }
//
//        LOGGER.info("Vein Farming (NeoForge 26.3) initialized!");
//    }
//
//    private static void registerPayloads(final RegisterPayloadHandlersEvent event) {
//        final PayloadRegistrar registrar = event.registrar("1").optional();
//        registrar.playToServer(
//                FarmingKeyPayload.TYPE,
//                FarmingKeyPayload.STREAM_CODEC,
//                (payload, context) -> context.enqueueWork(() -> {
//                    if (context.player() instanceof ServerPlayer serverPlayer) {
//                        FarmingEventHandler.setPlayerKeyActive(serverPlayer.getUUID(), payload.active());
//                    }
//                })
//        );
//        registrar.playToServer(
//                ToggleSmartPlantPayload.TYPE,
//                ToggleSmartPlantPayload.STREAM_CODEC,
//                (payload, context) -> context.enqueueWork(() -> {
//                    if (context.player() instanceof ServerPlayer serverPlayer) {
//                        FarmingEventHandler.setPlayerSmartPlantEnabled(serverPlayer.getUUID(), payload.enabled());
//                    }
//                })
//        );
//    }
//}
//?} elif neoforge {
//package com.velorise.veinfarming;
//
//import com.velorise.veinfarming.client.StandaloneHighlightRenderer;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.server.level.ServerPlayer;
//import net.neoforged.api.distmarker.Dist;
//import net.neoforged.bus.api.IEventBus;
//import net.neoforged.fml.ModContainer;
//import net.neoforged.fml.common.Mod;
//import net.neoforged.fml.config.ModConfig;
//import net.neoforged.fml.loading.FMLEnvironment;
//import net.neoforged.neoforge.common.NeoForge;
//import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
//import net.neoforged.neoforge.network.registration.PayloadRegistrar;
//import org.slf4j.Logger;
//import org.slf4j.LoggerFactory;
//
//@Mod(VeinFarmingMod.MODID)
//public class VeinFarmingMod {
//    public static final String MODID = "vein_farming";
//    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);
//
//    public VeinFarmingMod(IEventBus modBus, ModContainer modContainer) {
//        modContainer.registerConfig(ModConfig.Type.COMMON, FarmingConfig.SPEC);
//        modBus.addListener(VeinFarmingMod::registerPayloads);
//
//        NeoForge.EVENT_BUS.register(new FarmingEventHandler());
//
//        if (FMLEnvironment.dist == Dist.CLIENT) {
//            NeoForge.EVENT_BUS.register(new StandaloneHighlightRenderer());
//            modContainer.registerExtensionPoint(
//                    net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
//                    (container, screen) -> new com.velorise.veinfarming.client.FarmingConfigScreen(screen)
//            );
//        }
//
//        preloadClasses();
//
//        LOGGER.info("Vein Farming: Universal Crop Harvester initialized successfully!");
//    }
//
//    private static void preloadClasses() {
//        Class<?>[] classes = new Class<?>[]{
//                FarmingConfig.class,
//                PlantClassifier.class,
//                PlantingAlgorithms.class,
//                HarvestManager.class,
//                PlantingManager.class,
//                TillingAndFertilizingManager.class,
//                FarmingManager.class,
//                ModAdvancements.class,
//                LiteMinerCompat.class,
//                FTBUltimineCompat.class,
//                ExternalVeinCompat.class,
//                FarmingEventHandler.class
//        };
//        for (Class<?> clazz : classes) {
//            try {
//                Class.forName(clazz.getName(), true, VeinFarmingMod.class.getClassLoader());
//            } catch (Throwable t) {
//                LOGGER.warn("Vein Farming: Preloading class {} encountered note: {}", clazz.getName(), t.getMessage());
//            }
//        }
//    }
//
//    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
//        PayloadRegistrar registrar = event.registrar("1");
//        registrar.playToServer(
//                FarmingKeyPayload.TYPE,
//                FarmingKeyPayload.STREAM_CODEC,
//                (payload, context) -> context.enqueueWork(() -> {
//                    if (context.player() instanceof ServerPlayer sp) {
//                        FarmingEventHandler.setPlayerKeyActive(sp.getUUID(), payload.active());
//                    }
//                })
//        );
//        registrar.playToServer(
//                ToggleSmartPlantPayload.TYPE,
//                ToggleSmartPlantPayload.STREAM_CODEC,
//                (payload, context) -> context.enqueueWork(() -> {
//                    if (context.player() instanceof ServerPlayer sp) {
//                        FarmingEventHandler.setPlayerSmartPlantEnabled(sp.getUUID(), payload.enabled());
//                    }
//                })
//        );
//    }
//}
//?} elif forge && >=1.21.11 {
//package com.velorise.veinfarming;
//
//import com.velorise.veinfarming.client.ClientEventHandler;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.resources.Identifier;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraftforge.api.distmarker.Dist;
//import net.minecraftforge.eventbus.api.bus.BusGroup;
//import net.minecraftforge.fml.common.Mod;
//import net.minecraftforge.fml.config.ModConfig;
//import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
//import net.minecraftforge.fml.loading.FMLEnvironment;
//import net.minecraftforge.network.ChannelBuilder;
//import net.minecraftforge.network.NetworkDirection;
//import net.minecraftforge.network.SimpleChannel;
//import org.slf4j.Logger;
//import org.slf4j.LoggerFactory;
//
//import java.lang.invoke.MethodHandles;
//
//@Mod(VeinFarmingMod.MODID)
//public class VeinFarmingMod {
//    public static final String MODID = "vein_farming";
//    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);
//
//    public static final SimpleChannel CHANNEL = ChannelBuilder
//            .named(Identifier.fromNamespaceAndPath(MODID, "main"))
//            .networkProtocolVersion(1)
//            .optional()
//            .simpleChannel();
//
//    public VeinFarmingMod(FMLJavaModLoadingContext context) {
//        context.registerConfig(ModConfig.Type.COMMON, FarmingConfig.SPEC);
//        registerPayloads();
//
//        BusGroup.DEFAULT.register(MethodHandles.lookup(), new FarmingEventHandler());
//
//        if (FMLEnvironment.dist == Dist.CLIENT) {
//            ClientEventHandler.initClient(context);
//        }
//
//        LOGGER.info("Vein Farming (Forge 26.3) initialized!");
//    }
//
//    private static void registerPayloads() {
//        int id = 0;
//        CHANNEL.messageBuilder(FarmingKeyPayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
//                .encoder((payload, buf) -> FarmingKeyPayload.STREAM_CODEC.encode(buf, payload))
//                .decoder(FarmingKeyPayload.STREAM_CODEC::decode)
//                .consumerMainThread((payload, ctx) -> {
//                    ServerPlayer sp = ctx.getSender();
//                    if (sp != null) {
//                        FarmingEventHandler.setPlayerKeyActive(sp.getUUID(), payload.active());
//                    }
//                })
//                .add();
//
//        CHANNEL.messageBuilder(ToggleSmartPlantPayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
//                .encoder((payload, buf) -> ToggleSmartPlantPayload.STREAM_CODEC.encode(buf, payload))
//                .decoder(ToggleSmartPlantPayload.STREAM_CODEC::decode)
//                .consumerMainThread((payload, ctx) -> {
//                    ServerPlayer sp = ctx.getSender();
//                    if (sp != null) {
//                        FarmingEventHandler.setPlayerSmartPlantEnabled(sp.getUUID(), payload.enabled());
//                    }
//                })
//                .add();
//    }
//}
//?} elif forge && >=1.21.1 {
//package com.velorise.veinfarming;
//
//import com.velorise.veinfarming.client.ClientEventHandler;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.resources.ResourceLocation;
//import net.minecraft.server.level.ServerPlayer;
//import net.minecraftforge.api.distmarker.Dist;
//import net.minecraftforge.common.MinecraftForge;
//import net.minecraftforge.fml.common.Mod;
//import net.minecraftforge.fml.config.ModConfig;
//import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
//import net.minecraftforge.fml.loading.FMLEnvironment;
//import net.minecraftforge.network.ChannelBuilder;
//import net.minecraftforge.network.NetworkDirection;
//import net.minecraftforge.network.SimpleChannel;
//import org.slf4j.Logger;
//import org.slf4j.LoggerFactory;
//
//@Mod(VeinFarmingMod.MODID)
//public class VeinFarmingMod {
//    public static final String MODID = "vein_farming";
//    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);
//
//    public static final SimpleChannel CHANNEL = ChannelBuilder
//            .named(ResourceLocation.fromNamespaceAndPath(MODID, "main"))
//            .networkProtocolVersion(1)
//            .optional()
//            .simpleChannel();
//
//    public VeinFarmingMod(FMLJavaModLoadingContext context) {
//        context.registerConfig(ModConfig.Type.COMMON, FarmingConfig.SPEC);
//        registerPayloads();
//
//        MinecraftForge.EVENT_BUS.register(new FarmingEventHandler());
//
//        if (FMLEnvironment.dist == Dist.CLIENT) {
//            ClientEventHandler.initClient(context);
//        }
//
//        preloadClasses();
//
//        LOGGER.info("Vein Farming: Universal Crop Harvester (Forge 1.21.1) initialized successfully!");
//    }
//
//    private static void preloadClasses() {
//        Class<?>[] classes = new Class<?>[]{
//                FarmingConfig.class,
//                PlantClassifier.class,
//                PlantingAlgorithms.class,
//                HarvestManager.class,
//                PlantingManager.class,
//                TillingAndFertilizingManager.class,
//                FarmingManager.class,
//                ModAdvancements.class,
//                LiteMinerCompat.class,
//                FTBUltimineCompat.class,
//                ExternalVeinCompat.class,
//                FarmingEventHandler.class
//        };
//        for (Class<?> clazz : classes) {
//            try {
//                Class.forName(clazz.getName(), true, VeinFarmingMod.class.getClassLoader());
//            } catch (Throwable t) {
//                LOGGER.warn("Vein Farming: Preloading class {} encountered note: {}", clazz.getName(), t.getMessage());
//            }
//        }
//    }
//
//    private static void registerPayloads() {
//        int id = 0;
//        CHANNEL.messageBuilder(FarmingKeyPayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
//                .encoder((payload, buf) -> FarmingKeyPayload.STREAM_CODEC.encode(buf, payload))
//                .decoder(FarmingKeyPayload.STREAM_CODEC::decode)
//                .consumerMainThread((payload, ctx) -> {
//                    ServerPlayer sp = ctx.getSender();
//                    if (sp != null) {
//                        FarmingEventHandler.setPlayerKeyActive(sp.getUUID(), payload.active());
//                    }
//                })
//                .add();
//
//        CHANNEL.messageBuilder(ToggleSmartPlantPayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
//                .encoder((payload, buf) -> ToggleSmartPlantPayload.STREAM_CODEC.encode(buf, payload))
//                .decoder(ToggleSmartPlantPayload.STREAM_CODEC::decode)
//                .consumerMainThread((payload, ctx) -> {
//                    ServerPlayer sp = ctx.getSender();
//                    if (sp != null) {
//                        FarmingEventHandler.setPlayerSmartPlantEnabled(sp.getUUID(), payload.enabled());
//                    }
//                })
//                .add();
//    }
//}
//?} else {
//package com.velorise.veinfarming;
//
//import com.velorise.veinfarming.client.ClientEventHandler;
//import com.velorise.veinfarming.network.FarmingKeyPayload;
//import com.velorise.veinfarming.network.ToggleSmartPlantPayload;
//import net.minecraft.resources.ResourceLocation;
//import net.minecraftforge.api.distmarker.Dist;
//import net.minecraftforge.common.MinecraftForge;
//import net.minecraftforge.fml.ModLoadingContext;
//import net.minecraftforge.fml.common.Mod;
//import net.minecraftforge.fml.config.ModConfig;
//import net.minecraftforge.fml.loading.FMLEnvironment;
//import net.minecraftforge.network.NetworkDirection;
//import net.minecraftforge.network.NetworkRegistry;
//import net.minecraftforge.network.simple.SimpleChannel;
//import org.slf4j.Logger;
//import org.slf4j.LoggerFactory;
//
//import java.util.Optional;
//
//@Mod(VeinFarmingMod.MODID)
//public class VeinFarmingMod {
//    public static final String MODID = "vein_farming";
//    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);
//
//    private static final String PROTOCOL_VERSION = "1";
//    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
//            new ResourceLocation(MODID, "main"),
//            () -> PROTOCOL_VERSION,
//            PROTOCOL_VERSION::equals,
//            PROTOCOL_VERSION::equals
//    );
//
//    public VeinFarmingMod() {
//        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, FarmingConfig.SPEC);
//        registerPayloads();
//
//        MinecraftForge.EVENT_BUS.register(new FarmingEventHandler());
//
//        if (FMLEnvironment.dist == Dist.CLIENT) {
//            ClientEventHandler.initClient();
//        }
//
//        preloadClasses();
//
//        LOGGER.info("Vein Farming: Universal Crop Harvester (Forge 1.20.1) initialized successfully!");
//    }
//
//    private static void preloadClasses() {
//        Class<?>[] classes = new Class<?>[]{
//                FarmingConfig.class,
//                PlantClassifier.class,
//                PlantingAlgorithms.class,
//                HarvestManager.class,
//                PlantingManager.class,
//                TillingAndFertilizingManager.class,
//                FarmingManager.class,
//                ModAdvancements.class,
//                LiteMinerCompat.class,
//                FTBUltimineCompat.class,
//                ExternalVeinCompat.class,
//                FarmingEventHandler.class
//        };
//        for (Class<?> clazz : classes) {
//            try {
//                Class.forName(clazz.getName(), true, VeinFarmingMod.class.getClassLoader());
//            } catch (Throwable t) {
//                LOGGER.warn("Vein Farming: Preloading class {} encountered note: {}", clazz.getName(), t.getMessage());
//            }
//        }
//    }
//
//    private static void registerPayloads() {
//        int id = 0;
//        CHANNEL.registerMessage(
//                id++,
//                FarmingKeyPayload.class,
//                FarmingKeyPayload::encode,
//                FarmingKeyPayload::decode,
//                FarmingKeyPayload::handle,
//                Optional.of(NetworkDirection.PLAY_TO_SERVER)
//        );
//        CHANNEL.registerMessage(
//                id++,
//                ToggleSmartPlantPayload.class,
//                ToggleSmartPlantPayload::encode,
//                ToggleSmartPlantPayload::decode,
//                ToggleSmartPlantPayload::handle,
//                Optional.of(NetworkDirection.PLAY_TO_SERVER)
//        );
//    }
//}
//?}
