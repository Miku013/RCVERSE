package com.microdrone.mod.client.model;

import com.microdrone.mod.MicroDroneMod;
import com.microdrone.mod.item.DroneMotorItem;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * モーターアイテムの Tier 別 GeckoLib 3Dモデル解決クラス。
 * assets/microdrone/geo/motor_tier_1..4.geo.json および
 * assets/microdrone/textures/entity/motor_tier_1..4.png を自動検出する。
 */
public class DroneMotorModel extends GeoModel<DroneMotorItem> {
    private static final ResourceLocation FALLBACK_MODEL =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "geo/drone_battery.geo.json");
    private static final ResourceLocation FALLBACK_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "textures/entity/drone_battery.png");
    private static final ResourceLocation ANIMATION_RESOURCE =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "animations/empty.animation.json");

    private static final Map<String, Boolean> HAS_CUSTOM_GEO = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> HAS_CUSTOM_TEX = new ConcurrentHashMap<>();

    public static void clearCache() {
        HAS_CUSTOM_GEO.clear();
        HAS_CUSTOM_TEX.clear();
    }

    public static boolean hasTierGeoModel(DroneMotorItem item) {
        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        return HAS_CUSTOM_GEO.computeIfAbsent(path, p -> {
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "geo/" + p + ".geo.json");
            return Minecraft.getInstance().getResourceManager().getResource(loc).isPresent();
        });
    }

    private static boolean hasTierTexture(String path) {
        return HAS_CUSTOM_TEX.computeIfAbsent(path, p -> {
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "textures/entity/" + p + ".png");
            return Minecraft.getInstance().getResourceManager().getResource(loc).isPresent();
        });
    }

    @Override
    public ResourceLocation getModelResource(DroneMotorItem animatable) {
        if (hasTierGeoModel(animatable)) {
            String path = BuiltInRegistries.ITEM.getKey(animatable).getPath();
            return ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "geo/" + path + ".geo.json");
        }
        return FALLBACK_MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(DroneMotorItem animatable) {
        String path = BuiltInRegistries.ITEM.getKey(animatable).getPath();
        if (hasTierTexture(path)) {
            return ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "textures/entity/" + path + ".png");
        }
        return FALLBACK_TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(DroneMotorItem animatable) {
        return ANIMATION_RESOURCE;
    }
}
