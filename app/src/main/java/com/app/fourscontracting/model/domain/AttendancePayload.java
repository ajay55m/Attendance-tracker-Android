package com.app.fourscontracting.model.domain;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Attendance punch payload posted to multi-savetimein.php.
 */
public class AttendancePayload {
    public final String clientRequestId;
    public String uid = "";
    public String empid = "";
    public String moveId = "";
    public String attendId = "";
    public String timein = "";
    public String imagepath = "";
    /** Wire type: IN, OUT, or MOVE */
    public String type = "IN";
    public boolean isMovement = false;
    public String projectId = "";
    public String projname = "";
    public String locationId = "";
    public String breakHours = "";
    public int deptId = 0;
    public boolean isMock = false;
    public String mobileSessionId = "";
    public double lat = Double.NaN;
    public double lng = Double.NaN;
    public float accuracy = -1f;
    public long gpsTimeMs = 0L;
    public transient boolean isRetryAttempt = false;

    public void downscaleImageForWafBypass() {
        if (imagepath == null || imagepath.trim().isEmpty()) return;
        try {
            byte[] decoded = android.util.Base64.decode(imagepath, android.util.Base64.DEFAULT);
            if (decoded != null && decoded.length > 0) {
                android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                opts.inSampleSize = 2;
                android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(decoded, 0, decoded.length, opts);
                if (bmp != null) {
                    java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 45, baos);
                    byte[] smallerBytes = baos.toByteArray();
                    bmp.recycle();
                    imagepath = android.util.Base64.encodeToString(smallerBytes, android.util.Base64.NO_WRAP);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean isNumeric(String str) {
        if (str == null || str.trim().isEmpty()) return false;
        try {
            Double.parseDouble(str.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static String resolveProjectCode(String pId, String pName) {
        String code = "";
        if (pId != null && !pId.trim().isEmpty() && !isNumeric(pId.trim()) && !"Verified Site".equalsIgnoreCase(pId.trim())) {
            code = pId.trim();
        } else if (pName != null && !pName.trim().isEmpty() && !isNumeric(pName.trim()) && !"Verified Site".equalsIgnoreCase(pName.trim())) {
            code = pName.trim();
        }
        if (code.contains(" - ")) {
            code = code.split(" - ")[0].trim();
        }
        if (code.isEmpty() || isNumeric(code) || "Verified Site".equalsIgnoreCase(code)) {
            code = "RST";
        }
        return code;
    }

    public AttendancePayload() {
        this.clientRequestId = UUID.randomUUID().toString();
    }

    public AttendancePayload(String clientRequestId) {
        this.clientRequestId = clientRequestId != null && !clientRequestId.isEmpty()
                ? clientRequestId
                : UUID.randomUUID().toString();
    }

    /** Returns null when the payload is safe to send, otherwise a user-facing reason. */
    public String validate() {
        if (isBlankId(empid) && isBlankId(uid)) {
            return "Employee ID missing. Please log in again.";
        }
        if (com.app.fourscontracting.controller.util.Constants.STRICT_ID_VALIDATION) {
            if (isBlankId(locationId)) return "Site location missing. Verify your site and retry.";
            if (deptId <= 0) return "Department missing. Please log in again.";
        }
        return null;
    }

    private static boolean isBlankId(String s) {
        return s == null || s.trim().isEmpty() || "0".equals(s.trim());
    }

    public Map<String, String> toFormParams() {
        Map<String, String> params = new HashMap<>();
        String empVal = nullToEmpty(empid);
        String uidVal = nullToEmpty(uid);
        String moveVal = nullToEmpty(moveId);
        String attendVal = nullToEmpty(attendId);

        // Target worker ID (e.g. "43") must be sent as empid, emp_id, employee_id, eid.
        // Supervisor manager ID (e.g. "85") must be sent as uid, userid, user_id, subadmin_id, manager_uid.
        String targetWorkerId = !empVal.isEmpty() ? empVal : uidVal;
        String managerIdVal = !uidVal.isEmpty() ? uidVal : targetWorkerId;

        // User / Supervisor performing the action (userid in DB)
        params.put("uid", managerIdVal);
        params.put("userid", managerIdVal);
        params.put("user_id", managerIdVal);
        params.put("subadmin_id", managerIdVal);
        params.put("manager_uid", managerIdVal);
        params.put("manager_id", managerIdVal);

        // Employee whose attendance is being recorded (empid in DB)
        params.put("empid", targetWorkerId);
        params.put("emp_id", targetWorkerId);
        params.put("employee_id", targetWorkerId);
        params.put("eid", targetWorkerId);

        if (!attendVal.isEmpty()) {
            params.put("attend_id", attendVal);
            params.put("attendance_id", attendVal);
            params.put("attendance_record_id", attendVal);
        }

        if (!moveVal.isEmpty()) {
            params.put("move_id", moveVal);
            params.put("moveid", moveVal);
            params.put("movement_id", moveVal);
        }

        if (!attendVal.isEmpty()) {
            params.put("id", attendVal);
        } else if (!moveVal.isEmpty()) {
            params.put("id", moveVal);
        }

        params.put("timein", nullToEmpty(timein));
        params.put("timeout", nullToEmpty(timein));
        params.put("out_time", nullToEmpty(timein));
        // Legacy PHP expects IN/OUT. Movement OUT must stay OUT (not forced to IN).
        String wireType;
        if (type != null && type.equalsIgnoreCase("OUT")) {
            wireType = "OUT";
        } else if (isMovement) {
            wireType = "IN";
        } else if (type != null && type.equalsIgnoreCase("IN")) {
            wireType = "IN";
        } else {
            wireType = "IN";
        }

        String imgPathVal = nullToEmpty(imagepath);
        params.put("imagepath", imgPathVal);
        params.put("photo", imgPathVal);

        if ("OUT".equalsIgnoreCase(wireType)) {
            params.put("out_photo", imgPathVal);
            params.put("photo_out", imgPathVal);
            if (isMovement) {
                params.put("move_out_photo", imgPathVal);
            }
        } else {
            params.put("in_photo", imgPathVal);
            params.put("photo_in", imgPathVal);
            if (isMovement) {
                params.put("move_in_photo", imgPathVal);
            }
        }

        params.put("type", wireType);
        params.put("is_movement", isMovement ? "1" : "0");
        if (isMovement) {
            params.put("action_type", "OUT".equals(wireType) ? "MOVE_OUT" : "MOVE");
            params.put("move_type", "OUT".equals(wireType) ? "OUT" : "IN");
        } else {
            params.put("action_type", wireType);
        }

        if ("OUT".equalsIgnoreCase(wireType)) {
            params.put("action", "checkout");
            params.put("checkout", "1");
            params.put("checkout_type", isMovement ? "movement" : "attendance");
            params.put("out_time", nullToEmpty(timein));
            params.put("time_out", nullToEmpty(timein));
        }

        String effectiveProjectCode = resolveProjectCode(projectId, projname);
        params.put("project_id", effectiveProjectCode);
        params.put("project_code", effectiveProjectCode);
        String effProjName = !nullToEmpty(projname).isEmpty() ? projname : effectiveProjectCode;
        if (effProjName.contains(" - ")) {
            effProjName = effProjName.split(" - ")[0].trim();
        }
        params.put("projname", effProjName);
        params.put("projectname", effectiveProjectCode);
        params.put("departmentid", effectiveProjectCode);
        params.put("projectid", effectiveProjectCode);

        int effectiveDept = Math.max(deptId, 0);
        params.put("dept_id", String.valueOf(effectiveDept));
        params.put("department_id", String.valueOf(effectiveDept));
        params.put("is_mock", isMock ? "1" : "0");
        if (mobileSessionId != null && !mobileSessionId.isEmpty()) {
            params.put("mobile_session_id", mobileSessionId);
        }

        String loc = nullToEmpty(locationId);
        params.put("location_id", loc);
        params.put("locationid", loc);
        params.put("loc_id", loc);
        params.put("matched_loc_id", loc);

        params.put("break_hours", nullToEmpty(breakHours));
        params.put("client_request_id", clientRequestId);

        // Server GPS check fields
        if (!Double.isNaN(lat) && !Double.isNaN(lng)) {
            params.put("lat", String.valueOf(lat));
            params.put("lng", String.valueOf(lng));
            params.put("latitude", String.valueOf(lat));
            params.put("longitude", String.valueOf(lng));
        }
        if (accuracy >= 0f) {
            params.put("accuracy", String.valueOf(accuracy));
            params.put("gps_accuracy", String.valueOf(accuracy));
        }
        if (gpsTimeMs > 0L) {
            params.put("gps_time", String.valueOf(gpsTimeMs));
        }
        return params;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("client_request_id", clientRequestId);
        o.put("uid", nullToEmpty(uid));
        o.put("empid", nullToEmpty(empid));
        o.put("move_id", nullToEmpty(moveId));
        o.put("attend_id", nullToEmpty(attendId));
        o.put("timein", nullToEmpty(timein));
        o.put("imagepath", nullToEmpty(imagepath));
        o.put("type", nullToEmpty(type));
        o.put("is_movement", isMovement);
        o.put("project_id", nullToEmpty(projectId));
        o.put("projname", nullToEmpty(projname));
        o.put("location_id", nullToEmpty(locationId));
        o.put("break_hours", nullToEmpty(breakHours));
        o.put("dept_id", deptId);
        o.put("is_mock", isMock);
        o.put("mobile_session_id", nullToEmpty(mobileSessionId));
        if (!Double.isNaN(lat)) o.put("lat", lat);
        if (!Double.isNaN(lng)) o.put("lng", lng);
        if (accuracy >= 0f) o.put("accuracy", accuracy);
        if (gpsTimeMs > 0L) o.put("gps_time", gpsTimeMs);
        return o;
    }

    public static AttendancePayload fromJson(JSONObject o) {
        AttendancePayload p = new AttendancePayload(o.optString("client_request_id", ""));
        p.uid = o.optString("uid", "");
        p.empid = o.optString("empid", "");
        p.moveId = o.optString("move_id", o.optString("moveid", ""));
        p.attendId = o.optString("attend_id", o.optString("attendance_id", ""));
        p.timein = o.optString("timein", "");
        p.imagepath = o.optString("imagepath", "");
        p.type = o.optString("type", "IN");
        p.isMovement = o.optBoolean("is_movement", false);
        p.projectId = o.optString("project_id", "");
        p.projname = o.optString("projname", "");
        p.locationId = o.optString("location_id", "");
        p.breakHours = o.optString("break_hours", "");
        p.deptId = o.optInt("dept_id", 0);
        p.isMock = o.optBoolean("is_mock", false);
        p.mobileSessionId = o.optString("mobile_session_id", "");
        if (o.has("lat")) p.lat = o.optDouble("lat", Double.NaN);
        if (o.has("lng")) p.lng = o.optDouble("lng", Double.NaN);
        if (o.has("accuracy")) p.accuracy = (float) o.optDouble("accuracy", -1);
        if (o.has("gps_time")) p.gpsTimeMs = o.optLong("gps_time", 0L);
        return p;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
