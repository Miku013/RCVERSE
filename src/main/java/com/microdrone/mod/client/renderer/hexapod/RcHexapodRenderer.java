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

        // 機体の進行方向の回転 (GeckoLib内部の180度反転と相殺し、真の -yaw に完全同期)
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        poseStack.popPose();

        // 視覚的デバッグ描画 (関節マーカー、骨格ライン、レイキャスト線: ワールド相対座標で直接重合)
        if (entity.isDebugMode()) {
            HexapodDebugRenderer.render(entity, poseStack, bufferSource);
        }
    }
}

