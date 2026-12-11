package com.cjd.ziijhaydupe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * The family mini mascot in Dupe by CJVFX, drawn from her bundled
 * portraits with canvas transforms. Twin file cards float beside
 * her — the duplicates. While scanning they shuffle under a
 * magnifier ring; when the clean-up is done one card stays with
 * a green check and the twin fades away.
 *
 * Moods: IDLE twins bobbing, WORKING scanning, DONE proud,
 * ERROR dizzy wobble with a sweat drop.
 */
public class MiniMascotView extends View {

    public enum Mood { IDLE, WORKING, DONE, ERROR }

    private static final int INK = Color.rgb(0x2B, 0x21, 0x18);
    private static final int SWEAT = Color.rgb(0x64, 0xD2, 0xFF);
    private static final int CARD_A = Color.rgb(0x0A, 0x84, 0xFF);
    private static final int CARD_B = Color.rgb(0x22, 0xD3, 0xEE);
    private static final int GOOD = Color.rgb(0x30, 0xD1, 0x58);
    private static final int SPARK = Color.rgb(0xFF, 0xCC, 0x00);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint =
            new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    private Bitmap bmpBase;
    private Bitmap bmpProud;

    private Mood mood = Mood.IDLE;
    private ValueAnimator animator;
    private float t = 0f;
    private boolean scrollPaused;
    private boolean lifecyclePaused;

    public MiniMascotView(Context context) {
        super(context);
        init();
    }

    public MiniMascotView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        bmpBase = BitmapFactory.decodeResource(
                getResources(), R.drawable.mini_base);
        bmpProud = BitmapFactory.decodeResource(
                getResources(), R.drawable.mini_proud);
    }

    public void setMood(Mood mood) {
        if (this.mood == mood && animator != null) return;
        this.mood = mood;
        startAnimator();
        invalidate();
    }

    public void setScrollPaused(boolean paused) {
        if (scrollPaused == paused) return;
        scrollPaused = paused;
        updateAnimatorRunState();
    }

    public void setLifecyclePaused(boolean paused) {
        if (lifecyclePaused == paused) return;
        lifecyclePaused = paused;
        updateAnimatorRunState();
    }

    private void startAnimator() {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(mood == Mood.WORKING ? 1400 : 2000);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            t = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
        updateAnimatorRunState();
    }

    private void updateAnimatorRunState() {
        if (animator == null) return;
        if (scrollPaused || lifecyclePaused) animator.pause();
        else animator.resume();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator == null) startAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    private float wave(float speed) {
        return (float) Math.sin(t * Math.PI * 2 * speed);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0 || bmpBase == null) return;
        float u = Math.min(w, h) / 100f;

        float bob = 0f, squash = 1f, jumpY = 0f, tilt = 0f;
        switch (mood) {
            case IDLE:
                bob = wave(1) * 1.1f * u;
                break;
            case WORKING:
                float press = (float) Math.abs(Math.sin(t * Math.PI * 2));
                squash = 1f - 0.03f * press;
                bob = wave(2) * 0.5f * u;
                break;
            case DONE:
                jumpY = -5f * u * (float) Math.abs(Math.sin(t * Math.PI * 2));
                break;
            case ERROR:
                tilt = 4f * wave(3);
                break;
        }
        float baseY = h * 0.97f + bob + jumpY;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x1A000000);
        rect.set(w * 0.16f, h * 0.955f, w * 0.84f, h * 0.995f);
        canvas.drawOval(rect, paint);

        drawCards(canvas, w, h, u);

        float charH = h * 0.94f;
        float charW = charH * (bmpBase.getWidth() / (float) bmpBase.getHeight());
        if (charW > w * 0.72f) {
            charW = w * 0.72f;
            charH = charW * (bmpBase.getHeight() / (float) bmpBase.getWidth());
        }
        RectF dst = new RectF(w / 2f - charW / 2f, baseY - charH,
                w / 2f + charW / 2f, baseY);
        Bitmap bmp = mood == Mood.DONE && bmpProud != null ? bmpProud : bmpBase;
        canvas.save();
        canvas.translate(dst.centerX(), baseY);
        canvas.rotate(tilt);
        canvas.scale(1f, squash);
        canvas.translate(-dst.centerX(), -baseY);
        drawFigure(canvas, bmp, dst);
        canvas.restore();

        if (mood == Mood.ERROR || mood == Mood.DONE) drawSweat(canvas, dst);
        if (mood == Mood.DONE) drawSparkles(canvas, w, h, u);
    }

    /** Two clipped slices so her legs can kick a little. */
    private void drawFigure(Canvas canvas, Bitmap bmp, RectF dst) {
        float seam = 0.745f;
        float seamY = dst.top + dst.height() * seam;
        float kick = 0f;
        if (mood == Mood.IDLE) kick = (float) Math.sin(t * Math.PI * 4) * 2.2f;
        else if (mood == Mood.DONE) kick = (float) Math.sin(t * Math.PI * 4) * 3.0f;
        Rect src = new Rect(0, 0, bmp.getWidth(), bmp.getHeight());
        if (kick == 0f) {
            canvas.drawBitmap(bmp, src, dst, bitmapPaint);
            return;
        }
        canvas.save();
        canvas.clipRect(dst.left - dst.width() * 0.1f, seamY,
                dst.right + dst.width() * 0.1f, dst.bottom + dst.height() * 0.05f);
        canvas.rotate(kick, dst.centerX(), seamY);
        canvas.drawBitmap(bmp, src, dst, bitmapPaint);
        canvas.restore();
        canvas.save();
        canvas.clipRect(dst.left - dst.width() * 0.1f, dst.top - dst.height() * 0.02f,
                dst.right + dst.width() * 0.1f, seamY + dst.height() * 0.02f);
        canvas.drawBitmap(bmp, src, dst, bitmapPaint);
        canvas.restore();
    }

    /**
     * The twin duplicate cards. IDLE/WORKING: both present,
     * shuffling while scanning under a magnifier ring. DONE: the
     * right twin fades out and the keeper wears a green check.
     */
    private void drawCards(Canvas canvas, float w, float h, float u) {
        float cw = 15f * u, ch = 19f * u;
        float lx = w * 0.14f, rx = w * 0.86f;
        float cy = h * 0.34f;
        float shuffle = mood == Mood.WORKING
                ? (float) Math.sin(t * Math.PI * 4) * 2.2f * u : 0f;
        float bobA = wave(1) * 1.4f * u;
        float bobB = wave(1) * -1.4f * u;

        drawCard(canvas, lx + shuffle, cy + bobA, cw, ch, CARD_A, 255, -7f);
        int twinAlpha = mood == Mood.DONE
                ? (int) (90 + 60 * wave(1)) : 255;
        drawCard(canvas, rx - shuffle, cy + bobB, cw, ch, CARD_B,
                Math.max(40, Math.min(255, twinAlpha)), 7f);

        if (mood == Mood.WORKING) {
            // Magnifier ring sweeping between the twins.
            float mx = w / 2f + wave(1) * w * 0.30f;
            float my = cy - 4f * u;
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(INK);
            paint.setAlpha(160);
            paint.setStrokeWidth(1.6f * u);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawCircle(mx, my, 7f * u, paint);
            canvas.drawLine(mx + 5f * u, my + 5f * u,
                    mx + 9.5f * u, my + 9.5f * u, paint);
            paint.setAlpha(255);
        }
        if (mood == Mood.DONE) {
            // Green check badge on the keeper card.
            float bx = lx + cw * 0.42f, by = cy + bobA - ch * 0.42f;
            float br = 4.6f * u;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(GOOD);
            canvas.drawCircle(bx, by, br, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xFFFFFFFF);
            paint.setStrokeWidth(1.7f * u);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            path.reset();
            path.moveTo(bx - br * 0.45f, by);
            path.lineTo(bx - br * 0.12f, by + br * 0.38f);
            path.lineTo(bx + br * 0.5f, by - br * 0.4f);
            canvas.drawPath(path, paint);
        }
    }

    private void drawCard(Canvas canvas, float cx, float cy,
                          float cw, float ch, int color, int alpha,
                          float rot) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(rot);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setAlpha(alpha);
        rect.set(-cw / 2, -ch / 2, cw / 2, ch / 2);
        canvas.drawRoundRect(rect, cw * 0.18f, cw * 0.18f, paint);
        // Name lines on the card.
        paint.setColor(0xFFFFFFFF);
        paint.setAlpha((int) (alpha * 0.85f));
        rect.set(-cw * 0.32f, -ch * 0.28f, cw * 0.32f, -ch * 0.14f);
        canvas.drawRoundRect(rect, cw * 0.07f, cw * 0.07f, paint);
        rect.set(-cw * 0.32f, -ch * 0.02f, cw * 0.14f, ch * 0.12f);
        canvas.drawRoundRect(rect, cw * 0.07f, cw * 0.07f, paint);
        paint.setAlpha(255);
        canvas.restore();
    }

    private void drawSparkles(Canvas canvas, float w, float h, float u) {
        float[][] spots = {{0.10f, 0.14f}, {0.90f, 0.10f}, {0.80f, 0.60f}};
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(SPARK);
        for (int i = 0; i < spots.length; i++) {
            float p = (t + i * 0.33f) % 1f;
            float s = (2.2f + 2.4f * (float) Math.sin(p * Math.PI)) * u;
            float cx = spots[i][0] * w, cy = spots[i][1] * h;
            paint.setAlpha((int) (255 * Math.sin(p * Math.PI)));
            path.reset();
            path.moveTo(cx, cy - s);
            path.quadTo(cx, cy, cx + s, cy);
            path.quadTo(cx, cy, cx, cy + s);
            path.quadTo(cx, cy, cx - s, cy);
            path.quadTo(cx, cy, cx, cy - s);
            canvas.drawPath(path, paint);
        }
        paint.setAlpha(255);
    }

    private void drawSweat(Canvas canvas, RectF her) {
        float u = her.width() / 100f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(SWEAT);
        float dx = her.right - 15 * u;
        float dy = her.top + 22 * u + wave(3) * 2 * u;
        path.reset();
        path.moveTo(dx, dy - 6 * u);
        path.quadTo(dx + 4.5f * u, dy + 2 * u, dx, dy + 5 * u);
        path.quadTo(dx - 4.5f * u, dy + 2 * u, dx, dy - 6 * u);
        canvas.drawPath(path, paint);
        paint.setColor(INK);
    }
}
