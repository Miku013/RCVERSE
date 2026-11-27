package com.microdrone.mod.entity.hexapod;

/**
 * 多脚戦車（Hexapod）の6本の脚の識別列挙型
 * ボーン名のプレフィックス、配置側（左/右）、初期ハの字角度、三脚歩行グループを定義
 */
public enum LegType {
    LF("leg_lf", "左前脚", 30.0f, true, true),   // 左側, グループA
    LM("leg_lm", "左中脚", 0.0f, true, false),   // 左側, グループB
    LR("leg_lr", "左後脚", -30.0f, true, true),  // 左側, グループA
    RF("leg_rf", "右前脚", -30.0f, false, false), // 右側, グループB
    RM("leg_rm", "右中脚", 0.0f, false, true),   // 右側, グループA
    RR("leg_rr", "右後脚", 30.0f, false, false); // 右側, グループB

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
}
