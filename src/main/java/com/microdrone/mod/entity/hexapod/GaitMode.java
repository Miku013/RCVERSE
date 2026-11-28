package com.microdrone.mod.entity.hexapod;

/**
 * 多脚戦車 歩行方式 (GaitMode)
 */
public enum GaitMode {
    TRIPOD(0, "TRIPOD MODE", "三脚歩行 (高速・平地移動)"),
    WAVE(1, "WAVE MODE", "逐次歩行 (低速・不整地・段差走破)"),
    ADAPTIVE(2, "ADAPTIVE MODE", "適応型歩行 (地形・段差自律判定)");

    private final int id;
    private final String displayName;
    private final String description;

    GaitMode(int id, String displayName, String description) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
    }

    public int getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public static GaitMode byId(int id) {
        return switch (id) {
            case 1 -> WAVE;
            case 2 -> ADAPTIVE;
            default -> TRIPOD;
        };
    }
}
