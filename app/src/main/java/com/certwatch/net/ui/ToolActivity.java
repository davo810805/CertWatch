
package com.certwatch.net.ui;

import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;

/**
 * Pantalla genérica de herramientas de CertWatch.
 *
 * Incluye integración especial de Correo / Relay:
 * - Pestaña de diagnóstico de correo.
 * - Pestaña independiente de listas negras.
 *
 * Mantiene el funcionamiento de las demás herramientas.
 */
public class ToolActivity extends AppCompatActivity {

    public static final String EXTRA_TOOL = "tool";

    private static final String EMPTY_RESULT =
            "Los resultados aparecerán aquí.";

    private NetTool tool;

    private final Map<String, View> inputs = new HashMap<>();

    private TextView tvOut;
    private ScrollView scroll;
    private View progress;
    private MaterialButton btnRun;

    private boolean running;
    private volatile boolean cancelled;
    private volatile boolean uiDestroyed;

    private volatile Thread workerThread;

    private final StringBuilder pending = new StringBuilder();
    private boolean flushScheduled;

    private String exportText;

    private boolean emailTool;
    private boolean blacklistRunning;

    private LinearLayout mailTabs;
    private View panelMail;
    private View panelBlacklist;

    private MaterialButton tabMail;
    private MaterialButton tabBlacklist;

    private LinearLayout blacklistForm;
    private LinearLayout blacklistResults;

    private TextView tvBlacklistSummary;
    private View blacklistProgress;
    private MaterialButton btnBlacklistRun;

    private EditText blacklistTarget;
    private EditText blacklistResolver;
    private EditText blacklistTimeout;

    private String blacklistResultText = "";

    private final Runnable flushRunnable = this::flush;

    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onPermissionResult
            );

    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("text/plain"),
                    this::saveExport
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

        toolbar.setTitle(tool.title());
        toolbar.setNavigationIcon(R.drawable.ic_back);
        toolbar.setNavigationOnClickListener(v -> finish());

        emailTool = "emailrelay".equalsIgnoreCase(tool.id());

        initializeMailTabs();

        TextView description = findViewById(R.id.tvDesc);

        if (description != null) {
            description.setText(tool.help());
        }

        tvOut = findViewById(R.id.tvOut);
        scroll = findViewById(R.id.scroll);
        progress = findViewById(R.id.progress);
        btnRun = findViewById(R.id.btnRun);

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

        btnRun.setOnClickListener(v -> {
            if (running) {
                stopRun();
            } else {
                requestAndRun();
            }
        });

        findViewById(R.id.btnCopy).setOnClickListener(v ->
                copyResult(getCurrentResult())
        );

        findViewById(R.id.btnExport).setOnClickListener(v ->
                exportResult(getCurrentResult())
        );

        findViewById(R.id.btnClear).setOnClickListener(v ->
                clearMailResult()
        );

        if (tvOut != null) {
            tvOut.setTextIsSelectable(false);
            tvOut.setOnClickListener(v -> showFullResult());
        }

        if (scroll != null) {
            scroll.setOnClickListener(v -> showFullResult());
        }

        if (emailTool) {
            initializeBlacklistPanel();
        }
    }

    // ---------------------------------------------------------
    // PESTAÑAS CORREO / LISTAS NEGRAS
    // ---------------------------------------------------------

    private void initializeMailTabs() {

        mailTabs = findViewById(R.id.mailTabs);
        panelMail = findViewById(R.id.panelMail);
        panelBlacklist = findViewById(R.id.panelBlacklist);

        tabMail = findViewById(R.id.tabMail);
        tabBlacklist = findViewById(R.id.tabBlacklist);

        if (!emailTool) {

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

        if (!emailTool) {
            return;
        }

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

        updateTabStyle(tabMail, !blacklist);
        updateTabStyle(tabBlacklist, blacklist);
    }

    private void updateTabStyle(
            MaterialButton button,
            boolean selected
    ) {

        if (button == null) {
            return;
        }

        button.setEnabled(!selected);
        button.setAlpha(selected ? 1f : 0.72f);

        if (selected) {
            button.setStrokeWidth(0);
        } else {
            button.setStrokeWidth(Ui.dp(this, 1));
        }
    }

    // ---------------------------------------------------------
    // FORMULARIO DE LISTAS NEGRAS
    // ---------------------------------------------------------

    private void initializeBlacklistPanel() {

        blacklistForm = findViewById(R.id.blacklistForm);
        blacklistProgress = findViewById(R.id.blacklistProgress);
        tvBlacklistSummary = findViewById(R.id.tvBlacklistSummary);
        blacklistResults = findViewById(R.id.blacklistResults);
        btnBlacklistRun = findViewById(R.id.btnBlacklistRun);

        if (blacklistForm == null
                || blacklistProgress == null
                || tvBlacklistSummary == null
                || blacklistResults == null
                || btnBlacklistRun == null) {
            return;
        }

        blacklistTarget = addBlacklistField(
                "IP o dominio",
                "Ejemplo: 8.8.8.8 o ejemplo.com",
                InputType.TYPE_CLASS_TEXT
        );

        blacklistResolver = addBlacklistField(
                "Servidor DNS",
                "8.8.8.8",
                InputType.TYPE_CLASS_TEXT
        );

        blacklistResolver.setText("8.8.8.8");

        blacklistTimeout = addBlacklistField(
                "Tiempo de espera (ms)",
                "5000",
                InputType.TYPE_CLASS_NUMBER
        );

        blacklistTimeout.setText("5000");

        btnBlacklistRun.setOnClickListener(v ->
                runBlacklistCheck()
        );

        addBlacklistActions();

        tvBlacklistSummary.setText(
                "Introduce una dirección IP o un dominio para comenzar."
        );

        blacklistProgress.setVisibility(View.GONE);
    }

    private EditText addBlacklistField(
            String label,
            String hint,
            int inputType
    ) {

        TextInputLayout layout = new TextInputLayout(
                this,
                null,
                com.google.android.material.R.attr.textInputOutlinedStyle
        );

        layout.setHint(label);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        params.topMargin = Ui.dp(this, 8);

        layout.setLayoutParams(params);

        TextInputEditText edit = new TextInputEditText(
                layout.getContext()
        );

        edit.setInputType(inputType);
        edit.setSingleLine(true);
        edit.setHint(hint);

        layout.addView(edit);
        blacklistForm.addView(layout);

        return edit;
    }

    private void addBlacklistActions() {

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        params.topMargin = Ui.dp(this, 10);

        actions.setLayoutParams(params);

        MaterialButton copy = new MaterialButton(this);
        copy.setText("Copiar");
        copy.setIconResource(R.drawable.ic_copy);

        MaterialButton export = new MaterialButton(this);
        export.setText("Exportar");
        export.setIconResource(R.drawable.ic_export);

        MaterialButton clear = new MaterialButton(this);
        clear.setText("Limpiar");
        clear.setIconResource(R.drawable.ic_clear);

        actions.addView(
                copy,
                new LinearLayout.LayoutParams(
                        0,
                        Ui.dp(this, 48),
                        1
                )
        );

        actions.addView(
                export,
                new LinearLayout.LayoutParams(
                        0,
                        Ui.dp(this, 48),
                        1
                )
        );

        actions.addView(
                clear,
                new LinearLayout.LayoutParams(
                        0,
                        Ui.dp(this, 48),
                        1
                )
        );

        blacklistForm.addView(actions);

        copy.setOnClickListener(v ->
                copyResult(blacklistResultText)
        );

        export.setOnClickListener(v ->
                exportResult(blacklistResultText)
        );

        clear.setOnClickListener(v -> clearBlacklistResult());
    }

    private void runBlacklistCheck() {

        if (blacklistRunning || isFinishing() || isDestroyed()) {
            return;
        }

        String target = getText(blacklistTarget);
        String resolver = getText(blacklistResolver);
        String timeoutText = getText(blacklistTimeout);

        if (target.isEmpty()) {
            blacklistTarget.setError("Introduce una IP o dominio");
            return;
        }

        if (resolver.isEmpty()) {
            resolver = "8.8.8.8";
        }

        int timeout = 5000;

        try {

            if (!timeoutText.isEmpty()) {
                timeout = Integer.parseInt(timeoutText);
            }

            if (timeout < 1000 || timeout > 30000) {
                blacklistTimeout.setError(
                        "Usa un valor entre 1000 y 30000 ms"
                );
                return;
            }

        } catch (NumberFormatException e) {

            blacklistTimeout.setError("Tiempo de espera no válido");
            return;
        }

        final String finalTarget = target;
        final String finalResolver = resolver;
        final int finalTimeout = timeout;

        blacklistRunning = true;

        btnBlacklistRun.setEnabled(false);
        btnBlacklistRun.setText("Comprobando...");

        blacklistProgress.setVisibility(View.VISIBLE);

        tvBlacklistSummary.setText(
                "Consultando las listas negras..."
        );

        blacklistResults.removeAllViews();
        blacklistResultText = "";

        try {

            Bg.IO.execute(() -> {

                DnsblChecker.Result result = null;
                Exception error = null;

                try {

                    result = DnsblChecker.check(
                            finalTarget,
                            finalResolver,
                            finalTimeout
                    );

                } catch (Exception e) {
                    error = e;
                }

                final DnsblChecker.Result finalResult = result;
                final Exception finalError = error;

                Bg.MAIN.post(() -> {

                    if (uiDestroyed ||
                            isFinishing() ||
                            isDestroyed()) {
                        return;
                    }

                    blacklistRunning = false;

                    btnBlacklistRun.setEnabled(true);
                    btnBlacklistRun.setText("Comprobar listas negras");

                    blacklistProgress.setVisibility(View.GONE);

                    if (finalError != null) {

                        String message = finalError.getMessage();

                        if (message == null || message.trim().isEmpty()) {
                            message = finalError.getClass().getSimpleName();
                        }

                        blacklistResultText =
                                "COMPROBACIÓN DE LISTAS NEGRAS\n\n"
                                        + "Objetivo: " + finalTarget + "\n"
                                        + "Error: " + message + "\n\n"
                                        + "No se pudo completar la comprobación. "
                                        + "No debe interpretarse como un resultado limpio.";

                        tvBlacklistSummary.setText(
                                "No concluyente: no se pudo completar la consulta."
                        );

                        addBlacklistMessage(
                                message,
                                StatusColor.YELLOW
                        );

                        return;
                    }

                    if (finalResult == null) {
                        return;
                    }

                    blacklistResultText = finalResult.toText();

                    showBlacklistResult(finalResult);
                });
            });

        } catch (RejectedExecutionException e) {

            blacklistRunning = false;

            btnBlacklistRun.setEnabled(true);
            btnBlacklistRun.setText("Comprobar listas negras");

            blacklistProgress.setVisibility(View.GONE);

            Ui.toast(
                    this,
                    "No se pudo iniciar la comprobación."
            );
        }
    }

    private String getText(EditText edit) {

        if (edit == null || edit.getText() == null) {
            return "";
        }

        return edit.getText().toString().trim();
    }

    // ---------------------------------------------------------
    // PRESENTACIÓN DE RESULTADOS
    // ---------------------------------------------------------

    private void showBlacklistResult(DnsblChecker.Result result) {

        blacklistResults.removeAllViews();

        String summary =
                "IP comprobadas: " + result.addresses.size()
                        + "   |   En lista negra: " + result.listed
                        + "   |   Sin listado: " + result.notListed
                        + "   |   No concluyentes: " + result.inconclusive;

        tvBlacklistSummary.setText(summary);

        for (DnsblChecker.Entry entry : result.entries) {

            StatusColor color;

            if (entry.status == DnsblChecker.Status.LISTED) {
                color = StatusColor.RED;
            } else if (entry.status == DnsblChecker.Status.NOT_LISTED) {
                color = StatusColor.GREEN;
            } else {
                color = StatusColor.YELLOW;
            }

            addBlacklistEntry(entry, color);
        }

        if (result.entries.isEmpty()) {

            addBlacklistMessage(
                    "No se obtuvieron resultados.",
                    StatusColor.YELLOW
            );
        }
    }

    private enum StatusColor {
        RED,
        GREEN,
        YELLOW
    }

    private void addBlacklistEntry(
            DnsblChecker.Entry entry,
            StatusColor status
    ) {

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);

        card.setPadding(
                Ui.dp(this, 12),
                Ui.dp(this, 10),
                Ui.dp(this, 12),
                Ui.dp(this, 10)
        );

        GradientDrawable background = new GradientDrawable();
        background.setColor(0x00000000);
        background.setCornerRadius(Ui.dp(this, 10));
        background.setStroke(
                Ui.dp(this, 1),
                0x33000000
        );

        card.setBackground(background);

        LinearLayout.LayoutParams cardParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        cardParams.bottomMargin = Ui.dp(this, 8);

        card.setLayoutParams(cardParams);

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(android.view.Gravity.CENTER_VERTICAL);

        BulbView bulb = new BulbView(this, status);

        heading.addView(
                bulb,
                new LinearLayout.LayoutParams(
                        Ui.dp(this, 30),
                        Ui.dp(this, 36)
                )
        );

        TextView provider = new TextView(this);
        provider.setText(entry.provider);
        provider.setTextSize(15);
        provider.setTypeface(null, android.graphics.Typeface.BOLD);

        LinearLayout.LayoutParams providerParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        providerParams.leftMargin = Ui.dp(this, 8);

        heading.addView(provider, providerParams);

        TextView state = new TextView(this);

        if (status == StatusColor.RED) {
            state.setText("En lista negra");
        } else if (status == StatusColor.GREEN) {
            state.setText("No en lista negra");
        } else {
            state.setText("No concluyente");
        }

        int color = getStatusColor(status);

        state.setTextColor(color);
        state.setTextSize(11);
        state.setPadding(
                Ui.dp(this, 9),
                Ui.dp(this, 5),
                Ui.dp(this, 9),
                Ui.dp(this, 5)
        );

        GradientDrawable badge = new GradientDrawable();
        badge.setColor(0x00000000);
        badge.setCornerRadius(Ui.dp(this, 16));
        badge.setStroke(Ui.dp(this, 1), color);

        state.setBackground(badge);

        heading.addView(state);

        card.addView(heading);

        addDetail(card, "IP comprobada: " + entry.ip);
        addDetail(card, "Lista: " + entry.zone);

        if (entry.response != null && !entry.response.isEmpty()) {
            addDetail(card, "Respuesta: " + entry.response);
        }

        if (entry.detail != null && !entry.detail.isEmpty()) {
            addDetail(card, entry.detail);
        }

        blacklistResults.addView(card);
    }

    private void addBlacklistMessage(
            String message,
            StatusColor status
    ) {

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);

        card.setPadding(
                Ui.dp(this, 12),
                Ui.dp(this, 12),
                Ui.dp(this, 12),
                Ui.dp(this, 12)
        );

        BulbView bulb = new BulbView(this, status);

        card.addView(
                bulb,
                new LinearLayout.LayoutParams(
                        Ui.dp(this, 30),
                        Ui.dp(this, 36)
                )
        );

        TextView text = new TextView(this);
        text.setText(message);
        text.setTextSize(13);

        LinearLayout.LayoutParams textParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        textParams.leftMargin = Ui.dp(this, 8);

        card.addView(text, textParams);

        blacklistResults.addView(card);
    }

    private void addDetail(
            LinearLayout parent,
            String value
    ) {

        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(12);
        text.setPadding(
                Ui.dp(this, 38),
                Ui.dp(this, 3),
                0,
                Ui.dp(this, 2)
        );

        parent.addView(text);
    }

    private int getStatusColor(StatusColor status) {

        if (status == StatusColor.RED) {
            return 0xFFD32F2F;
        }

        if (status == StatusColor.GREEN) {
            return 0xFF2E9D50;
        }

        return 0xFFE5A000;
    }

    /**
     * Dibuja una bombilla real mediante Canvas.
     * La silueta se mantiene igual para los tres estados.
     */
    private class BulbView extends View {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final StatusColor status;

        BulbView(
                android.content.Context context,
                StatusColor status
        ) {
            super(context);
            this.status = status;
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            float cx = getWidth() / 2f;
            float top = Ui.dp(getContext(), 2);

            float bulbWidth = Ui.dp(getContext(), 19);
            float bulbHeight = Ui.dp(getContext(), 21);

            int color = getStatusColor(status);

            Path shape = new Path();

            RectF oval = new RectF(
                    cx - bulbWidth / 2f,
                    top,
                    cx + bulbWidth / 2f,
                    top + bulbHeight
            );

            shape.addOval(oval, Path.Direction.CW);

            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            paint.setShadowLayer(
                    Ui.dp(getContext(), 3),
                    0,
                    Ui.dp(getContext(), 1),
                    color
            );

            canvas.drawPath(shape, paint);
            paint.clearShadowLayer();

            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 2.5f));
            paint.setStrokeCap(Paint.Cap.ROUND);

            float baseTop = top + bulbHeight - Ui.dp(getContext(), 1);

            canvas.drawLine(
                    cx - Ui.dp(getContext(), 5),
                    baseTop,
                    cx - Ui.dp(getContext(), 3),
                    baseTop + Ui.dp(getContext(), 5),
                    paint
            );

            canvas.drawLine(
                    cx + Ui.dp(getContext(), 5),
                    baseTop,
                    cx + Ui.dp(getContext(), 3),
                    baseTop + Ui.dp(getContext(), 5),
                    paint
            );

            paint.setStrokeWidth(Ui.dp(getContext(), 2));

            canvas.drawLine(
                    cx - Ui.dp(getContext(), 3),
                    baseTop + Ui.dp(getContext(), 5),
                    cx + Ui.dp(getContext(), 3),
                    baseTop + Ui.dp(getContext(), 5),
                    paint
            );

            canvas.drawLine(
                    cx - Ui.dp(getContext(), 3),
                    baseTop + Ui.dp(getContext(), 8),
                    cx + Ui.dp(getContext(), 3),
                    baseTop + Ui.dp(getContext(), 8),
                    paint
            );

            paint.setStyle(Paint.Style.FILL);
        }
    }

    private void clearBlacklistResult() {

        if (blacklistRunning) {
            Ui.toast(this, "Espera a que termine la comprobación");
            return;
        }

        blacklistResults.removeAllViews();

        blacklistResultText = "";

        tvBlacklistSummary.setText(
                "Introduce una dirección IP o un dominio para comenzar."
        );
    }

    private void clearMailResult() {

        tvOut.setText("");

        synchronized (pending) {
            pending.setLength(0);
            flushScheduled = false;
        }

        Bg.MAIN.removeCallbacks(flushRunnable);
    }

    // ---------------------------------------------------------
    // FORMULARIO GENERAL
    // ---------------------------------------------------------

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

    // ---------------------------------------------------------
    // PERMISOS Y EJECUCIÓN GENERAL
    // ---------------------------------------------------------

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

    // ---------------------------------------------------------
    // SALIDA PROGRESIVA
    // ---------------------------------------------------------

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

        if (chunk.isEmpty()) {
            return;
        }

        tvOut.append(chunk);

        scroll.post(() -> {

            if (!uiDestroyed &&
                    !isFinishing() &&
                    !isDestroyed()) {

                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private String getCurrentResult() {

        String visible = tvOut.getText().toString();

        synchronized (pending) {

            if (pending.length() > 0) {
                visible += pending.toString();
            }
        }

        if (visible.equals(EMPTY_RESULT)) {
            return "";
        }

        return visible;
    }

    // ---------------------------------------------------------
    // COPIAR Y MOSTRAR RESULTADOS
    // ---------------------------------------------------------

    private void copyResult(String text) {

        if (text == null || text.isEmpty()) {
            Ui.toast(this, "No hay resultados para copiar");
            return;
        }

        Ui.copy(this, tool.title(), text);
    }

    private void showFullResult() {

        String result = getCurrentResult();

        if (result.isEmpty()) {
            Ui.toast(this, "Todavía no hay resultados");
            return;
        }

        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.setFillViewport(true);

        TextView fullText = new TextView(this);

        fullText.setText(result);
        fullText.setTextSize(13);
        fullText.setTextColor(
                getColor(com.google.android.material.R.color.material_on_surface_emphasis_medium)
        );
        fullText.setTypeface(android.graphics.Typeface.MONOSPACE);
        fullText.setTextIsSelectable(true);
        fullText.setPadding(
                Ui.dp(this, 16),
                Ui.dp(this, 12),
                Ui.dp(this, 16),
                Ui.dp(this, 12)
        );

        dialogScroll.addView(
                fullText,
                new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        int screenHeight =
                getResources().getDisplayMetrics().heightPixels;

        int dialogHeight = Math.min(
                Ui.dp(this, 520),
                (int) (screenHeight * 0.65f)
        );

        dialogScroll.setLayoutParams(
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dialogHeight
                )
        );

        new MaterialAlertDialogBuilder(this)
                .setTitle("Resultado completo")
                .setView(dialogScroll)
                .setNeutralButton("Copiar", (dialog, which) ->
                        copyResult(result)
                )
                .setNegativeButton("Exportar", (dialog, which) ->
                        exportResult(result)
                )
                .setPositiveButton("Cerrar", null)
                .show();
    }

    // ---------------------------------------------------------
    // EXPORTACIÓN
    // ---------------------------------------------------------

    private void exportResult(String text) {

        if (text == null || text.isEmpty()) {
            Ui.toast(this, "No hay resultados para exportar");
            return;
        }

        exportText = text;

        String safeId = tool.id().replaceAll(
                "[^A-Za-z0-9_-]",
                "_"
        );

        String date = new SimpleDateFormat(
                "yyyyMMdd_HHmmss",
                Locale.ROOT
        ).format(new Date());

        String fileName =
                "CertWatch_" + safeId + "_" + date + ".txt";

        exportLauncher.launch(fileName);
    }

    private void saveExport(Uri uri) {

        if (uri == null) {
            exportText = null;
            return;
        }

        String content = exportText;
        exportText = null;

        if (content == null || content.isEmpty()) {
            Ui.toast(this, "No hay contenido para guardar");
            return;
        }

        try (OutputStream outputStream =
                     getContentResolver().openOutputStream(uri)) {

            if (outputStream == null) {
                throw new IOException(
                        "No se pudo abrir el archivo de destino"
                );
            }

            try (OutputStreamWriter writer =
                         new OutputStreamWriter(
                                 outputStream,
                                 StandardCharsets.UTF_8
                         )) {

                writer.write(content);
                writer.flush();
            }

            Ui.toast(this, "Resultado exportado correctamente");

        } catch (IOException e) {

            Ui.toast(
                    this,
                    "No se pudo guardar el archivo: " + e.getMessage()
            );
        }
    }

    // ---------------------------------------------------------
    // DESTRUCCIÓN
    // ---------------------------------------------------------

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
