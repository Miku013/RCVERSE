package com.microdrone.mod.client.renderer.hexapod;

import com.microdrone.mod.MicroDroneMod;
import com.microdrone.mod.entity.hexapod.HexapodLeg;
import com.microdrone.mod.entity.hexapod.LegType;
import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;

/**
 * 多脚戦車 (Hexapod) GeckoLibモデル定義
 * 各ボーンの初期角度（ハの字展開）を保持し、IKおよび歩行制御角度を反映
 */
public class RcHexapodGeoModel extends GeoModel<RcHexapodEntity> {

    private static final ResourceLocation MODEL_RESOURCE =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "geo/rc_hexapod.geo.json");
    private static final ResourceLocation TEXTURE_RESOURCE =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "textures/entity/rc_hexapod.png");
    private static final ResourceLocation ANIMATION_RESOURCE =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "animations/empty.animation.json"); // 手動IK制御のため空アニメ

    @Override
    public ResourceLocation getModelResource(RcHexapodEntity animatable) {
        return MODEL_RESOURCE;
    }

    @Override
    public ResourceLocation getTextureResource(RcHexapodEntity animatable) {
        return TEXTURE_RESOURCE;
    }

    @Override
    public ResourceLocation getAnimationResource(RcHexapodEntity animatable) {
        return ANIMATION_RESOURCE;
    }

    @Override
    public void setCustomAnimations(RcHexapodEntity animatable, long instanceId, AnimationState<RcHexapodEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);

        // 6本の脚のボーン角度を反映
        for (LegType type : LegType.values()) {
            HexapodLeg leg = animatable.getLeg(type);
            if (leg == null) continue;

            // 1. Hipボーン (ヨー回転: 水平スイング)
            GeoBone hipBone = this.getAnimationProcessor().getBone(type.getHipBoneName());
            if (hipBone != null) {
                // モデル初期角度（前脚+30°, 後脚-30°等）に現在のアニメーション角度を加算
                float hipYawDeg = type.getBaseSpreadAngle() + leg.currentHipYaw;
                hipBone.setRotY(hipYawDeg * Mth.DEG_TO_RAD);
            }

            // 2. Upperボーン (ピッチ回転: 上下リフト)
            GeoBone upperBone = this.getAnimationProcessor().getBone(type.getUpperBoneName());
            if (upperBone != null) {
                upperBone.setRotX(leg.currentUpperPitch * Mth.DEG_TO_RAD);
            }

            // 3. Lowerボーン (膝ピッチ回転: 屈伸)
            GeoBone lowerBone = this.getAnimationProcessor().getBone(type.getLowerBoneName());
            if (lowerBone != null) {
                lowerBone.setRotX(leg.currentLowerPitch * Mth.DEG_TO_RAD);
            }
        }
    }
}
