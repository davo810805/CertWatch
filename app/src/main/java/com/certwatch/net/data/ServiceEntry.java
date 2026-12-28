
package com.certwatch.net.data;

import org.json.JSONObject;

/**
 * Configuración, último resultado y estadísticas de un servicio supervisado.
 *
 * Compatible con los datos anteriores de CertWatch.
 * Permite registrar disponibilidad, caídas y recuperaciones.
 * Admite TCP, UDP, HTTP, HTTPS e ICMP.
 */
public class ServiceEntry {

    public static final String TCP = "TCP";
    public static final String UDP = "UDP";
    public static final String HTTP = "HTTP";
    public static final String HTTPS = "HTTPS";
    public static final String ICMP = "ICMP";

    public static final int UNKNOWN = 0;
    public static final int UP = 1;
    public static final int DOWN = 2;
    public static final int INCONCLUSIVE = 3;

    public String id;
    public String name;
    public String host;
    public int port;
    public String protocol;

    // Último resultado
    public int status = UNKNOWN;
    public long responseMs = -1L;
    public long lastCheck = 0L;
    public int checks = 0;
    public int failures = 0;

    // Código de respuesta HTTP/HTTPS.
    // Cero significa que no existe código HTTP.
    public int httpCode = 0;

    // Estadísticas de disponibilidad
    public int availabilityStatus = UNKNOWN;
    public long stateSince = 0L;
    public long totalUptimeMs = 0L;
    public long totalDowntimeMs = 0L;
    public int outages = 0;
    public int recoveries = 0;

    // Indica si existe un periodo estadístico activo.
    private boolean periodActive = false;

    public ServiceEntry(
            String id,
            String name,
            String host,
            int port,
            String protocol
    ) {
        this.id = safe(id);
        this.name = safe(name);
        this.host = safe(host);
        this.port = port;
        this.protocol = normalizeProtocol(protocol);
    }

    /**
     * Normaliza el protocolo.
     * Los protocolos desconocidos conservan el comportamiento TCP anterior.
     */
    public static String normalizeProtocol(String protocol) {

        if (protocol == null) {
            return TCP;
        }

        String value = protocol.trim().toUpperCase(
                java.util.Locale.ROOT
        );

        switch (value) {
            case UDP:
                return UDP;

            case HTTP:
                return HTTP;

            case HTTPS:
                return HTTPS;

            case ICMP:
                return ICMP;

            case TCP:
            default:
                return TCP;
        }
    }

    public boolean isWebProtocol() {
        return HTTP.equals(protocol) || HTTPS.equals(protocol);
    }

    public boolean isSecureProtocol() {
        return HTTPS.equals(protocol);
    }

    /**
     * Indica si las estadísticas están contabilizando un periodo.
     */
    public synchronized boolean isMonitoringPeriodActive() {
        return periodActive;
    }

    /**
     * Registra una comprobación sin código HTTP.
     * Mantiene compatibilidad con las llamadas existentes.
     */
    public synchronized void recordCheck(
            int newStatus,
            long newResponseMs,
            long checkedAt
    ) {
        recordCheck(newStatus, newResponseMs, checkedAt, 0);
    }

    /**
     * Registra una comprobación incluyendo el código HTTP.
     *
     * INCONCLUSIVE y UNKNOWN no generan transiciones.
     *
     * Cuando no existe un periodo activo, la primera comprobación
     * concluyente establece una nueva referencia estadística.
     */
    public synchronized void recordCheck(
            int newStatus,
            long newResponseMs,
            long checkedAt,
            int newHttpCode
    ) {

        if (newStatus < UNKNOWN || newStatus > INCONCLUSIVE) {
            newStatus = UNKNOWN;
        }

        long now = checkedAt > 0L
                ? checkedAt : System.currentTimeMillis();

        status = newStatus;
        responseMs = Math.max(-1L, newResponseMs);
        lastCheck = now;
        checks++;

        httpCode = newHttpCode >= 100 && newHttpCode <= 599
                ? newHttpCode : 0;

        if (newStatus == DOWN) {
            failures++;
        }

        // Solo UP y DOWN intervienen en las estadísticas.
        if (newStatus != UP && newStatus != DOWN) {
            return;
        }

        /*
         * No hay un periodo activo.
         *
         * La comprobación actual inicia un nuevo periodo.
         * No se contabiliza el tiempo transcurrido durante
         * una pausa o una interrupción de la aplicación.
         */
        if (!periodActive) {

            if (availabilityStatus == UNKNOWN
                    && newStatus == DOWN) {
                outages++;
            }

            availabilityStatus = newStatus;
            stateSince = now;
            periodActive = true;

            return;
        }

        // Primera comprobación concluyente sin estado anterior.
        if (availabilityStatus != UP
                && availabilityStatus != DOWN) {

            availabilityStatus = newStatus;
            stateSince = now;

            if (newStatus == DOWN) {
                outages++;
            }

            return;
        }

        // El estado no ha cambiado.
        if (availabilityStatus == newStatus) {
            return;
        }

        // Calcula el tiempo del periodo anterior.
        long elapsed = 0L;

        if (stateSince > 0L && now >= stateSince) {
            elapsed = now - stateSince;
        }

        if (availabilityStatus == UP) {
            totalUptimeMs = safeAdd(totalUptimeMs, elapsed);
        } else if (availabilityStatus == DOWN) {
            totalDowntimeMs = safeAdd(totalDowntimeMs, elapsed);
        }

        // Registra la transición.
        if (newStatus == DOWN) {
            outages++;
        } else {
            recoveries++;
        }

        availabilityStatus = newStatus;
        stateSince = now;
    }

    /**
     * Registra una comprobación manual.
     *
     * Actualiza el último resultado y los contadores generales,
     * pero NO modifica las estadísticas de disponibilidad.
     *
     * No inicia ni modifica periodos de uptime/downtime.
     * Tampoco incrementa caídas ni recuperaciones estadísticas.
     */
    public synchronized void recordManualCheck(
            int newStatus,
            long newResponseMs,
            long checkedAt,
            int newHttpCode
    ) {

        if (newStatus < UNKNOWN || newStatus > INCONCLUSIVE) {
            newStatus = UNKNOWN;
        }

        long now = checkedAt > 0L
                ? checkedAt : System.currentTimeMillis();

        status = newStatus;
        responseMs = Math.max(-1L, newResponseMs);
        lastCheck = now;
        checks++;

        httpCode = newHttpCode >= 100 && newHttpCode <= 599
                ? newHttpCode : 0;

        if (newStatus == DOWN) {
            failures++;
        }
    }

    /**
     * Sobrecarga para comprobaciones manuales sin código HTTP.
     */
    public synchronized void recordManualCheck(
            int newStatus,
            long newResponseMs,
            long checkedAt
    ) {
        recordManualCheck(
                newStatus,
                newResponseMs,
                checkedAt,
                0
        );
    }

    /**
     * Cierra el periodo estadístico actual.
     *
     * Debe llamarse al pausar o detener el monitor.
     * Las estadísticas acumuladas se conservan.
     */
    public synchronized void closeMonitoringPeriod(long endedAt) {

        if (!periodActive) {
            return;
        }

        long now = endedAt > 0L
                ? endedAt : System.currentTimeMillis();

        long elapsed = 0L;

        if (stateSince > 0L && now >= stateSince) {
            elapsed = now - stateSince;
        }

        if (availabilityStatus == UP) {
            totalUptimeMs = safeAdd(totalUptimeMs, elapsed);

        } else if (availabilityStatus == DOWN) {
            totalDowntimeMs = safeAdd(totalDowntimeMs, elapsed);
        }

        periodActive = false;
        stateSince = 0L;
    }

    /**
     * Recupera las estadísticas después de una terminación inesperada.
     *
     * El periodo anterior se cierra en la última comprobación guardada,
     * evitando contabilizar el tiempo durante el que la aplicación
     * estuvo cerrada.
     */
    public synchronized void recoverMonitoringAfterRestart() {

        if (!periodActive) {
            return;
        }

        long recoveryTime = lastCheck > 0L
                ? lastCheck : stateSince;

        closeMonitoringPeriod(recoveryTime);
    }

    /**
     * Tiempo total de disponibilidad.
     * Incluye el periodo actual solamente si está activo.
     */
    public synchronized long getUptimeMs() {

        long total = totalUptimeMs;

        if (periodActive
                && availabilityStatus == UP
                && stateSince > 0L) {

            long now = System.currentTimeMillis();

            if (now >= stateSince) {
                total = safeAdd(total, now - stateSince);
            }
        }

        return total;
    }

    /**
     * Tiempo total de interrupción.
     * Incluye el periodo actual solamente si está activo.
     */
    public synchronized long getDowntimeMs() {

        long total = totalDowntimeMs;

        if (periodActive
                && availabilityStatus == DOWN
                && stateSince > 0L) {

            long now = System.currentTimeMillis();

            if (now >= stateSince) {
                total = safeAdd(total, now - stateSince);
            }
        }

        return total;
    }

    /**
     * Porcentaje de disponibilidad.
     * Devuelve -1 si todavía no existen periodos concluyentes.
     */
    public synchronized double getAvailabilityPercent() {

        double uptime = getUptimeMs();
        double downtime = getDowntimeMs();
        double total = uptime + downtime;

        if (total <= 0.0 || Double.isInfinite(total)) {
            return -1.0;
        }

        return (uptime * 100.0) / total;
    }

    /**
     * Suma protegida contra desbordamiento.
     */
    private static long safeAdd(long a, long b) {

        if (a < 0L) {
            a = 0L;
        }

        if (b < 0L) {
            b = 0L;
        }

        if (Long.MAX_VALUE - a < b) {
            return Long.MAX_VALUE;
        }

        return a + b;
    }

    public synchronized JSONObject toJson() {

        JSONObject o = new JSONObject();

        try {
            o.put("id", id);
            o.put("name", name);
            o.put("host", host);
            o.put("port", port);
            o.put("protocol", protocol);

            o.put("status", status);
            o.put("responseMs", responseMs);
            o.put("lastCheck", lastCheck);
            o.put("checks", checks);
            o.put("failures", failures);

            o.put("httpCode", httpCode);

            o.put("availabilityStatus", availabilityStatus);
            o.put("stateSince", stateSince);
            o.put("totalUptimeMs", totalUptimeMs);
            o.put("totalDowntimeMs", totalDowntimeMs);
            o.put("outages", outages);
            o.put("recoveries", recoveries);

            o.put("periodActive", periodActive);

        } catch (Exception ignored) {
        }

        return o;
    }

    public static ServiceEntry fromJson(JSONObject o) {

        if (o == null) {
            return null;
        }

        String protocol = o.optString("protocol", TCP);

        ServiceEntry e = new ServiceEntry(
                o.optString("id"),
                o.optString("name"),
                o.optString("host"),
                o.optInt("port"),
                protocol
        );

        int savedStatus = o.optInt("status", UNKNOWN);

        if (savedStatus >= UNKNOWN && savedStatus <= INCONCLUSIVE) {
            e.status = savedStatus;
        }

        e.responseMs = Math.max(
                -1L,
                o.optLong("responseMs", -1L)
        );

        e.lastCheck = Math.max(
                0L,
                o.optLong("lastCheck", 0L)
        );

        e.checks = Math.max(0, o.optInt("checks", 0));
        e.failures = Math.max(0, o.optInt("failures", 0));

        e.httpCode = o.optInt("httpCode", 0);

        if (e.httpCode < 100 || e.httpCode > 599) {
            e.httpCode = 0;
        }

        int savedAvailability = o.optInt(
                "availabilityStatus",
                UNKNOWN
        );

        if (savedAvailability == UP || savedAvailability == DOWN) {
            e.availabilityStatus = savedAvailability;
        }

        e.stateSince = Math.max(
                0L,
                o.optLong("stateSince", 0L)
        );

        e.totalUptimeMs = Math.max(
                0L,
                o.optLong("totalUptimeMs", 0L)
        );

        e.totalDowntimeMs = Math.max(
                0L,
                o.optLong("totalDowntimeMs", 0L)
        );

        e.outages = Math.max(0, o.optInt("outages", 0));
        e.recoveries = Math.max(0, o.optInt("recoveries", 0));

        // Los registros antiguos no tienen este campo.
        // Se consideran inactivos para no contabilizar
        // periodos cuya supervisión no podemos confirmar.
        e.periodActive = o.optBoolean("periodActive", false);

        if (!e.periodActive) {
            e.stateSince = 0L;
        }

        return e;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    public boolean isValid() {
        return !id.isEmpty()
                && !name.isEmpty()
                && !host.isEmpty()
                && ((ICMP.equals(protocol) && port == 0)
                || (port >= 1 && port <= 65535
                && (TCP.equals(protocol)
                || UDP.equals(protocol)
                || HTTP.equals(protocol)
                || HTTPS.equals(protocol))));
    }

    public synchronized void resetResult() {

        status = UNKNOWN;
        responseMs = -1L;
        lastCheck = 0L;
        checks = 0;
        failures = 0;

        httpCode = 0;

        availabilityStatus = UNKNOWN;
        stateSince = 0L;
        totalUptimeMs = 0L;
        totalDowntimeMs = 0L;
        outages = 0;
        recoveries = 0;

        periodActive = false;
    }
}
