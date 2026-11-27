package com.microdrone.mod.entity.hexapod;

/**
 * 脚の接地・動作状態
 * デバッグ描画時の色分け表示にも対応
 */
public enum LegState {
    STANCE(0.0f, 1.0f, 0.2f, "接地支持中"),     // 緑: 正常接地中
    SWING(0.2f, 0.6f, 1.0f, "脚移動中"),       // 青: 空中・持ち上げ移動中
    SEARCHING(1.0f, 0.9f, 0.1f, "地面探索中"),  // 黄色: 地面を探索中
    ERROR(1.0f, 0.2f, 0.2f, "接地失敗");       // 赤: 接地不能・届かない

    private final float red;
    private final float green;
    private final float blue;
    private final String label;

    LegState(float red, float green, float blue, String label) {
        this.red = red;
        this.green = green;
        this.blue = blue;
        this.label = label;
    }

    public float getRed() {
        return red;
    }

    public float getGreen() {
        return green;
    }

    public float getBlue() {
        return blue;
    }

    public String getLabel() {
        return label;
    }
}
