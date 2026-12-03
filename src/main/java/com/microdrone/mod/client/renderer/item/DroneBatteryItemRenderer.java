package com.microdrone.mod.client.renderer.item;

import com.microdrone.mod.MicroDroneMod;
import com.microdrone.mod.client.model.DroneBatteryModel;
import com.microdrone.mod.item.DroneBatteryItem;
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
 * バッテリーアイテムの Tier 別 GeckoLib 3Dレンダラー。
 * - GUI（インベントリ・作業台一覧アイコン）では見やすい 2D ドット絵アイコンを描画
 * - 3D表示（ピット作業台スロット・急速充電器・手持ち等）では、該当Tierの .geo.json が存在すれば
 *   3×3×3ブロック（48px）作成モデル向けの縮小スケール（0.30x）で高精細3D描画し、
 *   未配置のTierは安全に2Dアイコンモデルへフォールバックする。
 */
public class DroneBatteryItemRenderer extends GeoItemRenderer<DroneBatteryItem> {

    /** 3×3×3ブロック(48px)で作成した高精細モデルを標準アイテム空間へ収める縮小率 */
    private static final float LARGE_MODEL_SCALE = 0.30F;

    public static final Map<String, ModelResourceLocation> GUI_MODELS = Map.of(
            "battery_tier_1", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/battery_tier_1_gui")),
            "battery_tier_2", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/battery_tier_2_gui")),
            "battery_tier_3", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/battery_tier_3_gui")),
            "battery_tier_4", ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "item/battery_tier_4_gui"))
    );

    public DroneBatteryItemRenderer() {
        super(new DroneBatteryModel());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        boolean hasCustom3D = (stack.getItem() instanceof DroneBatteryItem bat) && DroneBatteryModel.hasTierGeoModel(bat);

        // GUIアイコン、または該当Tierの3Dモデル(.geo.json)がまだ未配置の場合は従来の2Dモデルを安全に描画
        if (transformType == ItemDisplayContext.GUI || !hasCustom3D) {
            if (renderGuiFallback(stack, transformType, poseStack, bufferSource, packedLight, packedOverlay)) {
                return;
            }
        }

        // 3×3×3ブロック(48px)作成モデルをアイテム中心基準で縮小して3D描画
        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        poseStack.scale(LARGE_MODEL_SCALE, LARGE_MODEL_SCALE, LARGE_MODEL_SCALE);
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
