
package com.certwatch.net.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Locale;

public class SpeedGaugeView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private float currentSpeed = 0f;
    private float targetSpeed = 0f;
    private float maxSpeed = 100f;

    private ValueAnimator animator;

    private int backgroundColor = 0xFF101C32;
    private int trackColor = 0xFF293A55;
    private int accentColor = 0xFF35C6F4;
    private int needleColor = 0xFFFFB547;
    private int textColor = 0xFFFFFFFF;
    private int secondaryColor = 0xFF9FB2CC;

    public SpeedGaugeView(Context context) {
        super(context);
        init();
    }

    public SpeedGaugeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public SpeedGaugeView(Context context, AttributeSet attrs,
                          int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setSpeed(float speed) {
        speed = Math.max(0f, speed);

        if (animator != null) {
            animator.cancel();
        }

        targetSpeed = speed;

        animator = ValueAnimator.ofFloat(currentSpeed, targetSpeed);
        animator.setDuration(650);
        animator.setInterpolator(new DecelerateInterpolator());

        animator.addUpdateListener(animation -> {
            currentSpeed = (float) animation.getAnimatedValue();
            invalidate();
        });

        animator.start();
    }

    public void setMaxSpeed(float speed) {
        if (speed <= 0f) {
            return;
        }

        maxSpeed = speed;
        invalidate();
    }

    public float getSpeed() {
        return currentSpeed;
    }

    public void reset() {
        setSpeed(0f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        float width = getWidth();
        float height = getHeight();

        if (width <= 0 || height <= 0) {
            return;
        }

        canvas.drawColor(backgroundColor);

        float centerX = width / 2f;
        float centerY = height * 0.72f;

        float radius = Math.min(width * 0.39f, height * 0.58f);
        float stroke = Math.max(12f, radius * 0.105f);

        arcRect.set(
                centerX - radius,
                centerY - radius,
                centerX + radius,
                centerY + radius
        );

        // Fondo del velocímetro.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setColor(trackColor);
        canvas.drawArc(arcRect, 180f, 180f, false, paint);

        // Progreso de velocidad.
        float progress = Math.min(currentSpeed / maxSpeed, 1f);

        paint.setColor(accentColor);
        paint.setStrokeWidth(stroke);
        canvas.drawArc(
                arcRect,
                180f,
                progress * 180f,
                false,
                paint
        );

        // Marcas de la escala.
        drawScale(canvas, centerX, centerY, radius, stroke);

        // Aguja.
        drawNeedle(canvas, centerX, centerY, radius, progress);

        // Lectura central.
        drawSpeedText(canvas, centerX, centerY);

        // Unidad.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(secondaryColor);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL
        ));
        paint.setTextSize(Math.max(13f, radius * 0.105f));

        canvas.drawText(
                "Mbps",
                centerX,
                centerY + radius * 0.34f,
                paint
        );
    }

    private void drawScale(Canvas canvas, float centerX,
                           float centerY, float radius,
                           float stroke) {

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, radius * 0.018f));

        for (int i = 0; i <= 20; i++) {

            float angle = (float) Math.toRadians(180f + i * 9f);

            float outer = radius + stroke * 0.55f;
            float inner = radius - stroke * 0.65f;

            if (i % 2 == 0) {
                inner -= radius * 0.08f;
            }

            float x1 = centerX + (float) Math.cos(angle) * inner;
            float y1 = centerY + (float) Math.sin(angle) * inner;

            float x2 = centerX + (float) Math.cos(angle) * outer;
            float y2 = centerY + (float) Math.sin(angle) * outer;

            paint.setColor(i / 2f <= currentSpeed / maxSpeed * 10f
                    ? accentColor : secondaryColor);

            canvas.drawLine(x1, y1, x2, y2, paint);
        }
    }

    private void drawNeedle(Canvas canvas, float centerX,
                            float centerY, float radius,
                            float progress) {

        float angle = (float) Math.toRadians(
                180f + progress * 180f
        );

        float needleLength = radius * 0.78f;

        float endX = centerX
                + (float) Math.cos(angle) * needleLength;

        float endY = centerY
                + (float) Math.sin(angle) * needleLength;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(4f, radius * 0.035f));
        paint.setColor(needleColor);

        canvas.drawLine(
                centerX, centerY,
                endX, endY,
                paint
        );

        // Centro de la aguja.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(needleColor);

        canvas.drawCircle(
                centerX, centerY,
                radius * 0.075f,
                paint
        );

        paint.setColor(backgroundColor);
        canvas.drawCircle(
                centerX, centerY,
                radius * 0.032f,
                paint
        );
    }

    private void drawSpeedText(Canvas canvas,
                               float centerX,
                               float centerY) {

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(textColor);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create(
                "sans-serif", Typeface.BOLD
        ));

        float textSize = Math.max(
                34f,
                Math.min(getWidth() * 0.15f, 66f)
        );

        paint.setTextSize(textSize);

        String value = String.format(
                Locale.getDefault(),
                "%.1f",
                currentSpeed
        );

        canvas.drawText(
                value,
                centerX,
                centerY + textSize * 0.12f,
                paint
        );
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }

        super.onDetachedFromWindow();
    }
}
