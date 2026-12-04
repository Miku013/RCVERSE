package com.microdrone.mod.client.renderer.hexapod;

import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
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

        // 車体の進行方向の回転 (180度正面合わせ: Minecraft標準描画空間と整合)
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));

        // 適応型車高サスペンション沈み込み: 段差乗り上げ時、ヒットボックスの跳ね上がりを吸収し足を完全接地
        float bodyY = entity.getBodyYOffset(partialTick);
        poseStack.translate(0, bodyY, 0);

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        // 視覚的デバッグ描画 (モデルと同一の補間・回転マトリクス内で描画し、旋回・移動に100%追従)
        if (entity.isPitPreview) {
            // ピット作業台3D整備モード: GeckoLibモデル本体（内部180度回転適用済）と向きを100%一致させてスロット枠・装着3Dアイテムを描画
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            HexapodDebugRenderer.renderPitSlots(entity, poseStack, bufferSource, packedLight);
            poseStack.popPose();
        } else if (entity.isDebugMode()) {
            HexapodDebugRenderer.render(entity, poseStack, bufferSource);
        }

        poseStack.popPose();
    }

    /**
     * ピット整備モードで外装(exterior)がフェードアウト／フェードイン中の間のみ半透明RenderTypeを使用
     * (完全装着時・完全消去時・ワールド内通常描画時は標準Cutoutを維持し、深度ソートやパフォーマンスに影響しない)
     */
    @Override
    public RenderType getRenderType(RcHexapodEntity animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        if (animatable.isPitPreview && animatable.exteriorLiftOffset > 0.005f && animatable.exteriorLiftOffset < 0.98f) {
            return RenderType.entityTranslucent(texture);
        }
        return super.getRenderType(animatable, texture, bufferSource, partialTick);
    }

    /**
     * ピット整備モード時、外装ボーン(exterior / exterior_*)のみを上方向へ持ち上げながら半透明フェードアウト
     */
    @Override
    public void renderRecursively(PoseStack poseStack, RcHexapodEntity animatable, GeoBone bone,
                                  RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                  boolean isReRender, float partialTick, int packedLight, int packedOverlay, int colour) {
        String name = bone.getName();
        if (animatable.isPitPreview && ("exterior".equals(name) || name.startsWith("exterior_"))) {
            float lift = Mth.clamp(animatable.exteriorLiftOffset, 0.0f, 1.0f);
            if (lift > 0.005f) {
                float alpha = Mth.clamp(1.0f - lift, 0.0f, 1.0f);
                if (alpha <= 0.02f) {
                    // 完全フェードアウト後は描画スキップ
                    return;
                }
                int alphaByte = Mth.clamp((int) (alpha * 255.0f), 0, 255);
                int fadedColour = (alphaByte << 24) | (colour & 0x00FFFFFF);

                poseStack.pushPose();
                // 上方向へ滑らかにリフトアップしながらフェードアウト (約0.85ブロック上昇)
                poseStack.translate(0.0, lift * 0.85, 0.0);
                super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                        isReRender, partialTick, packedLight, packedOverlay, fadedColour);
                poseStack.popPose();
                return;
            }
        }
        super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                isReRender, partialTick, packedLight, packedOverlay, colour);
    }
}

