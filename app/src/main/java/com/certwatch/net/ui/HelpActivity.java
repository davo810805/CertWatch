package com.certwatch.net.ui;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.certwatch.net.R;
import com.certwatch.net.tools.NetTool;
import com.certwatch.net.tools.ToolRegistry;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;

/**
 * Centro de ayuda de CertWatch.
 *
 * Presenta información organizada por apartados,
 * con índice interactivo y adaptación DayNight.
 */
public class HelpActivity extends AppCompatActivity {

    private LinearLayout content;
    private ScrollView scrollView;

    private final List<View> sectionViews = new ArrayList<>();

    private int textPrimary;
    private int textSecondary;
    private int surfaceColor;
    private int backgroundColor;
    private int brandColor;

    private static final int PAD = 18;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        loadColors();
        buildScreen();
    }

    /**
     * Obtiene los colores del tema activo.
     */
    private void loadColors() {

        textPrimary = resolveColor(android.R.attr.textColorPrimary);
        textSecondary = resolveColor(android.R.attr.textColorSecondary);
        backgroundColor = resolveColor(android.R.attr.colorBackground);
        surfaceColor = resolveColor(
                com.google.android.material.R.attr.colorSurface
        );

        brandColor = ContextCompat.getColor(
                this,
                R.color.brand
        );
    }

    private int resolveColor(int attribute) {

        TypedValue value = new TypedValue();

        if (getTheme().resolveAttribute(attribute, value, true)) {

            if (value.resourceId != 0) {
                return ContextCompat.getColor(this, value.resourceId);
            }

            return value.data;
        }

        return 0xFF757575;
    }

    /**
     * Construye la pantalla completa.
     */
    private void buildScreen() {

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(backgroundColor);

        MaterialToolbar toolbar = new MaterialToolbar(this);

        toolbar.setTitle("Ayuda de CertWatch");
        toolbar.setTitleTextColor(0xFFFFFFFF);
        toolbar.setBackgroundColor(brandColor);

        // Flecha de regreso propia de CertWatch.
        toolbar.setNavigationIcon(R.drawable.ic_back);
        toolbar.setNavigationIconTint(0xFFFFFFFF);
        toolbar.setNavigationContentDescription("Regresar");
        toolbar.setElevation(dp(3));

        // Utiliza el sistema de retroceso de Android.
        toolbar.setNavigationOnClickListener(
                v -> getOnBackPressedDispatcher().onBackPressed()
        );

        root.addView(
                toolbar,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(56)
                )
        );

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setClipToPadding(false);
        scrollView.setVerticalScrollBarEnabled(true);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(
                dp(PAD),
                dp(16),
                dp(PAD),
                dp(28)
        );

        scrollView.addView(
                content,
                new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT
                )
        );

        root.addView(
                scrollView,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1
                )
        );

        setContentView(root);

        buildWelcome();
        buildIndex();
        buildSections();
    }

    /**
     * Presentación inicial.
     */
    private void buildWelcome() {

        MaterialCardView card = createCard();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(
                dp(20),
                dp(20),
                dp(20),
                dp(20)
        );

        TextView title = createText(
                "CENTRO DE AYUDA",
                12,
                brandColor,
                true
        );

        TextView heading = createText(
                "Bienvenido a CertWatch",
                23,
                textPrimary,
                true
        );

        heading.setPadding(0, dp(9), 0, dp(8));

        TextView description = createText(
                "Consulta esta guía para conocer las funciones " +
                "de supervisión de certificados digitales, " +
                "diagnóstico de redes y control de servicios.",
                14,
                textSecondary,
                false
        );

        description.setLineSpacing(dp(4), 1f);

        box.addView(title);
        box.addView(heading);
        box.addView(description);

        card.addView(box);

        content.addView(
                card,
                matchWrap()
        );
    }

    /**
     * Índice interactivo de contenidos.
     */
    private void buildIndex() {

        addMainHeading("Índice de contenidos");

        String[] titles = {
                "Bienvenida",
                "Monitoreo SSL",
                "Certificados",
                "Verificar SSL/TLS",
                "Eventos",
                "Herramientas de red",
                "Supervisión de servicios",
                "Notificaciones",
                "Preguntas frecuentes"
        };

        String[] descriptions = {
                "Conoce CertWatch.",
                "Configuración y supervisión automática.",
                "Información de los certificados.",
                "Comprobaciones manuales.",
                "Historial de incidencias.",
                "Diagnóstico y administración de redes.",
                "Supervisión TCP, UDP, HTTP, HTTPS e ICMP.",
                "Alertas y avisos de la aplicación.",
                "Respuestas a dudas habituales."
        };

        MaterialCardView card = createCard();

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(
                dp(12),
                dp(8),
                dp(12),
                dp(8)
        );

        for (int i = 0; i < titles.length; i++) {

            final int index = i;

            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(
                    dp(10),
                    dp(11),
                    dp(10),
                    dp(11)
            );
            item.setClickable(true);
            item.setFocusable(true);

            TextView title = createText(
                    (i + 1) + ".  " + titles[i],
                    15,
                    brandColor,
                    true
            );

            TextView description = createText(
                    descriptions[i],
                    12,
                    textSecondary,
                    false
            );

            description.setPadding(0, dp(4), 0, 0);

            item.addView(title);
            item.addView(description);

            item.setOnClickListener(v -> goToSection(index));

            list.addView(
                    item,
                    matchWrap()
            );

            if (i < titles.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(0x227F7F7F);

                list.addView(
                        divider,
                        new LinearLayout.LayoutParams(
                                -1,
                                dp(1)
                        )
                );
            }
        }

        card.addView(list);

        content.addView(
                card,
                matchWrap()
        );

        addSpace(18);
    }

    /**
     * Construye todos los apartados de ayuda.
     */
    private void buildSections() {

        addSection(
                "1. Bienvenida",
                "CertWatch es una aplicación destinada a la " +
                "supervisión de certificados digitales, la " +
                "comprobación de conectividad y el diagnóstico " +
                "de servicios y redes.\n\n" +

                "La aplicación reúne diferentes herramientas " +
                "en una única interfaz para facilitar las " +
                "tareas de comprobación y seguimiento."
        );

        addSection(
                "2. Monitoreo SSL",
                "El apartado Monitoreo permite registrar y " +
                "supervisar sitios web cuyos certificados " +
                "digitales necesitan ser controlados.\n\n" +

                "Funciones principales:\n\n" +
                "• Agregar sitios mediante su URL o dominio.\n" +
                "• Editar y eliminar sitios registrados.\n" +
                "• Activar o desactivar elementos individuales.\n" +
                "• Iniciar, pausar y detener el monitoreo.\n" +
                "• Ejecutar comprobaciones manuales.\n" +
                "• Consultar el estado de los certificados.\n" +
                "• Consultar la disponibilidad HTTP y SSL.\n" +
                "• Importar y exportar listas de direcciones.\n\n" +

                "Configuración del monitoreo:\n\n" +
                "Se puede establecer el intervalo de comprobación " +
                "entre 1 minuto y 24 horas, así como el tiempo " +
                "máximo de espera de las conexiones.\n\n" +

                "También se configuran los umbrales de advertencia " +
                "y de estado crítico para anticipar el vencimiento " +
                "de los certificados.\n\n" +

                "La pantalla presenta estadísticas, última " +
                "ejecución y próxima ejecución programada."
        );

        addSection(
                "3. Certificados",
                "El apartado Certificados permite consultar " +
                "la información obtenida durante las " +
                "comprobaciones de los sitios registrados.\n\n" +

                "Se puede consultar:\n\n" +
                "• Nombre del sujeto del certificado.\n" +
                "• Entidad emisora.\n" +
                "• Fecha de inicio de validez.\n" +
                "• Fecha de vencimiento.\n" +
                "• Días restantes de validez.\n" +
                "• Estado de la comprobación.\n" +
                "• Información adicional del certificado.\n\n" +

                "Al seleccionar un certificado se muestran " +
                "sus detalles. La opción Todos permite consultar " +
                "los detalles disponibles de todos los sitios."
        );

        addSection(
                "4. Verificar SSL/TLS",
                "Este apartado permite ejecutar una comprobación " +
                "manual de los sitios registrados.\n\n" +

                "La comprobación reúne información HTTP y SSL/TLS " +
                "para facilitar la revisión de la conectividad " +
                "y de los certificados digitales.\n\n" +

                "La tabla presenta información como:\n\n" +
                "• Dirección del sitio.\n" +
                "• Estado de la comprobación.\n" +
                "• Fecha de vencimiento.\n" +
                "• Días restantes.\n" +
                "• Entidad emisora.\n" +
                "• Fecha de la última verificación.\n\n" +

                "Al seleccionar una fila se pueden consultar " +
                "los detalles disponibles del resultado."
        );

        addSection(
                "5. Eventos",
                "El apartado Eventos reúne el historial de " +
                "acontecimientos generados por los módulos " +
                "de supervisión SSL y servicios de red.\n\n" +

                "Cada registro puede mostrar:\n\n" +
                "• Fecha y hora.\n" +
                "• Sitio o servicio relacionado.\n" +
                "• Descripción del acontecimiento.\n" +
                "• Nivel o clasificación del evento.\n\n" +

                "Los eventos se presentan desde los más " +
                "recientes hasta los más antiguos.\n\n" +

                "La aplicación permite borrar el historial " +
                "mediante una acción que solicita confirmación."
        );

        addToolsSection();

        addSection(
                "7. Supervisión de servicios",

                "El apartado Servicio permite supervisar la " +
                "disponibilidad de equipos y servicios de red " +
                "mediante cinco tipos de comprobación: TCP, UDP, " +
                "HTTP, HTTPS e ICMP (ping).\n\n" +

                "Configuración de los servicios:\n\n" +
                "• Nombre descriptivo del servicio.\n" +
                "• Dirección IP o nombre DNS del equipo.\n" +
                "• Protocolo de comprobación.\n" +
                "• Puerto o lista de puertos, según el protocolo.\n\n" +

                "Protocolos disponibles:\n\n" +

                "• TCP: comprueba si se puede establecer una " +
                "conexión con el puerto indicado.\n" +

                "• UDP: envía una consulta y analiza si recibe " +
                "respuesta. La falta de respuesta UDP no confirma " +
                "por sí sola que el servicio esté caído.\n" +

                "• HTTP: realiza una petición web y muestra el " +
                "código de respuesta HTTP cuando está disponible.\n" +

                "• HTTPS: realiza una petición segura y mantiene " +
                "la validación TLS y del certificado del sistema.\n" +

                "• ICMP: comprueba si el equipo responde al ping. " +
                "Este protocolo no necesita puerto.\n\n" +

                "Listas y rangos de puertos:\n\n" +

                "Para TCP, UDP, HTTP y HTTPS se pueden introducir " +
                "varios puertos separados por comas o intervalos " +
                "con un guion. Ejemplos:\n" +

                "• 80,443\n" +
                "• 21,22,80,443\n" +
                "• 1-80\n" +
                "• 80,443,8000-8010\n\n" +

                "La aplicación crea una comprobación individual " +
                "por cada puerto indicado. Se admiten hasta 512 " +
                "puertos por servicio. ICMP se configura sin puerto.\n\n" +

                "Administración y supervisión:\n\n" +

                "Se pueden agregar, editar y eliminar servicios, " +
                "así como iniciar, pausar o detener la supervisión " +
                "automática. También se pueden realizar " +
                "comprobaciones manuales cuando el monitoreo " +
                "automático no está ejecutándose. El intervalo " +
                "de verificación se configura desde el módulo.\n\n" +

                "Estados de los resultados:\n\n" +

                "• ARRIBA: disponibilidad confirmada.\n" +
                "• CAÍDO: fallo detectado por la comprobación.\n" +
                "• INCONCLUSO: no fue posible confirmar el resultado.\n" +
                "• SIN COMPROBAR: todavía no existe un resultado.\n\n" +

                "Se muestran tiempos de respuesta y, para HTTP/HTTPS, " +
                "el código HTTP cuando se recibe. El módulo incluye " +
                "estadísticas, historial de eventos y opciones para " +
                "importar o exportar la configuración.\n\n" +

                "Importante: que un equipo no responda al ping ICMP " +
                "no significa necesariamente que sus servicios web " +
                "o sus puertos TCP/UDP estén caídos. Algunos equipos " +
                "o cortafuegos bloquean las solicitudes ICMP. " +
                "Cada protocolo debe interpretarse de forma independiente."
        );

        addSection(
                "8. Notificaciones",
                "CertWatch utiliza notificaciones para informar " +
                "sobre acontecimientos relevantes detectados " +
                "durante la supervisión.\n\n" +

                "En dispositivos con Android 13 o superior, " +
                "es necesario conceder el permiso de " +
                "notificaciones para que la aplicación " +
                "pueda mostrarlas.\n\n" +

                "El sistema Android también puede gestionar " +
                "los canales de notificación y sus preferencias " +
                "desde los ajustes de la aplicación.\n\n" +

                "Para que las tareas automáticas funcionen " +
                "correctamente, deben respetarse las condiciones " +
                "de ejecución y las restricciones de batería " +
                "del dispositivo."
        );

        addSection(
                "9. Preguntas frecuentes",

                "¿Por qué un certificado aparece como crítico?\n\n" +

                "Porque se encuentra dentro del umbral de días " +
                "configurado para las alertas críticas, o porque " +
                "la comprobación ha detectado una condición " +
                "que requiere atención.\n\n" +

                "¿Qué significa que una comprobación sea inconclusa?\n\n" +

                "Significa que no se ha podido confirmar " +
                "el resultado de la operación. Puede deberse " +
                "a problemas de conectividad, tiempos de espera " +
                "o limitaciones propias del protocolo. En UDP, " +
                "la ausencia de respuesta no confirma por sí sola " +
                "que el servicio esté caído.\n\n" +

                "¿Qué protocolos admite el módulo Servicio?\n\n" +

                "Admite TCP, UDP, HTTP, HTTPS e ICMP (ping). " +
                "ICMP comprueba la respuesta del equipo y no " +
                "requiere indicar un puerto.\n\n" +

                "¿Puedo comprobar varios puertos a la vez?\n\n" +

                "Sí. En los protocolos TCP, UDP, HTTP y HTTPS " +
                "puedes separar los puertos con comas o indicar " +
                "rangos con un guion. Por ejemplo: 80,443 o " +
                "8000-8010. Se permiten hasta 512 puertos " +
                "por servicio y cada puerto se comprueba " +
                "individualmente.\n\n" +

                "¿Por qué ICMP aparece sin respuesta si el sitio funciona?\n\n" +

                "Algunos equipos y cortafuegos bloquean el ping. " +
                "La falta de respuesta ICMP no demuestra que " +
                "los servicios TCP, UDP, HTTP o HTTPS estén caídos.\n\n" +

                "¿Puedo realizar una comprobación manual?\n\n" +

                "Sí. Los apartados Monitoreo, Verificar, Servicio " +
                "y las herramientas de red ofrecen operaciones " +
                "manuales según su función.\n\n" +

                "¿Para qué sirve el intervalo de monitoreo?\n\n" +

                "Determina cada cuánto tiempo se programan " +
                "las comprobaciones automáticas del módulo.\n\n" +

                "¿Por qué no recibo notificaciones?\n\n" +

                "Comprueba que el permiso de notificaciones " +
                "esté concedido y que el sistema no esté " +
                "restringiendo la actividad de la aplicación.\n\n" +

                "¿Las herramientas necesitan Internet?\n\n" +

                "Depende de la herramienta y de la operación. " +
                "Las consultas a servidores externos necesitan " +
                "conectividad, mientras que otras comprobaciones " +
                "pueden realizarse sobre redes locales."
        );
    }

    /**
     * Apartado dinámico de herramientas de red.
     *
     * Utiliza las descripciones y ayudas definidas
     * en cada herramienta registrada.
     */
    private void addToolsSection() {

        StringBuilder description = new StringBuilder();

        description.append(
                "El apartado Redes reúne herramientas de " +
                "diagnóstico y administración de redes.\n\n"
        );

        List<NetTool> tools = ToolRegistry.all();

        if (tools == null || tools.isEmpty()) {

            description.append(
                    "No hay herramientas registradas."
            );

        } else {

            for (int i = 0; i < tools.size(); i++) {

                NetTool tool = tools.get(i);

                if (tool == null) {
                    continue;
                }

                description.append(i + 1)
                        .append(". ")
                        .append(tool.title())
                        .append("\n");

                String shortDesc = tool.shortDesc();

                if (shortDesc != null &&
                        !shortDesc.trim().isEmpty()) {

                    description.append(shortDesc.trim())
                            .append("\n");
                }

                String help = tool.help();

                if (help != null &&
                        !help.trim().isEmpty()) {

                    description.append(help.trim())
                            .append("\n");
                }

                description.append("\n");
            }
        }

        description.append(
                "Para utilizar una herramienta, selecciónala " +
                "en la cuadrícula del apartado Redes, completa " +
                "los campos solicitados y pulsa Ejecutar.\n\n" +

                "Los permisos necesarios se solicitan según " +
                "la operación. Los resultados pueden consultarse " +
                "y utilizar las opciones disponibles para copiar, " +
                "compartir o limpiar la salida."
        );

        addSection(
                "6. Herramientas de red",
                description.toString()
        );
    }

    /**
     * Añade una sección y guarda su referencia
     * para permitir la navegación desde el índice.
     */
    private void addSection(String title, String description) {

        MaterialCardView card = createCard();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(
                dp(18),
                dp(18),
                dp(18),
                dp(18)
        );

        TextView heading = createText(
                title,
                18,
                brandColor,
                true
        );

        heading.setPadding(0, 0, 0, dp(12));

        TextView body = createText(
                description,
                14,
                textPrimary,
                false
        );

        body.setLineSpacing(dp(5), 1f);
        body.setTextIsSelectable(true);

        box.addView(heading);
        box.addView(body);

        card.addView(box);

        content.addView(
                card,
                matchWrap()
        );

        sectionViews.add(card);

        addSpace(14);
    }

    /**
     * Navega hasta el apartado seleccionado.
     */
    private void goToSection(int index) {

        if (index < 0 || index >= sectionViews.size()) {
            return;
        }

        View target = sectionViews.get(index);

        scrollView.post(() -> {

            int[] location = new int[2];

            target.getLocationOnScreen(location);

            int[] parentLocation = new int[2];

            scrollView.getLocationOnScreen(parentLocation);

            int y = scrollView.getScrollY()
                    + location[1]
                    - parentLocation[1];

            scrollView.smoothScrollTo(0, Math.max(0, y));
        });
    }

    /**
     * Crea una tarjeta con el estilo de CertWatch.
     */
    private MaterialCardView createCard() {

        MaterialCardView card = new MaterialCardView(this);

        card.setCardBackgroundColor(surfaceColor);
        card.setRadius(dp(14));
        card.setCardElevation(dp(2));
        card.setStrokeWidth(dp(1));
        card.setStrokeColor(0x227F7F7F);
        card.setUseCompatPadding(false);

        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(2);

        card.setLayoutParams(params);

        return card;
    }

    /**
     * Crea un encabezado de apartado.
     */
    private void addMainHeading(String title) {

        TextView heading = createText(
                title,
                19,
                textPrimary,
                true
        );

        LinearLayout.LayoutParams params = matchWrap();

        params.topMargin = dp(20);
        params.bottomMargin = dp(12);

        content.addView(heading, params);
    }

    /**
     * Crea un espacio vertical.
     */
    private void addSpace(int size) {

        View space = new View(this);

        content.addView(
                space,
                new LinearLayout.LayoutParams(
                        1,
                        dp(size)
                )
        );
    }

    /**
     * Crea un TextView con formato uniforme.
     */
    private TextView createText(
            String value,
            int size,
            int color,
            boolean bold
    ) {

        TextView text = new TextView(this);

        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setGravity(Gravity.START);

        if (bold) {
            text.setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
            );
        }

        return text;
    }

    private LinearLayout.LayoutParams matchWrap() {

        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
    }

    private int dp(int value) {

        return (int) (
                value * getResources()
                        .getDisplayMetrics().density + 0.5f
        );
    }
}
