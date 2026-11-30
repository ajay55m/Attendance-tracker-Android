package com.app.fourscontracting;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

/**
 * Single place for app session: verified site + selected project.
 * Backed by existing "AppPrefs" keys (no migration break).
 */
public final class SessionPrefs {

    public static final String PREFS_NAME = "AppPrefs";
    public static final long LOCATION_SESSION_MS = 24L * 60 * 60 * 1000;
    public static final long VERIFY_TOKEN_MS = 5L * 60 * 1000;

    private static final String KEY_LOCATION_ID = "last_verified_location_id";
    private static final String KEY_LOCATION_TIME = "last_verification_timestamp";
    private static final String KEY_TOKEN = "location_verification_token";
    private static final String KEY_TOKEN_TIME = "location_verification_timestamp";
    private static final String KEY_PROJECT_ID = "selected_project_id";
    private static final String KEY_PROJECT_NAME = "selected_project_name";
    private static final String KEY_BREAK_HOURS = "selected_project_break_hours";
    private static final String KEY_BOQ_NAME = "selected_project_boq_name";

    private static final String KEY_PROJECT_CACHE = "cached_assigned_projects_json";
    private static final String KEY_PROJECT_CACHE_TIME = "cached_assigned_projects_time";
    private static final String KEY_LAST_DEPT_ID = "last_selected_department_id";
    public static final long PROJECT_CACHE_MS = 30L * 60 * 1000; // 30 minutes

    private final SharedPreferences prefs;
    private final Context appContext;

    public SessionPrefs(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public SharedPreferences raw() {
        return prefs;
    }

    public String getLastSelectedDepartmentId() {
        return prefs.getString(KEY_LAST_DEPT_ID, "");
    }

    public void saveLastSelectedDepartmentId(String deptId) {
        prefs.edit().putString(KEY_LAST_DEPT_ID, deptId != null ? deptId : "").apply();
    }

    public void saveLocationId(String locationId) {
        prefs.edit().putString(KEY_LOCATION_ID, locationId != null ? locationId : "").apply();
    }

    public String getLocationId() {
        return prefs.getString(KEY_LOCATION_ID, "");
    }

    public long getLocationVerifiedAt() {
        return prefs.getLong(KEY_LOCATION_TIME, 0L);
    }

    public boolean isLocationSessionValid() {
        String id = getLocationId();
        if (TextUtils.isEmpty(id) || "0".equals(id)) return false;
        long verifiedAt = getLocationVerifiedAt();
        if (verifiedAt <= 0L) return false;
        long now = System.currentTimeMillis();
        long age = now - verifiedAt;
        if (age < -60000L || age > LOCATION_SESSION_MS) return false;
        if (age >= -60000L && age <= 4L * 60 * 60 * 1000) return true;
        return isSameCalendarDay(verifiedAt, now);
    }

    public static boolean isSameCalendarDay(long time1, long time2) {
        if (time1 <= 0 || time2 <= 0) return false;
        java.util.Calendar cal1 = java.util.Calendar.getInstance();
        cal1.setTimeInMillis(time1);
        java.util.Calendar cal2 = java.util.Calendar.getInstance();
        cal2.setTimeInMillis(time2);
        return cal1.get(java.util.Calendar.YEAR) == cal2.get(java.util.Calendar.YEAR)
                && cal1.get(java.util.Calendar.DAY_OF_YEAR) == cal2.get(java.util.Calendar.DAY_OF_YEAR);
    }

    public String getProjectId() {
        return prefs.getString(KEY_PROJECT_ID, "");
    }

    public String getProjectName() {
        return prefs.getString(KEY_PROJECT_NAME, "");
    }

    public String getBoqName() {
        return prefs.getString(KEY_BOQ_NAME, "");
    }

    public String getBreakHours() {
        String v = prefs.getString(KEY_BREAK_HOURS, "");
        if (v == null || "EMPTY_IN_PREFS".equals(v) || "null".equalsIgnoreCase(v)) {
            return "";
        }
        return v;
    }

    public String getVerificationToken() {
        return prefs.getString(KEY_TOKEN, "");
    }

    public boolean isVerificationTokenValid(String intentToken) {
        if (intentToken == null || intentToken.isEmpty()) return false;
        String saved = getVerificationToken();
        if (!intentToken.equals(saved)) return false;
        long age = System.currentTimeMillis() - prefs.getLong(KEY_TOKEN_TIME, 0L);
        return age >= 0 && age <= VERIFY_TOKEN_MS;
    }

    public String issueFreshVerificationToken() {
        String token = java.util.UUID.randomUUID().toString();
        prefs.edit()
                .putString(KEY_TOKEN, token)
                .putLong(KEY_TOKEN_TIME, System.currentTimeMillis())
                .apply();
        return token;
    }

    /** After successful GPS match — locks site for 24h and issues 5‑min punch token. */
    public void saveVerifiedLocation(String locationId, String locationName, String secureToken) {
        long now = System.currentTimeMillis();
        String validId = (locationId != null && !locationId.trim().isEmpty())
                ? locationId.trim()
                : getProjectId();
        if (TextUtils.isEmpty(validId)) {
            validId = "1";
        }
        prefs.edit()
                .putString(KEY_TOKEN, secureToken != null ? secureToken : "")
                .putLong(KEY_TOKEN_TIME, now)
                .putString(KEY_LOCATION_ID, validId)
                .putLong(KEY_LOCATION_TIME, now)
                .apply();

        if (locationName != null && !locationName.trim().isEmpty()) {
            new UserLocalStore(appContext).storeUserLocationData(new UserLocation(locationName.trim()));
        }
    }

    public void saveProject(String projectId, String projectName, String breakHours) {
        saveProject(projectId, projectName, breakHours, "");
    }

    public void saveProject(String projectId, String projectName, String breakHours, String boqName) {
        prefs.edit()
                .putString(KEY_PROJECT_ID, projectId != null ? projectId : "")
                .putString(KEY_PROJECT_NAME, projectName != null ? projectName : "")
                .putString(KEY_BREAK_HOURS, breakHours != null ? breakHours : "")
                .putString(KEY_BOQ_NAME, boqName != null ? boqName : "")
                .apply();
        appContext.getSharedPreferences("userDetails", Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PROJECT_ID, projectId != null ? projectId : "")
                .apply();
    }

    public void clearVerificationToken() {
        prefs.edit()
                .remove(KEY_TOKEN)
                .remove(KEY_TOKEN_TIME)
                .apply();
    }

    public void saveProjectListCache(java.util.List<Project> projects) {
        if (projects == null) return;
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (Project p : projects) {
                if (p == null) continue;
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("id", p.id != null ? p.id : "");
                o.put("name", p.name != null ? p.name : "");
                o.put("break_hours", p.breakHours != null ? p.breakHours : "");
                o.put("boq_count", p.boqCount);
                if (p.boqs != null && !p.boqs.isEmpty()) {
                    org.json.JSONArray bArr = new org.json.JSONArray();
                    for (Project.Boq b : p.boqs) {
                        if (b == null) continue;
                        org.json.JSONObject bo = new org.json.JSONObject();
                        bo.put("id", b.id);
                        bo.put("boq_name", b.boqName != null ? b.boqName : "");
                        bo.put("task_name", b.taskName != null ? b.taskName : "");
                        bArr.put(bo);
                    }
                    o.put("boqs", bArr);
                }
                arr.put(o);
            }
            prefs.edit()
                    .putString(KEY_PROJECT_CACHE, arr.toString())
                    .putLong(KEY_PROJECT_CACHE_TIME, System.currentTimeMillis())
                    .apply();
        } catch (Exception ignored) {
        }
    }

    public void clearProjectCache() {
        prefs.edit().remove(KEY_PROJECT_CACHE).remove(KEY_PROJECT_CACHE_TIME).apply();
    }

    public static boolean isStaleLegacyProject(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase().trim();
        return lower.contains("dlf") || lower.contains("embassy") || lower.contains("embbasy")
                || lower.contains("l&t - manapakkam") || lower.contains("pon pure chemical")
                || lower.contains("raheja-") || lower.contains("rajapushpa") || lower.contains("rmz project");
    }

    public java.util.List<Project> getCachedProjectList() {
        return getCachedProjectList(true);
    }

    public java.util.List<Project> getCachedProjectList(boolean allowStale) {
        java.util.List<Project> out = new java.util.ArrayList<>();
        if (!allowStale) {
            long age = System.currentTimeMillis() - prefs.getLong(KEY_PROJECT_CACHE_TIME, 0L);
            if (age < 0 || age > PROJECT_CACHE_MS) return out;
        }
        String raw = prefs.getString(KEY_PROJECT_CACHE, "");
        if (TextUtils.isEmpty(raw)) return out;
        boolean hadStale = false;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "");
                if (name.isEmpty() || isStaleLegacyProject(name)) {
                    if (isStaleLegacyProject(name)) hadStale = true;
                    continue;
                }
                Project p = new Project(o.optString("id", ""), name, o.optString("break_hours", ""));
                p.boqCount = o.optInt("boq_count", 0);
                org.json.JSONArray bArr = o.optJSONArray("boqs");
                if (bArr != null) {
                    for (int j = 0; j < bArr.length(); j++) {
                        org.json.JSONObject bo = bArr.optJSONObject(j);
                        if (bo != null) {
                            p.boqs.add(new Project.Boq(
                                bo.optInt("id"),
                                bo.optString("boq_name"),
                                bo.optString("task_name")
                            ));
                        }
                    }
                }
                out.add(p);
            }
            if (hadStale && out.isEmpty()) {
                clearProjectCache();
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static final String KEY_CACHED_SITE_LOCATIONS = "cached_site_locations_json";

    public void saveCachedSiteLocations(java.util.List<LocationModel> locations) {
        if (locations == null || locations.isEmpty()) return;
        try {
            com.google.gson.Gson gson = new com.google.gson.Gson();
            String json = gson.toJson(locations);
            prefs.edit().putString(KEY_CACHED_SITE_LOCATIONS, json).apply();
        } catch (Exception ignored) {}
    }

    public java.util.List<LocationModel> getCachedSiteLocations() {
        java.util.List<LocationModel> list = new java.util.ArrayList<>();
        String json = prefs.getString(KEY_CACHED_SITE_LOCATIONS, "");
        if (TextUtils.isEmpty(json)) return list;
        try {
            com.google.gson.Gson gson = new com.google.gson.Gson();
            java.lang.reflect.Type type = new com.google.gson.reflect.TypeToken<java.util.List<LocationModel>>(){}.getType();
            java.util.List<LocationModel> parsed = gson.fromJson(json, type);
            if (parsed != null) list.addAll(parsed);
        } catch (Exception ignored) {}
        return list;
    }
}
