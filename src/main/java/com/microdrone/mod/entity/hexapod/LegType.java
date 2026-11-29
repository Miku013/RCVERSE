package com.microdrone.mod.entity.hexapod;

/**
 * 多脚戦車（Hexapod）の6本の脚の識別列挙型
 * ボーン名のプレフィックス、配置側（左/右）、初期ハの字角度、三脚歩行グループを定義
 */
public enum LegType {
    // 180度正面合わせマトリクスとBlockbenchモデル配置を完全整合
    // 画面上の前足(LF/RF)と後足(LR/RR)のボーンパーツを正しく1:1対応付け
    LF("leg_lr", "左前脚", 30.0f, true, true),   // 画面の前足にあるボーン leg_lr
    LM("leg_lm", "左中脚", 0.0f, true, false),   // 左中脚
    LR("leg_lf", "左後脚", -30.0f, true, true),  // 画面の後足にあるボーン leg_lf
    RF("leg_rr", "右前脚", -30.0f, false, false), // 画面の前足にあるボーン leg_rr
    RM("leg_rm", "右中脚", 0.0f, false, true),   // 右中脚
    RR("leg_rf", "右後脚", 30.0f, false, false); // 画面の後足にあるボーン leg_rf

    private final String bonePrefix;
    private final String displayName;
    private final float baseSpreadAngle; // 水平ハの字初期角（度）
    private final boolean isLeftSide;
    private final boolean isGroupA;      // 三脚歩行グループ (A or B)

    LegType(String bonePrefix, String displayName, float baseSpreadAngle, boolean isLeftSide, boolean isGroupA) {
        this.bonePrefix = bonePrefix;
        this.displayName = displayName;
        this.baseSpreadAngle = baseSpreadAngle;
        this.isLeftSide = isLeftSide;
        this.isGroupA = isGroupA;
    }

    public String getBonePrefix() {
        return bonePrefix;
    }

    public String getDisplayName() {
        return displayName;
    }

    public float getBaseSpreadAngle() {
        return baseSpreadAngle;
    }

    public boolean isLeftSide() {
        return isLeftSide;
    }

    public boolean isGroupA() {
        return isGroupA;
    }

    public String getHipBoneName() {
        return bonePrefix + "_hip";
    }

    public String getUpperBoneName() {
        return bonePrefix + "_upper";
    }

    public String getLowerBoneName() {
        return bonePrefix + "_lower";
    }

    public String getTipBoneName() {
        return bonePrefix + "_tip";
    }

    /**
     * Blockbenchモデル基準の初期Hipピボット座標 (車体ローカル: メートル単位)
     * 180度正面合わせマトリクスと整合した操作ボーン(LF->leg_lr, LR->leg_lf)の実ピボット
     */
    public net.minecraft.world.phys.Vec3 getInitialHipPos() {
        double x = (isLeftSide ? -8.0 : 8.0) / 16.0;
        double y = 10.0 / 16.0;
        double z = switch (this) {
            case LF, RF -> -7.0 / 16.0; // 操作ボーン leg_lr / leg_rr (180度回転で画面前足)
            case LM, RM -> -1.0 / 16.0;
            case LR, RR -> 5.0 / 16.0;  // 操作ボーン leg_lf / leg_rf (180度回転で画面後足)
        };
        return new net.minecraft.world.phys.Vec3(x, y, z);
    }

    /**
     * Blockbenchモデル基準の初期足先レスト接地座標 (車体ローカル: メートル単位)
     * 初期ハの字展開角 (±30度) を反映した公称着地地点
     */
    public net.minecraft.world.phys.Vec3 getInitialTipRestPos() {
        double x = (isLeftSide ? -18.97062 : 18.97062) / 16.0;
        double y = 0.0;
        double z = switch (this) {
            case LF, RF -> -12.48531 / 16.0; // 画面前足の足先 (180度回転で前方へ合致)
            case LM, RM -> -1.0 / 16.0;      // 真横展開
            case LR, RR -> 10.48531 / 16.0;  // 画面後足の足先 (180度回転で後方へ合致)
        };
        return new net.minecraft.world.phys.Vec3(x, y, z);
    }
}
