package com.certwatch.net.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.certwatch.net.R;
import com.certwatch.net.data.SiteEntry;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** Funciones de apoyo para la interfaz. */
public final class Ui {
    private Ui() {}

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static int statusColor(Context c, String st) {
        int res;
        switch (st) {
            case SiteEntry.OK: res = R.color.st_ok; break;
            case SiteEntry.WARNING: res = R.color.st_warn; break;
            case SiteEntry.CRITICAL: res = R.color.st_crit; break;
            case SiteEntry.EXPIRED:
            case SiteEntry.INVALID:
            case SiteEntry.ERROR: res = R.color.st_bad; break;
            default: res = R.color.st_unknown; break;
        }
        return ContextCompat.getColor(c, res);
    }

    public static String statusLabel(String st) {
        switch (st) {
            case SiteEntry.OK: return "Válido";
            case SiteEntry.WARNING: return "Por vencer";
            case SiteEntry.CRITICAL: return "Crítico";
            case SiteEntry.EXPIRED: return "Vencido";
            case SiteEntry.INVALID: return "Inválido";
            case SiteEntry.ERROR: return "Error";
            default: return "Sin verificar";
        }
    }

    public static String daysText(SiteEntry s) {
        if (!s.hasCert) return "—";
        if (s.daysLeft < 0) return "vencido (" + s.daysLeft + ")";
        return String.valueOf(s.daysLeft);
    }

    public static void toast(Context c, String m) {
        Toast.makeText(c, m, Toast.LENGTH_SHORT).show();
    }

    public static void copy(Context c, String label, String text) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            toast(c, "Copiado al portapapeles");
        }
    }

    /** Diálogo con texto largo, seleccionable, en fuente monoespaciada y botón Copiar. */
    public static void showText(final Context c, String title, final String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(12);
        tv.setTextIsSelectable(true);
        int p = dp(c, 16);
        tv.setPadding(p, p, p, p);
        ScrollView sv = new ScrollView(c);
        sv.addView(tv);
        new MaterialAlertDialogBuilder(c)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Copiar", (d, w) -> copy(c, title, text))
                .show();
    }
}
