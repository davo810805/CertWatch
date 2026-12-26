package com.certwatch.net.tools;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Historial local de comprobaciones DNSBL.
 *
 * Almacena los resultados en las preferencias privadas
 * de CertWatch, sin permisos de almacenamiento externo.
 *
 * Compatible con Java y Android API 24+.
 */
public final class DnsblHistoryStore {

    private static final String PREFS_NAME =
            "certwatch_dnsbl_history";

    private static final String KEY_HISTORY =
            "history_json";

    private static final int MAX_HISTORY = 100;

    private DnsblHistoryStore() {
    }

    /**
     * Registro de una comprobación.
     */
    public static final class HistoryEntry {

        public final long timestamp;
        public final String target;
        public final String resolver;
        public final int score;
        public final int listed;
        public final int notListed;
        public final int inconclusive;
        public final boolean partial;
        public final String report;

        private HistoryEntry(
                long timestamp,
                String target,
                String resolver,
                int score,
                int listed,
                int notListed,
                int inconclusive,
                boolean partial,
                String report
        ) {
            this.timestamp = timestamp;
            this.target = target;
            this.resolver = resolver;
            this.score = score;
            this.listed = listed;
            this.notListed = notListed;
            this.inconclusive = inconclusive;
            this.partial = partial;
            this.report = report;
        }

        public String getDateText() {

            SimpleDateFormat format = new SimpleDateFormat(
                    "dd/MM/yyyy HH:mm:ss",
                    Locale.getDefault()
            );

            return format.format(new Date(timestamp));
        }

        public String getScoreText() {

            if (score < 0) {
                return "No disponible";
            }

            return score + "/100"
                    + (partial ? " (parcial)" : "");
        }

        private JSONObject toJson() throws JSONException {

            JSONObject json = new JSONObject();

            json.put("timestamp", timestamp);
            json.put("target", target);
            json.put("resolver", resolver);
            json.put("score", score);
            json.put("listed", listed);
            json.put("notListed", notListed);
            json.put("inconclusive", inconclusive);
            json.put("partial", partial);
            json.put("report", report);

            return json;
        }

        private static HistoryEntry fromJson(
                JSONObject json
        ) throws JSONException {

            return new HistoryEntry(
                    json.getLong("timestamp"),
                    json.getString("target"),
                    json.optString("resolver", ""),
                    json.optInt("score", -1),
                    json.optInt("listed", 0),
                    json.optInt("notListed", 0),
                    json.optInt("inconclusive", 0),
                    json.optBoolean("partial", true),
                    json.optString("report", "")
            );
        }
    }

    private static SharedPreferences prefs(Context context) {

        return context.getApplicationContext()
                .getSharedPreferences(
                        PREFS_NAME,
                        Context.MODE_PRIVATE
                );
    }

    /**
     * Devuelve los registros del más reciente al más antiguo.
     */
    public static synchronized List<HistoryEntry> load(
            Context context
    ) {

        List<HistoryEntry> entries = new ArrayList<>();

        String raw = prefs(context).getString(
                KEY_HISTORY,
                "[]"
        );

        try {

            JSONArray array = new JSONArray(raw);

            for (int i = 0; i < array.length(); i++) {

                JSONObject json = array.optJSONObject(i);

                if (json == null) {
                    continue;
                }

                try {

                    entries.add(
                            HistoryEntry.fromJson(json)
                    );

                } catch (JSONException ignored) {
                    // Un registro inválido no impide leer los demás.
                }
            }

        } catch (JSONException ignored) {
            // No se modifica el contenido almacenado al leer.
        }

        return entries;
    }

    /**
     * Guarda una comprobación terminada.
     * Conserva como máximo los 100 registros más recientes.
     */
    public static synchronized HistoryEntry save(
            Context context,
            DnsblChecker.Result result
    ) throws JSONException {

        if (result == null) {
            throw new IllegalArgumentException(
                    "El resultado DNSBL es obligatorio."
            );
        }

        DnsblReputation.Score score =
                DnsblReputation.calculate(result);

        long now = System.currentTimeMillis();

        HistoryEntry entry = new HistoryEntry(
                now,
                result.target,
                result.resolver,
                score.value,
                result.listed,
                result.notListed,
                result.inconclusive,
                score.partial,
                result.toText()
                        + "\n\n"
                        + score.toText()
        );

        List<HistoryEntry> entries = load(context);

        entries.add(0, entry);

        while (entries.size() > MAX_HISTORY) {
            entries.remove(entries.size() - 1);
        }

        write(context, entries);

        return entry;
    }

    /**
     * Busca la última comprobación de un objetivo.
     * Devuelve null si no existe.
     */
    public static synchronized HistoryEntry findLatest(
            Context context,
            String target
    ) {

        if (target == null || target.trim().isEmpty()) {
            return null;
        }

        String cleanTarget = target.trim();

        for (HistoryEntry entry : load(context)) {

            if (cleanTarget.equalsIgnoreCase(entry.target)) {
                return entry;
            }
        }

        return null;
    }

    /**
     * Devuelve el historial de una IP o dominio.
     */
    public static synchronized List<HistoryEntry> findByTarget(
            Context context,
            String target
    ) {

        List<HistoryEntry> matches = new ArrayList<>();

        if (target == null || target.trim().isEmpty()) {
            return matches;
        }

        String cleanTarget = target.trim();

        for (HistoryEntry entry : load(context)) {

            if (cleanTarget.equalsIgnoreCase(entry.target)) {
                matches.add(entry);
            }
        }

        return matches;
    }

    /**
     * Elimina todos los registros del historial DNSBL.
     * No afecta a otras preferencias de CertWatch.
     */
    public static synchronized void clear(Context context) {

        prefs(context)
                .edit()
                .remove(KEY_HISTORY)
                .apply();
    }

    private static void write(
            Context context,
            List<HistoryEntry> entries
    ) throws JSONException {

        JSONArray array = new JSONArray();

        for (HistoryEntry entry : entries) {
            array.put(entry.toJson());
        }

        prefs(context)
                .edit()
                .putString(KEY_HISTORY, array.toString())
                .apply();
    }
}
