
package com.certwatch.net.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.certwatch.net.R;
import com.certwatch.net.core.Bg;
import com.certwatch.net.tools.DnsblChecker;
import com.certwatch.net.tools.Field;
import com.certwatch.net.tools.NetTool;
import com.certwatch.net.tools.Output;
import com.certwatch.net.tools.ToolRegistry;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;

/**
 * Pantalla de herramientas de CertWatch.
 *
 * Para emailrelay incorpora:
 * - Pestaña Correo / Relay.
 * - Pestaña Listas negras DNSBL.
 * - Consulta DNSBL en segundo plano.
 * - Resultados visuales sin bombillas.
 * - Información del proveedor y zona DNSBL.
 * - Copiar, exportar y limpiar informes TXT.
 *
 * Compatible con Java 8 y Android API 24+.
 */
public class ToolActivity extends AppCompatActivity {

    public static final String EXTRA_TOOL = "tool";

    private static final int MAX_CHARS = 250_000;

    private static final int BG_RED = 0xFFFFE0E0;
    private static final int BG_GREEN = 0xFFE0F2E4;
    private static final int BG_YELLOW = 0xFFFFF2CC;

    private NetTool tool;

    private final Map<String, View> inputs = new HashMap<>();

    private TextView tvOut;
    private ScrollView scroll;
    private View progress;
    private MaterialButton btnRun;

    private View mailTabs;
    private View tabMail;
    private View tabBlacklist;
    private View panelMail;
    private View panelBlacklist;

    private LinearLayout blacklistForm;
    private View btnBlacklistRun;
    private View blacklistProgress;
    private TextView tvBlacklistSummary;
    private LinearLayout blacklistResults;

    private TextInputEditText blacklistTarget;
    private TextInputEditText blacklistResolver;

    private boolean blacklistRunning;
    private String blacklistReport = "";
    private String pendingExportContent = "";

    private volatile boolean cancelled;
    private volatile boolean uiDestroyed;

    private volatile Thread workerThread;

    private boolean running;

    private final StringBuilder pending = new StringBuilder();

    private boolean flushScheduled;

    private final Runnable flushRunnable = this::flush;

    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onPermissionResult
            );

    /**
     * Selector para guardar el informe como archivo TXT.
     */
    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("text/plain"),
                    this::writeExportFile
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        tool = ToolRegistry.byId(
                getIntent().getStringExtra(EXTRA_TOOL)
        );

        if (tool == null) {
            finish();
            return;
        }

        setContentView(R.layout.activity_tool);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);

        if (toolbar != null) {
            toolbar.setTitle(tool.title());
            toolbar.setNavigationIcon(R.drawable.ic_back);
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        initializeMailTabs();

        initializeGenericTool();

        if (isEmailRelayTool()) {
            initializeBlacklist();
        }
    }

    private boolean isEmailRelayTool() {
        return tool != null
                && "emailrelay".equalsIgnoreCase(tool.id());
    }

    private void initializeMailTabs() {

        mailTabs = findViewById(R.id.mailTabs);
        tabMail = findViewById(R.id.tabMail);
        tabBlacklist = findViewById(R.id.tabBlacklist);
        panelMail = findViewById(R.id.panelMail);
        panelBlacklist = findViewById(R.id.panelBlacklist);

        if (!isEmailRelayTool()) {

            if (mailTabs != null) {
                mailTabs.setVisibility(View.GONE);
            }

            if (panelBlacklist != null) {
                panelBlacklist.setVisibility(View.GONE);
            }

            if (panelMail != null) {
                panelMail.setVisibility(View.VISIBLE);
            }

            return;
        }

        if (mailTabs != null) {
            mailTabs.setVisibility(View.VISIBLE);
        }

        if (tabMail != null) {
            tabMail.setOnClickListener(v -> showMailTab(false));
        }

        if (tabBlacklist != null) {
            tabBlacklist.setOnClickListener(v -> showMailTab(true));
        }

        showMailTab(false);
    }

    private void showMailTab(boolean blacklist) {

        if (panelMail != null) {
            panelMail.setVisibility(
                    blacklist ? View.GONE : View.VISIBLE
            );
        }

        if (panelBlacklist != null) {
            panelBlacklist.setVisibility(
                    blacklist ? View.VISIBLE : View.GONE
            );
        }

        if (tabMail != null) {
            tabMail.setAlpha(blacklist ? 0.65f : 1.0f);
        }

        if (tabBlacklist != null) {
            tabBlacklist.setAlpha(blacklist ? 1.0f : 0.65f);
        }
    }

    private void initializeGenericTool() {

        TextView description = findViewById(R.id.tvDesc);

        if (description != null) {
            description.setText(tool.help());
        }

        tvOut = findViewById(R.id.tvOut);
        scroll = findViewById(R.id.scroll);
        progress = findViewById(R.id.progress);
        btnRun = findViewById(R.id.btnRun);

        View resultHint = findViewById(R.id.tvResultHint);

        View.OnClickListener openResult =
                v -> showFullOutputDialog();

        if (tvOut != null) {
            tvOut.setOnClickListener(openResult);
        }

        if (scroll != null) {
            scroll.setOnClickListener(openResult);
        }

        if (resultHint != null) {
            resultHint.setOnClickListener(openResult);
            resultHint.setClickable(true);
        }

        LinearLayout form = findViewById(R.id.form);

        if (form != null) {

            List<Field> fields = tool.fields();

            if (fields != null) {
                for (Field field : fields) {
                    if (field != null) {
                        form.addView(buildField(field));
                    }
                }
            }
        }

        if (btnRun != null) {

            btnRun.setOnClickListener(v -> {

                if (running) {
                    stopRun();
                } else {
                    requestAndRun();
                }
            });
        }

        View copy = findViewById(R.id.btnCopy);

        if (copy != null) {

            copy.setOnClickListener(v -> {

                if (tvOut == null || tvOut.length() == 0) {
                    Ui.toast(this, "No hay salida para copiar");
                } else {
                    Ui.copy(
                            this,
                            tool.title(),
                            tvOut.getText().toString()
                    );
                }
            });
        }

        View export = findViewById(R.id.btnExport);

        if (export != null) {

            export.setOnClickListener(v -> {

                if (tvOut == null || tvOut.length() == 0) {
                    Ui.toast(this, "No hay resultados para compartir");
                } else {
                    shareReport(
                            tool.title(),
                            tvOut.getText().toString()
                    );
                }
            });
        }

        View clear = findViewById(R.id.btnClear);

        if (clear != null) {

            clear.setOnClickListener(v -> {

                Bg.MAIN.removeCallbacks(flushRunnable);

                synchronized (pending) {
                    pending.setLength(0);
                    flushScheduled = false;
                }

                if (tvOut != null) {
                    tvOut.setText("");
                }

                Ui.toast(this, "Resultados limpiados");
            });
        }
    }

    /**
     * Muestra todos los resultados en una ventana independiente.
     */
    private void showFullOutputDialog() {

        if (tvOut == null || isFinishing() || isDestroyed()) {
            return;
        }

        flush();

        final String result = tvOut.getText().toString();

        if (result.trim().isEmpty()
                || "Los resultados aparecerán aquí.".equals(result.trim())) {

            Ui.toast(this, "Todavía no hay resultados para mostrar");
            return;
        }

        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.setFillViewport(true);
        dialogScroll.setVerticalScrollBarEnabled(true);
        dialogScroll.setHorizontalScrollBarEnabled(false);
        dialogScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        TextView fullText = new TextView(this);

        fullText.setText(result);
        fullText.setTextSize(14);
        fullText.setTextIsSelectable(true);
        fullText.setGravity(Gravity.START);
        fullText.setTypeface(android.graphics.Typeface.MONOSPACE);
        fullText.setLineSpacing(Ui.dp(this, 2), 1.0f);

        int textColor = MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorOnSurface,
                Color.BLACK
        );

        fullText.setTextColor(textColor);

        fullText.setPadding(
                Ui.dp(this, 16),
                Ui.dp(this, 16),
                Ui.dp(this, 16),
                Ui.dp(this, 16)
        );

        dialogScroll.addView(
                fullText,
                new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Resultado completo")
                .setNeutralButton("Copiar", (d, which) ->
                        Ui.copy(
                                this,
                                tool.title(),
                                result
                        )
                )
                .setPositiveButton("Cerrar", null)
                .create();

        dialog.setView(
                dialogScroll,
                Ui.dp(this, 8),
                Ui.dp(this, 4),
                Ui.dp(this, 8),
                Ui.dp(this, 4)
        );

        dialog.setOnShowListener(d -> {

            if (dialog.getWindow() != null) {

                int screenHeight = getResources()
                        .getDisplayMetrics()
                        .heightPixels;

                int dialogHeight = (int) (screenHeight * 0.78f);

                dialog.getWindow().setLayout(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dialogHeight
                );
            }
        });

        dialog.show();
    }

    private View buildField(Field field) {

        if (field.type == Field.SPINNER) {

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);

            TextView label = new TextView(this);

            label.setText(field.label);
            label.setPadding(
                    Ui.dp(this, 4),
                    Ui.dp(this, 8),
                    0,
                    0
            );

            Spinner spinner = new Spinner(this);

            String[] options = field.options == null
                    ? new String[0]
                    : field.options;

            spinner.setAdapter(
                    new ArrayAdapter<>(
                            this,
                            android.R.layout.simple_spinner_dropdown_item,
                            options
                    )
            );

            box.addView(label);

            box.addView(
                    spinner,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Ui.dp(this, 48)
                    )
            );

            inputs.put(field.key, spinner);

            return box;
        }

        TextInputLayout layout = new TextInputLayout(
                this,
                null,
                com.google.android.material.R.attr.textInputOutlinedStyle
        );

        layout.setHint(field.label);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        params.topMargin = Ui.dp(this, 8);

        layout.setLayoutParams(params);

        TextInputEditText editText =
                new TextInputEditText(layout.getContext());

        editText.setInputType(
                field.type == Field.NUMBER
                        ? InputType.TYPE_CLASS_NUMBER
                        : InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_URI
        );

        editText.setSingleLine(true);

        if (field.def != null) {
            editText.setText(field.def);
        }

        layout.addView(editText);

        inputs.put(field.key, editText);

        return layout;
    }

    private Map<String, String> collect() {

        Map<String, String> values = new HashMap<>();

        for (Map.Entry<String, View> entry : inputs.entrySet()) {

            View view = entry.getValue();

            if (view instanceof Spinner) {

                Object selected =
                        ((Spinner) view).getSelectedItem();

                values.put(
                        entry.getKey(),
                        selected == null ? "" : selected.toString()
                );

            } else if (view instanceof TextInputEditText) {

                TextInputEditText editText =
                        (TextInputEditText) view;

                values.put(
                        entry.getKey(),
                        editText.getText() == null
                                ? ""
                                : editText.getText().toString().trim()
                );
            }
        }

        return values;
    }

    private void requestAndRun() {

        if (running || isFinishing() || isDestroyed()) {
            return;
        }

        Set<String> required = new LinkedHashSet<>();

        String[] permissions = tool.permissions();

        if (permissions != null) {

            for (String permission : permissions) {

                if (permission == null ||
                        permission.trim().isEmpty()) {
                    continue;
                }

                if (ContextCompat.checkSelfPermission(
                        this,
                        permission
                ) != PackageManager.PERMISSION_GRANTED) {

                    required.add(permission);
                }
            }
        }

        if (required.isEmpty()) {
            startRun();
        } else {
            permLauncher.launch(required.toArray(new String[0]));
        }
    }

    private void onPermissionResult(Map<String, Boolean> results) {

        if (isFinishing() || isDestroyed()) {
            return;
        }

        String[] permissions = tool.permissions();

        if (permissions == null || permissions.length == 0) {
            startRun();
            return;
        }

        List<String> denied = new ArrayList<>();

        for (String permission : permissions) {

            if (permission == null ||
                    permission.trim().isEmpty()) {
                continue;
            }

            boolean granted = results != null &&
                    Boolean.TRUE.equals(results.get(permission));

            if (!granted) {
                granted = ContextCompat.checkSelfPermission(
                        this,
                        permission
                ) == PackageManager.PERMISSION_GRANTED;
            }

            if (!granted) {
                denied.add(permission);
            }
        }

        if (!denied.isEmpty()) {

            Ui.toast(
                    this,
                    "No se puede ejecutar la herramienta: "
                            + "faltan permisos necesarios."
            );

            return;
        }

        startRun();
    }

    private void startRun() {

        if (running || isFinishing() || isDestroyed()) {
            return;
        }

        running = true;
        cancelled = false;

        btnRun.setEnabled(true);
        btnRun.setText("Detener");
        btnRun.setIconResource(R.drawable.ic_stop);

        progress.setVisibility(View.VISIBLE);

        final Map<String, String> input = collect();

        synchronized (pending) {
            pending.setLength(0);
            flushScheduled = false;
        }

        Bg.MAIN.removeCallbacks(flushRunnable);

        tvOut.setText("");

        final Output output = new Output() {

            @Override
            public void print(String text) {
                append(text);
            }

            @Override
            public void println(String text) {
                append(text + "\n");
            }

            @Override
            public boolean isCancelled() {
                return cancelled ||
                        Thread.currentThread().isInterrupted();
            }
        };

        try {

            Bg.IO.execute(() -> {

                workerThread = Thread.currentThread();

                try {

                    if (!output.isCancelled()) {

                        tool.run(
                                getApplicationContext(),
                                input,
                                output
                        );
                    }

                    if (output.isCancelled()) {
                        output.println("\n[Detenido por el usuario]");
                    }

                } catch (Exception e) {

                    if (output.isCancelled()) {

                        output.println("\n[Detenido por el usuario]");

                    } else {

                        String message = e.getMessage();

                        if (message == null ||
                                message.trim().isEmpty()) {
                            message = e.getClass().getSimpleName();
                        }

                        output.println(
                                "\n✖ Error ("
                                        + e.getClass().getSimpleName()
                                        + "): "
                                        + message
                        );
                    }

                } finally {

                    workerThread = null;

                    Bg.MAIN.post(() -> {

                        if (uiDestroyed ||
                                isFinishing() ||
                                isDestroyed()) {
                            return;
                        }

                        flush();

                        running = false;

                        btnRun.setEnabled(true);
                        btnRun.setText("Ejecutar");
                        btnRun.setIconResource(R.drawable.ic_play);

                        progress.setVisibility(View.GONE);
                    });
                }
            });

        } catch (RejectedExecutionException e) {

            running = false;

            btnRun.setEnabled(true);
            btnRun.setText("Ejecutar");
            btnRun.setIconResource(R.drawable.ic_play);

            progress.setVisibility(View.GONE);

            Ui.toast(
                    this,
                    "No se pudo iniciar la tarea. Inténtalo nuevamente."
            );
        }
    }

    private void stopRun() {

        if (!running) {
            return;
        }

        cancelled = true;

        btnRun.setText("Deteniendo...");
        btnRun.setEnabled(false);

        Thread worker = workerThread;

        if (worker != null) {
            worker.interrupt();
        }
    }

    private void append(String text) {

        if (uiDestroyed || text == null || text.isEmpty()) {
            return;
        }

        boolean schedule = false;

        synchronized (pending) {

            pending.append(text);

            if (!flushScheduled) {
                flushScheduled = true;
                schedule = true;
            }
        }

        if (schedule && !uiDestroyed) {
            Bg.MAIN.postDelayed(flushRunnable, 80);
        }
    }

    private void flush() {

        if (uiDestroyed ||
                isFinishing() ||
                isDestroyed()) {
            return;
        }

        String chunk;

        synchronized (pending) {

            chunk = pending.toString();

            pending.setLength(0);
            flushScheduled = false;
        }

        if (chunk.isEmpty() || tvOut == null) {
            return;
        }

        tvOut.append(chunk);

        if (tvOut.length() > MAX_CHARS) {

            CharSequence text = tvOut.getText();

            tvOut.setText(
                    text.subSequence(
                            text.length() - MAX_CHARS / 2,
                            text.length()
                    )
            );
        }

        if (scroll != null) {

            scroll.post(() -> {

                if (!uiDestroyed &&
                        !isFinishing() &&
                        !isDestroyed()) {

                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    // =========================================================
    // LISTAS NEGRAS DNSBL
    // =========================================================

    private void initializeBlacklist() {

        blacklistForm = findViewById(R.id.blacklistForm);
        btnBlacklistRun = findViewById(R.id.btnBlacklistRun);
        blacklistProgress = findViewById(R.id.blacklistProgress);
        tvBlacklistSummary = findViewById(R.id.tvBlacklistSummary);
        blacklistResults = findViewById(R.id.blacklistResults);

        if (blacklistForm == null
                || btnBlacklistRun == null
                || blacklistProgress == null
                || tvBlacklistSummary == null
                || blacklistResults == null) {
            return;
        }

        blacklistForm.removeAllViews();

        blacklistTarget = createBlacklistInput(
                "IP o dominio",
                "Ejemplo: 8.8.8.8 o ejemplo.com",
                InputType.TYPE_CLASS_TEXT
        );

        blacklistResolver = createBlacklistInput(
                "Servidor DNS",
                "8.8.8.8",
                InputType.TYPE_CLASS_TEXT
        );

        blacklistResolver.setText("8.8.8.8");

        addBlacklistActionButtons();

        btnBlacklistRun.setOnClickListener(v -> runBlacklist());

        blacklistProgress.setVisibility(View.GONE);

        tvBlacklistSummary.setText(
                "Introduce una IP o dominio para consultar las listas negras."
        );

        blacklistResults.removeAllViews();
    }

    /**
     * Crea los campos evitando que el ejemplo se monte
     * sobre la etiqueta del campo.
     */
    private TextInputEditText createBlacklistInput(
            String hint,
            String placeholder,
            int inputType
    ) {

        TextInputLayout layout = new TextInputLayout(
                this,
                null,
                com.google.android.material.R.attr.textInputOutlinedStyle
        );

        layout.setHint(hint);
        layout.setPlaceholderText(placeholder);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        params.topMargin = Ui.dp(this, 8);

        layout.setLayoutParams(params);

        TextInputEditText editText =
                new TextInputEditText(layout.getContext());

        editText.setSingleLine(true);
        editText.setInputType(inputType);

        editText.setHint(null);

        layout.addView(editText);
        blacklistForm.addView(layout);

        return editText;
    }

    /**
     * Botones para copiar, exportar y limpiar los resultados DNSBL.
     */
    private void addBlacklistActionButtons() {

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));

        MaterialButton copy = new MaterialButton(this);
        copy.setText("Copiar");

        copy.setOnClickListener(v -> {

            if (blacklistReport == null ||
                    blacklistReport.trim().isEmpty()) {

                Ui.toast(this, "Todavía no hay un informe disponible");

            } else {

                Ui.copy(
                        this,
                        "Informe de listas negras",
                        blacklistReport
                );
            }
        });

        MaterialButton export = new MaterialButton(this);
        export.setText("Exportar");

        export.setOnClickListener(v -> exportBlacklistReport());

        MaterialButton clear = new MaterialButton(this);
        clear.setText("Limpiar");

        clear.setOnClickListener(v -> clearBlacklistResults());

        actions.addView(copy, createActionButtonParams());
        actions.addView(export, createActionButtonParams());
        actions.addView(clear, createActionButtonParams());

        blacklistForm.addView(actions);
    }

    /**
     * Limpia los resultados y el informe de listas negras.
     * Conserva los campos IP/dominio y servidor DNS.
     */
    private void clearBlacklistResults() {

        if (blacklistRunning) {
            Ui.toast(
                    this,
                    "Espera a que termine la comprobación antes de limpiar."
            );
            return;
        }

        blacklistReport = "";
        pendingExportContent = "";

        if (blacklistResults != null) {
            blacklistResults.removeAllViews();
        }

        if (tvBlacklistSummary != null) {
            tvBlacklistSummary.setText(
                    "Introduce una IP o dominio para consultar las listas negras."
            );
        }

        Ui.toast(this, "Resultados de listas negras limpiados");
    }

    private LinearLayout.LayoutParams createActionButtonParams() {

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        params.setMargins(
                Ui.dp(this, 3),
                0,
                Ui.dp(this, 3),
                0
        );

        return params;
    }

    /**
     * Abre el selector del sistema para guardar el informe TXT.
     */
    private void exportBlacklistReport() {

        if (blacklistReport == null ||
                blacklistReport.trim().isEmpty()) {

            Ui.toast(this, "Todavía no hay un informe disponible");
            return;
        }

        pendingExportContent = blacklistReport;

        try {

            exportLauncher.launch("CertWatch_Listas_Negras.txt");

        } catch (Exception e) {

            Ui.toast(
                    this,
                    "No se pudo abrir el selector para guardar el archivo."
            );
        }
    }

    /**
     * Escribe el contenido del informe en el archivo seleccionado.
     */
    private void writeExportFile(Uri uri) {

        if (uri == null) {
            return;
        }

        if (pendingExportContent == null ||
                pendingExportContent.trim().isEmpty()) {

            Ui.toast(this, "No hay contenido para exportar");
            return;
        }

        try (OutputStream outputStream =
                     getContentResolver().openOutputStream(uri, "w")) {

            if (outputStream == null) {
                throw new IllegalStateException(
                        "No se pudo abrir el archivo"
                );
            }

            outputStream.write(
                    pendingExportContent.getBytes(StandardCharsets.UTF_8)
            );

            outputStream.flush();

            Ui.toast(this, "Informe TXT guardado correctamente");

        } catch (Exception e) {

            Ui.toast(
                    this,
                    "Error al guardar el informe: "
                            + (e.getMessage() == null
                            ? "error de escritura"
                            : e.getMessage())
            );

        } finally {

            pendingExportContent = "";
        }
    }

    /**
     * Ejecuta la consulta DNSBL fuera del hilo principal.
     */
    private void runBlacklist() {

        if (blacklistRunning || uiDestroyed) {
            return;
        }

        String target = blacklistTarget.getText() == null
                ? ""
                : blacklistTarget.getText().toString().trim();

        String resolver = blacklistResolver.getText() == null
                ? ""
                : blacklistResolver.getText().toString().trim();

        if (target.isEmpty()) {
            blacklistTarget.setError("Introduce una IP o dominio");
            blacklistTarget.requestFocus();
            return;
        }

        if (resolver.isEmpty()) {
            resolver = "8.8.8.8";
        }

        final String finalTarget = target;
        final String finalResolver = resolver;

        blacklistRunning = true;

        btnBlacklistRun.setEnabled(false);
        btnBlacklistRun.setAlpha(0.6f);

        if (btnBlacklistRun instanceof MaterialButton) {
            ((MaterialButton) btnBlacklistRun)
                    .setText("Comprobando...");
        }

        blacklistProgress.setVisibility(View.VISIBLE);

        tvBlacklistSummary.setText(
                "Consultando las listas negras. Espera un momento..."
        );

        blacklistResults.removeAllViews();
        blacklistReport = "";

        try {

            Bg.IO.execute(() -> {

                DnsblChecker.Result result = null;
                String error = null;

                try {

                    result = DnsblChecker.check(
                            finalTarget,
                            finalResolver,
                            5000
                    );

                } catch (Exception e) {

                    error = e.getMessage();

                    if (error == null || error.trim().isEmpty()) {
                        error = e.getClass().getSimpleName();
                    }
                }

                final DnsblChecker.Result finalResult = result;
                final String finalError = error;

                Bg.MAIN.post(() -> {

                    if (uiDestroyed ||
                            isFinishing() ||
                            isDestroyed()) {
                        return;
                    }

                    blacklistRunning = false;

                    btnBlacklistRun.setEnabled(true);
                    btnBlacklistRun.setAlpha(1.0f);

                    if (btnBlacklistRun instanceof MaterialButton) {
                        ((MaterialButton) btnBlacklistRun)
                                .setText("Comprobar listas negras");
                    }

                    blacklistProgress.setVisibility(View.GONE);

                    if (finalResult != null) {

                        showBlacklistResult(finalResult);

                    } else {

                        blacklistReport = "";

                        tvBlacklistSummary.setText(
                                "No se pudo completar la comprobación.\n"
                                        + finalError
                        );

                        addBlacklistMessage(
                                "NO CONCLUYENTE",
                                "No se obtuvo información del proveedor.",
                                BG_YELLOW
                        );
                    }
                });
            });

        } catch (RejectedExecutionException e) {

            blacklistRunning = false;

            btnBlacklistRun.setEnabled(true);
            btnBlacklistRun.setAlpha(1.0f);

            if (btnBlacklistRun instanceof MaterialButton) {
                ((MaterialButton) btnBlacklistRun)
                        .setText("Comprobar listas negras");
            }

            blacklistProgress.setVisibility(View.GONE);

            Ui.toast(
                    this,
                    "No se pudo iniciar la comprobación."
            );
        }
    }

    /**
     * Presenta el resumen y los resultados visuales.
     * No utiliza bombillas ni dibujos decorativos.
     * Cada resultado incluye proveedor y zona DNSBL.
     */
    private void showBlacklistResult(DnsblChecker.Result result) {

        blacklistReport = result.toText();

        StringBuilder summary = new StringBuilder();

        summary.append(result.getSummary());
        summary.append("\n\n");
        summary.append("Direcciones comprobadas: ")
                .append(result.addresses.size());
        summary.append("\nEn lista negra: ")
                .append(result.listed);
        summary.append("\nNo en lista negra: ")
                .append(result.notListed);
        summary.append("\nNo concluyente: ")
                .append(result.inconclusive);

        tvBlacklistSummary.setText(summary.toString());

        blacklistResults.removeAllViews();

        if (result.entries.isEmpty()) {

            addBlacklistMessage(
                    "NO CONCLUYENTE",
                    "No se recibieron resultados de los proveedores consultados.",
                    BG_YELLOW
            );

            return;
        }

        for (DnsblChecker.Entry entry : result.entries) {

            if (entry.status == DnsblChecker.Status.LISTED) {

                addBlacklistEntry(
                        "EN LISTA NEGRA",
                        entry.ip,
                        entry.provider,
                        entry.zone,
                        BG_RED
                );

            } else if (entry.status == DnsblChecker.Status.NOT_LISTED) {

                addBlacklistEntry(
                        "NO EN LISTA NEGRA",
                        entry.ip,
                        entry.provider,
                        entry.zone,
                        BG_GREEN
                );

            } else {

                addBlacklistEntry(
                        "NO CONCLUYENTE",
                        entry.ip,
                        entry.provider,
                        entry.zone,
                        BG_YELLOW
                );
            }
        }
    }

    /**
     * Crea una tarjeta de resultado sin bombillas.
     */
    private void addBlacklistEntry(
            String status,
            String ip,
            String provider,
            String zone,
            int backgroundColor
    ) {

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);

        card.setPadding(
                Ui.dp(this, 14),
                Ui.dp(this, 12),
                Ui.dp(this, 14),
                Ui.dp(this, 12)
        );

        LinearLayout.LayoutParams cardParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        cardParams.setMargins(
                0,
                Ui.dp(this, 5),
                0,
                Ui.dp(this, 5)
        );

        card.setLayoutParams(cardParams);

        android.graphics.drawable.GradientDrawable background =
                new android.graphics.drawable.GradientDrawable();

        background.setColor(backgroundColor);
        background.setCornerRadius(Ui.dp(this, 9));
        background.setStroke(
                Ui.dp(this, 1),
                0xFF777777
        );

        card.setBackground(background);

        TextView statusView = new TextView(this);

        statusView.setText(status);
        statusView.setTextColor(Color.BLACK);
        statusView.setTextSize(16);
        statusView.setTypeface(
                android.graphics.Typeface.DEFAULT,
                android.graphics.Typeface.BOLD
        );

        statusView.setGravity(Gravity.START);

        card.addView(statusView);

        addResultDetail(card, "IP", ip);
        addResultDetail(card, "Proveedor", provider);
        addResultDetail(card, "Lista DNSBL", zone);

        blacklistResults.addView(card);
    }

    private void addResultDetail(
            LinearLayout card,
            String title,
            String value
    ) {

        if (value == null || value.trim().isEmpty()) {
            return;
        }

        TextView detail = new TextView(this);

        detail.setText(title + ": " + value);
        detail.setTextColor(Color.BLACK);
        detail.setTextSize(14);
        detail.setGravity(Gravity.START);
        detail.setPadding(
                0,
                Ui.dp(this, 4),
                0,
                0
        );

        card.addView(detail);
    }

    private void addBlacklistMessage(
            String message,
            String detail,
            int backgroundColor
    ) {

        addBlacklistEntry(
                message,
                "",
                "",
                detail,
                backgroundColor
        );
    }

    // =========================================================
    // COPIAR Y COMPARTIR INFORMES
    // =========================================================

    private void shareReport(String title, String content) {

        if (content == null || content.trim().isEmpty()) {
            Ui.toast(this, "No hay ningún informe para compartir");
            return;
        }

        Intent intent = new Intent(Intent.ACTION_SEND);

        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, title);
        intent.putExtra(Intent.EXTRA_TEXT, content);

        try {

            startActivity(
                    Intent.createChooser(
                            intent,
                            "Compartir informe"
                    )
            );

        } catch (Exception e) {

            Ui.toast(
                    this,
                    "No se pudo abrir la opción para compartir."
            );
        }
    }

    @Override
    protected void onDestroy() {

        uiDestroyed = true;
        cancelled = true;

        Thread worker = workerThread;

        if (worker != null) {
            worker.interrupt();
        }

        Bg.MAIN.removeCallbacks(flushRunnable);

        synchronized (pending) {
            pending.setLength(0);
            flushScheduled = false;
        }

        super.onDestroy();
    }
}
