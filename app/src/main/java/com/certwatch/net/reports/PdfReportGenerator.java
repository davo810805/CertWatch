package com.certwatch.net.reports;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.graphics.drawable.Drawable;

import com.certwatch.net.R;

import java.io.IOException;
import java.io.OutputStream;

/** Generador PDF multipágina con encabezado corporativo CertWatch. */
public final class PdfReportGenerator {

    private static final int PAGE_WIDTH = 595;
    private static final int PAGE_HEIGHT = 842;
    private static final int BLUE = Color.rgb(11, 95, 165);
    private static final int DARK = Color.rgb(28, 43, 58);
    private static final int MUTED = Color.rgb(98, 115, 130);

    private PdfReportGenerator() { }

    public static void write(Context context, String title, String body, OutputStream output)
            throws IOException {
        PdfDocument document = new PdfDocument();
        PageWriter writer = new PageWriter(context, document, title);
        try {
            String[] lines = (body == null ? "" : body).replace("\r", "").split("\n", -1);
            for (String line : lines) writer.addLine(line);
            writer.finish();
            document.writeTo(output);
            output.flush();
        } finally {
            document.close();
        }
    }

    private static final class PageWriter {
        private final Context context;
        private final PdfDocument document;
        private final String title;
        private PdfDocument.Page page;
        private Canvas canvas;
        private Paint paint;
        private int pageNumber;
        private float y;
        private final float left = 48f;
        private final float right = PAGE_WIDTH - 48f;
        private final float bottom = PAGE_HEIGHT - 58f;

        PageWriter(Context context, PdfDocument document, String title) {
            this.context = context;
            this.document = document;
            this.title = title;
            this.paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            startPage();
        }

        private void startPage() {
            pageNumber++;
            PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                    PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create();
            page = document.startPage(info);
            canvas = page.getCanvas();
            canvas.drawColor(Color.WHITE);

            Paint header = new Paint(Paint.ANTI_ALIAS_FLAG);
            header.setColor(BLUE);
            canvas.drawRect(0, 0, PAGE_WIDTH, 112, header);

            Drawable logo = context.getDrawable(R.drawable.ic_certwatch_logo);
            if (logo != null) {
                logo.setBounds(42, 24, 94, 76);
                logo.draw(canvas);
            }

            Paint brand = new Paint(Paint.ANTI_ALIAS_FLAG);
            brand.setColor(Color.WHITE);
            brand.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            brand.setTextSize(22f);
            canvas.drawText("CERTWATCH", 108, 49, brand);
            brand.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            brand.setTextSize(11f);
            canvas.drawText("INFORME TÉCNICO PROFESIONAL", 109, 69, brand);
            brand.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            brand.setTextSize(13f);
            canvas.drawText(title, 42, 96, brand);

            y = 145f;
        }

        void addLine(String raw) {
            String line = raw == null ? "" : raw;
            if (line.trim().isEmpty()) {
                y += 9f;
                ensureSpace(18f);
                return;
            }

            boolean section = line.equals(line.toUpperCase(java.util.Locale.ROOT))
                    && line.length() > 3 && line.length() < 64
                    && !line.startsWith("=") && !line.startsWith("-")
                    && !line.matches(".*[a-záéíóúñ].*");

            float size = section ? 11.5f : 9.2f;
            paint.setTextSize(size);
            paint.setTypeface(Typeface.create("sans-serif", section ? Typeface.BOLD : Typeface.NORMAL));
            paint.setColor(section ? BLUE : DARK);

            String content = line;
            float maxWidth = right - left;
            while (!content.isEmpty()) {
                int count = paint.breakText(content, true, maxWidth, null);
                if (count <= 0) count = Math.min(1, content.length());
                String part = content.substring(0, count);
                ensureSpace(section ? 24f : 16f);
                if (section) {
                    Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
                    bg.setColor(Color.rgb(235, 243, 250));
                    canvas.drawRoundRect(left - 5, y - 12, right + 3, y + 5, 4, 4, bg);
                }
                canvas.drawText(part, left, y, paint);
                y += section ? 22f : 15f;
                content = content.substring(count);
                while (content.startsWith(" ")) content = content.substring(1);
            }
        }

        private void ensureSpace(float needed) {
            if (y + needed > bottom) {
                finishPage();
                startPage();
            }
        }

        private void finishPage() {
            Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
            line.setColor(Color.rgb(220, 228, 235));
            canvas.drawLine(left, PAGE_HEIGHT - 43, right, PAGE_HEIGHT - 43, line);
            Paint footer = new Paint(Paint.ANTI_ALIAS_FLAG);
            footer.setColor(MUTED);
            footer.setTextSize(8f);
            footer.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            canvas.drawText("CertWatch · Documento generado localmente", left, PAGE_HEIGHT - 27, footer);
            String pageText = "Página " + pageNumber;
            footer.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(pageText, right, PAGE_HEIGHT - 27, footer);
            document.finishPage(page);
        }

        void finish() {
            if (page != null) finishPage();
        }
    }
}
