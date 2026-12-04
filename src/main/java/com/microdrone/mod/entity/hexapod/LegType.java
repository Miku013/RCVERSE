package com.microdrone.mod.entity.hexapod;

/**
 * 多脚戦車（Hexapod）の6本の脚の一意な識別列挙型
 * レイキャストID、脚識別ID、左右、前後、モデルボーン名、初期ハの字角度、歩行グループを定義
 */
public enum LegType {
    LF("RAY_FL", "FRONT_LEFT", "leg_lf", "左前脚", 30.0f, LegSide.LEFT, LegPosition.FRONT, true),
    LM("RAY_ML", "MIDDLE_LEFT", "leg_lm", "左中脚", 0.0f, LegSide.LEFT, LegPosition.MIDDLE, false),
    LR("RAY_RL", "REAR_LEFT", "leg_lr", "左後脚", -30.0f, LegSide.LEFT, LegPosition.REAR, true),
    RF("RAY_FR", "FRONT_RIGHT", "leg_rf", "右前脚", -30.0f, LegSide.RIGHT, LegPosition.FRONT, false),
    RM("RAY_MR", "MIDDLE_RIGHT", "leg_rm", "右中脚", 0.0f, LegSide.RIGHT, LegPosition.MIDDLE, true),
    RR("RAY_RR", "REAR_RIGHT", "leg_rr", "右後脚", 30.0f, LegSide.RIGHT, LegPosition.REAR, false);

    // テキスト要件エイリアス
    public static final LegType FRONT_LEFT = LF;
    public static final LegType MIDDLE_LEFT = LM;
    public static final LegType REAR_LEFT = LR;
    public static final LegType FRONT_RIGHT = RF;
    public static final LegType MIDDLE_RIGHT = RM;
    public static final LegType REAR_RIGHT = RR;

    public enum LegSide {
        LEFT, RIGHT
    }

    public enum LegPosition {
        FRONT, MIDDLE, REAR
    }

    private final String raycastId;
    private final String legId;
    private final String bonePrefix;
    private final String displayName;
    private final float baseSpreadAngle; // 水平ハの字初期角（度）
    private final LegSide side;
    private final LegPosition position;
    private final boolean isGroupA;      // 三脚歩行グループ (A or B)

    LegType(String raycastId, String legId, String bonePrefix, String displayName, float baseSpreadAngle, LegSide side, LegPosition position, boolean isGroupA) {
        this.raycastId = raycastId;
        this.legId = legId;
        this.bonePrefix = bonePrefix;
        this.displayName = displayName;
        this.baseSpreadAngle = baseSpreadAngle;
        this.side = side;
        this.position = position;
        this.isGroupA = isGroupA;
    }

    public String getRaycastId() {
        return raycastId;
    }

    public String getLegId() {
        return legId;
    }

    public LegSide getSide() {
        return side;
    }

    public LegPosition getPosition() {
        return position;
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
        return side == LegSide.LEFT;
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
     * 180度正面合わせマトリクスと整合し、水色(leg_lf)・紫色(leg_lr)の足元に完全合致
     */
    public net.minecraft.world.phys.Vec3 getInitialHipPos() {
        double x = (isLeftSide() ? -8.0 : 8.0) / 16.0;
        double y = 10.0 / 16.0;
        double z = switch (this) {
            case LF, RF -> -7.0 / 16.0;  // 180度マトリクス経由で水色(leg_lf)/ピンク(leg_rf)の足元に完全合致
            case LM, RM -> -1.0 / 16.0;  // 中脚ピボット
            case LR, RR -> 5.0 / 16.0;   // 180度マトリクス経由で紫色(leg_lr)/オレンジ(leg_rr)の足元に完全合致
        };
        return new net.minecraft.world.phys.Vec3(x, y, z);
    }

    /**
     * Blockbenchモデル基準の初期足先レスト接地座標 (車体ローカル: メートル単位)
     * 180度正面合わせマトリクスと整合し、水色(leg_lf)・紫色(leg_lr)の足先に完全合致
     */
    public net.minecraft.world.phys.Vec3 getInitialTipRestPos() {
        double x = (isLeftSide() ? -18.97062 : 18.97062) / 16.0;
        double y = 0.0;
        double z = switch (this) {
            case LF, RF -> -12.48531 / 16.0; // 180度マトリクス経由で水色(leg_lf)/ピンク(leg_rf)の足先に完全合致
            case LM, RM -> -1.0 / 16.0;      // 真横展開
            case LR, RR -> 10.48531 / 16.0;  // 180度マトリクス経由で紫色(leg_lr)/オレンジ(leg_rr)の足先に完全合致
        };
        return new net.minecraft.world.phys.Vec3(x, y, z);
    }
}
