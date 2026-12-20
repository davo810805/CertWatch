
package com.certwatch.net;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;

/**
 * Pantalla de bienvenida de CertWatch.
 */
public class SplashActivity extends Activity {

    private static final long SPLASH_DURATION = 2000;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable openMain = () -> {
        if (!isFinishing() && !isDestroyed()) {
            Intent intent = new Intent(SplashActivity.this, MainActivity.class);
            startActivity(intent);
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_splash);

        ImageView splashImage = findViewById(R.id.splashImage);

        if (splashImage != null) {
            splashImage.setImageResource(R.drawable.certwatch_splash);
        }

        handler.postDelayed(openMain, SPLASH_DURATION);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(openMain);
        super.onDestroy();
    }
}
