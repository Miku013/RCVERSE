package com.microdrone.mod.client.controller;

import com.microdrone.mod.MicroDroneMod;
import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import com.microdrone.mod.network.DroneControlPayload;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 多脚戦車（Hexapod Tank）専用クライアントコントローラー
 * プロポ操縦時のキー入力キャプチャ、地上定点カメラ／三人称チェイスカメラの制御を担当
 */
public class RcHexapodClientController implements RcVehicleClientController {

    private RcViewMode viewMode = RcViewMode.GROUND;
    private float smoothCamYaw = 0.0f;
    private float smoothCamPitch = 0.0f;
    private boolean isCameraInitialized = false;

    @Override
    public void onStart(Entity vehicle, LocalPlayer player, double startX, double startY, double startZ) {
        viewMode = RcViewMode.GROUND;
        isCameraInitialized = false;
        if (player != null) {
            player.setInvisible(false);
            Minecraft.getInstance().setCameraEntity(player);
            Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
            player.displayClientMessage(Component.literal("§6[多脚戦車] §aプロポ操縦を開始しました (W/S: 前進後退, A/D: 旋回)"), true);
        }
    }

    @Override
    public void onStop(Entity vehicle, LocalPlayer player) {
        isCameraInitialized = false;
        if (player != null) {
            player.setInvisible(false);
            Minecraft.getInstance().setCameraEntity(player);
            Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
            player.displayClientMessage(Component.literal("§6[多脚戦車] §7プロポ操縦を終了しました"), true);
        }
    }

    @Override
    public void handleTickInput(LocalPlayer player, Entity vehicle, InputSnapshot input, double startX, double startY, double startZ) {
        if (!(vehicle instanceof RcHexapodEntity hexapod)) return;

        // プレイヤー位置を操縦開始位置に固定（スニークで操縦解除）
        player.setPos(startX, startY, startZ);

        // クライアント側ローカルの即時反映
        hexapod.inputForward = input.forward();
        hexapod.inputSteer = input.strafe();
        hexapod.inputJump = input.vertical() > 0.5f;

        float mouseYaw = player.getYRot();
        float mousePitch = player.getXRot();

        if (Math.max(Math.abs(input.forward()), Math.abs(input.strafe())) > 0.05f && player.tickCount % 5 == 0) {
            MicroDroneMod.LOGGER.info("[HEXAPOD CLIENT INPUT] Keys: [Fwd: {}, Strafe: {}] (A=Left+, D=Right-) | PlayerYaw: {}° | VehicleYaw: {}°",
                    String.format("%.2f", input.forward()), String.format("%.2f", input.strafe()),
                    String.format("%.1f", mouseYaw), String.format("%.1f", hexapod.getYRot()));
        }

        // サーバーへ操作パケットを送信
        PacketDistributor.sendToServer(new DroneControlPayload(
                hexapod.getId(),
                input.forward(),
                input.strafe(),
                input.vertical(),
                mouseYaw,
                mousePitch,
                false
        ));
    }

    @Override
    public void computeCameraAngles(ViewportEvent.ComputeCameraAngles event, Entity vehicle, double startX, double startY, double startZ) {
        if (!(vehicle instanceof RcHexapodEntity hexapod) || hexapod.isRemoved()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        float partialTick = (float) event.getPartialTick();
        float mouseYaw = mc.player.getYRot();
        float mousePitch = mc.player.getXRot();

        if (viewMode == RcViewMode.GROUND) {
            // 地上プロポ視点: 操縦者から機体を滑らかに注視追尾 (ステディカム補間)
            double entX = Mth.lerp(partialTick, hexapod.xOld, hexapod.getX());
            double entY = Mth.lerp(partialTick, hexapod.yOld, hexapod.getY()) + 0.35;
            double entZ = Mth.lerp(partialTick, hexapod.zOld, hexapod.getZ());
            double eyeX = mc.player.getX();
            double eyeY = mc.player.getEyeY();
            double eyeZ = mc.player.getZ();
            double dx = entX - eyeX;
            double dy = entY - eyeY;
            double dz = entZ - eyeZ;
            double distXZ = Math.sqrt(dx * dx + dz * dz);
            float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
            float targetPitch = (float) (-(Mth.atan2(dy, distXZ) * (180.0 / Math.PI)));

            if (!isCameraInitialized) {
                smoothCamYaw = targetYaw;
                smoothCamPitch = targetPitch;
                isCameraInitialized = true;
            } else {
                // 滑らかな角度補間 (0.22f): 微振動やガタつきを吸収し、ステディカムのように追尾
                smoothCamYaw = Mth.rotLerp(0.22f, smoothCamYaw, targetYaw);
                smoothCamPitch = Mth.lerp(0.22f, smoothCamPitch, targetPitch);
            }

            event.setYaw(smoothCamYaw);
            event.setPitch(smoothCamPitch);
        } else {
            // チェイス視点: 機体後方追従 (マウスによる自由な見回し + 車体振動の吸収)
            event.setYaw(mouseYaw);
            event.setPitch(mousePitch);
        }
    }

    @Override
    public void toggleViewMode(Entity vehicle, LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (!(vehicle instanceof RcHexapodEntity hexapod)) return;

        if (viewMode == RcViewMode.GROUND) {
            viewMode = RcViewMode.CHASE;
            if (player != null) {
                player.displayClientMessage(Component.literal("§6[多脚戦車] §bチェイス視点に切り替えました"), true);
                player.setInvisible(true);
            }
            mc.setCameraEntity(hexapod);
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        } else {
            viewMode = RcViewMode.GROUND;
            if (player != null) {
                player.displayClientMessage(Component.literal("§6[多脚戦車] §a地上プロポ視点に切り替えました"), true);
                player.setInvisible(false);
            }
            mc.setCameraEntity(player);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
    }

    @Override
    public RcViewMode getViewMode() {
        return viewMode;
    }

    @Override
    public CameraType getExpectedCameraType() {
        return (viewMode == RcViewMode.CHASE) ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON;
    }
}
