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

        // 車体の進行方向の回転 (0度基準: Blockbenchモデル本来の向き +Z前進と1:1完全一致)
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        // 視覚的デバッグ描画 (モデルと同一の補間・回転マトリクス内で描画し、旋回・移動に100%追従)
        if (entity.isDebugMode()) {
            HexapodDebugRenderer.render(entity, poseStack, bufferSource);
        }

        poseStack.popPose();
    }
}

