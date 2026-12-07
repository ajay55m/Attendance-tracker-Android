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
import com.android.volley.toolbox.StringRequest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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

    public static final class ParsedEmployeesResult {
        public final List<LabourEmployeeModel> employees;
        public final int totalCount;
        public final int inCount;
        public final int outCount;

        public ParsedEmployeesResult(List<LabourEmployeeModel> employees, int totalCount, int inCount, int outCount) {
            this.employees = employees;
            this.totalCount = totalCount;
            this.inCount = inCount;
            this.outCount = outCount;
        }
    }

    /**
     * Strips UTF-8 BOM, null bytes, and any stray PHP warning/whitespace before the outermost JSON object.
     */
    public static JSONObject extractJsonObject(String raw) throws JSONException {
        if (raw == null) {
            throw new JSONException("Empty response");
        }
        String cleaned = raw.replace("\uFEFF", "").replace("\u0000", "").trim();
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start >= 0 && end > start) {
            cleaned = cleaned.substring(start, end + 1);
        }
        return new JSONObject(cleaned);
    }

    public static ParsedEmployeesResult parseEmployeesResponse(JSONObject response) throws JSONException {
        if (response == null) {
            throw new JSONException("Empty response");
        }
        if (!"success".equalsIgnoreCase(response.optString("status", "success"))) {
            throw new JSONException(response.optString("message", "Unable to load employees"));
        }

        List<LabourEmployeeModel> list = new ArrayList<>();
        JSONArray arr = response.optJSONArray("employees");
        if (arr == null) {
            arr = response.optJSONArray("data");
        }
        if (arr == null) {
            arr = response.optJSONArray("records");
        }
        if (arr == null) {
            arr = response.optJSONArray("workers");
        }
        if (arr == null) {
            arr = response.optJSONArray("labour");
        }
        if (arr == null) {
            arr = response.optJSONArray("employee_list");
        }
        if (arr == null) {
            arr = response.optJSONArray("labour_employees");
        }

        if (arr != null) {
            Map<String, LabourEmployeeModel> uniqueWorkers = new LinkedHashMap<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                LabourEmployeeModel worker = new LabourEmployeeModel(o);
                String key = worker.getId();
                if (key.isEmpty()) {
                    key = "name:" + worker.getName().trim().toLowerCase(java.util.Locale.US);
                }
                if (!uniqueWorkers.containsKey(key)) {
                    uniqueWorkers.put(key, worker);
                }
            }
            list.addAll(uniqueWorkers.values());
        } else if (!response.has("stats") && !response.has("status")) {
            throw new JSONException("Unexpected server response loading workers");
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
        return new ParsedEmployeesResult(list, totalCount, inCount, outCount);
    }

    public void fetchDepartments(Context context, DepartmentsCallback callback) {
        if (context == null) return;
        StringRequest request = new StringRequest(
                Request.Method.GET,
                ApiConfig.API_GET_DEPARTMENTS,
                raw -> {
                    if (callback == null) return;
                    try {
                        JSONObject response = extractJsonObject(raw);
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
                headers.put(ApiConfig.HEADER_X_API_KEY, ApiConfig.X_API_KEY);
                headers.put("X-API-KEY", ApiConfig.X_API_KEY);
                return headers;
            }
        };
        request.setShouldCache(false);
        request.setRetryPolicy(createRetryPolicy());
        MySingleton.getmInstance(context.getApplicationContext()).addToRequestque(request);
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

    private static String cleanQueryParam(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed) || "--".equals(trimmed)) {
            return "";
        }
        return trimmed;
    }

    public static String buildEmployeesUrl(String uid, String locationId, String deptId) {
        Uri.Builder builder = Uri.parse(ApiConfig.API_LABOUR_MANAGER).buildUpon();
        String cleanUid = cleanQueryParam(uid);
        String cleanLoc = cleanQueryParam(locationId);
        String cleanDept = cleanQueryParam(deptId);
        if (!cleanUid.isEmpty()) {
            builder.appendQueryParameter("uid", cleanUid);
        }
        if (!cleanLoc.isEmpty()) {
            builder.appendQueryParameter("location_id", cleanLoc);
        }
        if (!cleanDept.isEmpty()) {
            builder.appendQueryParameter("dept_id", cleanDept);
        }
        return builder.build().toString();
    }

    public void fetchEmployees(Context context, String uid, String locationId, String deptId, EmployeesCallback callback) {
        if (context == null) return;
        String url = buildEmployeesUrl(uid, locationId, deptId);
        android.util.Log.d("LABOUR_API", "GET " + url);

        StringRequest request = new StringRequest(
                Request.Method.GET,
                url,
                raw -> {
                    if (callback == null) return;
                    try {
                        JSONObject response = extractJsonObject(raw);
                        android.util.Log.d("LABOUR_API", "Response keys=" + response.names()
                                + " stats=" + response.optJSONObject("stats"));
                        ParsedEmployeesResult parsed = parseEmployeesResponse(response);
                        callback.onSuccess(parsed.employees, parsed.totalCount, parsed.inCount, parsed.outCount);
                    } catch (Exception e) {
                        String msg = e.getMessage();
                        callback.onError(msg != null && !msg.trim().isEmpty()
                                ? msg
                                : "Unable to load workers. Tap to retry.");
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
                headers.put(ApiConfig.HEADER_X_API_KEY, ApiConfig.X_API_KEY);
                headers.put("X-API-KEY", ApiConfig.X_API_KEY);
                return headers;
            }
        };
        request.setShouldCache(false);
        request.setRetryPolicy(createRetryPolicy());
        MySingleton.getmInstance(context.getApplicationContext()).addToRequestque(request);
    }
}

