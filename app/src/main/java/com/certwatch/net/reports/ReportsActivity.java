package com.certwatch.net.reports;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Centro de informes profesionales de CertWatch. */
public class ReportsActivity extends AppCompatActivity {

    private String pendingType;
    private String pendingFormat;
    private ActivityResultLauncher<String> pdfLauncher;
    private ActivityResultLauncher<String> txtLauncher;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        pdfLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/pdf"),
                uri -> saveReport(uri)
        );
        txtLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("text/plain"),
                uri -> saveReport(uri)
        );

        buildScreen();
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        MaterialToolbar toolbar = new MaterialToolbar(this);
        toolbar.setTitle("Informes profesionales");
        toolbar.setNavigationIcon(com.certwatch.net.R.drawable.ic_back);
        toolbar.setNavigationOnClickListener(v -> finish());
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(56)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView intro = new TextView(this);
        intro.setText("Genera documentos técnicos con resumen ejecutivo, datos de supervisión y fecha de emisión. Selecciona el tipo de informe y expórtalo en PDF o TXT.");
        intro.setTextSize(14);
        intro.setTextColor(0xFF657786);
        intro.setPadding(dp(2), dp(2), dp(2), dp(14));
        content.addView(intro);

        addReportCard(content, ReportData.CERTIFICATES,
                "Certificados SSL", "Vigencia, emisor, vencimiento, protocolo TLS y estado de cada sitio.");
        addReportCard(content, ReportData.DNSBL,
                "Listas negras DNSBL", "Historial de comprobaciones, reputación y resultados de listas negras.");
        addReportCard(content, ReportData.SERVICES,
                "Servicios supervisados", "Disponibilidad, tiempos activos y caídos, comprobaciones, fallos y recuperaciones.");

        TextView note = new TextView(this);
        note.setText("Los informes se generan con la información almacenada actualmente en el dispositivo. Los datos no disponibles se identifican expresamente y no se inventan.");
        note.setTextSize(12);
        note.setTextColor(0xFF7A8792);
        note.setPadding(dp(4), dp(8), dp(4), dp(8));
        content.addView(note);

        setContentView(root);
    }

    private void addReportCard(LinearLayout parent, String type, String title, String description) {
        MaterialCardView card = new MaterialCardView(this);
        card.setRadius(dp(14));
        card.setCardElevation(dp(2));
        card.setUseCompatPadding(true);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(16), dp(15), dp(16), dp(14));
        card.addView(inner);

        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextSize(18);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setTextColor(0xFF0B5FA5);
        inner.addView(heading);

        TextView desc = new TextView(this);
        desc.setText(description);
        desc.setTextSize(13);
        desc.setTextColor(0xFF657786);
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(-1, -2);
        descParams.topMargin = dp(5);
        inner.addView(desc, descParams);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        LinearLayout.LayoutParams buttonRow = new LinearLayout.LayoutParams(-1, -2);
        buttonRow.topMargin = dp(12);

        MaterialButton pdf = new MaterialButton(this);
        pdf.setText("Exportar PDF");
        pdf.setIconResource(android.R.drawable.ic_menu_save);
        pdf.setOnClickListener(v -> requestExport(type, "PDF"));
        buttons.addView(pdf);

        MaterialButton txt = new MaterialButton(this);
        txt.setText("TXT");
        txt.setIconResource(android.R.drawable.ic_menu_edit);
        LinearLayout.LayoutParams txtParams = new LinearLayout.LayoutParams(-2, -2);
        txtParams.leftMargin = dp(8);
        txt.setOnClickListener(v -> requestExport(type, "TXT"));
        buttons.addView(txt, txtParams);

        inner.addView(buttons, buttonRow);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(10);
        parent.addView(card, cardParams);
    }

    private void requestExport(String type, String format) {
        pendingType = type;
        pendingFormat = format;
        String filename = ReportData.fileBase(type) + "_" + System.currentTimeMillis()
                + ("PDF".equals(format) ? ".pdf" : ".txt");
        if ("PDF".equals(format)) pdfLauncher.launch(filename);
        else txtLauncher.launch(filename);
    }

    private void saveReport(Uri uri) {
        if (uri == null || pendingType == null || pendingFormat == null) return;
        String report = ReportData.build(this, pendingType);
        try (OutputStream output = getContentResolver().openOutputStream(uri, "w")) {
            if (output == null) throw new IllegalStateException("No se pudo abrir el archivo de destino.");
            if ("PDF".equals(pendingFormat)) {
                PdfReportGenerator.write(this, ReportData.title(pendingType), report, output);
            } else {
                output.write(report.getBytes(StandardCharsets.UTF_8));
                output.flush();
            }
            Toast.makeText(this, "Informe exportado correctamente", Toast.LENGTH_LONG).show();
            shareReport(uri, pendingFormat);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo exportar: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void shareReport(Uri uri, String format) {
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("PDF".equals(format) ? "application/pdf" : "text/plain");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Compartir informe"));
        } catch (Exception ignored) {
            // El archivo ya quedó guardado; compartir es opcional.
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
