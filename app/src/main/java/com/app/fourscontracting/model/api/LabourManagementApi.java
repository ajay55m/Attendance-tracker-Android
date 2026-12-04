package com.app.fourscontracting.model.api;


import com.app.fourscontracting.model.entity.DepartmentModel;
import com.app.fourscontracting.model.entity.LabourEmployeeModel;
import android.content.Context;
import android.net.Uri;

import com.android.volley.AuthFailureError;
import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NoConnectionError;
import com.android.volley.Request;
import com.android.volley.TimeoutError;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.JsonObjectRequest;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * REST API client for native Labour Management (replacing employee_details.php WebView).
 * Uses api_labour_manager.php for stats and employee statuses.
 */
public class LabourManagementApi {

    public interface DepartmentsCallback {
        void onSuccess(List<DepartmentModel> departments);
        void onError(String message);
    }

    public interface EmployeesCallback {
        void onSuccess(List<LabourEmployeeModel> employees, int totalCount, int inCount, int outCount);
        void onError(String message);
    }

    public void fetchDepartments(Context context, DepartmentsCallback callback) {
        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET,
                ApiConfig.API_GET_DEPARTMENTS,
                null,
                response -> {
                    try {
                        if (!"success".equalsIgnoreCase(response.optString("status", ""))) {
                            callback.onError(response.optString("message", "Unable to load departments"));
                            return;
                        }
                        List<DepartmentModel> list = new ArrayList<>();
                        JSONArray arr = response.optJSONArray("departments");
                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject o = arr.optJSONObject(i);
                                if (o == null) continue;
                                list.add(new DepartmentModel(o.optString("id"), o.optString("name")));
                            }
                        }
                        callback.onSuccess(list);
                    } catch (Exception e) {
                        callback.onError("Error parsing departments");
                    }
                },
                error -> {
                    if (callback != null) {
                        callback.onError(resolveErrorMessage(error, "Network error loading departments. Tap to retry."));
                    }
                }
        ) {
            @Override
            public Map<String, String> getHeaders() throws AuthFailureError {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", com.app.fourscontracting.controller.util.Constants.USER_AGENT);
                headers.put("Accept", "application/json, text/plain, */*");
                headers.put("Cookie", "humans_21909=1");
                return headers;
            }
        };
        request.setRetryPolicy(createRetryPolicy());
        MySingleton.getmInstance(context).addToRequestque(request);
    }

    private static DefaultRetryPolicy createRetryPolicy() {
        return new DefaultRetryPolicy(
                15000,
                1,
                DefaultRetryPolicy.DEFAULT_BACKOFF_MULT
        );
    }

    public static String resolveErrorMessage(VolleyError error, String fallbackMessage) {
        if (error instanceof TimeoutError) {
            return "Server took too long to respond. Tap to retry.";
        }
        if (error instanceof NoConnectionError) {
            return "No internet connection. Check network and tap to retry.";
        }
        if (error != null && error.networkResponse != null && error.networkResponse.statusCode >= 500) {
            return "Server temporarily unavailable (" + error.networkResponse.statusCode + "). Tap to retry.";
        }
        return fallbackMessage;
    }

    public void fetchEmployees(Context context, String uid, String locationId, String deptId, EmployeesCallback callback) {
        Uri.Builder builder = Uri.parse(ApiConfig.API_LABOUR_MANAGER).buildUpon();
        if (uid != null && !uid.isEmpty()) {
            builder.appendQueryParameter("uid", uid);
        }
        if (locationId != null && !locationId.isEmpty()) {
            builder.appendQueryParameter("location_id", locationId);
        }
        if (deptId != null && !deptId.isEmpty()) {
            builder.appendQueryParameter("dept_id", deptId);
        }
        String url = builder.build().toString();

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET,
                url,
                null,
                response -> {
                    try {
                        if (!"success".equalsIgnoreCase(response.optString("status", "success"))) {
                            callback.onError(response.optString("message", "Unable to load employees"));
                            return;
                        }

                        List<LabourEmployeeModel> list = new ArrayList<>();
                        JSONArray arr = response.optJSONArray("employees");

                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject o = arr.optJSONObject(i);
                                if (o == null) continue;
                                list.add(new LabourEmployeeModel(o));
                            }
                        }

                        int computedIn = 0;
                        int computedOut = 0;
                        for (LabourEmployeeModel m : list) {
                            if (m.isClockedIn()) {
                                computedIn++;
                            } else if (m.isClockedOut()) {
                                computedOut++;
                            }
                        }

                        int totalCount = list.size();
                        int inCount = computedIn;
                        int outCount = computedOut;

                        JSONObject stats = response.optJSONObject("stats");
                        if (stats != null) {
                            totalCount = stats.optInt("total_staff", stats.optInt("total", list.size()));
                            if (stats.has("present_here") || stats.has("in_count")) {
                                inCount = stats.optInt("present_here", stats.optInt("in_count", computedIn));
                            }
                            if (stats.has("absent")) {
                                outCount = stats.optInt("absent", computedOut);
                            } else if (stats.has("out_count") || stats.has("time_out_count")) {
                                outCount = stats.optInt("out_count", stats.optInt("time_out_count", computedOut));
                            }
                        }

                        callback.onSuccess(list, totalCount, inCount, outCount);
                    } catch (Exception e) {
                        callback.onError("Error parsing employee details: " + e.getMessage());
                    }
                },
                error -> {
                    // Never fall back to api_get_move_employees.php on timeout/network failure:
                    // Move Site only lists already clocked-in workers and would falsely display 0 off-duty staff.
                    if (callback != null) {
                        callback.onError(resolveErrorMessage(error, "Unable to load workers. Tap to retry."));
                    }
                }
        ) {
            @Override
            public Map<String, String> getHeaders() throws AuthFailureError {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", com.app.fourscontracting.controller.util.Constants.USER_AGENT);
                headers.put("Accept", "application/json, text/plain, */*");
                headers.put("Cookie", "humans_21909=1");
                return headers;
            }
        };
        request.setRetryPolicy(createRetryPolicy());
        MySingleton.getmInstance(context).addToRequestque(request);
    }
}

