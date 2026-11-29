package com.microdrone.mod.client.renderer.hexapod;

import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 多脚戦車 (Hexapod Tank) GeckoLibレンダラー
 * 3Dモデル描画に加え、デバッグモード時の骨格・関節・レイキャスト描画を統括
 */
public class RcHexapodRenderer extends GeoEntityRenderer<RcHexapodEntity> {

    public RcHexapodRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new RcHexapodGeoModel());
        this.shadowRadius = 0.5f;
    }

    @Override
    public void render(RcHexapodEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        poseStack.pushPose();

        // モデルおよびデバッグ骨格共通の回転 (正面合わせ: 他車種と統一して 180.0F - yaw)
        // GeoEntityRenderer内部の180度回転と打ち消し合い、モデル正面(+Z)と進行方向(+Z)が完全合致
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        // 視覚的デバッグ描画 (180度反転を適用して前後のレイキャストパーツをガシャッと入れ替え、モデル脚と完全合体)
        if (entity.isDebugMode()) {
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            HexapodDebugRenderer.render(entity, poseStack, bufferSource);
            poseStack.popPose();
        }

        poseStack.popPose();
    }
}

