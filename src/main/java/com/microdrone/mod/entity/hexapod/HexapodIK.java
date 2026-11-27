package com.microdrone.mod.entity.hexapod;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 多脚戦車 2リンク+ヨー軸 IK (逆運動学) 計算エンジン
 * 目標足先座標 (X, Y, Z) から、Hip (ヨー), Upper (ピッチ), Lower (膝ピッチ) の3関節角度を逆算
 */
public class HexapodIK {

    // Blockbenchモデルから計測された実測リンク長 (ブロック単位: 1ブロック = 16ユニット)
    public static final double L1_COXA = 2.0 / 16.0;   // Hip ➜ Upper 水平張り出し長 (0.125m)
    public static final double L2_FEMUR = 6.0 / 16.0;  // Upper ➜ Lower 大腿部長 (0.375m)
    public static final double L3_TIBIA = 15.0 / 16.0; // Lower ➜ Tip 下腿部・脛長 (0.9375m)

    // 脚の物理的可動リーチ限界 (メートル単位)
    public static final double MAX_REACH = (2.0 + 6.0 + 15.0) / 16.0; // 1.4375m
    public static final double MIN_REACH = (15.0 - 6.0) / 16.0;        // 0.5625m

    // レストポーズ時の足先ローカル座標 (Blockbench初期立ち姿勢基準)
    // X=±19.0/16, Y=0.0/16, Zは脚タイプ依存
    public static final double REST_FOOT_X = 19.0 / 16.0;
    public static final double REST_HIP_Y = 10.0 / 16.0;

    /**
     * IK計算結果
     */
    public record IKResult(
            float hipYawDeg,       // Hip ヨー角 (度)
            float upperPitchDeg,   // Upper ピッチ角 (度)
            float lowerPitchDeg,   // Lower 膝ピッチ角 (度)
            boolean reachable      // 目標地点に足が届くかどうか
    ) {}

    /**
     * 目標足先ローカル座標 (Hipピボット相対) から関節角度を逆算
     *
     * @param type         脚の種類 (左/右、ハの字角など)
     * @param targetOffset Hipピボットを原点 (0,0,0) とした目標足先オフセットベクトル
     * @return 計算された3関節の角度
     */
    public static IKResult solve(LegType type, Vec3 targetOffset) {
        // 左右対称化: 左脚は-X方向、右脚は+X方向
        double dx = type.isLeftSide() ? -targetOffset.x : targetOffset.x;
        double dy = targetOffset.y; // 垂直オフセット (Hipピボットから下はマイナス)
        double dz = targetOffset.z;

        // 1. Hip ヨー角 (水平面 XZ での振り角: レスト展開角からのスイング差分)
        double rawYawRad = Math.atan2(dz, dx);
        float rawYawDeg = (float) (rawYawRad * Mth.RAD_TO_DEG);
        // ベースハの字角度 (LF: 30, LM: 0, LR: -30) を差し引いた差分スイング角
        float baseSpread = type.getBaseSpreadAngle();
        float hipYawDeg = rawYawDeg - (type.isLeftSide() ? baseSpread : -baseSpread);

        // 2. 水平到達距離の計算
        double rTotal = Math.sqrt(dx * dx + dz * dz);
        double r = rTotal - L1_COXA; // Hip長 L1 を除いた2リンクの水平スパン
        if (r < 0.05) r = 0.05;

        // 3. 2リンク平面 (大腿 + 下腿) における直線距離 D
        double distSq = r * r + dy * dy;
        double dist = Math.sqrt(distSq);

        // 到達限界チェック
        double maxReach = L2_FEMUR + L3_TIBIA - 0.02;
        double minReach = Math.abs(L2_FEMUR - L3_TIBIA) + 0.02;
        boolean reachable = (dist <= maxReach && dist >= minReach);

        double clampedDist = Mth.clamp(dist, minReach, maxReach);

        // 4. 余弦定理による関節角度計算
        // cos(α): Upper関節の内角 (Upperと直線Dのなす角)
        double cosAlpha = (L2_FEMUR * L2_FEMUR + clampedDist * clampedDist - L3_TIBIA * L3_TIBIA)
                / (2.0 * L2_FEMUR * clampedDist);
        cosAlpha = Mth.clamp(cosAlpha, -1.0, 1.0);
        double alpha = Math.acos(cosAlpha);

        // cos(β): Lower膝関節の内角 (UpperとLowerのなす角)
        double cosBeta = (L2_FEMUR * L2_FEMUR + L3_TIBIA * L3_TIBIA - clampedDist * clampedDist)
                / (2.0 * L2_FEMUR * L3_TIBIA);
        cosBeta = Mth.clamp(cosBeta, -1.0, 1.0);
        double beta = Math.acos(cosBeta);

        // 直線Dの仰角 γ
        double gamma = Math.atan2(dy, r);

        // 5. モデルの初期立ち姿勢（レストポーズ）との差分角度に変換
        // レストポーズ時: Upper = 45°, Lower = -70°
        // Upperピッチ角 (持ち上げでプラス、下げでマイナス)
        double upperAngleRad = gamma + alpha;
        // 初期レスト角 45° (約0.785ラジアン) との差分
        float upperPitchDeg = (float) ((upperAngleRad - Math.toRadians(45.0)) * Mth.RAD_TO_DEG);

        // Lower膝ピッチ角 (屈伸)
        // 初期レスト角 -70° との差分
        double lowerAngleRad = Math.PI - beta;
        float lowerPitchDeg = (float) ((Math.toRadians(70.0) - lowerAngleRad) * Mth.RAD_TO_DEG);

        // 関節の可動範囲制限 (安全リミッター)
        upperPitchDeg = Mth.clamp(upperPitchDeg, -50.0f, 50.0f);
        lowerPitchDeg = Mth.clamp(lowerPitchDeg, -60.0f, 60.0f);
        hipYawDeg = Mth.clamp(hipYawDeg, -45.0f, 45.0f);

        return new IKResult(hipYawDeg, upperPitchDeg, lowerPitchDeg, reachable);
    }
}
