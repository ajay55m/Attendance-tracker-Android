package com.app.fourscontracting.view.helper;


import com.app.fourscontracting.R;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;

public class LoadingManager {
    private Dialog dialog;
    private ObjectAnimator craneAnimator;
    private View associatedWebView;
    private WeakReference<Activity> hostActivityRef;
    private final Handler failsafeHandler = new Handler(Looper.getMainLooper());
    private final Runnable failsafeRunnable = new Runnable() {
        @Override
        public void run() {
            hideLoading();
            if (isHostAlive() && associatedWebView != null) {
                associatedWebView.setVisibility(View.VISIBLE);
            }
        }
    };

    private boolean isContextAlive(Context context) {
        if (context == null) return false;
        if (context instanceof Activity) {
            Activity act = (Activity) context;
            return !act.isFinishing() && !act.isDestroyed();
        }
        return true;
    }

    private boolean isHostAlive() {
        if (hostActivityRef == null) return true;
        Activity act = hostActivityRef.get();
        return act != null && !act.isFinishing() && !act.isDestroyed();
    }

    public void showLoading(Context context) {
        showLoading(context, null);
    }

    public void showLoading(Context context, final View webView) {
        if (!isContextAlive(context)) return;
        if (dialog != null && dialog.isShowing()) return;

        this.associatedWebView = webView;
        this.hostActivityRef = (context instanceof Activity)
                ? new WeakReference<>((Activity) context)
                : null;

        try {
            dialog = new Dialog(context);
            dialog.setContentView(R.layout.layout_loading_bricks);
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            }
            dialog.setCancelable(false); // User must wait

            View load = dialog.findViewById(R.id.crane_load);
            if (load != null) {
                startCraneAnimation(load);
            }

            if (!isHostAlive()) {
                dialog = null;
                return;
            }
            dialog.show();

            // FAILSAFE: If the page doesn't load in 5 seconds, hide it anyway
            failsafeHandler.removeCallbacks(failsafeRunnable);
            failsafeHandler.postDelayed(failsafeRunnable, 5000); // 5000ms = 5 seconds
        } catch (Exception e) {
            dialog = null;
        }
    }

    private void startCraneAnimation(View load) {
        if (craneAnimator != null) {
            craneAnimator.cancel();
        }
        craneAnimator = ObjectAnimator.ofFloat(load, "translationY", 0f, 120f);
        craneAnimator.setDuration(1000);
        craneAnimator.setRepeatMode(ValueAnimator.REVERSE);
        craneAnimator.setRepeatCount(ValueAnimator.INFINITE);
        craneAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        craneAnimator.start();
    }

    public void hideLoading() {
        final Dialog currentDialog = dialog;
        try {
            failsafeHandler.removeCallbacks(failsafeRunnable);
            if (currentDialog != null && currentDialog.isShowing()) {
                View cardView = currentDialog.findViewById(android.R.id.content);
                if (cardView != null && isHostAlive()) {
                    cardView.animate().cancel();
                    cardView.animate()
                        .alpha(0f)
                        .setDuration(200) // 0.2 seconds fade
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                safeDismiss(currentDialog);
                            }
                        }).start();
                } else {
                    safeDismiss(currentDialog);
                }
            }
        } catch (Exception e) {
            safeDismiss(currentDialog);
        } finally {
            dialog = null;
        }
        if (craneAnimator != null) {
            craneAnimator.cancel();
            craneAnimator = null;
        }
    }

    private void safeDismiss(Dialog d) {
        try {
            if (d != null && d.isShowing() && isHostAlive()) {
                d.dismiss();
            }
        } catch (Exception ignored) {
        }
    }
}
