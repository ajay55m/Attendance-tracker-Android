package com.app.fourscontracting;

import android.view.View;

import com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper;

import org.junit.Test;

public class SkeletonPlaceholderHelperTest {

    @Test
    public void testNullSafety_showHideStopDoNotThrow() {
        SkeletonPlaceholderHelper.showSkeleton(null, (View) null);
        SkeletonPlaceholderHelper.hideSkeleton(null, (View) null);
        SkeletonPlaceholderHelper.startPulse(null);
        SkeletonPlaceholderHelper.stopPulse(null);
    }
}
