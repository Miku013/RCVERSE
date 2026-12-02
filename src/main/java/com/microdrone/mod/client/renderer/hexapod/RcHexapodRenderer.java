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

        // 車体の進行方向の回転 (180度正面合わせ: Minecraft標準描画空間と整合)
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));

        // 適応型車高サスペンション沈み込み: 段差乗り上げ時、ヒットボックスの跳ね上がりを吸収し足を完全接地
        float bodyY = entity.getBodyYOffset(partialTick);
        poseStack.translate(0, bodyY, 0);

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        // 視覚的デバッグ描画 (モデルと同一の補間・回転マトリクス内で描画し、旋回・移動に100%追従)
        if (entity.isPitPreview) {
            // ピット作業台3D整備モード: GeckoLibモデル本体（内部180度回転適用済）と向きを100%一致させてスロット枠・仮パーツを描画
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            HexapodDebugRenderer.renderPitSlots(entity, poseStack, bufferSource);
            poseStack.popPose();
        } else if (entity.isDebugMode()) {
            HexapodDebugRenderer.render(entity, poseStack, bufferSource);
        }

        poseStack.popPose();
    }
}

