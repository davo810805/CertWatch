
package com.certwatch.net.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.EditText;

import com.certwatch.net.tools.NetTool;
import com.certwatch.net.tools.Output;
import com.certwatch.net.tools.SpeedTool;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class SpeedActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());

    private LinearLayout root;
    private LinearLayout reportCard;

    private SpeedGaugeView gauge;
    private TextView tvStatus;
    private TextView tvSpeed;
    private TextView tvReport;
    private TextView tvDownload;
    private TextView tvUpload;
    private TextView tvLatency;

    private Spinner spMode;
    private EditText etDuration;

    private Button btnStart;
    private Button btnStop;
    private Button btnCopy;
    private Button btnClear;

    private Thread workerThread;

    private volatile boolean cancelled = false;
    private volatile boolean running = false;
    private boolean destroyed = false;

    private final StringBuilder report = new StringBuilder();

    private static final int BLUE = Color.rgb(11, 95, 165);
    private static final int DARK = Color.rgb(6, 20, 46);
    private static final int CARD = Color.rgb(15, 34, 65);
    private static final int WHITE = Color.WHITE;
    private static final int MUTED = Color.rgb(160, 180, 205);
    private static final int GREEN = Color.rgb(70, 210, 145);
    private static final int RED = Color.rgb(240, 100, 100);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        createInterface();
    }

    private void createInterface() {

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(DARK);

        setContentView(root);

        createToolbar();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1
        ));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(24));

        scroll.addView(content);

        createHeader(content);
        createGauge(content);
        createStatistics(content);
        createControls(content);
        createReport(content);
        createExternalLinks(content);
    }

    private void createToolbar() {

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(10), dp(12), dp(10));
        bar.setBackgroundColor(DARK);

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(34);
        back.setTextColor(WHITE);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(8), 0, dp(16), 0);
        back.setOnClickListener(v -> finish());

        bar.addView(back);

        TextView title = new TextView(this);
        title.setText("PRUEBA DE VELOCIDAD");
        title.setTextColor(WHITE);
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);

        bar.addView(title);

        root.addView(bar);
    }

    private void createHeader(LinearLayout content) {

        TextView title = new TextView(this);
        title.setText("Velocidad de Internet");
        title.setTextColor(WHITE);
        title.setTextSize(23);
        title.setTypeface(null, Typeface.BOLD);

        content.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Comprueba el rendimiento de tu conexión");
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(13);

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                -1, -2
        );
        p.topMargin = dp(5);

        content.addView(subtitle, p);

        tvStatus = new TextView(this);
        tvStatus.setText("●  Preparado para iniciar");
        tvStatus.setTextColor(GREEN);
        tvStatus.setTextSize(14);
        tvStatus.setPadding(0, dp(16), 0, dp(8));

        content.addView(tvStatus);
    }

    private void createGauge(LinearLayout content) {

        LinearLayout card = createCard();

        gauge = new SpeedGaugeView(this);
        gauge.setMaxSpeed(100);

        card.addView(gauge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(245)
        ));

        TextView label = new TextView(this);
        label.setText("VELOCIDAD EN TIEMPO REAL");
        label.setTextColor(MUTED);
        label.setTextSize(11);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, 0, 0, dp(12));

        card.addView(label);

        content.addView(card);
    }

    private void createStatistics(LinearLayout content) {

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        tvDownload = createStat("DESCARGA", "--", "Mbps");
        tvUpload = createStat("SUBIDA", "--", "Mbps");
        tvLatency = createStat("LATENCIA", "--", "ms");

        row.addView(tvDownload, new LinearLayout.LayoutParams(
                0, dp(95), 1
        ));

        row.addView(tvUpload, new LinearLayout.LayoutParams(
                0, dp(95), 1
        ));

        row.addView(tvLatency, new LinearLayout.LayoutParams(
                0, dp(95), 1
        ));

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                -1, -2
        );
        p.topMargin = dp(12);

        content.addView(row, p);
    }

    private TextView createStat(String title, String value, String unit) {

        LinearLayout card = createCard();

        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextColor(MUTED);
        heading.setTextSize(10);
        heading.setGravity(Gravity.CENTER);

        card.addView(heading);

        TextView number = new TextView(this);
        number.setText(value);
        number.setTextColor(WHITE);
        number.setTextSize(22);
        number.setTypeface(null, Typeface.BOLD);
        number.setGravity(Gravity.CENTER);

        card.addView(number);

        TextView units = new TextView(this);
        units.setText(unit);
        units.setTextColor(MUTED);
        units.setTextSize(10);
        units.setGravity(Gravity.CENTER);

        card.addView(units);

        card.setTag(number);

        return heading;
    }

    private void createControls(LinearLayout content) {

        LinearLayout card = createCard();

        TextView heading = new TextView(this);
        heading.setText("Configuración de la prueba");
        heading.setTextColor(WHITE);
        heading.setTextSize(16);
        heading.setTypeface(null, Typeface.BOLD);

        card.addView(heading);

        spMode = new Spinner(this);

        String[] modes = {
                "Completa",
                "Solo descarga",
                "Solo subida",
                "Solo latencia"
        };

        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                modes
        );

        adapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item
        );

        spMode.setAdapter(adapter);

        addLabel(card, "Tipo de prueba");
        card.addView(spMode);

        etDuration = new EditText(this);
        etDuration.setText("8");
        etDuration.setTextColor(WHITE);
        etDuration.setHintTextColor(MUTED);
        etDuration.setHint("Segundos");
        etDuration.setSingleLine(true);
        etDuration.setInputType(
                android.text.InputType.TYPE_CLASS_NUMBER
        );

        addLabel(card, "Duración de cada prueba (3-30 segundos)");
        card.addView(etDuration);

        btnStart = createButton("INICIAR PRUEBA", BLUE);
        btnStart.setOnClickListener(v -> startTest());

        btnStop = createButton("DETENER", RED);
        btnStop.setEnabled(false);
        btnStop.setOnClickListener(v -> stopTest());

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);

        buttons.addView(btnStart, new LinearLayout.LayoutParams(
                0, dp(50), 1
        ));

        buttons.addView(btnStop, new LinearLayout.LayoutParams(
                0, dp(50), 1
        ));

        card.addView(buttons);

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                -1, -2
        );
        p.topMargin = dp(14);

        content.addView(card, p);
    }

    private void createReport(LinearLayout content) {

        reportCard = createCard();

        TextView heading = new TextView(this);
        heading.setText("Informe de la prueba");
        heading.setTextColor(WHITE);
        heading.setTextSize(16);
        heading.setTypeface(null, Typeface.BOLD);

        reportCard.addView(heading);

        tvReport = new TextView(this);
        tvReport.setText("Aquí aparecerán los resultados de la prueba.");
        tvReport.setTextColor(MUTED);
        tvReport.setTextSize(12);
        tvReport.setTextIsSelectable(true);
        tvReport.setPadding(0, dp(12), 0, dp(12));

        reportCard.addView(tvReport);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);

        btnCopy = createButton("COPIAR", BLUE);
        btnCopy.setOnClickListener(v -> copyReport());

        btnClear = createButton("LIMPIAR", CARD);
        btnClear.setOnClickListener(v -> clearReport());

        buttons.addView(btnCopy, new LinearLayout.LayoutParams(
                0, dp(45), 1
        ));

        buttons.addView(btnClear, new LinearLayout.LayoutParams(
                0, dp(45), 1
        ));

        reportCard.addView(buttons);

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                -1, -2
        );
        p.topMargin = dp(14);

        content.addView(reportCard, p);
    }

    private void createExternalLinks(LinearLayout content) {

        LinearLayout card = createCard();

        TextView heading = new TextView(this);
        heading.setText("Pruebas externas");
        heading.setTextColor(WHITE);
        heading.setTextSize(16);
        heading.setTypeface(null, Typeface.BOLD);

        card.addView(heading);

        addExternalButton(card, "Fast.com",
                "https://fast.com");

        addExternalButton(card, "Speedtest de Ookla",
                "https://www.speedtest.net");

        addExternalButton(card, "Cloudflare Speed Test",
                "https://speed.cloudflare.com");

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                -1, -2
        );
        p.topMargin = dp(14);

        content.addView(card, p);
    }

    private void addExternalButton(LinearLayout parent,
                                  String name,
                                  String url) {

        Button button = createButton(name, CARD);

        button.setOnClickListener(v -> {
            try {
                Intent intent = new Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse(url)
                );
                startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(
                        this,
                        "No se pudo abrir el sitio",
                        Toast.LENGTH_SHORT
                ).show();
            }
        });

        parent.addView(button);
    }

    private void startTest() {

        if (running) {
            return;
        }

        int duration;

        try {
            duration = Integer.parseInt(
                    etDuration.getText().toString().trim()
            );
        } catch (Exception e) {
            duration = 8;
        }

        if (duration < 3 || duration > 30) {
            Toast.makeText(
                    this,
                    "La duración debe estar entre 3 y 30 segundos",
                    Toast.LENGTH_LONG
            ).show();
            return;
        }

        String mode;

        switch (spMode.getSelectedItemPosition()) {
            case 1:
                mode = "Solo descarga";
                break;
            case 2:
                mode = "Solo subida";
                break;
            case 3:
                mode = "Solo latencia";
                break;
            default:
                mode = "Completa";
                break;
        }

        final int testDuration = duration;
        final String testMode = mode;

        cancelled = false;
        running = true;

        report.setLength(0);
        tvReport.setText("");

        gauge.reset();

        setStat(tvDownload, "--");
        setStat(tvUpload, "--");
        setStat(tvLatency, "--");

        tvStatus.setText("●  Ejecutando prueba...");
        tvStatus.setTextColor(GREEN);

        btnStart.setEnabled(false);
        btnStop.setEnabled(true);

        final Map<String, String> input = new HashMap<>();
        input.put("mode", testMode);
        input.put("dur", String.valueOf(testDuration));

        workerThread = new Thread(() -> {

            try {
                SpeedTool tool = new SpeedTool();

                tool.run(
                        this,
                        input,
                        new Output() {

                            @Override
                            public void print(String value) {
                                appendOutput(value, false);
                            }

                            @Override
                            public void println(String value) {
                                appendOutput(value, true);
                            }

                            @Override
                            public boolean isCancelled() {
                                return cancelled
                                        || Thread.currentThread().isInterrupted();
                            }
                        }
                );

            } catch (Exception e) {
                appendOutput(
                        "Error durante la prueba: " + e.getMessage(),
                        true
                );
            } finally {
                handler.post(() -> {
                    if (!destroyed) {
                        running = false;
                        btnStart.setEnabled(true);
                        btnStop.setEnabled(false);

                        if (cancelled) {
                            tvStatus.setText("●  Prueba detenida");
                            tvStatus.setTextColor(RED);
                        } else {
                            tvStatus.setText("●  Prueba finalizada");
                            tvStatus.setTextColor(GREEN);
                        }
                    }
                });
            }

        }, "CertWatch-SpeedTest");

        workerThread.start();
    }

    private void appendOutput(String value, boolean newline) {

        if (value == null || destroyed) {
            return;
        }

        synchronized (report) {
            report.append(value);

            if (newline) {
                report.append('\n');
            }
        }

        handler.post(() -> {

            if (destroyed) {
                return;
            }

            String text;

            synchronized (report) {
                text = report.toString();
            }

            tvReport.setText(text);

            parseSpeed(text);
        });
    }

    private void parseSpeed(String text) {

        if (text == null) {
            return;
        }

        String lower = text.toLowerCase(Locale.ROOT);

        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile(
                        "(\\d+(?:[.,]\\d+)?)\\s*mbps",
                        java.util.regex.Pattern.CASE_INSENSITIVE
                ).matcher(text);

        float last = -1f;

        while (matcher.find()) {
            try {
                last = Float.parseFloat(
                        matcher.group(1).replace(',', '.')
                );
            } catch (Exception ignored) {
            }
        }

        if (last >= 0f) {
            gauge.setSpeed(last);
        }

        java.util.regex.Matcher latency =
                java.util.regex.Pattern.compile(
                        "(?:promedio|average|latencia|latency)"
                                + "[^\\d]{0,30}(\\d+(?:[.,]\\d+)?)\\s*ms",
                        java.util.regex.Pattern.CASE_INSENSITIVE
                ).matcher(text);

        if (latency.find()) {
            setStat(tvLatency, latency.group(1));
        }

        java.util.regex.Matcher download =
                java.util.regex.Pattern.compile(
                        "(?:descarga|download)[^\\d]{0,35}"
                                + "(\\d+(?:[.,]\\d+)?)\\s*mbps",
                        java.util.regex.Pattern.CASE_INSENSITIVE
                ).matcher(text);

        if (download.find()) {
            setStat(tvDownload, download.group(1));
        }

        java.util.regex.Matcher upload =
                java.util.regex.Pattern.compile(
                        "(?:subida|upload)[^\\d]{0,35}"
                                + "(\\d+(?:[.,]\\d+)?)\\s*mbps",
                        java.util.regex.Pattern.CASE_INSENSITIVE
                ).matcher(text);

        if (upload.find()) {
            setStat(tvUpload, upload.group(1));
        }
    }

    private void stopTest() {

        cancelled = true;

        Thread thread = workerThread;

        if (thread != null) {
            thread.interrupt();
        }

        tvStatus.setText("●  Deteniendo prueba...");
        tvStatus.setTextColor(RED);

        btnStop.setEnabled(false);
    }

    private void copyReport() {

        String text;

        synchronized (report) {
            text = report.toString();
        }

        if (text.trim().isEmpty()) {
            Toast.makeText(
                    this,
                    "No hay resultados para copiar",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(
                        Context.CLIPBOARD_SERVICE
                );

        if (clipboard != null) {
            clipboard.setPrimaryClip(
                    ClipData.newPlainText("Informe CertWatch", text)
            );

            Toast.makeText(
                    this,
                    "Informe copiado",
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    private void clearReport() {

        if (running) {
            Toast.makeText(
                    this,
                    "Detén la prueba antes de limpiar",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        synchronized (report) {
            report.setLength(0);
        }

        tvReport.setText(
                "Aquí aparecerán los resultados de la prueba."
        );

        gauge.reset();

        setStat(tvDownload, "--");
        setStat(tvUpload, "--");
        setStat(tvLatency, "--");

        tvStatus.setText("●  Preparado para iniciar");
        tvStatus.setTextColor(GREEN);
    }

    private void setStat(TextView heading, String value) {

        if (heading == null) {
            return;
        }

        ViewGroup parent = (ViewGroup) heading.getParent();

        if (parent == null) {
            return;
        }

        TextView number = (TextView) parent.getChildAt(1);
        number.setText(value);
    }

    private void addLabel(LinearLayout parent, String value) {

        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(MUTED);
        label.setTextSize(12);
        label.setPadding(0, dp(14), 0, dp(5));

        parent.addView(label);
    }

    private LinearLayout createCard() {

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));

        GradientDrawable shape = new GradientDrawable();
        shape.setColor(CARD);
        shape.setCornerRadius(dp(16));
        shape.setStroke(dp(1), Color.rgb(39, 65, 100));

        card.setBackground(shape);

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                -1, -2
        );
        p.bottomMargin = dp(12);

        card.setLayoutParams(p);

        return card;
    }

    private Button createButton(String text, int color) {

        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(WHITE);
        button.setTextSize(12);
        button.setAllCaps(false);
        button.setTypeface(null, Typeface.BOLD);

        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(10));

        button.setBackground(shape);

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
        );
        p.setMargins(dp(3), dp(6), dp(3), dp(6));

        button.setLayoutParams(p);

        return button;
    }

    private int dp(float value) {
        return (int) (value * getResources()
                .getDisplayMetrics().density + 0.5f);
    }

    @Override
    public void onBackPressed() {
        if (running) {
            stopTest();
            Toast.makeText(
                    this,
                    "Deteniendo la prueba...",
                    Toast.LENGTH_SHORT
            ).show();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {

        destroyed = true;
        cancelled = true;

        if (workerThread != null) {
            workerThread.interrupt();
            workerThread = null;
        }

        handler.removeCallbacksAndMessages(null);

        super.onDestroy();
    }
}
