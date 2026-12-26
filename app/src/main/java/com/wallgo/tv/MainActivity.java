package com.wallgo.tv;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import com.wallgo.tv.ui.GameView;

public final class MainActivity extends Activity {
    private GameView view;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        boolean tv = getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                || (getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK)
                == Configuration.UI_MODE_TYPE_TELEVISION;
        view = new GameView(this);
        if (tv) {
            view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            setContentView(view);
        } else {
            view.enableTouchLayout();
            FrameLayout frame = new FrameLayout(this);
            frame.addView(view);
            if (Build.VERSION.SDK_INT >= 30) {
                getWindow().setDecorFitsSystemWindows(false);
                frame.setOnApplyWindowInsetsListener((v, insets) -> {
                    android.graphics.Insets safe = insets.getInsetsIgnoringVisibility(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                    return insets;
                });
            }
            setContentView(frame);
        }
        if (Build.VERSION.SDK_INT >= 33) installBackHandler();
        view.requestFocus();
    }

    @android.annotation.TargetApi(33)
    private void installBackHandler() {
        android.window.OnBackInvokedCallback back = view::systemBack;
        view.setBackListener(active -> {
            if (active) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
            else getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        });
    }

    // API 33+ uses the platform dispatcher above. Android 10-12 gesture navigation
    // can call this legacy callback directly instead of sending a remote key.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() {
        if (Build.VERSION.SDK_INT >= 33) {
            super.onBackPressed();
            return;
        }
        if (!view.systemBack()) super.onBackPressed();
    }

    @Override
    protected void onPause() {
        view.pauseGame();
        super.onPause();
    }
}
