
package com.certwatch.net;

import android.Manifest;
import android.content.pm.PackageManager;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.certwatch.net.ui.CertsFragment;
import com.certwatch.net.ui.EventsFragment;
import com.certwatch.net.ui.MonitorFragment;
import com.certwatch.net.ui.ServicesFragment;
import com.certwatch.net.ui.ToolsFragment;
import com.certwatch.net.ui.VerifyFragment;
import com.google.android.material.appbar.MaterialToolbar;

/** Navegación principal y menú de información de CertWatch. */
public class MainActivity extends AppCompatActivity {

    private static final String KEY_SELECTED_ITEM = "selected_navigation_item";

    private static final int MENU_HELP = 1001;
    private static final int MENU_AUTHOR = 1002;
    private static final int MENU_ABOUT = 1003;

    private static final int[] IDS = {
            R.id.nav_monitor,
            R.id.nav_certs,
            R.id.nav_verify,
            R.id.nav_events,
            R.id.nav_tools,
            R.id.nav_services
    };

    private static final String[] TITLES = {
            "Monitoreo",
            "Certificados",
            "Verificar",
            "Eventos",
            "Redes",
            "Servicio"
    };

    private static final int[] ICONS = {
            R.drawable.ic_dashboard,
            R.drawable.ic_shield,
            R.drawable.ic_check,
            R.drawable.ic_history,
            R.drawable.ic_tools,
            R.drawable.ic_computer
    };

    private int selected = R.id.nav_monitor;

    private LinearLayout nav;
    private MaterialToolbar toolbar;

    private ActivityResultLauncher<String> notifPermission;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        notifPermission = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                }
        );

        toolbar = findViewById(R.id.toolbar);
        nav = findViewById(R.id.bottomNav);

        configureToolbarMenu();
        buildNavigation();

        selected = savedInstanceState != null
                ? savedInstanceState.getInt(KEY_SELECTED_ITEM, R.id.nav_monitor)
                : R.id.nav_monitor;

        selectTab(selected);
        requestNotificationPermission();
    }

    /**
     * Configura el menú de tres puntos de la barra superior.
     */
    private void configureToolbarMenu() {

        toolbar.getMenu().clear();

        toolbar.getMenu().add(
                0,
                MENU_HELP,
                0,
                "Ayuda"
        ).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);

        toolbar.getMenu().add(
                0,
                MENU_AUTHOR,
                1,
                "Autor"
        ).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);

        toolbar.getMenu().add(
                0,
                MENU_ABOUT,
                2,
                "Acerca de / Versión"
        ).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);

        toolbar.setOnMenuItemClickListener(item -> {

            int id = item.getItemId();

            if (id == MENU_HELP) {
                showHelp();
                return true;
            }

            if (id == MENU_AUTHOR) {
                showAuthor();
                return true;
            }

            if (id == MENU_ABOUT) {
                showAbout();
                return true;
            }

            return false;
        });
    }

    /**
     * Construye la navegación inferior.
     */
    private void buildNavigation() {

        nav.removeAllViews();

        for (int i = 0; i < IDS.length; i++) {

            final int id = IDS[i];

            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(4), 0, dp(2));
            item.setClickable(true);
            item.setFocusable(true);
            item.setId(id);

            ImageView icon = new ImageView(this);
            icon.setImageResource(ICONS[i]);

            LinearLayout.LayoutParams ip =
                    new LinearLayout.LayoutParams(dp(23), dp(23));

            item.addView(icon, ip);

            TextView label = new TextView(this);
            label.setText(TITLES[i]);
            label.setTextSize(9);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);

            item.addView(label);

            item.setTag(new View[]{icon, label});
            item.setOnClickListener(v -> selectTab(id));

            nav.addView(
                    item,
                    new LinearLayout.LayoutParams(0, -1, 1)
            );
        }
    }

    /**
     * Selecciona una de las seis pestañas.
     */
    private void selectTab(int id) {

        Fragment fragment = createFragment(id);

        if (fragment == null) return;

        FragmentManager fm = getSupportFragmentManager();

        if (fm.isStateSaved()) return;

        Fragment current = fm.findFragmentById(R.id.container);

        if (current == null ||
                !current.getClass().equals(fragment.getClass())) {

            fm.beginTransaction()
                    .replace(R.id.container, fragment)
                    .commit();
        }

        selected = id;

        int index = 0;

        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i] == id) {
                index = i;
                break;
            }
        }

        toolbar.setTitle(
                getString(R.string.app_name) + " · " + TITLES[index]
        );

        for (int i = 0; i < nav.getChildCount(); i++) {

            View item = nav.getChildAt(i);
            View[] parts = (View[]) item.getTag();

            boolean active = item.getId() == id;

            int color = ContextCompat.getColor(
                    this,
                    active ? R.color.brand : R.color.st_unknown
            );

            Drawable d = DrawableCompat.wrap(
                    ((ImageView) parts[0]).getDrawable().mutate()
            );

            DrawableCompat.setTint(d, color);

            ((ImageView) parts[0]).setImageDrawable(d);
            ((TextView) parts[1]).setTextColor(color);

            item.setBackgroundColor(
                    active ? 0x142196F3 : Color.TRANSPARENT
            );
        }
    }

    private Fragment createFragment(int id) {

        if (id == R.id.nav_monitor) return new MonitorFragment();

        if (id == R.id.nav_certs) return new CertsFragment();

        if (id == R.id.nav_verify) return new VerifyFragment();

        if (id == R.id.nav_events) return new EventsFragment();

        if (id == R.id.nav_tools) return new ToolsFragment();

        if (id == R.id.nav_services) return new ServicesFragment();

        return null;
    }

    /**
     * Muestra la ayuda inicial de CertWatch.
     */
    private void showHelp() {

        String help =
                "BIENVENIDO A CERTWATCH\n\n" +

                "CertWatch es una aplicación diseñada para " +
                "la supervisión de certificados digitales, " +
                "servicios y redes.\n\n" +

                "1. MONITOREO\n\n" +
                "Permite supervisar los elementos configurados " +
                "y consultar su estado.\n\n" +

                "2. CERTIFICADOS\n\n" +
                "Permite consultar los certificados registrados, " +
                "su información y su estado de validez.\n\n" +

                "3. VERIFICAR\n\n" +
                "Permite comprobar certificados SSL/TLS y " +
                "consultar información relacionada con su seguridad.\n\n" +

                "4. EVENTOS\n\n" +
                "Permite consultar los acontecimientos y avisos " +
                "generados por la aplicación.\n\n" +

                "5. REDES\n\n" +
                "Reúne herramientas de diagnóstico y análisis " +
                "de redes, direcciones IP, DNS, Wi-Fi, puertos, " +
                "equipos y conectividad.\n\n" +

                "6. SERVICIO\n\n" +
                "Permite consultar y gestionar las funciones " +
                "relacionadas con los servicios supervisados.\n\n" +

                "NOTIFICACIONES\n\n" +
                "CertWatch puede generar notificaciones para " +
                "informar sobre cambios o incidencias detectadas. " +
                "Es necesario conceder los permisos correspondientes.\n\n" +

                "CONSEJO\n\n" +
                "Consulta los resultados de cada herramienta " +
                "para conocer los detalles de las comprobaciones.";

        showInformationDialog("Ayuda de CertWatch", help);
    }

    /**
     * Muestra los datos del autor.
     */
    private void showAuthor() {

        String author =
                "David Vázquez Méndez\n\n" +
                "Especialista en sistemas de computo, " +
                "redes e infraestructura.\n\n" +
                "Correo: david810805@gmail.com\n\n" +
                "Teléfono: +53 53604959";

        showInformationDialog("Autor", author);
    }

    /**
     * Muestra el logo oficial, nombre, versión y datos del desarrollador.
     */
    private void showAbout() {

        String version = "1.0";

        try {

            PackageInfo info = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);

            if (info.versionName != null &&
                    !info.versionName.trim().isEmpty()) {

                version = info.versionName;
            }

        } catch (PackageManager.NameNotFoundException ignored) {
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(
                dp(24),
                dp(20),
                dp(24),
                dp(20)
        );

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_certwatch_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription("Logo oficial de CertWatch");

        LinearLayout.LayoutParams logoParams =
                new LinearLayout.LayoutParams(dp(112), dp(112));

        logoParams.gravity = Gravity.CENTER;
        logoParams.bottomMargin = dp(18);

        content.addView(logo, logoParams);

        TextView appName = new TextView(this);
        appName.setText(getString(R.string.app_name));
        appName.setTextSize(22);
        appName.setTypeface(null, android.graphics.Typeface.BOLD);
        appName.setGravity(Gravity.CENTER);
        appName.setTextColor(
                ContextCompat.getColor(this, R.color.brand)
        );

        content.addView(
                appName,
                new LinearLayout.LayoutParams(-1, -2)
        );

        TextView details = new TextView(this);
        details.setText(
                "Versión " + version + "\n\n" +
                "Aplicación de seguridad, supervisión " +
                "y diagnóstico de redes.\n\n" +
                "DESARROLLADOR\n\n" +
                "David Vázquez Méndez\n" +
                "Especialista en sistemas de computo, " +
                "redes e infraestructura.\n\n" +
                "Correo: david810805@gmail.com\n\n" +
                "Teléfono: +53 53604959"
        );

        details.setTextSize(14);
        details.setGravity(Gravity.CENTER);
        details.setTextColor(
                ContextCompat.getColor(this, R.color.st_unknown)
        );
        details.setPadding(0, dp(12), 0, 0);
        details.setTextIsSelectable(true);

        content.addView(
                details,
                new LinearLayout.LayoutParams(-1, -2)
        );

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Acerca de CertWatch")
                .setView(scroll)
                .setPositiveButton("Cerrar", null)
                .create();

        dialog.show();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    getResources().getDisplayMetrics().widthPixels
                            - dp(40),
                    -2
            );
        }
    }

    /**
     * Presenta información extensa dentro de una ventana desplazable.
     */
    private void showInformationDialog(String title, String message) {

        ScrollView scroll = new ScrollView(this);

        TextView content = new TextView(this);
        content.setText(message);
        content.setTextSize(15);
        content.setTextColor(
                ContextCompat.getColor(this, R.color.st_unknown)
        );
        content.setPadding(
                dp(20),
                dp(16),
                dp(20),
                dp(20)
        );
        content.setTextIsSelectable(true);

        scroll.addView(content);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton("Cerrar", null)
                .create();

        dialog.show();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    getResources().getDisplayMetrics().widthPixels
                            - dp(40),
                    -2
            );
        }
    }

    private void requestNotificationPermission() {

        if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED) {

            notifPermission.launch(
                    Manifest.permission.POST_NOTIFICATIONS
            );
        }
    }

    private int dp(int v) {
        return (int) (
                v * getResources().getDisplayMetrics().density + 0.5f
        );
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {

        out.putInt(KEY_SELECTED_ITEM, selected);

        super.onSaveInstanceState(out);
    }
}
