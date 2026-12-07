package com.app.fourscontracting.view.helper;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import com.app.fourscontracting.R;

/**
 * Shared controller for showing and hiding page skeleton placeholder containers with a
 * lifecycle-safe alpha pulse animation while screen data loads.
 */
public final class SkeletonPlaceholderHelper {

    private static final float PULSE_MIN_ALPHA = 0.42f;
    private static final float PULSE_MAX_ALPHA = 1.0f;
    private static final long PULSE_DURATION_MS = 750L;

    private SkeletonPlaceholderHelper() {
    }

    public static void showSkeleton(View skeletonContainer, View... contentViewsToHide) {
        if (contentViewsToHide != null) {
            for (View v : contentViewsToHide) {
                if (v != null) {
                    v.setVisibility(View.GONE);
                }
            }
        }
        if (skeletonContainer == null) {
            return;
        }
        skeletonContainer.setVisibility(View.VISIBLE);
        startPulse(skeletonContainer);
    }

    public static void hideSkeleton(View skeletonContainer, View... contentViewsToShow) {
        if (skeletonContainer != null) {
            stopPulse(skeletonContainer);
            skeletonContainer.setVisibility(View.GONE);
        }
        if (contentViewsToShow != null) {
            for (View v : contentViewsToShow) {
                if (v != null) {
                    v.setVisibility(View.VISIBLE);
                }
            }
        }
    }

    public static void startPulse(View view) {
        if (view == null) {
            return;
        }
        Object existingTag = view.getTag(R.id.tag_skeleton_animator);
        if (existingTag instanceof ObjectAnimator) {
            ObjectAnimator existingAnim = (ObjectAnimator) existingTag;
            if (existingAnim.isRunning()) {
                return;
            }
            existingAnim.cancel();
        }

        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.ALPHA, PULSE_MAX_ALPHA, PULSE_MIN_ALPHA);
        animator.setDuration(PULSE_DURATION_MS);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        view.setTag(R.id.tag_skeleton_animator, animator);

        Object attachTag = view.getTag(R.id.tag_skeleton_detach_listener);
        if (!(attachTag instanceof View.OnAttachStateChangeListener)) {
            View.OnAttachStateChangeListener detachListener = new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    stopPulse(v);
                }
            };
            view.addOnAttachStateChangeListener(detachListener);
            view.setTag(R.id.tag_skeleton_detach_listener, detachListener);
        }

        animator.start();
    }

    public static void stopPulse(View view) {
        if (view == null) {
            return;
        }
        Object existingTag = view.getTag(R.id.tag_skeleton_animator);
        if (existingTag instanceof ObjectAnimator) {
            ((ObjectAnimator) existingTag).cancel();
            view.setTag(R.id.tag_skeleton_animator, null);
        }
        view.setAlpha(1.0f);
    }
}
