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

        // 0. 車体ボディのロール・ピッチ傾斜適応 (第6段階: AdaptiveBodyStabilizer)
        // 初期回転(initialSnapshot)を完全維持し、地形適応傾斜差分を地形に沿って正しく加算
        GeoBone bodyBone = this.getAnimationProcessor().getBone("body");
        if (bodyBone != null) {
            float baseRotX = bodyBone.getInitialSnapshot().getRotX();
            float baseRotZ = bodyBone.getInitialSnapshot().getRotZ();
            bodyBone.setRotX(baseRotX - animatable.bodyPitch * Mth.DEG_TO_RAD);
            bodyBone.setRotZ(baseRotZ - animatable.bodyRoll * Mth.DEG_TO_RAD);
        }

        // 0.5 外装カバー(exterior)の自動リフトアップ演出 (ピット分解整備画面用)
        GeoBone exteriorBone = this.getAnimationProcessor().getBone("exterior");
        if (exteriorBone != null) {
            exteriorBone.setPosY(animatable.exteriorLiftOffset * 14.0f);
        }

        // 6本の脚のボーン角度を反映
        // 注意: GeckoLib 4では setRot はモデルの初期回転(initialSnapshot)に加算されるため、
        // 静止時は 0.0f (差分ゼロ) を渡すことで Blockbench の美しい初期ハの字ポーズが100%維持される。
        float partialTick = animationState.getPartialTick();
        for (LegType type : LegType.values()) {
            HexapodLeg leg = animatable.getLeg(type);
            if (leg == null) continue;

            // 1. Hipボーン (Y軸回転: 車体のyRotO→yRot補間と完全同期するようpartialTickで補間)
            GeoBone hipBone = this.getAnimationProcessor().getBone(type.getHipBoneName());
            if (hipBone != null) {
                float baseRotY = hipBone.getInitialSnapshot().getRotY();
                float interpHipYaw = Mth.lerp(partialTick, leg.hipYawO, leg.currentHipYaw);
                float deltaYaw = interpHipYaw * Mth.DEG_TO_RAD;
                hipBone.setRotY(baseRotY + deltaYaw);
                leg.appliedHipBone = hipBone.getName();
            } else {
                leg.appliedHipBone = "NOT_FOUND:" + type.getHipBoneName();
            }

            // 2. Upperボーン (Z軸回転: 初期膝角度を完全維持し、上下リフト差分のみを加算)
            GeoBone upperBone = this.getAnimationProcessor().getBone(type.getUpperBoneName());
            if (upperBone != null) {
                float baseRotZ = upperBone.getInitialSnapshot().getRotZ();
                float deltaPitch = (type.isLeftSide() ? leg.currentUpperPitch : -leg.currentUpperPitch) * Mth.DEG_TO_RAD;
                upperBone.setRotZ(baseRotZ + deltaPitch);
                upperBone.setRotX(upperBone.getInitialSnapshot().getRotX());
                leg.appliedUpperBone = upperBone.getName();
            } else {
                leg.appliedUpperBone = "NOT_FOUND:" + type.getUpperBoneName();
            }

            // 3. Lowerボーン (Z軸回転: 初期屈伸角度を完全維持し、膝屈伸差分のみを加算)
            GeoBone lowerBone = this.getAnimationProcessor().getBone(type.getLowerBoneName());
            if (lowerBone != null) {
                float baseRotZ = lowerBone.getInitialSnapshot().getRotZ();
                float deltaPitch = (type.isLeftSide() ? leg.currentLowerPitch : -leg.currentLowerPitch) * Mth.DEG_TO_RAD;
                lowerBone.setRotZ(baseRotZ + deltaPitch);
                lowerBone.setRotX(lowerBone.getInitialSnapshot().getRotX());
                leg.appliedLowerBone = lowerBone.getName();
            } else {
                leg.appliedLowerBone = "NOT_FOUND:" + type.getLowerBoneName();
            }
        }
    }
}
