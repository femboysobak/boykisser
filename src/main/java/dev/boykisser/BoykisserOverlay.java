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
import org.joml.Matrix3x2fStack;

/**
 * Randomly pops the boykisser picture out of a random screen edge, barks for 2 seconds and leaves.
 * The picture itself is used completely untouched: every bit of motion (flying in, swaying,
 * squash-and-stretch and wobbling on each bark) is done with live transforms around its centre.
 */
final class BoykisserOverlay implements HudElement {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath(
            BoykisserMod.MOD_ID, "textures/gui/boykisser.png");
    // Native size of the original picture, used for aspect ratio and texture coordinates
    private static final int TEX_W = 442;
    private static final int TEX_H = 397;
    private static final float ASPECT = TEX_W / (float) TEX_H;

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
    private static final float REACTION_TICKS = 8.0F;     // length of the squash-and-stretch reaction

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

        // Smooth time so the animation runs at display refresh rate instead of 20 fps
        float frameT = age + delta.getGameTimeDeltaPartialTick(false);
        float localT = frameT - SLIDE_IN_TICKS; // ticks since the picture arrived on screen

        int guiW = graphics.guiWidth();
        int guiH = graphics.guiHeight();
        float drawH = Math.max(64.0F, Math.min(170.0F, Math.round(guiH * 0.30F)));
        float drawW = drawH * ASPECT;
        // Square cell that keeps the wobbly picture fully inside the screen
        float cell = Math.max(drawW, drawH) * 1.10F;
        int marginX = Math.max(4, guiW / 40);
        int marginY = Math.max(4, guiH / 24);

        // Resting spot near the chosen edge
        float cx;
        float cy;
        int dx = 0;
        int dy = 0;
        if (edge == 0 || edge == 2) {
            cx = marginX + cell / 2.0F + along * Math.max(0.0F, guiW - cell - 2 * marginX);
            cy = edge == 0 ? marginY + cell / 2.0F : guiH - marginY - cell / 2.0F;
            dy = edge == 0 ? -1 : 1;
        } else {
            cy = marginY + cell / 2.0F + along * Math.max(0.0F, guiH - cell - 2 * marginY);
            cx = edge == 3 ? marginX + cell / 2.0F : guiW - marginX - cell / 2.0F;
            dx = edge == 3 ? -1 : 1;
        }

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

        float travel = cell * 1.45F;
        float x = cx + dx * off * travel;
        float y = cy + dy * off * travel;

        // Gentle sway while on screen (one full swing over the 2 s, zero at both ends)
        float sweep = (float) Math.sin(localT * Math.PI / 20.0) * 3.0F;
        // Tilt while flying in / out
        float flightTilt = (dx + dy * 0.7F) * off * 9.0F;

        // Reaction to each bark: squash on impact, then a bouncy stretch and a quick wobble
        float squash = 0.0F;
        float wobble = 0.0F;
        if (localT >= 0.0F && localT < BARK_TICKS) {
            float since = localT % BARK_INTERVAL;
            if (since < REACTION_TICKS) {
                float q = since / REACTION_TICKS;
                float decay = (float) Math.exp(-1.8 * q);
                squash = decay * (float) Math.cos(1.35 * Math.PI * q) * (1.0F - q * q);
                wobble = (float) Math.exp(-1.6 * q) * (float) Math.sin(2.4 * Math.PI * q) * 6.0F;
            }
        }

        float scaleX = 1.0F + 0.12F * squash;
        float scaleY = 1.0F - 0.10F * squash;
        float angle = sweep + flightTilt + wobble;
        float hop = -drawH * 0.05F * squash;

        int pw = Math.round(drawW);
        int ph = Math.round(drawH);

        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(x, y + hop);
        pose.rotate((float) Math.toRadians(angle));
        pose.scale(scaleX, scaleY);
        graphics.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, -pw / 2, -ph / 2, 0.0F, 0.0F,
                pw, ph, TEX_W, TEX_H, TEX_W, TEX_H);
        pose.popMatrix();
    }
}
