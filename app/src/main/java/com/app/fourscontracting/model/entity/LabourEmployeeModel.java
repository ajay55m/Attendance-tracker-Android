package com.app.fourscontracting.model.entity;


import com.app.fourscontracting.model.api.ApiConfig;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Data model for a worker displayed in the native Labour Management screen.
 * Parsed directly from api_labour_manager.php JSON response.
 */
public class LabourEmployeeModel {
    private final String id;
    private final String name;
    private final String statusCode;
    private final String displayText;
    private final String siteName;
    private final String locationId;
    private final String photoUrl;
    private final boolean canIn;
    private final boolean canOut;
    private final String department;
    private final boolean hasIn;
    private final boolean hasOut;
    private final String timeIn;
    private final String timeOut;
    private final String createdByUserId;

    private static String optClean(JSONObject json, String... keys) {
        if (json == null || keys == null) return "";
        for (String key : keys) {
            if (key == null || !json.has(key) || json.isNull(key)) continue;
            String val = json.optString(key, "").trim();
            if (!val.isEmpty() && !"null".equalsIgnoreCase(val) && !"--".equals(val)) {
                return val;
            }
        }
        return "";
    }

    private static String optCleanNested(JSONObject json, String... keys) {
        String direct = optClean(json, keys);
        if (!direct.isEmpty()) return direct;
        if (json == null) return "";
        for (String nestedKey : new String[]{"employee", "worker", "labour", "labor", "user"}) {
            JSONObject nested = json.optJSONObject(nestedKey);
            if (nested != null) {
                String value = optClean(nested, keys);
                if (!value.isEmpty()) return value;
            }
        }
        return "";
    }

    private static boolean optBooleanLoose(JSONObject json, String key) {
        if (json == null || key == null) return false;
        if (json.optBoolean(key, false)) return true;
        Object value = json.opt(key);
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        if (value instanceof String) {
            String text = ((String) value).trim();
            return "1".equals(text) || "true".equalsIgnoreCase(text) || "yes".equalsIgnoreCase(text);
        }
        return false;
    }

    public LabourEmployeeModel(JSONObject json) throws JSONException {
        this.id = optCleanNested(json, "id", "empid", "emp_id", "employee_id", "employeeid", "worker_id", "labour_id", "labor_id");
        String parsedName = optCleanNested(json, "name", "first_name", "emp_name", "employee_name", "fullname", "worker_name");
        this.name = parsedName.isEmpty() ? "Employee" : parsedName;
        String attendanceDate = optCleanNested(json, "attendance_date", "punch_date", "work_date",
                "status_date", "check_in_date", "checkin_date", "time_in_date", "timein_date",
                "check_out_date", "checkout_date", "time_out_date", "timeout_date", "date");
        boolean previousDayAttendance = !attendanceDate.isEmpty()
                && AttendanceRecordModel.isDateBeforeToday(attendanceDate);
        this.statusCode = previousDayAttendance
                ? "OFF_DUTY"
                : optCleanNested(json, "status_code", "status", "attendance_status");
        this.displayText = previousDayAttendance
                ? "Not Clocked In"
                : optCleanNested(json, "display_text", "status_text", "message");
        this.siteName = previousDayAttendance
                ? ""
                : optCleanNested(json, "site_name", "location_name", "locationname", "checked_in_site", "current_site", "projname", "project_name");
        this.locationId = previousDayAttendance
                ? ""
                : optCleanNested(json, "location_id", "loc_id", "locationid", "checked_in_location_id", "site_id");
        String rawPhoto = optCleanNested(json, "photo", "photo_url", "photo_file", "image", "image_url");
        if (rawPhoto.isEmpty() && !this.id.isEmpty()) {
            rawPhoto = ApiConfig.getLabourPhotoUrl(this.id);
        } else if (!rawPhoto.isEmpty() && !rawPhoto.startsWith("http://") && !rawPhoto.startsWith("https://")) {
            if (rawPhoto.startsWith("/")) {
                rawPhoto = ApiConfig.HOST + rawPhoto;
            } else {
                rawPhoto = ApiConfig.FCM_APP + "/" + rawPhoto;
            }
        }
        if (rawPhoto.startsWith("http://")) {
            rawPhoto = rawPhoto.replace("http://", "https://");
        }
        this.photoUrl = rawPhoto;
        this.canIn = previousDayAttendance || optBooleanLoose(json, "can_in");
        this.canOut = !previousDayAttendance && optBooleanLoose(json, "can_out");
        this.department = optCleanNested(json, "department_name", "dept", "department");
        this.hasIn = !previousDayAttendance
                && (optBooleanLoose(json, "has_in") || optBooleanLoose(json, "is_in"));
        this.hasOut = !previousDayAttendance
                && (optBooleanLoose(json, "has_out") || optBooleanLoose(json, "is_out"));
        this.timeIn = previousDayAttendance
                ? ""
                : optCleanNested(json, "time_in", "timeIn", "timein", "in_time", "timein_display");
        this.timeOut = previousDayAttendance
                ? ""
                : optCleanNested(json, "time_out", "timeOut", "timeout", "out_time", "timeout_display");
        this.createdByUserId = optCleanNested(json, "created_by_user_id");
    }

    public LabourEmployeeModel(String id, String name, String statusCode, String displayText,
                               String siteName, String photoUrl, boolean canIn, boolean canOut,
                               String department) {
        this.id = id != null ? id : "";
        this.name = name != null ? name : "";
        this.statusCode = statusCode != null ? statusCode : "";
        this.displayText = displayText != null ? displayText : "";
        this.siteName = siteName != null ? siteName : "";
        this.locationId = "";
        String rawPhoto = photoUrl != null ? photoUrl.trim() : "";
        if ((rawPhoto.isEmpty() || "null".equalsIgnoreCase(rawPhoto)) && !this.id.isEmpty()) {
            rawPhoto = ApiConfig.getLabourPhotoUrl(this.id);
        } else if (!rawPhoto.isEmpty() && !rawPhoto.startsWith("http://") && !rawPhoto.startsWith("https://")) {
            if (rawPhoto.startsWith("/")) {
                rawPhoto = ApiConfig.HOST + rawPhoto;
            } else {
                rawPhoto = ApiConfig.FCM_APP + "/" + rawPhoto;
            }
        }
        if (rawPhoto.startsWith("http://")) {
            rawPhoto = rawPhoto.replace("http://", "https://");
        }
        this.photoUrl = rawPhoto;
        this.canIn = canIn;
        this.canOut = canOut;
        this.department = department != null ? department : "";
        this.hasIn = false;
        this.hasOut = false;
        this.timeIn = "";
        this.timeOut = "";
        this.createdByUserId = "";
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getStatusCode() { return statusCode; }
    public String getDisplayText() { return displayText; }
    public String getSiteName() { return siteName; }
    public String getLocationId() { return locationId; }
    public String getPhotoUrl() { return photoUrl; }
    public boolean isCanIn() { return canIn; }
    public boolean isCanOut() { return canOut; }
    public String getDepartment() { return department; }
    public boolean isHasIn() { return hasIn; }
    public boolean isHasOut() { return hasOut; }
    public String getTimeIn() { return timeIn; }
    public String getTimeOut() { return timeOut; }
    public String getCreatedByUserId() { return createdByUserId; }

    private static boolean isNegativeStatusText(String upperText) {
        return upperText.contains("NOT CLOCKED")
                || upperText.contains("NOT CHECKED")
                || upperText.contains("NOT TIME")
                || upperText.contains("NOT PUNCHED")
                || upperText.contains("NOT MARKED")
                || upperText.contains("NOT PRESENT")
                || upperText.contains("NOT COMPLETED")
                || upperText.contains("UNMARKED")
                || upperText.contains("OFF DUTY");
    }

    public boolean isClockedIn() {
        if (canOut) return true;
        String code = statusCode != null ? statusCode.trim().toUpperCase() : "";
        String text = displayText != null ? displayText.trim().toUpperCase() : "";

        if ("IN".equals(code) || "IN_HERE".equals(code) || "TIME_IN".equals(code) || "PRESENT".equals(code)) {
            return true;
        }
        if (hasIn || (!timeIn.isEmpty() && !"--".equals(timeIn) && !"--:--".equals(timeIn))) {
            return true;
        }
        if ("OFF_DUTY".equals(code) || "NOT_MARKED".equals(code) || "AVAILABLE".equals(code) || "ABSENT".equals(code)) {
            return false;
        }
        if (!isNegativeStatusText(text)
                && (text.contains("TIME IN") || text.contains("PUNCHED IN") || text.contains("CHECKED IN") || text.contains("PRESENT"))) {
            return true;
        }
        return false;
    }

    public boolean isClockedOut() {
        String code = statusCode != null ? statusCode.trim().toUpperCase() : "";
        String text = displayText != null ? displayText.trim().toUpperCase() : "";

        if ("OUT".equals(code) || "OUT_HERE".equals(code) || "TIME_OUT".equals(code) || "PUNCH_OUT".equals(code) || "COMPLETED".equals(code) || "SHIFT_FINISHED".equals(code) || "FINISHED".equals(code)) {
            return true;
        }
        if (hasOut || (!timeOut.isEmpty() && !"--".equals(timeOut) && !"--:--".equals(timeOut))) {
            return true;
        }
        if ("OFF_DUTY".equals(code) || "NOT_MARKED".equals(code) || "AVAILABLE".equals(code) || "ABSENT".equals(code)) {
            return false;
        }
        if (!isNegativeStatusText(text)
                && (text.contains("TIME OUT") || text.contains("PUNCHED OUT") || text.contains("CHECKED OUT") || text.contains("COMPLETED") || text.contains("SHIFT FINISHED") || text.contains("FINISHED"))) {
            return true;
        }
        return false;
    }
}
