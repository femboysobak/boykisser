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
 * Randomly pops the boykisser picture out of a random screen edge, barks for 2 seconds and leaves.
 * Only two things are animated: the way the picture slides in/out and the mouth while barking.
 * The artwork itself is the user's original drawing (background removed, "w" mouth / open bark mouth).
 */
final class BoykisserOverlay implements HudElement {
    private static final Identifier TEX_IDLE = Identifier.fromNamespaceAndPath(
            BoykisserMod.MOD_ID, "textures/gui/boykisser.png");
    // Barking frames: both have the eyes happily shut; one has the open mouth, the other the original "w"
    private static final Identifier TEX_BARK = Identifier.fromNamespaceAndPath(
            BoykisserMod.MOD_ID, "textures/gui/boykisser_bark.png");
    private static final Identifier TEX_BARK_CLOSED = Identifier.fromNamespaceAndPath(
            BoykisserMod.MOD_ID, "textures/gui/boykisser_bark_closed.png");
    // Native size of the original picture, used for aspect ratio and texture coordinates
    private static final int TEX_W = 442;
    private static final int TEX_H = 397;
    private static final float ASPECT = TEX_W / (float) TEX_H;

    // Custom bark taken from the user's recording (assets/boykisser/sounds.json lists bark1..bark5;
    // the game picks one of the five real barks at random every time the event is played)
    private static final SoundEvent BARK = SoundEvent.createVariableRangeEvent(
            Identifier.fromNamespaceAndPath(BoykisserMod.MOD_ID, "bark"));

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
    // Choppy stop-motion look: the face only changes every 5 ticks, i.e. 4 frames per second
    private static final int BARK_FRAME_TICKS = 5;
    private static final int BARK_FRAMES = BARK_TICKS / BARK_FRAME_TICKS;
    // How much the head pops up while barking, as a fraction of the picture height
    private static final float HEAD_LIFT = 0.05F;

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
        // Played at original pitch: the 5 bundled barks are already natural variants of the recording
        client.getSoundManager().play(SimpleSoundInstance.forUI(BARK, 1.0F, 1.0F));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        if (age < 0 || !isPlaying(client)) {
            return;
        }

        int guiW = graphics.guiWidth();
        int guiH = graphics.guiHeight();
        float drawH = Math.max(64.0F, Math.min(170.0F, Math.round(guiH * 0.30F)));
        float drawW = drawH * ASPECT;
        int marginX = Math.max(4, guiW / 40);
        int marginY = Math.max(4, guiH / 24);
        float liftPx = Math.round(drawH * HEAD_LIFT);

        // Resting spot near the chosen edge
        float fx;
        float fy;
        int dx = 0;
        int dy = 0;
        if (edge == 0 || edge == 2) {
            fx = marginX + along * Math.max(0.0F, guiW - drawW - 2 * marginX);
            // At the top edge leave room for the head lift so the raised picture stays fully visible
            fy = edge == 0 ? Math.max(marginY, liftPx + 2.0F) : guiH - drawH - marginY;
            dy = edge == 0 ? -1 : 1;
        } else {
            fy = marginY + along * Math.max(0.0F, guiH - drawH - 2 * marginY);
            fx = edge == 3 ? marginX : guiW - drawW - marginX;
            dx = edge == 3 ? -1 : 1;
        }

        // Smooth time so the slide in/out runs at display refresh rate instead of 20 fps
        float frameT = age + delta.getGameTimeDeltaPartialTick(false);

        // 0 = fully on screen, 1 = fully off screen
        float off;
        if (frameT < SLIDE_IN_TICKS) {
            // Ease out with a tiny overshoot so the picture "pops" into place
            float u = Math.max(0.0F, frameT / SLIDE_IN_TICKS);
            float c1 = 1.70158F;
            float c3 = c1 + 1.0F;
            float v = u - 1.0F;
            off = 1.0F - (1.0F + c3 * v * v * v + c1 * v * v);
        } else if (frameT < OUT_START) {
            off = 0.0F;
        } else {
            float u = Math.min(1.0F, (frameT - OUT_START) / SLIDE_OUT_TICKS);
            off = u * u;
        }

        // Barking is a choppy low-fps cartoon: the frame only changes every 5 ticks (4 fps).
        // While barking the eyes stay shut, the head is lifted (up in two steps, down in two steps)
        // and the mouth alternates between the open bark frame and the closed "w" frame.
        int local = age - SLIDE_IN_TICKS;
        Identifier texture = TEX_IDLE;
        float lift = 0.0F;
        if (local >= 0 && local < BARK_TICKS) {
            int frame = local / BARK_FRAME_TICKS;
            texture = (frame & 1) == 0 ? TEX_BARK : TEX_BARK_CLOSED;
            lift = (frame == 0 || frame == BARK_FRAMES - 1) ? 0.5F : 1.0F;
        }

        float travel = Math.max(drawW, drawH) * 1.5F;
        int px = Math.round(fx + dx * off * travel);
        int py = Math.round(fy + dy * off * travel - liftPx * lift);
        int pw = Math.round(drawW);
        int ph = Math.round(drawH);

        graphics.blit(RenderPipelines.GUI_TEXTURED, texture, px, py, 0.0F, 0.0F,
                pw, ph, TEX_W, TEX_H, TEX_W, TEX_H);
    }
}
