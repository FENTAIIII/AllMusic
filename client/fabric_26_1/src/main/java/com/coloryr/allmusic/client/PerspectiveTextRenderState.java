package com.coloryr.allmusic.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;

public record PerspectiveTextRenderState(RenderPipeline pipeline, TextureSetup textureSetup,
                                         float[] x, float[] y, int color,
                                         ScreenRectangle scissorArea,
                                         ScreenRectangle bounds) implements GuiElementRenderState {
    private static final int GRID = 24;
    private static final Matrix3x2f IDENTITY = new Matrix3x2f();

    public PerspectiveTextRenderState(RenderPipeline pipeline, TextureSetup textureSetup, float[] x, float[] y,
                                      int color, ScreenRectangle scissorArea) {
        this(pipeline, textureSetup, x.clone(), y.clone(), color, scissorArea, getBounds(x, y, scissorArea));
    }

    private static ScreenRectangle getBounds(float[] x, float[] y, ScreenRectangle scissorArea) {
        int minX = (int) Math.floor(Math.min(Math.min(x[0], x[1]), Math.min(x[2], x[3])));
        int maxX = (int) Math.ceil(Math.max(Math.max(x[0], x[1]), Math.max(x[2], x[3])));
        int minY = (int) Math.floor(Math.min(Math.min(y[0], y[1]), Math.min(y[2], y[3])));
        int maxY = (int) Math.ceil(Math.max(Math.max(y[0], y[1]), Math.max(y[2], y[3])));
        ScreenRectangle bounds = new ScreenRectangle(minX, minY, Math.max(1, maxX - minX), Math.max(1, maxY - minY));
        return scissorArea != null ? scissorArea.intersection(bounds) : bounds;
    }

    @Override
    public void buildVertices(VertexConsumer vertexConsumer) {
        Homography h = Homography.from(x, y);
        for (int row = 0; row < GRID; row++) {
            float v0 = (float) row / GRID;
            float v1 = (float) (row + 1) / GRID;
            for (int col = 0; col < GRID; col++) {
                float u0 = (float) col / GRID;
                float u1 = (float) (col + 1) / GRID;

                Point p00 = h.map(u0, v0);
                Point p01 = h.map(u0, v1);
                Point p11 = h.map(u1, v1);
                Point p10 = h.map(u1, v0);

                vertexConsumer.addVertexWith2DPose(IDENTITY, p00.x, p00.y).setUv(u0, 1.0f - v0).setColor(color);
                vertexConsumer.addVertexWith2DPose(IDENTITY, p01.x, p01.y).setUv(u0, 1.0f - v1).setColor(color);
                vertexConsumer.addVertexWith2DPose(IDENTITY, p11.x, p11.y).setUv(u1, 1.0f - v1).setColor(color);
                vertexConsumer.addVertexWith2DPose(IDENTITY, p10.x, p10.y).setUv(u1, 1.0f - v0).setColor(color);
            }
        }
    }

    private record Point(float x, float y) {
    }

    private record Homography(float a, float b, float c, float d, float e, float f, float g, float h,
                              float[] x, float[] y, boolean affine) {
        static Homography from(float[] x, float[] y) {
            float dx1 = x[1] - x[2];
            float dy1 = y[1] - y[2];
            float dx2 = x[3] - x[2];
            float dy2 = y[3] - y[2];
            float sx = x[0] - x[1] + x[2] - x[3];
            float sy = y[0] - y[1] + y[2] - y[3];
            float denominator = dx1 * dy2 - dx2 * dy1;

            if (Math.abs(denominator) < 0.0001f) {
                return new Homography(0, 0, 0, 0, 0, 0, 0, 0, x, y, true);
            }

            float g = (sx * dy2 - dx2 * sy) / denominator;
            float h = (dx1 * sy - sx * dy1) / denominator;
            float a = x[1] - x[0] + g * x[1];
            float b = x[3] - x[0] + h * x[3];
            float c = x[0];
            float d = y[1] - y[0] + g * y[1];
            float e = y[3] - y[0] + h * y[3];
            float f = y[0];

            return new Homography(a, b, c, d, e, f, g, h, x, y, false);
        }

        Point map(float u, float v) {
            if (affine) {
                float topX = lerp(x[0], x[1], u);
                float topY = lerp(y[0], y[1], u);
                float bottomX = lerp(x[3], x[2], u);
                float bottomY = lerp(y[3], y[2], u);
                return new Point(lerp(topX, bottomX, v), lerp(topY, bottomY, v));
            }

            float denominator = g * u + h * v + 1.0f;
            return new Point((a * u + b * v + c) / denominator, (d * u + e * v + f) / denominator);
        }

        private static float lerp(float from, float to, float delta) {
            return from + (to - from) * delta;
        }
    }
}
