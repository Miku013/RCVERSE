package com.microdrone.mod.client.renderer;

import com.microdrone.mod.block.RcPitStationBlock;
import com.microdrone.mod.block.entity.HexapodPitWorldHelper;
import com.microdrone.mod.block.entity.RcPitStationBlockEntity;
import com.microdrone.mod.entity.ModEntities;
import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import com.microdrone.mod.item.RcHexapodItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * RCピット作業台ブロックエンティティのレンダラー。
 * 天板（Y=0.88）の上に保管されたRCマシンを実物の3Dモデルで立体展示し、
 * 多脚ロボット整備中はワールド上で直接外装フェードアウト・3Dスロットハイライト・装着パーツ描画を行います。
 */
@OnlyIn(Dist.CLIENT)
public class RcPitStationBlockEntityRenderer implements BlockEntityRenderer<RcPitStationBlockEntity> {

    private static RcHexapodEntity dummyHexapod;
    private static com.microdrone.mod.entity.RcCarEntity dummyPitCar;

    public RcPitStationBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(RcPitStationBlockEntity blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        ItemStack vehicle = blockEntity.getStoredVehicle();
        Level level = blockEntity.getLevel();
        if (vehicle.isEmpty() || level == null) {
            return;
        }

        // 多脚ロボット: 完全インワールド整備モード対応の3D描画（外装リフトフェード＋視線スロットハイライト＋3Dパーツ実物）
        if (vehicle.getItem() instanceof RcHexapodItem) {
            renderHexapodOnStation(blockEntity, vehicle, level, poseStack, bufferSource, packedLight);
            return;
        }

        // RCカー: 外装リフト＆フェードアウト＋4輪＆内部バッテリー／モータースロット＋3Dパーツ実物描画
        if (vehicle.getItem() instanceof com.microdrone.mod.item.RcCarItem) {
            renderCarOnStation(blockEntity, vehicle, level, poseStack, bufferSource, packedLight);
            return;
        }

        Direction facing = blockEntity.getBlockState().hasProperty(RcPitStationBlock.FACING)
                ? blockEntity.getBlockState().getValue(RcPitStationBlock.FACING)
                : Direction.NORTH;

        poseStack.pushPose();
        // 天板の中央上に配置（天板上面 Y=0.875）
        poseStack.translate(0.5, 0.88, 0.5);

        // ブロックの向きに合わせて回転
        float yRot = switch (facing) {
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            case EAST -> 270.0F;
            default -> 0.0F;
        };
        poseStack.mulPose(Axis.YP.rotationDegrees(yRot));

        // 3Dモデル立体描画（スケール 0.65F）
        RcVehicleDisplayRenderer.renderVehicle3D(
                vehicle,
                poseStack,
                bufferSource,
                packedLight,
                level,
                0.65F,
                0.0F
        );

        poseStack.popPose();
    }

    private void renderCarOnStation(RcPitStationBlockEntity blockEntity, ItemStack vehicle, Level level,
                                    PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        if (dummyPitCar == null || dummyPitCar.level() != level) {
            dummyPitCar = ModEntities.RC_CAR.get().create(level);
        }
        if (dummyPitCar == null) return;

        RcVehicleDisplayRenderer.syncCarData(dummyPitCar, vehicle);
        dummyPitCar.isPitPreview = true;
        dummyPitCar.exteriorLiftOffset = blockEntity.clientExteriorLift;
        dummyPitCar.setYRot(0.0F);
        dummyPitCar.yRotO = 0.0F;

        float yRot = HexapodPitWorldHelper.getFacingYRot(blockEntity.getBlockState());
        poseStack.pushPose();
        poseStack.translate(0.5, com.microdrone.mod.block.entity.RcCarPitWorldHelper.TABLE_TOP_Y, 0.5);
        poseStack.mulPose(Axis.YP.rotationDegrees(yRot));

        // RCカー本体描画（外装フェードアウト＋差し替え4輪3Dタイヤ）
        poseStack.pushPose();
        poseStack.translate(0.0, com.microdrone.mod.block.entity.RcCarPitWorldHelper.CAR_DISPLAY_Y_OFFSET, 0.0);
        float scale = com.microdrone.mod.block.entity.RcCarPitWorldHelper.CAR_DISPLAY_SCALE;
        poseStack.scale(scale, scale, scale);
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        dispatcher.setRenderShadow(false);
        dispatcher.render(dummyPitCar, 0.0, 0.0, 0.0, 0.0F, 1.0F, poseStack, bufferSource, packedLight);
        dispatcher.setRenderShadow(true);
        poseStack.popPose();

        // 整備中: 4輪タイヤ枠＋外装開放時の内部バッテリー／モーター枠＆3D実物パーツを描画
        if (blockEntity.isMaintenanceOpen() || blockEntity.clientExteriorLift > 0.05f) {
            String hoveredSlot = null;
            Player localPlayer = Minecraft.getInstance().player;
            if (blockEntity.isMaintenanceOpen() && localPlayer != null && localPlayer.distanceToSqr(
                    blockEntity.getBlockPos().getX() + 0.5,
                    blockEntity.getBlockPos().getY() + 0.5,
                    blockEntity.getBlockPos().getZ() + 0.5) <= RcPitStationBlockEntity.CANCEL_DISTANCE * RcPitStationBlockEntity.CANCEL_DISTANCE) {
                boolean includeInternal = blockEntity.clientExteriorLift > 0.35f;
                hoveredSlot = com.microdrone.mod.block.entity.RcCarPitWorldHelper.raycastAnySlot(
                        blockEntity.getBlockPos(), blockEntity.getBlockState(), vehicle, localPlayer, includeInternal);
            }
            com.microdrone.mod.client.renderer.hexapod.HexapodDebugRenderer.renderCarPitSlots(
                    poseStack, bufferSource, vehicle, level, packedLight, hoveredSlot, blockEntity.clientExteriorLift);
        }

        poseStack.popPose();
    }

    private void renderHexapodOnStation(RcPitStationBlockEntity blockEntity, ItemStack vehicle, Level level,
                                        PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        if (dummyHexapod == null || dummyHexapod.level() != level) {
            dummyHexapod = ModEntities.RC_HEXAPOD.get().create(level);
        }
        if (dummyHexapod == null) return;

        dummyHexapod.isPitPreview = true;
        dummyHexapod.setDebugMode(false);
        dummyHexapod.setYRot(0.0F);
        dummyHexapod.yRotO = 0.0F;
        dummyHexapod.loadPartsFromItem(vehicle, level.registryAccess());
        dummyHexapod.exteriorLiftOffset = blockEntity.clientExteriorLift;

        // 整備中かつ外装が開いているとき、ローカルプレイヤーの視線レイキャストでハイライト枠を更新
        String hoveredSlot = null;
        Player localPlayer = Minecraft.getInstance().player;
        if (blockEntity.isMaintenanceOpen() && blockEntity.clientExteriorLift > 0.35f && localPlayer != null) {
            if (localPlayer.distanceToSqr(
                    blockEntity.getBlockPos().getX() + 0.5,
                    blockEntity.getBlockPos().getY() + 0.5,
                    blockEntity.getBlockPos().getZ() + 0.5) <= RcPitStationBlockEntity.CANCEL_DISTANCE * RcPitStationBlockEntity.CANCEL_DISTANCE) {
                hoveredSlot = HexapodPitWorldHelper.raycastSlot(blockEntity.getBlockPos(), blockEntity.getBlockState(), localPlayer);
            }
        }
        dummyHexapod.pitHoveredSlot = hoveredSlot;
        dummyHexapod.pitSelectedSlot = null;

        float yRot = HexapodPitWorldHelper.getFacingYRot(blockEntity.getBlockState());
        float scale = HexapodPitWorldHelper.HEXAPOD_SCALE;

        poseStack.pushPose();
        poseStack.translate(0.5, HexapodPitWorldHelper.TABLE_TOP_Y, 0.5);
        poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
        poseStack.scale(scale, scale, scale);

        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        dispatcher.setRenderShadow(false);
        dispatcher.render(dummyHexapod, 0.0, 0.0, 0.0, 0.0F, 1.0F, poseStack, bufferSource, packedLight);
        dispatcher.setRenderShadow(true);

        poseStack.popPose();
    }
}
