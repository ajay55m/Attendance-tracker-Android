package com.app.fourscontracting.controller.util;

import android.content.Context;
import android.os.Build;
import com.android.volley.Request;
import com.android.volley.toolbox.StringRequest;
import com.app.fourscontracting.model.api.ApiConfig;
import com.app.fourscontracting.model.api.MySingleton;
import java.util.HashMap;
import java.util.Map;

public class RuntimeLogger {

    public static void log(Context context, String userId, String level, String component, String message) {
        if (context == null) return;
        final Context appContext = context.getApplicationContext();
        if (appContext == null) return;
        // Automatically get Thread and Device details
        final String threadName = Thread.currentThread().getName();
        final String deviceInfo = Build.MANUFACTURER + " " + Build.MODEL;

        try {
            StringRequest request = new StringRequest(Request.Method.POST, ApiConfig.APP_LOGGER, null, null) {
                @Override
                protected Map<String, String> getParams() {
                    Map<String, String> params = new HashMap<>();
                    params.put("user_id", userId != null ? userId : "guest");
                    params.put("thread_name", threadName);
                    params.put("component", component != null ? component : "");
                    params.put("log_type", level != null ? level : "INFO"); // "INFO", "DEBUG", or "ERROR"
                    params.put("message", message != null ? message : "");
                    params.put("device_info", deviceInfo);
                    return params;
                }
            };
            request.setShouldCache(false);
            MySingleton.getmInstance(appContext).addToRequestque(request);
        } catch (Throwable ignored) {
        }
    }
}
