package com.microdrone.mod.client.renderer.item;

import com.microdrone.mod.MicroDroneMod;
import com.microdrone.mod.client.model.RcTireModel;
import com.microdrone.mod.item.RcTireItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.renderer.GeoItemRenderer;

import java.util.Map;

/**
 * RCカー用換装タイヤアイテムの GeckoLib 3Dレンダラー。
 * - GUI表示、または該当タイヤの .geo.json が未配置の場合は従来の2Dアイコンモデルを安全に描画
 * - 3Dモデル(.geo.json)が配置されている場合、手持ち・地面等では縮小スケールで高精細3D描画し、
 *   車両装着時は renderAttachedWheel(...) から原点中心そのままの等倍で描画して車種サイズへ自動フィットさせる。
 */
public class RcTireItemRenderer extends GeoItemRenderer<RcTireItem> {

    /** 3×3×3ブロック以内で作成したタイヤモデルを標準アイテム手持ち空間へ収める縮小率 */
    private static final float ITEM_MODEL_SCALE = 0.35F;

    /** RcCarGeoRenderer から車両ホイール差し替え描画に共有利用するシングルトン */
    private static RcTireItemRenderer sharedInstance;

    public static RcTireItemRenderer getShared() {
        if (sharedInstance == null) {
            sharedInstance = new RcTireItemRenderer();
        }
        return sharedInstance;
    }

    public static final Map<String, ModelResourceLocation> GUI_MODELS = Map.of(
            "rc_tire_normal", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/rc_tire_normal_gui")),
            "rc_tire_drift", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/rc_tire_drift_gui")),
            "rc_tire_grip", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/rc_tire_grip_gui")),
            "rc_tire_offroad", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/rc_tire_offroad_gui")),
            "rc_tire_spike", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/rc_tire_spike_gui"))
    );

    public RcTireItemRenderer() {
        super(new RcTireModel());
    }

    /**
     * RCカーの wheel_* ボーン位置へ直接差し込み描画するための専用エントリ。
     * GeoItemRenderer.renderByItem が内部で行う (+0.5, +0.51, +0.5) 平行移動を打ち消し、
     * タイヤモデルの原点 [0, 0, 0] が wheel_* ボーンの回転中心と100%一致するように描画する。
     */
    public void renderAttachedWheel(ItemStack tireStack, PoseStack poseStack, MultiBufferSource bufferSource,
                                    int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.translate(-0.5F, -0.51F, -0.5F);
        super.renderByItem(tireStack, ItemDisplayContext.NONE, poseStack, bufferSource, packedLight, packedOverlay);
        poseStack.popPose();
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        boolean hasCustom3D = (stack.getItem() instanceof RcTireItem tire) && RcTireModel.hasTireGeoModel(tire);

        if (transformType == ItemDisplayContext.GUI || !hasCustom3D) {
            if (renderGuiFallback(stack, transformType, poseStack, bufferSource, packedLight, packedOverlay)) {
                return;
            }
        }

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        poseStack.scale(ITEM_MODEL_SCALE, ITEM_MODEL_SCALE, ITEM_MODEL_SCALE);
        poseStack.translate(-0.5F, -0.5F, -0.5F);
        super.renderByItem(stack, transformType, poseStack, bufferSource, packedLight, packedOverlay);
        poseStack.popPose();
    }

    private boolean renderGuiFallback(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack,
                                      MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        ModelResourceLocation guiLoc = GUI_MODELS.get(path);
        if (guiLoc == null) return false;

        BakedModel guiModel = Minecraft.getInstance().getModelManager().getModel(guiLoc);
        if (guiModel == null || guiModel == Minecraft.getInstance().getModelManager().getMissingModel()) {
            return false;
        }

        poseStack.pushPose();
        if (transformType != ItemDisplayContext.GUI) {
            poseStack.translate(0.5F, 0.5F, 0.5F);
            guiModel.getTransforms().getTransform(transformType).apply(false, poseStack);
            poseStack.translate(-0.5F, -0.5F, -0.5F);
        }
        for (BakedModel pass : guiModel.getRenderPasses(stack, true)) {
            for (RenderType renderType : pass.getRenderTypes(stack, true)) {
                VertexConsumer vertexConsumer = ItemRenderer.getFoilBufferDirect(bufferSource, renderType, true, stack.hasFoil());
                Minecraft.getInstance().getItemRenderer().renderModelLists(pass, stack, packedLight, packedOverlay, poseStack, vertexConsumer);
            }
        }
        poseStack.popPose();
        return true;
    }
}
