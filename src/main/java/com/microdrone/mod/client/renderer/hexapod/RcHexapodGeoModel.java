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

            // 1. Hipボーン (Y軸回転: 水平ヨー軸スイング)
            GeoBone hipBone = this.getAnimationProcessor().getBone(type.getHipBoneName());
            if (hipBone != null) {
                // モデルベースハの字角度に、スイング差分角を加算
                float hipYawDeg = type.getBaseSpreadAngle() + leg.currentHipYaw;
                hipBone.setRotY(hipYawDeg * Mth.DEG_TO_RAD);
            }

            // 2. Upperボーン (★Z軸回転★: 上下リフト)
            // 脚は横(X軸)に伸びているため、上下に曲がる関節軸はZ軸！
            GeoBone upperBone = this.getAnimationProcessor().getBone(type.getUpperBoneName());
            if (upperBone != null) {
                // 左脚は+Z回転で上方リフト、右脚は-Z回転で上方リフト
                float rotZ = (type.isLeftSide() ? leg.currentUpperPitch : -leg.currentUpperPitch) * Mth.DEG_TO_RAD;
                upperBone.setRotZ(rotZ);
                upperBone.setRotX(0.0f); // X軸のねじれを完全防止
            }

            // 3. Lowerボーン (★Z軸回転★: 膝屈伸)
            GeoBone lowerBone = this.getAnimationProcessor().getBone(type.getLowerBoneName());
            if (lowerBone != null) {
                // 左脚は+Z回転で伸長、右脚は-Z回転で伸長
                float rotZ = (type.isLeftSide() ? leg.currentLowerPitch : -leg.currentLowerPitch) * Mth.DEG_TO_RAD;
                lowerBone.setRotZ(rotZ);
                lowerBone.setRotX(0.0f); // X軸のねじれを完全防止
            }
        }
    }
}
