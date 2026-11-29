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
        // 注意: GeckoLib 4では setRot はモデルの初期回転(initialSnapshot)に加算されるため、
        // 静止時は 0.0f (差分ゼロ) を渡すことで Blockbench の美しい初期ハの字ポーズが100%維持される。
        for (LegType type : LegType.values()) {
            HexapodLeg leg = animatable.getLeg(type);
            if (leg == null) continue;

            // 1. Hipボーン (Y軸回転: 水平ヨー軸ハの字展開 + 前方スイング差分)
            GeoBone hipBone = this.getAnimationProcessor().getBone(type.getHipBoneName());
            if (hipBone != null) {
                // モデルのHipボーン回転 (外向きハの字角 + スイング差分角で美しく外側に展開)
                float yaw = type.getBaseSpreadAngle() + leg.currentHipYaw;
                hipBone.setRotY(yaw * Mth.DEG_TO_RAD);
                leg.appliedHipBone = hipBone.getName();
            } else {
                leg.appliedHipBone = "NOT_FOUND:" + type.getHipBoneName();
            }

            // 2. Upperボーン (Z軸回転: 上下リフト差分 - 上に持ち上げる正しい回転方向)
            GeoBone upperBone = this.getAnimationProcessor().getBone(type.getUpperBoneName());
            if (upperBone != null) {
                float rotZ = (type.isLeftSide() ? leg.currentUpperPitch : -leg.currentUpperPitch) * Mth.DEG_TO_RAD;
                upperBone.setRotZ(rotZ);
                upperBone.setRotX(0.0f);
                leg.appliedUpperBone = upperBone.getName();
            } else {
                leg.appliedUpperBone = "NOT_FOUND:" + type.getUpperBoneName();
            }

            // 3. Lowerボーン (Z軸回転: 膝屈伸差分)
            GeoBone lowerBone = this.getAnimationProcessor().getBone(type.getLowerBoneName());
            if (lowerBone != null) {
                float rotZ = (type.isLeftSide() ? leg.currentLowerPitch : -leg.currentLowerPitch) * Mth.DEG_TO_RAD;
                lowerBone.setRotZ(rotZ);
                lowerBone.setRotX(0.0f);
                leg.appliedLowerBone = lowerBone.getName();
            } else {
                leg.appliedLowerBone = "NOT_FOUND:" + type.getLowerBoneName();
            }
        }
    }
}
