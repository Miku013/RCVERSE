package com.microdrone.mod.client;

import com.microdrone.mod.block.entity.ModBlockEntities;
import com.microdrone.mod.client.audio.DroneSoundManager;
import com.microdrone.mod.client.audio.RcCarSoundManager;
import com.microdrone.mod.client.camera.DroneCameraController;
import com.microdrone.mod.client.gui.DroneHudOverlay;
import com.microdrone.mod.client.gui.PlaneFlightHudOverlay;
import com.microdrone.mod.client.gui.RcCarHudOverlay;
import com.microdrone.mod.client.gui.TankGunnerHudOverlay;
import com.microdrone.mod.client.input.ClientDroneInputHandler;
import com.microdrone.mod.client.model.DroneModel;
import com.microdrone.mod.client.renderer.DecalTableBlockEntityRenderer;
import com.microdrone.mod.client.renderer.DroneChargerBlockEntityRenderer;
import com.microdrone.mod.client.renderer.DroneGeoRenderer;
import com.microdrone.mod.client.renderer.DroneRenderer;
import com.microdrone.mod.client.renderer.RcBoatGeoRenderer;
import com.microdrone.mod.client.renderer.RcCarGeoRenderer;
import com.microdrone.mod.client.renderer.RcPilotDummyRenderer;
import com.microdrone.mod.client.renderer.RcPlaneGeoRenderer;
import com.microdrone.mod.client.renderer.RcSubmarineGeoRenderer;
import com.microdrone.mod.client.renderer.RcTankGeoRenderer;
import com.microdrone.mod.client.renderer.TestPivotBlockEntityRenderer;
import com.microdrone.mod.client.renderer.item.DroneBatteryItemRenderer;
import com.microdrone.mod.client.renderer.item.DroneControllerItemRenderer;
import com.microdrone.mod.entity.ModEntities;
import com.microdrone.mod.item.ModItems;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import com.microdrone.mod.config.car.CarConfigManager;

public class ClientModEvents {

    public static final KeyMapping KEY_HEADLIGHT = new KeyMapping(
            "key.microdrone.headlight",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_H,
            "key.categories.microdrone"
    );

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(ClientModEvents::registerRenderers);
        modEventBus.addListener(ClientModEvents::registerLayerDefinitions);
        modEventBus.addListener(ClientModEvents::registerClientExtensions);
        modEventBus.addListener(ClientModEvents::registerKeyMappings);
        modEventBus.addListener(ClientModEvents::registerReloadListeners);
        modEventBus.addListener(ClientModEvents::registerMenuScreens);
        modEventBus.addListener(ClientModEvents::registerAdditionalModels);

        // クライアント側入力、カメラコントローラー、チャンクイベント、HUDオーバーレイ、サウンドマネージャーの登録
        ClientDroneInputHandler.register();
        DroneCameraController.register();
        com.microdrone.mod.client.chunk.ClientChunkEvents.register();
        DroneHudOverlay.register();
        RcCarHudOverlay.register();
        com.microdrone.mod.client.gui.HexapodPitWorldHudOverlay.register();
        TankGunnerHudOverlay.register();
        PlaneFlightHudOverlay.register();
        DroneSoundManager.register();
        RcCarSoundManager.register();
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.DRONE.get(), DroneGeoRenderer::new);
        event.registerEntityRenderer(ModEntities.RC_CAR.get(), RcCarGeoRenderer::new);
        event.registerEntityRenderer(ModEntities.RC_TANK.get(), RcTankGeoRenderer::new);
        event.registerEntityRenderer(ModEntities.RC_PLANE.get(), RcPlaneGeoRenderer::new);
        event.registerEntityRenderer(ModEntities.RC_BOAT.get(), RcBoatGeoRenderer::new);
        event.registerEntityRenderer(ModEntities.RC_SUBMARINE.get(), RcSubmarineGeoRenderer::new);
        event.registerEntityRenderer(ModEntities.RC_HEXAPOD.get(), com.microdrone.mod.client.renderer.hexapod.RcHexapodRenderer::new);
        event.registerEntityRenderer(ModEntities.RC_PILOT_DUMMY.get(), RcPilotDummyRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.DRONE_CHARGER_BE.get(), DroneChargerBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.TEST_PIVOT_BE.get(), TestPivotBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.MINIATURE_PLACEMENT_BE.get(), com.microdrone.mod.client.renderer.MiniaturePlacementBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.RACE_DISPLAY_BE.get(), com.microdrone.mod.client.renderer.RaceDisplayBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.START_BLOCK_BE.get(), com.microdrone.mod.client.renderer.StartBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.VERTICAL_LOOP_BE.get(), com.microdrone.mod.client.renderer.VerticalLoopBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.MODULAR_SLOPE_BE.get(), com.microdrone.mod.client.renderer.ModularSlopeBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.ROAD_START_BE.get(), com.microdrone.mod.client.renderer.RoadStartBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.DECAL_TABLE_BE.get(), DecalTableBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.RC_WORKBENCH_BE.get(), com.microdrone.mod.client.renderer.RcWorkbenchBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.RC_RACK_BE.get(), com.microdrone.mod.client.renderer.RcRackBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.RC_SHOWCASE_BE.get(), com.microdrone.mod.client.renderer.RcShowcaseBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.RC_PIT_STATION.get(), com.microdrone.mod.client.renderer.RcPitStationBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.COURSE_RECORDER_BE.get(), com.microdrone.mod.client.renderer.CourseRecorderBlockEntityRenderer::new);
    }

    private static void registerMenuScreens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
        event.register(com.microdrone.mod.inventory.ModMenus.RC_WORKBENCH_MENU.get(), com.microdrone.mod.client.gui.RcWorkbenchScreen::new);
    }

    private static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(DroneModel.LAYER_LOCATION, DroneModel::createBodyLayer);
    }

    private static void registerClientExtensions(RegisterClientExtensionsEvent event) {
        // コントローラーの GeckoLib 3D アイテムレンダラー
        event.registerItem(new IClientItemExtensions() {
            private DroneControllerItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (this.renderer == null) {
                    this.renderer = new DroneControllerItemRenderer();
                }
                return this.renderer;
            }
        }, ModItems.DRONE_CONTROLLER.get());

        // バッテリー Tier 1〜4 の GeckoLib 3D アイテムレンダラー (未配置Tierは2Dへ安全フォールバック)
        event.registerItem(new IClientItemExtensions() {
            private DroneBatteryItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (this.renderer == null) {
                    this.renderer = new DroneBatteryItemRenderer();
                }
                return this.renderer;
            }
        }, ModItems.BATTERY_TIER_1.get(), ModItems.BATTERY_TIER_2.get(), ModItems.BATTERY_TIER_3.get(), ModItems.BATTERY_TIER_4.get());

        // モーター Tier 1〜4 の GeckoLib 3D アイテムレンダラー (未配置Tierは2Dへ安全フォールバック)
        event.registerItem(new IClientItemExtensions() {
            private com.microdrone.mod.client.renderer.item.DroneMotorItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (this.renderer == null) {
                    this.renderer = new com.microdrone.mod.client.renderer.item.DroneMotorItemRenderer();
                }
                return this.renderer;
            }
        }, ModItems.MOTOR_TIER_1.get(), ModItems.MOTOR_TIER_2.get(), ModItems.MOTOR_TIER_3.get(), ModItems.MOTOR_TIER_4.get());

        // RCカー用換装タイヤ 5種の GeckoLib 3D アイテムレンダラー (未配置は2Dへ安全フォールバック)
        event.registerItem(new IClientItemExtensions() {
            private com.microdrone.mod.client.renderer.item.RcTireItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (this.renderer == null) {
                    this.renderer = new com.microdrone.mod.client.renderer.item.RcTireItemRenderer();
                }
                return this.renderer;
            }
        }, ModItems.TIRE_NORMAL.get(), ModItems.TIRE_DRIFT.get(), ModItems.TIRE_GRIP.get(), ModItems.TIRE_OFFROAD.get(), ModItems.TIRE_SPIKE.get());
    }

    private static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(KEY_HEADLIGHT);
    }

    private static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resourceManager -> {
            CarConfigManager.loadConfigs();
            com.microdrone.mod.client.model.DroneBatteryModel.clearCache();
            com.microdrone.mod.client.model.DroneMotorModel.clearCache();
            com.microdrone.mod.client.model.RcTireModel.clearCache();

            // 多脚ロボット(ヘキサポッド)の胴体・兵装 .geo.json 自動サイズ解析 (保護対策 #4)
            // 他車種(CarConfigManager)と例外分離し、破損した自作モデルでも安全にフォールバック
            try {
                net.minecraft.resources.ResourceLocation hexModelLoc =
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                                com.microdrone.mod.MicroDroneMod.MODID, "geo/rc_hexapod.geo.json");
                java.util.Optional<net.minecraft.server.packs.resources.Resource> res =
                        resourceManager.getResource(hexModelLoc);
                if (res.isPresent()) {
                    try (java.io.InputStream is = res.get().open()) {
                        com.microdrone.mod.entity.hexapod.HexapodModelBoundsLoader.reloadFromStream(
                                is, "ResourcePack(" + hexModelLoc + ")");
                    }
                } else {
                    com.microdrone.mod.entity.hexapod.HexapodModelBoundsLoader.loadBuiltinDefault();
                }
            } catch (Exception e) {
                com.microdrone.mod.MicroDroneMod.LOGGER.error("[ClientModEvents] Failed to reload hexapod model bounds, falling back safely: {}", e.getMessage());
                com.microdrone.mod.entity.hexapod.HexapodModelBoundsLoader.loadBuiltinDefault();
            }
        });
    }

    private static void registerAdditionalModels(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event) {
        event.register(DroneControllerItemRenderer.GUI_MODEL);
        DroneBatteryItemRenderer.GUI_MODELS.values().forEach(event::register);
        com.microdrone.mod.client.renderer.item.DroneMotorItemRenderer.GUI_MODELS.values().forEach(event::register);
        com.microdrone.mod.client.renderer.item.RcTireItemRenderer.GUI_MODELS.values().forEach(event::register);
    }
}
