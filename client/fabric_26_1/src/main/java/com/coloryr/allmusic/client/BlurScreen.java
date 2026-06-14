package com.coloryr.allmusic.client;

import com.coloryr.allmusic.client.core.AllMusicCore;
import com.coloryr.allmusic.client.core.AllMusicHud;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.io.ByteArrayInputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class BlurScreen extends Screen {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path LAYOUT_FILE = FabricLoader.getInstance().getConfigDir().resolve("allmusic_blur_layout.json");
    private static final Component TITLE = Component.empty();

    private static final String FALLBACK_COVER_TITLE = "I'M WAITING";
    private static final String FALLBACK_COVER_ARTIST = "STAGE ROCKERS";
    private static final String FALLBACK_SONG_TITLE = "I'M WAITING";
    private static final String FALLBACK_SONG_ARTIST = "stage rockers";
    private static final String[] FALLBACK_LYRICS = {
            "You know that I will sing for you",
            "Every step have let me",
            "Took my dream about you",
            "And it's anything that you would find me",
            "I'm pray for just to waiting wait",
            "If you ever need me",
            "I will be the one who stay",
            "So I'm waiting",
            "I will be the one who stay",
            "If you ever need me",
            "You know that I will sing for you"
    };

    private static final int CLEAR_COLOR = 0xFFFFFFFF;
    private static final int DIM_TEXT_COLOR = 0x7FDCE4D0;
    private static final int HANDLE_SIZE = 7;
    private static final float HANDLE_PICK_RADIUS = 13.0f;
    private static final int DRAG_NONE = 0;
    private static final int DRAG_RECT_MOVE = 1;
    private static final int DRAG_RECT_SCALE = 2;
    private static final int DRAG_LYRIC_POINT = 3;
    private static final int DRAG_LYRIC_MOVE = 4;
    private static final int LYRIC_VISIBLE_LINES = 11;
    private static final int LYRIC_TEXTURE_TEXT_WIDTH = 290;
    private static final int LYRIC_TEXTURE_PADDING = 8;
    private static final float LYRIC_TEXTURE_SCALE = 2.2f;

    private final RectElement cover = new RectElement("cover", 140, 84, 450, 450, 160, 160);
    private final RectElement title = new RectElement("title", 178, 558, 380, 54, 120, 24);
    private final RectElement artist = new RectElement("artist", 238, 622, 260, 34, 100, 18);
    private final RectElement progress = new RectElement("progress", 145, 678, 445, 42, 160, 28);
    private final RectElement saveButton = new RectElement("saveButton", 18, 18, 112, 30, 80, 24);
    private final RectElement spectrum = new RectElement("spectrum", 145, 732, 445, 80, 160, 32);
    private final float[] lyricX = new float[4];
    private final float[] lyricY = new float[4];

    private TextureTarget lyricTarget;
    private DynamicTexture coverTexture;
    private byte[] lastCoverImage;
    private String lastLyricKey = "";
    private boolean layoutInitialized;
    private boolean loadedLayout;
    private boolean editMode;
    private int dragKind = DRAG_NONE;
    private int draggingLyricPoint = -1;
    private RectElement draggingRect;
    private double lastMouseX;
    private double lastMouseY;
    private boolean dragMoved;
    private int savedTicks;

    public BlurScreen() {
        super(TITLE);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        ensureLayout();

        drawGlowTexts(graphics);
        drawLyrics(graphics);
        graphics.nextStratum();

        super.extractBackground(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        ensureLayout();
        AllMusicCore.hudResourceUpdate();
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);

        drawCover(graphics);
        drawProgress(graphics);
        drawSpectrum(graphics);
        drawLyrics(graphics);
        drawEditButtonFrame(graphics);
        drawClearTexts(graphics);
        if (editMode) {
            drawEditorOverlay(graphics);
        }
    }

    private void drawGlowTexts(GuiGraphicsExtractor graphics) {
        AllMusicHud.HudSnapshot snapshot = snapshot();
        if (!snapshot.hasImage) {
            drawCoverTexts(graphics, 0xA0FFFFFF);
        }
        drawTextFit(graphics, title, songTitle(snapshot), 0xF8FFFFFF, 4.0f, true, true);
        drawTextFit(graphics, artist, songArtist(snapshot), 0xAFC8C8C8, 2.0f, true);
        drawProgressTexts(graphics, 0xB8FFFFFF);
        drawTextFit(graphics, saveButton, saveText(), 0xD0FFFFFF, 1.2f, true);
    }

    private void drawClearTexts(GuiGraphicsExtractor graphics) {
        AllMusicHud.HudSnapshot snapshot = snapshot();
        if (!snapshot.hasImage) {
            drawCoverTexts(graphics, CLEAR_COLOR);
        }
        drawTextFit(graphics, title, songTitle(snapshot), CLEAR_COLOR, 4.0f, true, true);
        drawTextFit(graphics, artist, songArtist(snapshot), 0xC8C8C8C8, 2.0f, true);
        drawProgressTexts(graphics, 0xE8FFFFFF);
        drawTextFit(graphics, saveButton, saveText(), CLEAR_COLOR, 1.2f, true);
    }

    private void drawCover(GuiGraphicsExtractor graphics) {
        AllMusicHud.HudSnapshot snapshot = snapshot();
        if (updateCoverTexture(snapshot)) {
            drawCoverTexture(graphics);
            if (editMode) {
                drawBorder(graphics, cover, 0x40FFFFFF);
            }
            return;
        }

        fillRect(graphics, cover, 0xE8191A18);
        int x = Math.round(cover.x);
        int y = Math.round(cover.y);
        int w = Math.round(cover.w);
        int h = Math.round(cover.h);
        graphics.fill(x + 8, y + 8, x + w - 8, y + h / 3, 0x55EFF6D8);
        graphics.fill(x + 12, y + h / 2, x + w - 12, y + h - 12, 0x553A3A34);
        graphics.fill(x + 20, y + h * 2 / 3, x + w - 20, y + h * 2 / 3 + Math.max(3, h / 45), 0xAA111111);
        drawBorder(graphics, cover, 0x40FFFFFF);
    }

    private void drawCoverTexts(GuiGraphicsExtractor graphics, int color) {
        drawTextAt(graphics, FALLBACK_COVER_TITLE, cover.x + cover.w * 0.18f, cover.y + cover.h * 0.10f,
                Math.max(0.7f, cover.w / 240.0f), color, false);
        drawTextAt(graphics, FALLBACK_COVER_ARTIST, cover.x + cover.w * 0.30f, cover.y + cover.h * 0.23f,
                Math.max(0.45f, cover.w / 420.0f), color, false);
    }

    private void drawProgress(GuiGraphicsExtractor graphics) {
        AllMusicHud.HudSnapshot snapshot = snapshot();
        float percent = snapshot.allTime > 0 ? Math.min(1.0f, Math.max(0.0f, snapshot.nowTime / (float) snapshot.allTime)) : 0.0f;
        int x = Math.round(progress.x);
        int y = Math.round(progress.y + progress.h * 0.35f);
        int w = Math.round(progress.w);
        int lineH = Math.max(3, Math.round(progress.h * 0.08f));
        graphics.fill(x, y, x + w, y + lineH, 0x90FFFFFF);
        graphics.fill(x, y, x + Math.round(w * percent), y + lineH, 0xFFFFFFFF);
    }

    private void drawProgressTexts(GuiGraphicsExtractor graphics, int color) {
        AllMusicHud.HudSnapshot snapshot = snapshot();
        String nowTime = formatTime(snapshot.nowTime);
        String endTime = snapshot.allTime > 0 ? "-" + formatTime(Math.max(0, snapshot.allTime - snapshot.nowTime)) : "-0:00";
        float scale = Math.max(0.75f, progress.h / 44.0f);
        float y = progress.y + progress.h * 0.62f;
        drawTextAt(graphics, nowTime, progress.x, y, scale, color, false);
        int endWidth = minecraft.font.width(endTime);
        drawTextAt(graphics, endTime, progress.x + progress.w - endWidth * scale, y, scale, color, false);
    }

    private void drawSpectrum(GuiGraphicsExtractor graphics) {
        float[] values = AllMusicCore.getSpectrum();
        if (values.length == 0) {
            values = new float[64];
        }
        int bars = Math.min(values.length, 64);
        float gap = Math.max(1.0f, spectrum.w / bars * 0.22f);
        float barW = Math.max(1.0f, (spectrum.w - gap * (bars - 1)) / bars);
        int baseY = Math.round(spectrum.y + spectrum.h);
        for (int i = 0; i < bars; i++) {
            float value = values[i];
            if (value <= 0.001f && !AllMusicCore.isPlay()) {
                value = 0.08f + (float) (Math.sin((System.currentTimeMillis() / 180.0) + i * 0.45) * 0.04);
            }
            int barH = Math.max(2, Math.round(spectrum.h * Math.min(1.0f, value)));
            int x0 = Math.round(spectrum.x + i * (barW + gap));
            int x1 = Math.round(x0 + barW);
            graphics.fill(x0, baseY - barH, x1, baseY, 0xB0FFFFFF);
        }
    }

    private void drawEditButtonFrame(GuiGraphicsExtractor graphics) {
        fillRect(graphics, saveButton, editMode ? 0x40101010 : 0x28101010);
        drawBorder(graphics, saveButton, editMode ? 0xA0FFFFFF : 0x50FFFFFF);
    }

    private void drawLyrics(GuiGraphicsExtractor graphics) {
        ensureLyricTexture();
        graphics.guiRenderState.addGuiElement(new PerspectiveTextRenderState(RenderPipelines.GUI_TEXTURED,
                TextureSetup.singleTexture(lyricTarget.getColorTextureView(),
                        RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR)),
                lyricX, lyricY, CLEAR_COLOR, graphics.scissorStack.peek()));
    }

    private void drawTextFit(GuiGraphicsExtractor graphics, RectElement element, String text, int color,
                             float maxScale, boolean centered) {
        drawTextFit(graphics, element, text, color, maxScale, centered, false);
    }

    private void drawTextFit(GuiGraphicsExtractor graphics, RectElement element, String text, int color,
                             float maxScale, boolean centered, boolean bold) {
        int textWidth = Math.max(1, minecraft.font.width(text));
        float scale = Math.min(maxScale, Math.min(element.w / textWidth, element.h / minecraft.font.lineHeight));
        scale = Math.max(0.45f, scale);
        float x = centered ? element.x + (element.w - textWidth * scale) / 2.0f : element.x;
        float y = element.y + (element.h - minecraft.font.lineHeight * scale) / 2.0f;
        drawTextAt(graphics, text, x, y, scale, color, false, bold);
    }

    private void drawTextAt(GuiGraphicsExtractor graphics, String text, float x, float y, float scale, int color, boolean shadow) {
        drawTextAt(graphics, text, x, y, scale, color, shadow, false);
    }

    private void drawTextAt(GuiGraphicsExtractor graphics, String text, float x, float y, float scale, int color, boolean shadow,
                            boolean bold) {
        var savedPose = new org.joml.Matrix3x2f(graphics.pose());
        graphics.pose().scale(scale, scale);
        Component component = bold ? Component.literal(text).withStyle(ChatFormatting.BOLD) : Component.literal(text);
        graphics.text(minecraft.font, component, Math.round(x / scale), Math.round(y / scale), color, shadow);
        graphics.pose().set(savedPose);
    }

    private void drawEditorOverlay(GuiGraphicsExtractor graphics) {
        drawRectHandles(graphics, cover);
        drawRectHandles(graphics, title);
        drawRectHandles(graphics, artist);
        drawRectHandles(graphics, progress);
        drawRectHandles(graphics, spectrum);
        drawRectHandles(graphics, saveButton);
        drawLyricHandles(graphics);
    }

    private void drawRectHandles(GuiGraphicsExtractor graphics, RectElement element) {
        drawBorder(graphics, element, element == draggingRect ? 0xFFFFE680 : 0x80FFFFFF);
        int x = Math.round(element.x + element.w);
        int y = Math.round(element.y + element.h);
        graphics.fill(x - HANDLE_SIZE, y - HANDLE_SIZE, x + HANDLE_SIZE + 1, y + HANDLE_SIZE + 1, 0xB0000000);
        graphics.fill(x - HANDLE_SIZE + 2, y - HANDLE_SIZE + 2, x + HANDLE_SIZE - 1, y + HANDLE_SIZE - 1, 0xFFFFFFFF);
    }

    private void drawLyricHandles(GuiGraphicsExtractor graphics) {
        for (int i = 0; i < 4; i++) {
            int x = Math.round(lyricX[i]);
            int y = Math.round(lyricY[i]);
            graphics.fill(x - HANDLE_SIZE, y - HANDLE_SIZE, x + HANDLE_SIZE + 1, y + HANDLE_SIZE + 1, 0xB0000000);
            graphics.fill(x - HANDLE_SIZE + 2, y - HANDLE_SIZE + 2, x + HANDLE_SIZE - 1, y + HANDLE_SIZE - 1,
                    i == draggingLyricPoint ? 0xFFFFE680 : 0xFFFFFFFF);
        }
    }

    private void drawBorder(GuiGraphicsExtractor graphics, RectElement element, int color) {
        int x0 = Math.round(element.x);
        int y0 = Math.round(element.y);
        int x1 = Math.round(element.x + element.w);
        int y1 = Math.round(element.y + element.h);
        graphics.fill(x0, y0, x1, y0 + 1, color);
        graphics.fill(x0, y1 - 1, x1, y1, color);
        graphics.fill(x0, y0, x0 + 1, y1, color);
        graphics.fill(x1 - 1, y0, x1, y1, color);
    }

    private void fillRect(GuiGraphicsExtractor graphics, RectElement element, int color) {
        graphics.fill(Math.round(element.x), Math.round(element.y),
                Math.round(element.x + element.w), Math.round(element.y + element.h), color);
    }

    private AllMusicHud.HudSnapshot snapshot() {
        return AllMusicCore.getHudSnapshot();
    }

    private boolean updateCoverTexture(AllMusicHud.HudSnapshot snapshot) {
        if (!snapshot.hasImage || snapshot.sourceImage == null) {
            if (coverTexture != null) {
                coverTexture.close();
                coverTexture = null;
                lastCoverImage = null;
            }
            return false;
        }
        if (snapshot.sourceImage == lastCoverImage && coverTexture != null) {
            return true;
        }
        try {
            NativeImage image = NativeImage.read(new ByteArrayInputStream(snapshot.sourceImage));
            if (coverTexture != null) {
                coverTexture.close();
            }
            coverTexture = new DynamicTexture("allmusic blur cover", image.getWidth(), image.getHeight(), false);
            coverTexture.setPixels(image);
            coverTexture.upload();
            lastCoverImage = snapshot.sourceImage;
            return true;
        } catch (Exception e) {
            AllMusicClient.LOGGER.warn("Failed to upload blur screen cover", e);
            return coverTexture != null;
        }
    }

    private void drawCoverTexture(GuiGraphicsExtractor graphics) {
        if (coverTexture == null) {
            return;
        }
        float w = cover.w / 2.0f;
        float h = cover.h / 2.0f;
        org.joml.Matrix3x2f matrix = new org.joml.Matrix3x2f().translation(cover.x + w, cover.y + h);
        graphics.guiRenderState.addGuiElement(new FloatRenderState(RenderPipelines.GUI_TEXTURED,
                TextureSetup.singleTexture(coverTexture.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR)),
                matrix, -w, -h, w, h, 0, 1, 0, 1, CLEAR_COLOR, graphics.scissorStack.peek()));
    }

    private String songTitle(AllMusicHud.HudSnapshot snapshot) {
        if (snapshot.musicInfo != null && !isBlank(snapshot.musicInfo.name)) {
            return snapshot.musicInfo.name;
        }
        String[] lines = infoLines(snapshot);
        return lines.length > 0 ? lines[0] : FALLBACK_SONG_TITLE;
    }

    private String songArtist(AllMusicHud.HudSnapshot snapshot) {
        if (snapshot.musicInfo != null && !isBlank(snapshot.musicInfo.author)) {
            return snapshot.musicInfo.author;
        }
        String[] lines = infoLines(snapshot);
        return lines.length > 1 ? lines[1] : FALLBACK_SONG_ARTIST;
    }

    private String[] infoLines(AllMusicHud.HudSnapshot snapshot) {
        if (snapshot.info == null || snapshot.info.isBlank()) {
            return new String[0];
        }
        return snapshot.info.lines().filter(line -> !line.isBlank()).toArray(String[]::new);
    }

    private String formatTime(long millis) {
        long seconds = Math.max(0, millis / 1000);
        long minutes = seconds / 60;
        long rest = seconds - minutes * 60;
        return minutes + ":" + (rest < 10 ? "0" : "") + rest;
    }

    private void ensureLayout() {
        if (!layoutInitialized) {
            initDefaultLayout();
            layoutInitialized = true;
        }
        if (!loadedLayout) {
            loadLayout();
            loadedLayout = true;
        }
    }

    private void initDefaultLayout() {
        int screenW = minecraft.getWindow().getGuiScaledWidth();
        int screenH = minecraft.getWindow().getGuiScaledHeight();
        cover.set(screenW * 0.105f, screenH * 0.105f, screenW * 0.33f, screenH * 0.58f);
        title.set(screenW * 0.135f, screenH * 0.72f, screenW * 0.29f, screenH * 0.07f);
        artist.set(screenW * 0.175f, screenH * 0.80f, screenW * 0.22f, screenH * 0.045f);
        progress.set(screenW * 0.105f, screenH * 0.88f, screenW * 0.33f, screenH * 0.055f);
        spectrum.set(screenW * 0.105f, screenH * 0.92f, screenW * 0.33f, screenH * 0.07f);
        saveButton.set(18, 18, 112, 30);

        lyricX[0] = screenW * 0.49f;
        lyricY[0] = screenH * 0.08f;
        lyricX[1] = screenW * 0.82f;
        lyricY[1] = screenH * 0.01f;
        lyricX[2] = screenW * 0.96f;
        lyricY[2] = screenH * 0.99f;
        lyricX[3] = screenW * 0.46f;
        lyricY[3] = screenH * 0.67f;
    }

    private void ensureLyricTexture() {
        LyricRows rows = getLyricRows();
        int width = getLyricTextureWidth(rows.lines);
        int height = getLyricTextureHeight(rows.lines);
        String key = width + "x" + height + ":" + Arrays.toString(rows.lines) + Arrays.toString(rows.colors);
        boolean needsRender = !key.equals(lastLyricKey);
        if (lyricTarget == null) {
            lyricTarget = new TextureTarget("allmusic_layout_lyrics", width, height, false);
            needsRender = true;
        } else if (lyricTarget.width != width || lyricTarget.height != height) {
            lyricTarget.resize(width, height);
            needsRender = true;
        }

        if (!needsRender) {
            return;
        }
        RenderSystem.getDevice().createCommandEncoder().clearColorTexture(lyricTarget.getColorTexture(), 0);
        CoreRenderTarget.renderTextLinesToTexture(lyricTarget, rows.lines, rows.colors, 8, 8, 8, 2.2f, false);
        lastLyricKey = key;
    }

    private int getLyricTextureWidth(String[] lyricLines) {
        double guiScale = minecraft.getWindow().getGuiScale();
        return (int) Math.ceil((LYRIC_TEXTURE_TEXT_WIDTH + LYRIC_TEXTURE_PADDING * 2) * LYRIC_TEXTURE_SCALE * guiScale);
    }

    private int getLyricTextureHeight(String[] lyricLines) {
        double guiScale = minecraft.getWindow().getGuiScale();
        int lineHeight = minecraft.font.lineHeight + 8;
        return (int) Math.ceil((lineHeight * LYRIC_VISIBLE_LINES + LYRIC_TEXTURE_PADDING * 2) * LYRIC_TEXTURE_SCALE * guiScale);
    }

    private LyricRows getLyricRows() {
        AllMusicHud.HudSnapshot snapshot = snapshot();
        if (snapshot.lyricWindow != null && snapshot.lyricWindow.lines != null && snapshot.lyricWindow.lines.length > 0) {
            String[] lines = new String[LYRIC_VISIBLE_LINES];
            Arrays.fill(lines, "");
            int count = Math.min(LYRIC_VISIBLE_LINES, snapshot.lyricWindow.lines.length);
            for (int i = 0; i < count; i++) {
                AllMusicHud.LyricLine item = snapshot.lyricWindow.lines[i];
                String text = item == null ? "" : firstNonBlank(item.lyric, item.tlyric);
                lines[i] = fitLyricLine(text);
            }
            int highlighted = Math.max(0, Math.min(count - 1, snapshot.lyricWindow.current));
            return new LyricRows(lines, getLyricColors(lines.length, highlighted));
        }

        List<String> lines = new ArrayList<>();
        addLines(lines, snapshot.lyric);
        addLines(lines, snapshot.lyricTran);
        if (lines.isEmpty()) {
            return new LyricRows(fitLyricLines(FALLBACK_LYRICS), getLyricColors(FALLBACK_LYRICS.length, FALLBACK_LYRICS.length / 2));
        }
        while (lines.size() < LYRIC_VISIBLE_LINES) {
            lines.add("");
        }
        if (lines.size() > LYRIC_VISIBLE_LINES) {
            lines = lines.subList(0, LYRIC_VISIBLE_LINES);
        }
        return new LyricRows(fitLyricLines(lines.toArray(new String[0])), getLyricColors(lines.size(), 0));
    }

    private void addLines(List<String> lines, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        text.lines().filter(line -> !line.isBlank()).forEach(lines::add);
    }

    private int[] getLyricColors(int count, int highlighted) {
        int[] colors = new int[count];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = i == highlighted ? CLEAR_COLOR : DIM_TEXT_COLOR;
        }
        return colors;
    }

    private String firstNonBlank(String first, String second) {
        if (!isBlank(first)) {
            return first;
        }
        return isBlank(second) ? "" : second;
    }

    private String[] fitLyricLines(String[] source) {
        String[] lines = new String[LYRIC_VISIBLE_LINES];
        Arrays.fill(lines, "");
        int count = Math.min(source.length, lines.length);
        for (int i = 0; i < count; i++) {
            lines[i] = fitLyricLine(source[i]);
        }
        return lines;
    }

    private String fitLyricLine(String text) {
        if (text == null || text.isEmpty() || minecraft.font.width(text) <= LYRIC_TEXTURE_TEXT_WIDTH) {
            return text == null ? "" : text;
        }
        String ellipsis = "...";
        int max = Math.max(1, LYRIC_TEXTURE_TEXT_WIDTH - minecraft.font.width(ellipsis));
        StringBuilder builder = new StringBuilder();
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            String next = builder.toString() + new String(Character.toChars(codePoint));
            if (minecraft.font.width(next) > max) {
                break;
            }
            builder.appendCodePoint(codePoint);
            offset += Character.charCount(codePoint);
        }
        return builder + ellipsis;
    }

    private boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        ensureLayout();
        if (event.button() != 0) {
            return super.mouseClicked(event, doubled);
        }

        lastMouseX = event.x();
        lastMouseY = event.y();
        dragMoved = false;

        if (!editMode) {
            if (saveButton.contains(event.x(), event.y())) {
                editMode = true;
                return true;
            }
            return super.mouseClicked(event, doubled);
        }

        int lyricPoint = getLyricPointAt(event.x(), event.y());
        if (lyricPoint >= 0) {
            dragKind = DRAG_LYRIC_POINT;
            draggingLyricPoint = lyricPoint;
            setDragging(true);
            return true;
        }

        draggingRect = getRectScaleAt(event.x(), event.y());
        if (draggingRect != null) {
            dragKind = DRAG_RECT_SCALE;
            setDragging(true);
            return true;
        }

        draggingRect = getRectAt(event.x(), event.y());
        if (draggingRect != null) {
            dragKind = DRAG_RECT_MOVE;
            setDragging(true);
            return true;
        }

        if (isPointInsideLyric(event.x(), event.y())) {
            dragKind = DRAG_LYRIC_MOVE;
            setDragging(true);
            return true;
        }

        return super.mouseClicked(event, doubled);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragKind == DRAG_NONE) {
            return super.mouseDragged(event, dragX, dragY);
        }

        double dx = event.x() - lastMouseX;
        double dy = event.y() - lastMouseY;
        dragMoved |= Math.abs(dx) + Math.abs(dy) > 1.0;
        lastMouseX = event.x();
        lastMouseY = event.y();

        if (dragKind == DRAG_RECT_MOVE && draggingRect != null) {
            draggingRect.x += (float) dx;
            draggingRect.y += (float) dy;
        } else if (dragKind == DRAG_RECT_SCALE && draggingRect != null) {
            draggingRect.w = Math.max(draggingRect.minW, (float) event.x() - draggingRect.x);
            draggingRect.h = Math.max(draggingRect.minH, (float) event.y() - draggingRect.y);
        } else if (dragKind == DRAG_LYRIC_POINT && draggingLyricPoint >= 0) {
            lyricX[draggingLyricPoint] = (float) clamp(event.x(), 0, minecraft.getWindow().getGuiScaledWidth());
            lyricY[draggingLyricPoint] = (float) clamp(event.y(), 0, minecraft.getWindow().getGuiScaledHeight());
        } else if (dragKind == DRAG_LYRIC_MOVE) {
            for (int i = 0; i < 4; i++) {
                lyricX[i] += (float) dx;
                lyricY[i] += (float) dy;
            }
        }

        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragKind != DRAG_NONE) {
            if (draggingRect == saveButton && dragKind == DRAG_RECT_MOVE && !dragMoved) {
                saveLayout();
                editMode = false;
            }
            dragKind = DRAG_NONE;
            draggingLyricPoint = -1;
            draggingRect = null;
            setDragging(false);
            return true;
        }
        return super.mouseReleased(event);
    }

    private RectElement getRectAt(double mouseX, double mouseY) {
        RectElement[] elements = {saveButton, spectrum, progress, artist, title, cover};
        for (RectElement element : elements) {
            if (element.contains(mouseX, mouseY)) {
                return element;
            }
        }
        return null;
    }

    private RectElement getRectScaleAt(double mouseX, double mouseY) {
        RectElement[] elements = {saveButton, spectrum, progress, artist, title, cover};
        for (RectElement element : elements) {
            if (element.inScaleHandle(mouseX, mouseY)) {
                return element;
            }
        }
        return null;
    }

    private int getLyricPointAt(double mouseX, double mouseY) {
        for (int i = 0; i < 4; i++) {
            double dx = mouseX - lyricX[i];
            double dy = mouseY - lyricY[i];
            if (dx * dx + dy * dy <= HANDLE_PICK_RADIUS * HANDLE_PICK_RADIUS) {
                return i;
            }
        }
        return -1;
    }

    private boolean isPointInsideLyric(double mouseX, double mouseY) {
        return pointInTriangle(mouseX, mouseY, 0, 1, 2) || pointInTriangle(mouseX, mouseY, 0, 2, 3);
    }

    private boolean pointInTriangle(double px, double py, int a, int b, int c) {
        double d1 = sign(px, py, lyricX[a], lyricY[a], lyricX[b], lyricY[b]);
        double d2 = sign(px, py, lyricX[b], lyricY[b], lyricX[c], lyricY[c]);
        double d3 = sign(px, py, lyricX[c], lyricY[c], lyricX[a], lyricY[a]);
        boolean hasNeg = d1 < 0 || d2 < 0 || d3 < 0;
        boolean hasPos = d1 > 0 || d2 > 0 || d3 > 0;
        return !(hasNeg && hasPos);
    }

    private double sign(double px, double py, double ax, double ay, double bx, double by) {
        return (px - bx) * (ay - by) - (ax - bx) * (py - by);
    }

    private void loadLayout() {
        if (!Files.isRegularFile(LAYOUT_FILE)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(LAYOUT_FILE, StandardCharsets.UTF_8)) {
            LayoutData data = GSON.fromJson(reader, LayoutData.class);
            if (data == null) {
                return;
            }
            cover.apply(data.cover);
            title.apply(data.title);
            artist.apply(data.artist);
            progress.apply(data.progress);
            spectrum.apply(data.spectrum);
            saveButton.apply(data.saveButton);
            if (data.lyricX != null && data.lyricX.length == 4 && data.lyricY != null && data.lyricY.length == 4) {
                System.arraycopy(data.lyricX, 0, lyricX, 0, 4);
                System.arraycopy(data.lyricY, 0, lyricY, 0, 4);
            }
        } catch (Exception e) {
            AllMusicClient.LOGGER.warn("Failed to load blur layout", e);
        }
    }

    private void saveLayout() {
        LayoutData data = new LayoutData();
        data.cover = cover.toData();
        data.title = title.toData();
        data.artist = artist.toData();
        data.progress = progress.toData();
        data.spectrum = spectrum.toData();
        data.saveButton = saveButton.toData();
        data.lyricX = lyricX.clone();
        data.lyricY = lyricY.clone();

        try {
            Files.createDirectories(LAYOUT_FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(LAYOUT_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
            }
            savedTicks = 80;
        } catch (Exception e) {
            AllMusicClient.LOGGER.warn("Failed to save blur layout", e);
        }
    }

    private String saveText() {
        if (savedTicks > 0) {
            return "Saved";
        }
        return editMode ? "Save Layout" : "Edit Layout";
    }

    @Override
    public void tick() {
        if (savedTicks > 0) {
            savedTicks--;
        }
    }

    @Override
    public void removed() {
        if (lyricTarget != null) {
            lyricTarget.destroyBuffers();
            lyricTarget = null;
        }
        lastLyricKey = "";
        if (coverTexture != null) {
            coverTexture.close();
            coverTexture = null;
        }
        AllMusicClient.restoreHudAfterBlurScreen();
        super.removed();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            minecraft.setScreen(null);
            return true;
        }
        if (event.key() == InputConstants.KEY_U) {
            AllMusicClient.closeBlurScreenByKey(minecraft);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record LyricRows(String[] lines, int[] colors) {
    }

    private static class RectElement {
        final String name;
        final float minW;
        final float minH;
        float x;
        float y;
        float w;
        float h;

        RectElement(String name, float x, float y, float w, float h, float minW, float minH) {
            this.name = name;
            this.minW = minW;
            this.minH = minH;
            set(x, y, w, h);
        }

        void set(float x, float y, float w, float h) {
            this.x = x;
            this.y = y;
            this.w = Math.max(minW, w);
            this.h = Math.max(minH, h);
        }

        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        }

        boolean inScaleHandle(double mouseX, double mouseY) {
            return mouseX >= x + w - HANDLE_PICK_RADIUS && mouseX <= x + w + HANDLE_PICK_RADIUS
                    && mouseY >= y + h - HANDLE_PICK_RADIUS && mouseY <= y + h + HANDLE_PICK_RADIUS;
        }

        RectData toData() {
            RectData data = new RectData();
            data.x = x;
            data.y = y;
            data.w = w;
            data.h = h;
            return data;
        }

        void apply(RectData data) {
            if (data != null) {
                set(data.x, data.y, data.w, data.h);
            }
        }
    }

    private static class RectData {
        float x;
        float y;
        float w;
        float h;
    }

    private static class LayoutData {
        RectData cover;
        RectData title;
        RectData artist;
        RectData progress;
        RectData spectrum;
        RectData saveButton;
        float[] lyricX;
        float[] lyricY;
    }
}
