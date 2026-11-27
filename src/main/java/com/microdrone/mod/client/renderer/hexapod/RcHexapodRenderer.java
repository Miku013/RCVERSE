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

        // モデルおよびデバッグ骨格共通の回転 (PartialTick補間された最新のヨー角)
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        // 視覚的デバッグ描画 (モデルと同一のPoseStack内で描画することで、移動中・旋回中も一切のズレなく100%吸着)
        if (entity.isDebugMode()) {
            HexapodDebugRenderer.render(entity, poseStack, bufferSource);
        }

        poseStack.popPose();
    }
}

