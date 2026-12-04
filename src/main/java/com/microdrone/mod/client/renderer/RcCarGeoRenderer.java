package com.microdrone.mod.client.renderer;

import com.microdrone.mod.client.model.RcCarGeoModel;
import com.microdrone.mod.client.model.RcTireModel;
import com.microdrone.mod.client.renderer.item.RcTireItemRenderer;
import com.microdrone.mod.entity.RcCarEntity;
import com.microdrone.mod.item.RcTireItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.util.RenderUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RcCarGeoRenderer extends GeoEntityRenderer<RcCarEntity> {

    private record WheelReplacement(Matrix4f poseMatrix, Matrix4f staticPoseMatrix, float targetWidth, float targetDiameter,
            boolean outwardIsPosX, float initialRotZ, RcTireItem.TireType tireType) {
    }

    private final List<WheelReplacement> pendingWheelReplacements = new ArrayList<>(4);

    // 通常ライト／ブレーキ強発光の加算カラー (ARGB)
    private static final int EMISSIVE_COLOR_FRONT = 0xFFD8D8D8;
    private static final int EMISSIVE_COLOR_TAIL_DIM = 0xFF555555;
    private static final int EMISSIVE_COLOR_BRAKE_PRIMARY = 0xFFFFFFFF;
    private static final int EMISSIVE_COLOR_BRAKE_BOOST = 0xFF808080;

    enum RenderPass {
        BASE,
        GLASS,
        EMISSIVE
    }

    private RenderPass renderPass = RenderPass.BASE;
    private boolean insideLiftedExterior = false;

    private enum LightBoneType {
        NONE,
        RETRACT_BODY,
        FRONT_OR_GENERAL,
        REAR_OR_BRAKE
    }

    public RcCarGeoRenderer(EntityRendererProvider.Context context) {
        super(context, new RcCarGeoModel());
        this.shadowRadius = 0.25F; // 1/5 RCカーの影の半径
        addRenderLayer(new RcCarGlassLayer(this));
        addRenderLayer(new RcCarEmissiveLayer(this));
        addRenderLayer(new RcCarDecalLayer(this));
    }

    void setRenderPass(RenderPass renderPass) {
        this.renderPass = renderPass;
    }

    @Override
    public void render(RcCarEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
            MultiBufferSource bufferSource, int packedLight) {
        // レスキュー点滅演出: 点滅タイマー作動中は2tickおきに描画をスキップして高速点滅
        if (entity.getResyncBlinkTicks() > 0) {
            if ((entity.getResyncBlinkTicks() / 2) % 2 == 0) {
                return;
            }
        }

        poseStack.pushPose();

        float yaw;
        float roll;
        float pitch;

        if (!entity.isLocallyControlled() && !com.microdrone.mod.client.ReplayHelper.isReplayActive()) {
            // 他プレイヤー操縦・リモート車両: Snapshot Interpolation（第1段階）
            // サーバーから受信したスナップショットを 100ms 遅延バッファで滑らかに毎フレーム補間
            long renderTime = System.currentTimeMillis()
                    - com.microdrone.mod.sync.VehicleSnapshotBuffer.DEFAULT_INTERPOLATION_DELAY_MS;
            com.microdrone.mod.sync.InterpolatedTransform transform = entity.getSnapshotBuffer()
                    .interpolate(renderTime);

            if (transform.valid()) {
                // Minecraftバニラの基準描画位置との差分をオフセット移動（物理演算やAABBを破壊せず描画のみ滑らかにする）
                double vanillaX = Mth.lerp((double) partialTick, entity.xOld, entity.getX());
                double vanillaY = Mth.lerp((double) partialTick, entity.yOld, entity.getY());
                double vanillaZ = Mth.lerp((double) partialTick, entity.zOld, entity.getZ());

                poseStack.translate(transform.x() - vanillaX, transform.y() - vanillaY, transform.z() - vanillaZ);

                yaw = transform.yaw();
                roll = transform.roll();
                pitch = transform.pitch();
            } else {
                yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
                roll = Mth.lerp(partialTick, entity.prevRollAngle, entity.getRollAngle());
                pitch = Mth.lerp(partialTick, entity.prevPitchAngle, entity.getPitchAngle());
            }
        } else {
            // 自プレイヤー操縦時: クライアント側ローカル物理演算の最新値をダイレクト描画
            yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
            roll = Mth.lerp(partialTick, entity.prevRollAngle, entity.getRollAngle());
            pitch = Mth.lerp(partialTick, entity.prevPitchAngle, entity.getPitchAngle());
        }

        // 1/5 スケールに縮小（手のひら・卓上マイクロRCカーサイズ）+ 外部コンフィグ倍率適用
        float configScale = com.microdrone.mod.config.car.CarConfigManager
                .getConfig(entity.getVariantId()).properties.scale;
        poseStack.scale(0.2F * configScale, 0.2F * configScale, 0.2F * configScale);

        // 車体の進行方向の回転（正面合わせ）
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));

        // サスペンション・路面追従によるロール（横傾き: 符号反転 -roll で持ち上がり/沈み込みを正常化）
        if (Math.abs(roll) > 0.01f) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(-roll));
        }

        // サスペンション・路面追従によるピッチ（前後傾き: 符号反転 -pitch で段差前上がり/ノーズダイブを正常化）
        if (Math.abs(pitch) > 0.01f) {
            poseStack.mulPose(Axis.XP.rotationDegrees(-pitch));
        }

        this.pendingWheelReplacements.clear();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        poseStack.popPose();

        // バッファ競合を防ぐため、車体本体・ガラス・発光レイヤー描画完了後に差し替え3Dタイヤを一括描画
        if (!this.pendingWheelReplacements.isEmpty()) {
            renderPendingWheels(bufferSource, packedLight);
            this.pendingWheelReplacements.clear();
        }
    }

    private void renderPendingWheels(MultiBufferSource bufferSource, int packedLight) {
        RcTireItemRenderer tireRenderer = RcTireItemRenderer.getShared();
        for (WheelReplacement wr : this.pendingWheelReplacements) {
            ItemStack tireStack = RcTireItem.createStackForType(wr.tireType());
            RcTireModel.TireModelBounds modelBounds = RcTireModel.getTireBounds(wr.tireType());

            // タイヤモデルは幅=Z軸, 円の直径=X×Y平面で作られている
            float sxy = wr.targetDiameter() / Math.max(0.05F, modelBounds.diameterXY());
            float sz = wr.targetWidth() / Math.max(0.05F, modelBounds.widthZ());

            // 1. 回転部(tire / rim): 走行回転を含む行列で描画
            PoseStack wheelPose = new PoseStack();
            wheelPose.last().pose().set(wr.poseMatrix());
            wheelPose.last().normal().set(wr.poseMatrix()).invert().transpose();

            // 一部車種(86等)の左輪ボーン初期Z回転(90度)を打ち消して4輪とも直立させる
            if (Math.abs(wr.initialRotZ()) > 0.001F) {
                wheelPose.mulPose(Axis.ZP.rotation(-wr.initialRotZ()));
            }
            // 元モデルのホイール同様、ピボット(車軸根元)から外側へタイヤ幅の約半分せり出してツライチ配置
            float outwardSign = wr.outwardIsPosX() ? 1.0F : -1.0F;
            float outwardOffset = outwardSign * wr.targetWidth() * 0.45F;
            float rotYDeg = wr.outwardIsPosX() ? -90.0F : 90.0F;

            wheelPose.translate(outwardOffset, 0.0F, 0.0F);
            // スポーク表側が車体の外側・ブレーキパッドが車体の内側を向くようにY軸±90度回転
            wheelPose.mulPose(Axis.YP.rotationDegrees(rotYDeg));
            wheelPose.scale(sxy, sxy, sz);
            // 円の回転中心(X, Y)はモデルの原点(0, 0)をそのまま維持してブレのない真円回転にし、車軸方向(Z)の厚み中心のみ合わせる
            wheelPose.translate(0.0F, 0.0F, -modelBounds.centerZ());

            tireRenderer.renderAttachedWheel(tireStack, wheelPose, bufferSource, packedLight,
                    OverlayTexture.NO_OVERLAY, RcTireItemRenderer.WheelRenderPart.ROTATING_ONLY);

            // 2. 静止部(brake_pad): 走行回転のみを除いた行列(ステアリング＆サスペンション追従)で描画
            PoseStack brakePose = new PoseStack();
            brakePose.last().pose().set(wr.staticPoseMatrix());
            brakePose.last().normal().set(wr.staticPoseMatrix()).invert().transpose();
            brakePose.translate(outwardOffset, 0.0F, 0.0F);
            brakePose.mulPose(Axis.YP.rotationDegrees(rotYDeg));
            brakePose.scale(sxy, sxy, sz);
            brakePose.translate(0.0F, 0.0F, -modelBounds.centerZ());

            tireRenderer.renderAttachedWheel(tireStack, brakePose, bufferSource, packedLight,
                    OverlayTexture.NO_OVERLAY, RcTireItemRenderer.WheelRenderPart.BRAKE_ONLY);
        }
    }

    /**
     * ピット整備モードで外装カウルがフェードアウト／フェードイン中の間のみ半透明RenderTypeを使用
     * (通常走行時・完全装着時・完全開放時は標準Cutoutを維持)
     */
    @Override
    public RenderType getRenderType(RcCarEntity animatable, net.minecraft.resources.ResourceLocation texture,
                                    @org.jetbrains.annotations.Nullable MultiBufferSource bufferSource, float partialTick) {
        if (this.renderPass == RenderPass.BASE && animatable.isPitPreview
                && animatable.exteriorLiftOffset > 0.005F && animatable.exteriorLiftOffset < 0.98F) {
            return RenderType.entityTranslucent(texture);
        }
        return super.getRenderType(animatable, texture, bufferSource, partialTick);
    }

    @Override
    public void renderRecursively(PoseStack poseStack, RcCarEntity animatable, GeoBone bone, RenderType renderType,
            MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender, float partialTick,
            int packedLight, int packedOverlay, int colour) {
        boolean isGlass = isGlassBone(bone.getName());
        boolean isBody = isBodyBone(bone.getName());
        LightBoneType lightType = classifyLightBone(bone.getName());

        // ピット整備モード: ボディ外装・ガラス・ライト系ボーンのみ上へ持ち上げながら半透明フェードアウト
        if (animatable.isPitPreview && animatable.exteriorLiftOffset > 0.005F && !this.insideLiftedExterior
                && isExteriorLiftBone(bone.getName(), isBody, isGlass, lightType)) {
            float lift = Mth.clamp(animatable.exteriorLiftOffset, 0.0F, 1.0F);
            float alpha = Mth.clamp(1.0F - lift, 0.0F, 1.0F);
            if (alpha <= 0.02F) {
                return; // 完全フェードアウト後は外装・ガラス・ライトを一括スキップ
            }
            int origA = (colour >>> 24) & 0xFF;
            int fadedA = Mth.clamp((int) (origA * alpha), 0, 255);
            int fadedColour = (fadedA << 24) | (colour & 0x00FFFFFF);

            this.insideLiftedExterior = true;
            poseStack.pushPose();
            poseStack.translate(0.0, lift * 1.6, 0.0);
            try {
                renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                        isReRender, partialTick, packedLight, packedOverlay, fadedColour);
            } finally {
                poseStack.popPose();
                this.insideLiftedExterior = false;
            }
            return;
        }

        boolean headlightOn = animatable.isHeadlightOn();
        boolean brakeOn = animatable.isBrakeLightOn();

        // 染料による車体塗装色 (未塗装の場合はデフォルトテクスチャ colour、フェード中のアルファは保持)
        int bodyColor = animatable.getBodyColor();
        int effectiveColour = (bodyColor != -1 && isBody) ? ((colour & 0xFF000000) | (bodyColor & 0x00FFFFFF)) : colour;

        if (this.renderPass == RenderPass.GLASS) {
            int cubeColour = isGlass ? colour : 0;
            renderBoneFiltered(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick,
                    packedLight, packedOverlay, colour, packedLight, cubeColour, 0);
            return;
        }

        if (this.renderPass == RenderPass.EMISSIVE) {
            int primaryColor = 0;
            int boostColor = 0;

            if (lightType == LightBoneType.REAR_OR_BRAKE) {
                if (brakeOn) {
                    primaryColor = EMISSIVE_COLOR_BRAKE_PRIMARY;
                    boostColor = EMISSIVE_COLOR_BRAKE_BOOST;
                } else if (headlightOn) {
                    primaryColor = EMISSIVE_COLOR_TAIL_DIM;
                }
            } else if (lightType == LightBoneType.FRONT_OR_GENERAL && headlightOn) {
                primaryColor = EMISSIVE_COLOR_FRONT;
            }

            renderBoneFiltered(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick,
                    packedLight, packedOverlay, colour, LightTexture.FULL_BRIGHT, primaryColor, boostColor);
            return;
        }

        // BASEパス: 交換タイヤの3Dモデル(.geo.json)が配置されている場合、デフォルトホイール描画をスキップして後段で3D差し替え
        String lowerName = bone.getName().toLowerCase(Locale.ROOT);
        boolean isFrontWheel = "wheel_fl".equals(lowerName) || "wheel_fr".equals(lowerName);
        boolean isRearWheel = "wheel_rl".equals(lowerName) || "wheel_rr".equals(lowerName);
        if (isFrontWheel || isRearWheel) {
            RcTireItem.TireType activeTire = isFrontWheel ? animatable.getFrontTireType()
                    : animatable.getRearTireType();
            if (activeTire != null && RcTireModel.hasTireGeoModel(activeTire)) {
                recordWheelReplacement(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender,
                        partialTick, packedLight, packedOverlay, colour, activeTire);
                return;
            }
        }

        // BASEパス: ガラスボーンは半透明レイヤー側で描くため、ここではキューブ描画のみスキップして子ボーンへ進む
        if (isGlass) {
            renderBoneFiltered(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick,
                    packedLight, packedOverlay, colour, packedLight, 0, 0);
            return;
        }

        if ((headlightOn && lightType != LightBoneType.NONE)
                || (brakeOn && lightType == LightBoneType.REAR_OR_BRAKE)) {
            packedLight = LightTexture.FULL_BRIGHT;
        }
        super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick,
                packedLight, packedOverlay, effectiveColour);
    }

    /**
     * デフォルトホイールキューブ描画をスキップし、ボーンのピボット原点と車軸高さ(pivotY*2)基準の
     * 正確なタイヤ外径・幅・外側向きを後段差し替えキューへ記録
     */
    private void recordWheelReplacement(PoseStack poseStack, RcCarEntity animatable, GeoBone bone,
            RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
            boolean isReRender, float partialTick, int packedLight, int packedOverlay,
            int childColour, RcTireItem.TireType tireType) {
        // ブレーキキャリパー(brake_pad)用の静止行列: wheel_* の走行回転を含まず、ステアリング＆サスペンションのみ反映
        Matrix4f staticMat = null;
        if (!bone.isHidden()) {
            poseStack.pushPose();
            RenderUtil.translateMatrixToBone(poseStack, bone);
            RenderUtil.translateToPivotPoint(poseStack, bone);
            staticMat = new Matrix4f(poseStack.last().pose());
            poseStack.popPose();
        }

        poseStack.pushPose();
        RenderUtil.prepMatrixForBone(poseStack, bone);

        if (!bone.isHidden() && staticMat != null) {
            // 離れたキューブによる外接ボックス異常膨張を完全回避するため、車軸高さ(pivotY)を外径基準にする
            // (未回転AABB補正込みでデフォルトタイヤと同一外径になる係数 2.48F、大型自作モデル対応のため上限2.50F)
            float pivotYBlocks = Math.abs(bone.getPivotY()) / 16.0F;
            float targetDiameter = Mth.clamp(pivotYBlocks * 2.25F, 0.35F, 2.50F);
            float targetWidth = targetDiameter * 0.42F;
            // GeckoLibボーンのpivotX符号から「車体の外側が+Xか-Xか」を車種非依存で自動判定
            boolean outwardIsPosX = bone.getPivotX() >= 0.0F;
            float initialRotZ = bone.getInitialSnapshot().getRotZ();

            // prepMatrixForBone末尾の translateAwayFromPivotPoint(-pivot) を相殺し、各輪の車軸ピボット中心へ配置
            poseStack.pushPose();
            RenderUtil.translateToPivotPoint(poseStack, bone);
            this.pendingWheelReplacements.add(new WheelReplacement(
                    new Matrix4f(poseStack.last().pose()),
                    staticMat,
                    targetWidth, targetDiameter, outwardIsPosX, initialRotZ, tireType));
            poseStack.popPose();
        }

        if (!bone.isHidingChildren()) {
            renderChildBones(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick,
                    packedLight, packedOverlay, childColour);
        }
        poseStack.popPose();
    }

    /**
     * ボーンの変換行列と子ボーン再帰を維持したまま、条件を満たすボーンのキューブのみを描画する
     */
    private void renderBoneFiltered(PoseStack poseStack, RcCarEntity animatable, GeoBone bone,
            RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
            boolean isReRender, float partialTick, int packedLight, int packedOverlay, int childColour,
            int cubeLight, int primaryCubeColour, int boostCubeColour) {
        poseStack.pushPose();
        RenderUtil.prepMatrixForBone(poseStack, bone);
        if (primaryCubeColour != 0 && !bone.isHidden()) {
            renderCubesOfBone(poseStack, bone, buffer, cubeLight, packedOverlay, primaryCubeColour);
            if (boostCubeColour != 0) {
                renderCubesOfBone(poseStack, bone, buffer, cubeLight, packedOverlay, boostCubeColour);
            }
        }
        if (!bone.isHidingChildren()) {
            renderChildBones(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick,
                    packedLight, packedOverlay, childColour);
        }
        poseStack.popPose();
    }

    private static boolean isExteriorLiftBone(String boneName, boolean isBody, boolean isGlass, LightBoneType lightType) {
        String name = boneName.toLowerCase(Locale.ROOT);
        // シャーシ骨格・足回り・内部パーツスロットは外装リフト対象から除外して作業台に残す
        if (name.equals("root")
                || name.startsWith("chassis")
                || name.equals("bodychassis")
                || name.startsWith("steer_")
                || name.startsWith("wheel_")
                || name.startsWith("slot_")
                || name.equals("battery_slot")
                || name.equals("motor")) {
            return false;
        }
        return isBody || isGlass || lightType != LightBoneType.NONE
                || name.equals("exterior") || name.startsWith("exterior_")
                || name.equals("camera");
    }

    private static boolean isGlassBone(String boneName) {
        String name = boneName.toLowerCase(Locale.ROOT);
        return name.contains("glass") || name.contains("window");
    }

    private static boolean isBodyBone(String boneName) {
        String name = boneName.toLowerCase(Locale.ROOT);
        return name.equals("body")
                || name.equals("sidemirro")
                || name.equals("sidemirror")
                || name.startsWith("retractable")
                || name.equals("roof")
                || name.equals("hood")
                || name.equals("door")
                || name.equals("trunk")
                || name.equals("bumper")
                || name.equals("spoiler");
    }

    private static LightBoneType classifyLightBone(String boneName) {
        String name = boneName.toLowerCase(Locale.ROOT);
        if (name.contains("brake")
                || name.contains("taillight")
                || name.contains("tail_light")
                || name.contains("rear_light")
                || name.contains("rearlight")) {
            return LightBoneType.REAR_OR_BRAKE;
        }
        if (name.contains("headlight")
                || name.contains("head_light")
                || name.contains("front_light")
                || name.contains("frontlight")
                || name.contains("light")
                || name.contains("lamp")
                || name.contains("emissive")) {
            return LightBoneType.FRONT_OR_GENERAL;
        }
        if (name.contains("retract")) {
            return LightBoneType.RETRACT_BODY;
        }
        return LightBoneType.NONE;
    }
}
