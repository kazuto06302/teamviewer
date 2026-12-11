package net.kztmc.mc.teamviewer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.platform.*;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;

import lunarclient.apollo.common.v1.UuidOuterClass;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.*;

import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;

import net.minecraft.network.chat.Component;
import org.joml.Matrix4fc;

import java.awt.Color;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;


public class TeamRenderer {

    private static final Minecraft client = Minecraft.getInstance();

    public static void init() {
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx ->
                render(ctx.poseStack(), ctx.submitNodeCollector(), client.gameRenderer.mainCamera(), client.getDeltaTracker().getGameTimeDeltaPartialTick(true)));
    }

    private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withVertexShader("core/position_color")
            .withFragmentShader("core/position_color")
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withLocation(Identifier.fromNamespaceAndPath("teamviewer", "pipeline/marker_see_through"))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(Optional.empty())
            .build();

    public static final RenderType SEE_THROUGH = RenderType.create(
            "teamviewer_marker_see_through",
            RenderSetup.nonOitBuilder(PIPELINE).createRenderSetup()
    );
    public static void render(PoseStack matrices, SubmitNodeCollector collector, Camera camera, float t) {
        if (client.player == null) return;

        // timeout
        TeamData.cleanupExpired();

        Vec3 camPos = camera.position();
        matrices.pushPose();
        if (Objects.equals(Config.debug, "debug render1")) System.out.println("render1");

        TeamData.getMembers().values().forEach(m -> {
            // world
            if (TeamData.selfApolloWorld == null || !TeamData.selfApolloWorld.equals(m.world)) return;

            if (Objects.equals(Config.debug, "debug render2")) System.out.println("render2");

            Vec3 pos = resolvePosition(m,t);
            Vec3 rel = pos.subtract(camPos);
            double dist = camPos.distanceTo(pos);

            UUID playeruuid = toMinecraftUuid(m.uuid);
            String rawname = m.name.getString();
            String name = extractName(rawname);

            if (Objects.equals(Config.debug, "debug render3"))System.out.println(name);

            matrices.pushPose();
            // render
            if (!playeruuid.equals(client.getUser().getProfileId())) {
                matrices.translate(rel.x, rel.y + Config.marker_y, rel.z);
                matrices.rotate(camera.rotation());
                if(Config.marker_display) {
                    matrices.pushPose();
                    drawMarker(matrices, collector, m.color, dist);
                    matrices.popPose();
                }

                matrices.pushPose();
                drawText(matrices, collector, name, dist, pos);
                matrices.popPose();
            }
            matrices.popPose();
        });
        matrices.popPose();
    }

    //draw
    private static void drawMarker(PoseStack matrices, SubmitNodeCollector consumers, Color color, double dist) {
        if (dist < Config.marker_inv) return;

        float scale = Scale(dist);
        matrices.scale(scale, scale, scale);

        switch (Config.MARKER_SHAPE) {
            case INVERTEDTRIANGLE -> Marker.drawInvertedTriangle(matrices, consumers, color);
            case TRIANGLE         -> Marker.drawTriangle(matrices, consumers, color);
            case DIAMOND          -> Marker.drawDiamond(matrices, consumers, color);
            case SQUARE           -> Marker.drawSquare(matrices, consumers, color);
        }
    }


    private static void drawText(PoseStack matrices, SubmitNodeCollector collector, String name, double dist, Vec3 pos) {
        if (dist < Config.text_inv) return;
        if (client.font == null) return;

        boolean inFov = isNearCrosshair(pos.add(0, 1, 0), Config.text_angle);
        boolean showName = shouldShow(Config.NAME_MODE, inFov);
        boolean showDist = shouldShow(Config.DIST_MODE, inFov);
        if (!showName && !showDist) return;

        matrices.pushPose();
        matrices.translate(0, 0, 0.05);

        float scale = (Config.text_size / 100) * Scale(dist);
        matrices.scale(scale, -scale, scale);

        // MultiBufferSource consumers = ... は削除

        int backgroundColor = 0;
        if (Config.background) {
            backgroundColor = (int) (client.options.getBackgroundOpacity(0.25F) * 255.0F) << 24 | 0x666666;
        }

        if (showDist) {
            String distText = "(" + (int) dist + "m)";
            float x = -client.font.width(distText) / 2f;
            collector.submitText(
                    matrices,
                    x,
                    -Config.dist_y * 10,
                    Component.literal(distText).getVisualOrderText(),
                    false,
                    Font.DisplayMode.SEE_THROUGH,
                    0xF000F0,
                    Config.dist_color,
                    backgroundColor,
                    0   // outlineColor(0 = なし)
            );
        }

        if (showName) {
            float x = -client.font.width(name) / 2f;
            collector.submitText(
                    matrices,
                    x,
                    -Config.name_y * 10,
                    Component.literal(name).getVisualOrderText(),
                    false,
                    Font.DisplayMode.SEE_THROUGH,
                    0xF000F0,
                    Config.name_color,
                    backgroundColor,
                    0
            );
        }

        matrices.popPose();
    }


    //interpolate
    private static Vec3 resolvePosition(TeamMemberData m, double tickDelta) {
        String apolloName = extractName(m.name.getString());

        // 1 short：Minecraft API からdisplaynameで検索
        // nickされているとUUIDが一致しないためdisplaynameで代替
        Player player = findPlayerByDisplayName(apolloName);

        if (player != null) {
            return new Vec3(
                    Mth.lerp(tickDelta, player.xOld, player.getX()),
                    Mth.lerp(tickDelta, player.yOld, player.getY()),
                    Mth.lerp(tickDelta, player.zOld, player.getZ())
            );
        }

        // 2 long：Apollo [time interpolate]
        long now = System.currentTimeMillis();
        double x = interpolate(m.lastX, m.x, now, m.lastUpdate, m.lastLastUpdate);
        double y = interpolate(m.lastY, m.y, now, m.lastUpdate, m.lastLastUpdate);
        double z = interpolate(m.lastZ, m.z, now, m.lastUpdate, m.lastLastUpdate);

        return new Vec3(x, y, z);
    }

    private static Player findPlayerByDisplayName(String apolloName) {
        if (client.level == null || apolloName.isEmpty()) return null;

        for (Player p : client.level.players()) {
            // getDisplayName() はnick後の表示名、getName() は元のゲームタグ名
            String displayName = extractName(p.getDisplayName().getString());
            String gameName    = p.getName().getString();

            if (displayName.equalsIgnoreCase(apolloName) || gameName.equalsIgnoreCase(apolloName)) {
                return p;
            }
        }
        return null;
    }

    private static double interpolate(double last, double current, long now, long lastUpdate, long lastLastUpdate) {
        if (lastLastUpdate == 0 || lastUpdate == lastLastUpdate) return current;

        long interval = lastUpdate - lastLastUpdate;
        long elapsed = now - lastUpdate;

        double t = (double) elapsed / interval;
        t = Math.clamp(t, 0.0, 1.0);

        return Mth.lerp(t, last, current);
    }

    // until
    public static float Scale(double distance) {
        if (distance < 10.f) return 1.f;
        return (float) (distance / 10f);
    }



    private static boolean isNearCrosshair(Vec3 targetWorldPos, float maxAngleDegrees) {
        if (client.player == null) return false;
        Vec3 eyePos = client.player.getEyePosition();
        Vec3 lookVec = client.player.getViewVector(1.0f);
        Vec3 toTarget = targetWorldPos.subtract(eyePos).normalize();

        double dot = lookVec.dot(toTarget);
        double cosThreshold = Math.cos(Math.toRadians(maxAngleDegrees));

        return dot >= cosThreshold;
    }
    private static boolean shouldShow(Config.DisplayMode mode, boolean inFov) {
        return switch (mode) {
            case ALWAYS -> true;
            case TARGET -> inFov;
            case HIDDEN -> false;
        };
    }

    public static UUID toMinecraftUuid(UuidOuterClass.Uuid uuid) {
        return new UUID(uuid.getHigh64(), uuid.getLow64());
    }
    public static String extractName(String json) {
        try {
            JsonElement element = JsonParser.parseString(json);

            // hoplite
            if (element.isJsonPrimitive()) {
                return element.getAsString();
            }

            // apollo
            if (element.isJsonObject()) {
                JsonObject obj = element.getAsJsonObject();
                if (obj.has("text")) {
                    return obj.get("text").getAsString();
                }
            }
        } catch (Exception ignored) {
            if (Objects.equals(Config.debug, "debug name")) System.out.print(json);
        }
        return "";
    }
}
