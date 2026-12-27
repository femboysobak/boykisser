package dev.boykisser;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;

/**
 * Randomly pops boykisser out of a random screen edge, barks for 2 seconds and leaves.
 */
final class BoykisserOverlay implements HudElement {
    private static final Identifier TEX_IDLE = Identifier.fromNamespaceAndPath(
            BoykisserMod.MOD_ID, "textures/gui/boykisser.png");
    private static final Identifier TEX_BARK = Identifier.fromNamespaceAndPath(
            BoykisserMod.MOD_ID, "textures/gui/boykisser_bark.png");
    private static final int TEX_SIZE = 256;

    // Vanilla wolf barks (classic + cute wolf sound variants, both present in 26.3)
    private static final SoundEvent BARK = SoundEvent.createVariableRangeEvent(
            Identifier.fromNamespaceAndPath("minecraft", "entity.wolf.ambient"));
    private static final SoundEvent BARK_CUTE = SoundEvent.createVariableRangeEvent(
            Identifier.fromNamespaceAndPath("minecraft", "entity.wolf_cute.ambient"));

    // First appearance after joining a world: 15-40 seconds
    private static final int FIRST_MIN_TICKS = 20 * 15;
    private static final int FIRST_MAX_TICKS = 20 * 40;
    // Next appearances: 1-3 minutes
    private static final int DELAY_MIN_TICKS = 20 * 60;
    private static final int DELAY_MAX_TICKS = 20 * 180;

    private static final int SLIDE_IN_TICKS = 6;   // 0.3 s to fly in
    private static final int BARK_TICKS = 40;      // 2 s of barking
    private static final int SLIDE_OUT_TICKS = 6;  // 0.3 s to fly away
    private static final int OUT_START = SLIDE_IN_TICKS + BARK_TICKS;
    private static final int TOTAL_TICKS = OUT_START + SLIDE_OUT_TICKS;

    private static final int BARK_INTERVAL = 10;          // a bark every 0.5 s
    private static final int BARK_COUNT = BARK_TICKS / BARK_INTERVAL;
    private static final int MOUTH_OPEN_TICKS = 4;        // how long the mouth stays open per bark

    private final RandomSource random = RandomSource.create();

    private int nextIn = -1; // ticks until the next appearance, -1 = not scheduled yet
    private int age = -1;    // current event age, -1 = idle
    private int edge;        // 0 = top, 1 = right, 2 = bottom, 3 = left
    private float along;     // position along the chosen edge (0..1)
    private int nextBark;

    void tick(Minecraft client) {
        if (client.player == null) {
            // Not in a world: reset so the next world starts with the short delay
            nextIn = -1;
            age = -1;
            return;
        }
        // Do not count down and do not bark while a menu, inventory or chat is open
        if (!isPlaying(client)) {
            return;
        }
        if (age < 0) {
            if (nextIn < 0) {
                nextIn = FIRST_MIN_TICKS + random.nextInt(FIRST_MAX_TICKS - FIRST_MIN_TICKS + 1);
            }
            if (--nextIn <= 0) {
                startEvent();
            }
            return;
        }

        age++;
        if (nextBark < BARK_COUNT && age >= SLIDE_IN_TICKS + nextBark * BARK_INTERVAL) {
            playBark(client);
            nextBark++;
        }
        if (age >= TOTAL_TICKS) {
            age = -1;
            nextIn = DELAY_MIN_TICKS + random.nextInt(DELAY_MAX_TICKS - DELAY_MIN_TICKS + 1);
        }
    }

    // Mouse is grabbed only during normal gameplay (no menu, inventory, chat or pause)
    private static boolean isPlaying(Minecraft client) {
        return client.player != null && client.mouseHandler != null && client.mouseHandler.isMouseGrabbed();
    }

    private void startEvent() {
        edge = random.nextInt(4);
        along = 0.08F + random.nextFloat() * 0.84F;
        nextBark = 0;
        age = 0;
    }

    private void playBark(Minecraft client) {
        SoundEvent sound = random.nextBoolean() ? BARK_CUTE : BARK;
        float pitch = 0.9F + random.nextFloat() * 0.25F;
        client.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, 1.0F));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        if (age < 0 || !isPlaying(client)) {
            return;
        }

        int guiW = graphics.guiWidth();
        int guiH = graphics.guiHeight();
        int base = Math.max(64, Math.min(176, Math.round(guiH * 0.32F)));
        int marginX = Math.max(4, guiW / 40);
        int marginY = Math.max(4, guiH / 24);

        // Resting spot near the chosen edge
        float fx;
        float fy;
        int dx = 0;
        int dy = 0;
        if (edge == 0 || edge == 2) {
            fx = marginX + along * Math.max(0, guiW - base - 2 * marginX);
            fy = edge == 0 ? marginY : guiH - base - marginY;
            dy = edge == 0 ? -1 : 1;
        } else {
            fy = marginY + along * Math.max(0, guiH - base - 2 * marginY);
            fx = edge == 3 ? marginX : guiW - base - marginX;
            dx = edge == 3 ? -1 : 1;
        }

        // 0 = fully on screen, 1 = fully off screen
        float off;
        if (age <= SLIDE_IN_TICKS) {
            float u = age / (float) SLIDE_IN_TICKS;
            float easeOut = 1.0F - (1.0F - u) * (1.0F - u) * (1.0F - u);
            off = 1.0F - easeOut;
        } else if (age < OUT_START) {
            off = 0.0F;
        } else {
            float u = Math.min(1.0F, (age - OUT_START + 1) / (float) SLIDE_OUT_TICKS);
            off = u * u;
        }

        float travel = base * 1.08F;
        float x = fx + dx * off * travel;
        float y = fy + dy * off * travel;

        // Barking animation: open mouth + tiny lunge for a few ticks after each bark
        int local = age - SLIDE_IN_TICKS;
        boolean barking = local >= 0 && local < BARK_TICKS;
        boolean mouthOpen = barking && (local % BARK_INTERVAL) < MOUTH_OPEN_TICKS;

        int drawSize = mouthOpen ? Math.round(base * 1.07F) : base;
        float centerX = x + base / 2.0F;
        float centerY = y + base / 2.0F;
        int px = Math.round(centerX - drawSize / 2.0F);
        int py = Math.round(centerY - drawSize / 2.0F);
        if (mouthOpen && (local % 2 == 0)) {
            py += 1; // tiny bounce while barking
        }

        Identifier texture = mouthOpen ? TEX_BARK : TEX_IDLE;
        graphics.blit(RenderPipelines.GUI_TEXTURED, texture, px, py, 0.0F, 0.0F,
                drawSize, drawSize, drawSize, drawSize, TEX_SIZE, TEX_SIZE);
    }
}
