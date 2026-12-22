
package com.certwatch.net.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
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
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import android.graphics.drawable.GradientDrawable;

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
 * Conserva el funcionamiento genérico de las herramientas.
 *
 * Para emailrelay incorpora:
 * - Pestaña Correo / Relay.
 * - Pestaña Listas negras DNSBL.
 * - Consulta DNSBL en segundo plano.
 * - Resultados visuales con bombillas.
 * - Informe completo para copiar o compartir.
 *
 * Compatible con Java 8 y Android API 24+.
 */
public class ToolActivity extends AppCompatActivity {

    public static final String EXTRA_TOOL = "tool";

    private static final int MAX_CHARS = 250_000;

    private static final int COLOR_RED = 0xFFE53935;
    private static final int COLOR_GREEN = 0xFF16A34A;
    private static final int COLOR_YELLOW = 0xFFF4B400;

    private static final int BG_RED = 0xFFE9AAAA;
    private static final int BG_GREEN = 0xFFA9D6B0;
    private static final int BG_YELLOW = 0xFFF0D99B;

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

    /**
     * Comprueba si la herramienta actual es Correo / Relay.
     */
    private boolean isEmailRelayTool() {
        return tool != null
                && "emailrelay".equalsIgnoreCase(tool.id());
    }

    /**
     * Configura las pestañas de Correo / Relay y Listas negras.
     *
     * Para el resto de herramientas las pestañas permanecen ocultas.
     */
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

    /**
     * Inicializa el funcionamiento genérico de las herramientas.
     */
    private void initializeGenericTool() {

        TextView description = findViewById(R.id.tvDesc);

        if (description != null) {
            description.setText(tool.help());
        }

        tvOut = findViewById(R.id.tvOut);
        scroll = findViewById(R.id.scroll);
        progress = findViewById(R.id.progress);
        btnRun = findViewById(R.id.btnRun);

        // Permite abrir el resultado completo al tocar el texto,
        // el área de resultados o el mensaje de ayuda.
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

                if (tvOut != null) {
                    tvOut.setText("");
                }

                synchronized (pending) {
                    pending.setLength(0);
                }
            });
        }
    }

    /**
     * Muestra todo el resultado en una ventana independiente.
     * La ventana tiene desplazamiento vertical y botón para copiar.
     */
    private void showFullOutputDialog() {

        if (tvOut == null || isFinishing() || isDestroyed()) {
            return;
        }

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

        TypedValue textColor = new TypedValue();

        if (getTheme().resolveAttribute(
                android.R.attr.textColorPrimary,
                textColor,
                true
        )) {
            fullText.setTextColor(textColor.data);
        } else {
            fullText.setTextColor(Color.BLACK);
        }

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
                .setView(
                        dialogScroll,
                        Ui.dp(this, 8),
                        Ui.dp(this, 4),
                        Ui.dp(this, 8),
                        Ui.dp(this, 4)
                )
                .setNeutralButton("Copiar", (d, which) ->
                        Ui.copy(
                                this,
                                tool.title(),
                                result
                        )
                )
                .setPositiveButton("Cerrar", null)
                .create();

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

    /**
     * Construye el formulario y los controles de DNSBL.
     */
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
        editText.setHint(placeholder);

        layout.addView(editText);
        blacklistForm.addView(layout);

        return editText;
    }

    /**
     * Añade acciones para copiar y compartir el informe DNSBL.
     */
    private void addBlacklistActionButtons() {

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));

        MaterialButton copy = new MaterialButton(this);
        copy.setText("Copiar informe");
        copy.setOnClickListener(v -> {

            if (blacklistReport.isEmpty()) {
                Ui.toast(this, "Todavía no hay un informe disponible");
            } else {
                Ui.copy(
                        this,
                        "Informe de listas negras",
                        blacklistReport
                );
            }
        });

        MaterialButton share = new MaterialButton(this);
        share.setText("Compartir");

        LinearLayout.LayoutParams buttonParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        buttonParams.setMargins(
                Ui.dp(this, 4),
                0,
                Ui.dp(this, 4),
                0
        );

        actions.addView(copy, buttonParams);

        LinearLayout.LayoutParams shareParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        shareParams.setMargins(
                Ui.dp(this, 4),
                0,
                Ui.dp(this, 4),
                0
        );

        actions.addView(share, shareParams);

        share.setOnClickListener(v -> {

            if (blacklistReport.isEmpty()) {
                Ui.toast(this, "Todavía no hay un informe disponible");
            } else {
                shareReport(
                        "Informe de listas negras DNSBL",
                        blacklistReport
                );
            }
        });

        blacklistForm.addView(actions);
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
                                COLOR_YELLOW,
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
     *
     * No muestra nombres de proveedores junto a las bombillas.
     * Los nombres se conservan en result.toText().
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
                    COLOR_YELLOW,
                    BG_YELLOW
            );

            return;
        }

        for (DnsblChecker.Entry entry : result.entries) {

            if (entry.status == DnsblChecker.Status.LISTED) {

                addBlacklistEntry(
                        "EN LISTA NEGRA",
                        entry.ip,
                        COLOR_RED,
                        BG_RED
                );

            } else if (entry.status == DnsblChecker.Status.NOT_LISTED) {

                addBlacklistEntry(
                        "NO EN LISTA NEGRA",
                        entry.ip,
                        COLOR_GREEN,
                        BG_GREEN
                );

            } else {

                addBlacklistEntry(
                        "NO CONCLUYENTE",
                        entry.ip,
                        COLOR_YELLOW,
                        BG_YELLOW
                );
            }
        }
    }

    /**
     * Crea una fila horizontal con bombilla y recuadro.
     *
     * El proveedor no aparece en pantalla.
     */
    private void addBlacklistEntry(
            String status,
            String ip,
            int bulbColor,
            int backgroundColor
    ) {

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout.LayoutParams rowParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        rowParams.setMargins(
                0,
                Ui.dp(this, 5),
                0,
                Ui.dp(this, 5)
        );

        row.setLayoutParams(rowParams);

        BulbView bulb = new BulbView(this, bulbColor);

        row.addView(
                bulb,
                new LinearLayout.LayoutParams(
                        Ui.dp(this, 48),
                        Ui.dp(this, 52)
                )
        );

        TextView label = new TextView(this);

        String text = status;

        if (ip != null && !ip.trim().isEmpty()) {
            text += "\nIP: " + ip;
        }

        label.setText(text);
        label.setTextColor(Color.WHITE);
        label.setTextSize(17);
        label.setGravity(Gravity.CENTER);
        label.setTypeface(
                android.graphics.Typeface.DEFAULT,
                android.graphics.Typeface.BOLD
        );

        label.setPadding(
                Ui.dp(this, 8),
                Ui.dp(this, 12),
                Ui.dp(this, 8),
                Ui.dp(this, 12)
        );

        GradientDrawable background = new GradientDrawable();

        background.setColor(backgroundColor);
        background.setCornerRadius(Ui.dp(this, 8));
        background.setStroke(
                Ui.dp(this, 2),
                Color.BLACK
        );

        label.setBackground(background);

        LinearLayout.LayoutParams labelParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        labelParams.leftMargin = Ui.dp(this, 5);

        row.addView(label, labelParams);

        blacklistResults.addView(row);
    }

    private void addBlacklistMessage(
            String message,
            int bulbColor,
            int backgroundColor
    ) {

        addBlacklistEntry(
                message,
                "",
                bulbColor,
                backgroundColor
        );
    }

    /**
     * Bombilla dibujada mediante Canvas.
     * Incluye brillo exterior, cuerpo y base.
     */
    private static final class BulbView extends View {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final int bulbColor;

        BulbView(
                android.content.Context context,
                int color
        ) {
            super(context);

            bulbColor = color;

            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            float centerX = getWidth() / 2f;
            float centerY = getHeight() * 0.40f;

            float radius = Math.min(
                    Ui.dp(getContext(), 13),
                    getWidth() * 0.29f
            );

            paint.setStyle(Paint.Style.FILL);

            paint.setShader(
                    new RadialGradient(
                            centerX,
                            centerY,
                            radius * 2.0f,
                            new int[]{
                                    bulbColor,
                                    bulbColor & 0x66FFFFFF,
                                    Color.TRANSPARENT
                            },
                            new float[]{0f, 0.48f, 1f},
                            Shader.TileMode.CLAMP
                    )
            );

            canvas.drawCircle(
                    centerX,
                    centerY,
                    radius * 2.0f,
                    paint
            );

            paint.setShader(null);
            paint.setColor(bulbColor);
            paint.setStyle(Paint.Style.FILL);
            paint.setShadowLayer(
                    Ui.dp(getContext(), 7),
                    0,
                    0,
                    bulbColor
            );

            canvas.drawCircle(
                    centerX,
                    centerY,
                    radius,
                    paint
            );

            paint.clearShadowLayer();

            paint.setColor(Color.BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 2));

            canvas.drawCircle(
                    centerX,
                    centerY,
                    radius,
                    paint
            );

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setAlpha(170);

            canvas.drawCircle(
                    centerX - radius * 0.32f,
                    centerY - radius * 0.35f,
                    radius * 0.22f,
                    paint
            );

            float baseTop = centerY + radius * 0.75f;
            float baseBottom = baseTop + Ui.dp(getContext(), 10);

            paint.setColor(0xFF777777);
            paint.setStyle(Paint.Style.FILL);

            RectF base = new RectF(
                    centerX - radius * 0.48f,
                    baseTop,
                    centerX + radius * 0.48f,
                    baseBottom
            );

            canvas.drawRoundRect(
                    base,
                    Ui.dp(getContext(), 2),
                    Ui.dp(getContext(), 2),
                    paint
            );

            paint.setColor(Color.BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 2));

            canvas.drawRoundRect(
                    base,
                    Ui.dp(getContext(), 2),
                    Ui.dp(getContext(), 2),
                    paint
            );

            paint.setStyle(Paint.Style.FILL);

            for (int i = 1; i <= 2; i++) {

                float y = baseTop + Ui.dp(getContext(), i * 3);

                paint.setColor(Color.BLACK);
                paint.setStrokeWidth(Ui.dp(getContext(), 1));

                canvas.drawLine(
                        centerX - radius * 0.42f,
                        y,
                        centerX + radius * 0.42f,
                        y,
                        paint
                );
            }
        }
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
