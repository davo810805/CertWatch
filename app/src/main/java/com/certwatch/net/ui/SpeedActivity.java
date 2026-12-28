package com.certwatch.net.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.certwatch.net.R;
import com.certwatch.net.tools.Output;
import com.certwatch.net.tools.SpeedTool;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SpeedActivity extends Activity {

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private SpeedGaugeView gauge;

    private TextView tvStatus;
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
    private volatile boolean destroyed = false;

    private final StringBuilder report =
            new StringBuilder();

    private static final int GREEN =
            Color.rgb(70, 210, 145);

    private static final int RED =
            Color.rgb(240, 100, 100);

    private static final Pattern INTERVAL_PATTERN =
            Pattern.compile(
                    "^\\s*(\\d+(?:[.,]\\d+)?)\\s+Mbps\\s*$",
                    Pattern.CASE_INSENSITIVE | Pattern.MULTILINE
            );

    private static final Pattern DOWNLOAD_PATTERN =
            Pattern.compile(
                    "Descarga\\s+promedio:\\s*"
                            + "(\\d+(?:[.,]\\d+)?)\\s*Mbps",
                    Pattern.CASE_INSENSITIVE
            );

    private static final Pattern UPLOAD_PATTERN =
            Pattern.compile(
                    "Subida\\s+promedio:\\s*"
                            + "(\\d+(?:[.,]\\d+)?)\\s*Mbps",
                    Pattern.CASE_INSENSITIVE
            );

    private static final Pattern LATENCY_PATTERN =
            Pattern.compile(
                    "TCP:\\s*mín\\s*\\d+\\s*"
                            + "·\\s*promedio\\s*"
                            + "(\\d+(?:[.,]\\d+)?)",
                    Pattern.CASE_INSENSITIVE
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_speed);

        initializeViews();
        initializeActions();
    }

    private void initializeViews() {

        gauge = findViewById(R.id.speedGauge);

        tvStatus = findViewById(R.id.tvSpeedStatus);
        tvReport = findViewById(R.id.tvSpeedReport);

        tvDownload = findViewById(R.id.tvSpeedDownload);
        tvUpload = findViewById(R.id.tvSpeedUpload);
        tvLatency = findViewById(R.id.tvSpeedLatency);

        spMode = findViewById(R.id.spSpeedMode);
        etDuration = findViewById(R.id.etSpeedDuration);

        if (spMode != null) {
            String[] modes = getResources().getStringArray(
                    R.array.speed_test_modes
            );
            android.widget.ArrayAdapter<String> adapter =
                    new android.widget.ArrayAdapter<>(
                            this,
                            R.layout.item_speed_spinner,
                            modes
                    );
            adapter.setDropDownViewResource(
                    R.layout.item_speed_spinner_dropdown
            );
            spMode.setAdapter(adapter);
            spMode.setSelection(0);
        }

        btnStart = findViewById(R.id.btnSpeedStart);
        btnStop = findViewById(R.id.btnSpeedStop);
        btnCopy = findViewById(R.id.btnSpeedCopy);
        btnClear = findViewById(R.id.btnSpeedClear);

        if (gauge != null) {
            gauge.setMaxSpeed(100);
            gauge.reset();
        }

        if (tvStatus != null) {
            tvStatus.setText("● Preparado para iniciar");
            tvStatus.setTextColor(GREEN);
        }

        if (tvReport != null) {
            tvReport.setText(
                    "Aquí aparecerán los resultados."
            );
        }

        if (btnStop != null) {
            btnStop.setEnabled(false);
        }
    }

    private void initializeActions() {

        TextView back = findViewById(R.id.btnSpeedBack);

        if (back != null) {
            back.setOnClickListener(v -> finish());
        }

        btnStart.setOnClickListener(v -> startTest());

        btnStop.setOnClickListener(v -> stopTest());

        btnCopy.setOnClickListener(v -> copyReport());

        btnClear.setOnClickListener(v -> clearReport());

        findViewById(R.id.btnFastCom).setOnClickListener(
                v -> openExternal("https://fast.com")
        );

        findViewById(R.id.btnOokla).setOnClickListener(
                v -> openExternal("https://www.speedtest.net")
        );

        findViewById(R.id.btnCloudflare).setOnClickListener(
                v -> openExternal("https://speed.cloudflare.com")
        );
    }

    private void startTest() {

        if (running || destroyed) {
            return;
        }

        int duration;

        try {
            duration = Integer.parseInt(
                    etDuration.getText().toString().trim()
            );
        } catch (Exception e) {
            Toast.makeText(
                    this,
                    "Introduce una duración válida.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        if (duration < 3 || duration > 30) {

            Toast.makeText(
                    this,
                    "La duración debe estar entre 3 y 30 segundos.",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        String mode = "Completa";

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

        final String selectedMode = mode;
        final int selectedDuration = duration;

        cancelled = false;
        running = true;

        synchronized (report) {
            report.setLength(0);
        }

        tvReport.setText("");
        tvDownload.setText("--");
        tvUpload.setText("--");
        tvLatency.setText("--");

        gauge.reset();

        tvStatus.setText("● Ejecutando prueba...");
        tvStatus.setTextColor(GREEN);

        btnStart.setEnabled(false);
        btnStop.setEnabled(true);

        btnCopy.setEnabled(false);

        final Map<String, String> input =
                new HashMap<>();

        input.put("mode", selectedMode);
        input.put("dur", String.valueOf(selectedDuration));

        workerThread = new Thread(() -> {

            try {

                SpeedTool tool = new SpeedTool();

                tool.run(
                        getApplicationContext(),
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
                                        || Thread.currentThread()
                                        .isInterrupted();
                            }
                        }
                );

            } catch (Exception e) {

                appendOutput(
                        "Error durante la prueba: "
                                + safeMessage(e),
                        true
                );

            } finally {

                handler.post(() -> {

                    if (destroyed) {
                        return;
                    }

                    running = false;
                    workerThread = null;

                    btnStart.setEnabled(true);
                    btnStop.setEnabled(false);
                    btnCopy.setEnabled(true);

                    if (cancelled) {

                        tvStatus.setText(
                                "● Prueba detenida"
                        );

                        tvStatus.setTextColor(RED);

                    } else {

                        tvStatus.setText(
                                "● Prueba finalizada"
                        );

                        tvStatus.setTextColor(GREEN);
                    }
                });
            }

        }, "CertWatch-SpeedTest");

        workerThread.start();
    }

    private void appendOutput(
            String value,
            boolean newline
    ) {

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

            parseResults(text);
        });
    }

    private void parseResults(String text) {

        if (text == null) {
            return;
        }

        Matcher download = DOWNLOAD_PATTERN.matcher(text);
        boolean hasDownload = download.find();
        String downloadValue = hasDownload
                ? normalizeNumber(download.group(1)) : null;

        Matcher upload = UPLOAD_PATTERN.matcher(text);
        boolean hasUpload = upload.find();
        String uploadValue = hasUpload
                ? normalizeNumber(upload.group(1)) : null;

        Matcher latency = LATENCY_PATTERN.matcher(text);
        if (latency.find()) {
            tvLatency.setText(
                    normalizeNumber(latency.group(1))
            );
        }

        if (hasDownload) {
            tvDownload.setText(downloadValue);
        }

        if (hasUpload) {
            tvUpload.setText(uploadValue);
        }

        // El velocímetro muestra el último intervalo disponible.
        float lastSpeed = -1f;
        Matcher intervals = INTERVAL_PATTERN.matcher(text);
        while (intervals.find()) {
            try {
                lastSpeed = Float.parseFloat(
                        normalizeNumber(intervals.group(1))
                );
            } catch (NumberFormatException ignored) {
                // Se conserva la última lectura válida.
            }
        }

        if (lastSpeed >= 0f) {
            gauge.setSpeed(lastSpeed);
        } else if (hasUpload) {
            setGaugeValue(uploadValue);
        } else if (hasDownload) {
            setGaugeValue(downloadValue);
        }
    }

    private void setGaugeValue(String value) {
        try {
            float speed = Float.parseFloat(value);
            if (gauge != null && !Float.isNaN(speed)
                    && !Float.isInfinite(speed) && speed >= 0f) {
                gauge.setSpeed(speed);
            }
        } catch (NumberFormatException ignored) {
            // No se actualiza el medidor con un valor no numérico.
        }
    }

    private String normalizeNumber(String value) {

        if (value == null) {
            return "--";
        }

        return value.replace(',', '.');
    }

    private String safeMessage(Exception e) {

        if (e == null
                || e.getMessage() == null
                || e.getMessage().trim().isEmpty()) {

            return "Error desconocido.";
        }

        return e.getMessage();
    }

    private void stopTest() {

        if (!running) {
            return;
        }

        cancelled = true;

        Thread thread = workerThread;

        if (thread != null) {
            thread.interrupt();
        }

        tvStatus.setText("● Deteniendo prueba...");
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
                    "No hay resultados para copiar.",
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
                    ClipData.newPlainText(
                            "Informe CertWatch",
                            text
                    )
            );

            Toast.makeText(
                    this,
                    "Informe copiado.",
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    private void clearReport() {

        if (running) {

            Toast.makeText(
                    this,
                    "Detén la prueba antes de limpiar.",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        synchronized (report) {
            report.setLength(0);
        }

        tvReport.setText(
                "Aquí aparecerán los resultados."
        );

        tvDownload.setText("--");
        tvUpload.setText("--");
        tvLatency.setText("--");

        gauge.reset();

        tvStatus.setText("● Preparado para iniciar");
        tvStatus.setTextColor(GREEN);

        btnCopy.setEnabled(false);
    }

    private void openExternal(String url) {

        try {

            Intent intent = new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(url)
            );

            startActivity(intent);

        } catch (Exception e) {

            Toast.makeText(
                    this,
                    "No se pudo abrir el sitio.",
                    Toast.LENGTH_SHORT
            ).show();
        }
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
