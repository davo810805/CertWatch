
package com.certwatch.net;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.certwatch.net.ui.CertsFragment;
import com.certwatch.net.ui.EventsFragment;
import com.certwatch.net.ui.MonitorFragment;
import com.certwatch.net.ui.ToolsFragment;
import com.certwatch.net.ui.VerifyFragment;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;

public class MainActivity extends AppCompatActivity {

    private static final String KEY_SELECTED_ITEM = "selected_navigation_item";

    private ActivityResultLauncher<String> notifPermission;

    private MaterialToolbar toolbar;
    private BottomNavigationView nav;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        notifPermission = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    // La aplicación sigue funcionando aunque se deniegue.
                }
        );

        toolbar = findViewById(R.id.toolbar);
        nav = findViewById(R.id.bottomNav);

        if (toolbar == null || nav == null) {
            finish();
            return;
        }

        nav.setOnItemSelectedListener(item -> {

            Fragment fragment = crearFragment(item.getItemId());

            if (fragment == null) {
                return false;
            }

            FragmentManager fm = getSupportFragmentManager();

            // No realizar transacciones después de guardar el estado.
            if (fm.isStateSaved()) {
                return false;
            }

            Fragment current = fm.findFragmentById(R.id.container);

            if (current == null ||
                    !current.getClass().equals(fragment.getClass())) {

                fm.beginTransaction()
                        .replace(R.id.container, fragment)
                        .commit();
            }

            toolbar.setTitle(
                    getString(R.string.app_name) + " · " + item.getTitle()
            );

            return true;
        });

        int selectedItem = savedInstanceState != null
                ? savedInstanceState.getInt(
                        KEY_SELECTED_ITEM,
                        R.id.nav_monitor
                )
                : R.id.nav_monitor;

        nav.setSelectedItemId(selectedItem);

        solicitarPermisosNotificaciones();
    }

    private Fragment crearFragment(int id) {

        if (id == R.id.nav_monitor) {
            return new MonitorFragment();
        }

        if (id == R.id.nav_certs) {
            return new CertsFragment();
        }

        if (id == R.id.nav_verify) {
            return new VerifyFragment();
        }

        if (id == R.id.nav_events) {
            return new EventsFragment();
        }

        if (id == R.id.nav_tools) {
            return new ToolsFragment();
        }

        return null;
    }

    private void solicitarPermisosNotificaciones() {

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED) {
            return;
        }

        if (notifPermission != null) {
            notifPermission.launch(
                    Manifest.permission.POST_NOTIFICATIONS
            );
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (nav != null) {
            outState.putInt(
                    KEY_SELECTED_ITEM,
                    nav.getSelectedItemId()
            );
        }

        super.onSaveInstanceState(outState);
    }
}
