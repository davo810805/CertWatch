package com.certwatch.net;

import android.Manifest;
import android.content.Intent;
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

import com.certwatch.net.reports.ReportsActivity;
import com.certwatch.net.ui.CertsFragment;
import com.certwatch.net.ui.EventsFragment;
import com.certwatch.net.ui.HelpActivity;
import com.certwatch.net.ui.MonitorFragment;
import com.certwatch.net.ui.ServicesFragment;
import com.certwatch.net.ui.ToolsFragment;
import com.certwatch.net.ui.VerifyFragment;
import com.google.android.material.appbar.MaterialToolbar;

/** Navegación principal, Centro de Alertas e informes de CertWatch. */
public class MainActivity extends AppCompatActivity {

    private static final String KEY_SELECTED_ITEM =
            "selected_navigation_item";

    private static final int MENU_HELP = 1001;
    private static final int MENU_AUTHOR = 1002;
    private static final int MENU_ABOUT = 1003;
    private static final int MENU_EXIT = 1004;
    private static final int MENU_REPORTS = 1005;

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
            "Alertas",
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
                ? savedInstanceState.getInt(
                        KEY_SELECTED_ITEM, R.id.nav_monitor)
                : R.id.nav_monitor;

        selectTab(selected);
        requestNotificationPermission();
    }

    /**
     * Configura el menú de tres puntos de la barra superior.
     * Conserva las opciones originales y agrega Informes profesionales.
     */
    private void configureToolbarMenu() {

        toolbar.getMenu().clear();

        // Mostrar iconos en el menú de desbordamiento.
        if (toolbar.getMenu() instanceof
                androidx.appcompat.view.menu.MenuBuilder) {

            ((androidx.appcompat.view.menu.MenuBuilder)
                    toolbar.getMenu())
                    .setOptionalIconsVisible(true);
        }

        // Ayuda.
        toolbar.getMenu()
                .add(0, MENU_HELP, 0, "Ayuda")
                .setIcon(R.drawable.ic_help)
                .setShowAsAction(
                        MenuItem.SHOW_AS_ACTION_NEVER);

        // Autor.
        toolbar.getMenu()
                .add(0, MENU_AUTHOR, 1, "Autor")
                .setIcon(R.drawable.ic_author)
                .setShowAsAction(
                        MenuItem.SHOW_AS_ACTION_NEVER);

        // Acerca de y versión.
        toolbar.getMenu()
                .add(0, MENU_ABOUT, 2, "Acerca de / Versión")
                .setIcon(R.drawable.ic_about)
                .setShowAsAction(
                        MenuItem.SHOW_AS_ACTION_NEVER);

        // Informes profesionales PDF y TXT.
        toolbar.getMenu()
                .add(0, MENU_REPORTS, 3, "Informes profesionales")
                .setIcon(R.drawable.ic_export)
                .setShowAsAction(
                        MenuItem.SHOW_AS_ACTION_NEVER);

        // Salir.
        toolbar.getMenu()
                .add(0, MENU_EXIT, 4, "Salir")
                .setIcon(R.drawable.ic_exit)
                .setShowAsAction(
                        MenuItem.SHOW_AS_ACTION_NEVER);

        toolbar.setOnMenuItemClickListener(item -> {

            int id = item.getItemId();

            if (id == MENU_HELP) {
                startActivity(new Intent(
                        MainActivity.this,
                        HelpActivity.class));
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

            if (id == MENU_REPORTS) {
                startActivity(new Intent(
                        MainActivity.this,
                        ReportsActivity.class));
                return true;
            }

            if (id == MENU_EXIT) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Salir de CertWatch")
                        .setMessage(
                                "¿Deseas cerrar la aplicación?")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Salir",
                                (dialog, which) -> finishAffinity())
                        .show();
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
                    new LinearLayout.LayoutParams(
                            dp(23), dp(23));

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
                getString(R.string.app_name)
                        + " · " + TITLES[index]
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
                    ((ImageView) parts[0])
                            .getDrawable().mutate()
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

        // La pestaña Alertas continúa utilizando EventsFragment.
        if (id == R.id.nav_events) return new EventsFragment();

        if (id == R.id.nav_tools) return new ToolsFragment();

        if (id == R.id.nav_services) return new ServicesFragment();

        return null;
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
     * Muestra la presentación oficial de CertWatch.
     * Incluye logo, versión e información del desarrollador.
     */
    private void showAbout() {

        String version = "3.0";

        try {

            PackageInfo info = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);

            if (info.versionName != null &&
                    !info.versionName.trim().isEmpty()) {

                version = info.versionName;
            }

        } catch (PackageManager.NameNotFoundException ignored) {
        }

        // Contenedor principal.
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(
                dp(24),
                dp(20),
                dp(24),
                dp(20)
        );

        // Logo oficial.
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_certwatch_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription("Logo oficial de CertWatch");

        LinearLayout.LayoutParams logoParams =
                new LinearLayout.LayoutParams(dp(112), dp(112));

        logoParams.gravity = Gravity.CENTER;
        logoParams.bottomMargin = dp(12);

        content.addView(logo, logoParams);

        // Nombre de la aplicación.
        TextView appName = new TextView(this);
        appName.setText(getString(R.string.app_name));
        appName.setTextSize(24);
        appName.setTypeface(
                null,
                android.graphics.Typeface.BOLD
        );
        appName.setGravity(Gravity.CENTER);
        appName.setTextColor(
                ContextCompat.getColor(this, R.color.brand)
        );

        content.addView(
                appName,
                new LinearLayout.LayoutParams(-1, -2)
        );

        // Versión.
        TextView versionText = new TextView(this);
        versionText.setText("Versión " + version);
        versionText.setTextSize(13);
        versionText.setGravity(Gravity.CENTER);
        versionText.setTextColor(
                ContextCompat.getColor(this, R.color.st_unknown)
        );

        LinearLayout.LayoutParams versionParams =
                new LinearLayout.LayoutParams(-1, -2);

        versionParams.topMargin = dp(5);
        versionParams.bottomMargin = dp(16);

        content.addView(versionText, versionParams);

        // Descripción.
        TextView description = new TextView(this);
        description.setText(
                "Aplicación de seguridad, supervisión " +
                "y diagnóstico de redes."
        );
        description.setTextSize(14);
        description.setGravity(Gravity.CENTER);
        description.setTextColor(
                ContextCompat.getColor(this, R.color.st_unknown)
        );

        content.addView(
                description,
                new LinearLayout.LayoutParams(-1, -2)
        );

        // Título del desarrollador.
        TextView developerTitle = new TextView(this);
        developerTitle.setText("DESARROLLADOR");
        developerTitle.setTextSize(14);
        developerTitle.setTypeface(
                null,
                android.graphics.Typeface.BOLD
        );
        developerTitle.setGravity(Gravity.CENTER);
        developerTitle.setTextColor(
                ContextCompat.getColor(this, R.color.brand)
        );

        LinearLayout.LayoutParams developerTitleParams =
                new LinearLayout.LayoutParams(-1, -2);

        developerTitleParams.topMargin = dp(22);
        developerTitleParams.bottomMargin = dp(10);

        content.addView(developerTitle, developerTitleParams);

        // Nombre del desarrollador.
        TextView developerName = new TextView(this);
        developerName.setText("David Vázquez Méndez");
        developerName.setTextSize(17);
        developerName.setTypeface(
                null,
                android.graphics.Typeface.BOLD
        );
        developerName.setGravity(Gravity.CENTER);
        developerName.setTextColor(
                ContextCompat.getColor(this, R.color.st_unknown)
        );

        content.addView(
                developerName,
                new LinearLayout.LayoutParams(-1, -2)
        );

        // Especialidad.
        TextView specialty = new TextView(this);
        specialty.setText(
                "Especialista en sistemas de computo, " +
                "redes e infraestructura."
        );
        specialty.setTextSize(13);
        specialty.setGravity(Gravity.CENTER);
        specialty.setTextColor(
                ContextCompat.getColor(this, R.color.st_unknown)
        );

        LinearLayout.LayoutParams specialtyParams =
                new LinearLayout.LayoutParams(-1, -2);

        specialtyParams.topMargin = dp(7);
        specialtyParams.bottomMargin = dp(17);

        content.addView(specialty, specialtyParams);

        // Correo electrónico con icono.
        LinearLayout emailRow = new LinearLayout(this);
        emailRow.setOrientation(LinearLayout.HORIZONTAL);
        emailRow.setGravity(Gravity.CENTER);

        TextView emailIcon = new TextView(this);
        emailIcon.setText("✉");
        emailIcon.setTextSize(21);
        emailIcon.setGravity(Gravity.CENTER);
        emailIcon.setTextColor(
                ContextCompat.getColor(this, R.color.brand)
        );

        emailRow.addView(
                emailIcon,
                new LinearLayout.LayoutParams(-2, -2)
        );

        TextView emailText = new TextView(this);
        emailText.setText("  david810805@gmail.com");
        emailText.setTextSize(13);
        emailText.setGravity(Gravity.CENTER);
        emailText.setTextColor(
                ContextCompat.getColor(this, R.color.st_unknown)
        );
        emailText.setTextIsSelectable(true);

        emailRow.addView(
                emailText,
                new LinearLayout.LayoutParams(-2, -2)
        );

        content.addView(
                emailRow,
                new LinearLayout.LayoutParams(-1, -2)
        );

        // Teléfono con icono.
        LinearLayout phoneRow = new LinearLayout(this);
        phoneRow.setOrientation(LinearLayout.HORIZONTAL);
        phoneRow.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams phoneParams =
                new LinearLayout.LayoutParams(-1, -2);

        phoneParams.topMargin = dp(12);

        TextView phoneIcon = new TextView(this);
        phoneIcon.setText("☎");
        phoneIcon.setTextSize(21);
        phoneIcon.setGravity(Gravity.CENTER);
        phoneIcon.setTextColor(
                ContextCompat.getColor(this, R.color.brand)
        );

        phoneRow.addView(
                phoneIcon,
                new LinearLayout.LayoutParams(-2, -2)
        );

        TextView phoneText = new TextView(this);
        phoneText.setText("  +53 53604959");
        phoneText.setTextSize(13);
        phoneText.setGravity(Gravity.CENTER);
        phoneText.setTextColor(
                ContextCompat.getColor(this, R.color.st_unknown)
        );
        phoneText.setTextIsSelectable(true);

        phoneRow.addView(
                phoneText,
                new LinearLayout.LayoutParams(-2, -2)
        );

        content.addView(phoneRow, phoneParams);

        // Ventana desplazable.
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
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
