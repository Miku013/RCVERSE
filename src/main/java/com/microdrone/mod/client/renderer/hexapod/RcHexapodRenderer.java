package com.microdrone.mod.client.renderer.hexapod;

import com.microdrone.mod.entity.hexapod.HexapodLeg;
import com.microdrone.mod.entity.hexapod.LegType;
import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 多脚戦車 (Hexapod Tank) GeckoLibレンダラー
 * 3Dモデル描画に加え、ボーン位置のリアルタイム取得とレイキャストへの完全直結を統括
 */
public class RcHexapodRenderer extends GeoEntityRenderer<RcHexapodEntity> {

    public RcHexapodRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new RcHexapodGeoModel());
        this.shadowRadius = 0.5f;
    }

    @Override
    public void render(RcHexapodEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        poseStack.pushPose();

        // 1. 各脚ボーンの行列トラッキングを事前有効化
        for (LegType type : LegType.values()) {
            GeoBone tip = this.getGeoModel().getAnimationProcessor().getBone(type.getTipBoneName());
            if (tip != null) tip.setTrackingMatrices(true);
            GeoBone hip = this.getGeoModel().getAnimationProcessor().getBone(type.getHipBoneName());
            if (hip != null) hip.setTrackingMatrices(true);
            GeoBone upper = this.getGeoModel().getAnimationProcessor().getBone(type.getUpperBoneName());
            if (upper != null) upper.setTrackingMatrices(true);
            GeoBone lower = this.getGeoModel().getAnimationProcessor().getBone(type.getLowerBoneName());
            if (lower != null) lower.setTrackingMatrices(true);
        }

        // 車体の進行方向の回転 (正面合わせ: 他車種と統一して 180.0F - yaw)
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        // 2. モデル描画完了後、実際のボーン位置（画面上で動いている足先・関節）を直接同期
        for (LegType type : LegType.values()) {
            HexapodLeg leg = entity.getLeg(type);
            if (leg == null) continue;

            GeoBone tip = this.getGeoModel().getAnimationProcessor().getBone(type.getTipBoneName());
            GeoBone hip = this.getGeoModel().getAnimationProcessor().getBone(type.getHipBoneName());
            GeoBone upper = this.getGeoModel().getAnimationProcessor().getBone(type.getUpperBoneName());
            GeoBone lower = this.getGeoModel().getAnimationProcessor().getBone(type.getLowerBoneName());

            if (tip != null) {
                Vector3d wPos = tip.getWorldPosition();
                leg.boneWorldTipPos = new Vec3(wPos.x, wPos.y, wPos.z);
                Vector3d lPos = tip.getLocalPosition();
                leg.boneLocalTipPos = new Vec3(lPos.x, lPos.y, lPos.z);
            }
            if (hip != null) {
                Vector3d lPos = hip.getLocalPosition();
                leg.boneLocalHipPos = new Vec3(lPos.x, lPos.y, lPos.z);
            }
            if (upper != null) {
                Vector3d lPos = upper.getLocalPosition();
                leg.boneLocalUpperPos = new Vec3(lPos.x, lPos.y, lPos.z);
            }
            if (lower != null) {
                Vector3d lPos = lower.getLocalPosition();
                leg.boneLocalLowerPos = new Vec3(lPos.x, lPos.y, lPos.z);
            }
        }

        // 3. 視覚的デバッグ描画: モデルボーンから直接取得した足先・関節位置を描画
        // モデルと同一の回転空間(poseStack)内で描画し、ボーン位置と寸分違わず合致
        if (entity.isDebugMode()) {
            HexapodDebugRenderer.render(entity, poseStack, bufferSource);
        }

        poseStack.popPose();
    }
}

