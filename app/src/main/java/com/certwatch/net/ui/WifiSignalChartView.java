
package com.certwatch.net.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import com.certwatch.net.tools.WifiTool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class WifiSignalChartView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final List<WifiTool.WifiNetwork> networks =
            new ArrayList<>();

    private final int textColor = Color.rgb(35, 45, 55);
    private final int mutedColor = Color.rgb(110, 120, 130);
    private final int trackColor = Color.rgb(225, 232, 238);
    private final int strongColor = Color.rgb(30, 160, 95);
    private final int mediumColor = Color.rgb(235, 165, 35);
    private final int weakColor = Color.rgb(210, 75, 65);

    private float density;

    public WifiSignalChartView(Context context) {
        super(context);
        initialize();
    }

    public WifiSignalChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initialize();
    }

    public WifiSignalChartView(
            Context context,
            AttributeSet attrs,
            int defStyleAttr
    ) {
        super(context, attrs, defStyleAttr);
        initialize();
    }

    private void initialize() {
        density = getResources().getDisplayMetrics().density;
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    private float dp(float value) {
        return value * density;
    }

    public void setNetworks(List<WifiTool.WifiNetwork> results) {

    networks.clear();

    if (results != null) {
        networks.addAll(results);
    }

    Collections.sort(
            networks,
            new Comparator<WifiTool.WifiNetwork>() {
                @Override
                public int compare(
                        WifiTool.WifiNetwork first,
                        WifiTool.WifiNetwork second
                ) {
                    return Integer.compare(
                            second.signal,
                            first.signal
                    );
                }
            }
    );

    requestLayout();
    invalidate();
}

    public List<WifiTool.WifiNetwork> getNetworks() {
        return new ArrayList<>(networks);
    }

    @Override
    protected void onMeasure(
            int widthMeasureSpec,
            int heightMeasureSpec
    ) {

        int width = MeasureSpec.getSize(widthMeasureSpec);

        int rows = Math.max(1, networks.size());

        int desiredHeight = (int) (
                dp(75) + rows * dp(66)
        );

        int height = resolveSize(
                desiredHeight,
                heightMeasureSpec
        );

        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {

        super.onDraw(canvas);

        float width = getWidth();

        float left = dp(16);
        float right = width - dp(16);

        if (networks.isEmpty()) {

            paint.setColor(mutedColor);
            paint.setTextSize(dp(14));
            paint.setTypeface(Typeface.DEFAULT);

            canvas.drawText(
                    "Ejecuta el diagnóstico para mostrar el gráfico.",
                    left,
                    dp(35),
                    paint
            );

            return;
        }

        paint.setColor(textColor);
        paint.setTextSize(dp(15));
        paint.setTypeface(Typeface.DEFAULT_BOLD);

        canvas.drawText(
                "Intensidad de señal Wi-Fi",
                left,
                dp(25),
                paint
        );

        paint.setColor(mutedColor);
        paint.setTextSize(dp(11));
        paint.setTypeface(Typeface.DEFAULT);

        canvas.drawText(
                "Señal en dBm · Más cerca de 0 significa mayor intensidad",
                left,
                dp(44),
                paint
        );

        float top = dp(70);
        float barHeight = dp(10);
        float labelWidth = Math.min(dp(115), width * 0.32f);
        float valueWidth = dp(48);

        float barLeft = left + labelWidth;
        float barRight = right - valueWidth;

        float availableBarWidth = Math.max(
                dp(30),
                barRight - barLeft
        );

        int maxRows = Math.max(
                1,
                (int) ((getHeight() - top) / dp(66))
        );

        int count = Math.min(networks.size(), maxRows);

        for (int i = 0; i < count; i++) {

            WifiTool.WifiNetwork network = networks.get(i);

            float rowTop = top + i * dp(66);

            String name = network.ssid == null
                    ? "(red desconocida)"
                    : network.ssid;

            if (name.length() > 15) {
                name = name.substring(0, 14) + "…";
            }

            paint.setColor(textColor);
            paint.setTextSize(dp(12));
            paint.setTypeface(Typeface.DEFAULT_BOLD);

            canvas.drawText(
                    name,
                    left,
                    rowTop + dp(4),
                    paint
            );

            paint.setColor(mutedColor);
            paint.setTextSize(dp(10));
            paint.setTypeface(Typeface.DEFAULT);

            String detail = network.band
                    + " · Canal "
                    + network.channel;

            canvas.drawText(
                    detail,
                    left,
                    rowTop + dp(20),
                    paint
            );

            float percentage = Math.max(
                    0f,
                    Math.min(
                            100f,
                            2f * (network.signal + 100f)
                    )
            );

            paint.setColor(trackColor);

            canvas.drawRoundRect(
                    barLeft,
                    rowTop,
                    barRight,
                    rowTop + barHeight,
                    dp(5),
                    dp(5),
                    paint
            );

            int barColor;

            if (network.signal >= -60) {
                barColor = strongColor;
            } else if (network.signal >= -75) {
                barColor = mediumColor;
            } else {
                barColor = weakColor;
            }

            paint.setColor(barColor);

            float filledWidth =
                    availableBarWidth * percentage / 100f;

            canvas.drawRoundRect(
                    barLeft,
                    rowTop,
                    barLeft + filledWidth,
                    rowTop + barHeight,
                    dp(5),
                    dp(5),
                    paint
            );

            paint.setColor(textColor);
            paint.setTextSize(dp(11));
            paint.setTypeface(Typeface.DEFAULT_BOLD);

            canvas.drawText(
                    String.format(
                            Locale.getDefault(),
                            "%d dBm",
                            network.signal
                    ),
                    barRight + dp(5),
                    rowTop + dp(9),
                    paint
            );

            paint.setColor(mutedColor);
            paint.setTextSize(dp(10));
            paint.setTypeface(Typeface.DEFAULT);

            canvas.drawText(
                    String.format(
                            Locale.getDefault(),
                            "%.0f%%",
                            percentage
                    ),
                    barRight + dp(5),
                    rowTop + dp(25),
                    paint
            );
        }
    }
}
