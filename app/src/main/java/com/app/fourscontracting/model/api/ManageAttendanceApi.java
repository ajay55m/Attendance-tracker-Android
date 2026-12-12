package com.app.fourscontracting.model.api;


import com.app.fourscontracting.model.entity.AllocatedProjectModel;
import com.app.fourscontracting.model.entity.AttendanceRecordModel;
import com.app.fourscontracting.model.entity.MoveRecordModel;
import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.android.volley.Request;
import com.android.volley.toolbox.JsonObjectRequest;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ManageAttendanceApi {

    private static final String TAG = "ManageAttendanceApi";

    public interface FeedCallback {
        void onSuccess(String userName,
                       List<AllocatedProjectModel> allocatedProjects,
                       List<AttendanceRecordModel> attendanceRecords,
                       List<MoveRecordModel> moveRecords);
        void onError(String message);
    }

    public interface BreakUpdateCallback {
        void onSuccess(int updatedBreakMinutes);
        void onError(String message);
    }

    public void fetchFeed(Context context, String uid, String projid,
                          String day, String month, String year,
                          FeedCallback callback) {
        fetchFeed(context, uid, projid, day, month, year, true, callback);
    }

    public void fetchFeed(Context context, String uid, String projid,
                          String day, String month, String year,
                          boolean isManageMode,
                          FeedCallback callback) {
        com.app.fourscontracting.model.session.SessionManager session = new com.app.fourscontracting.model.session.SessionManager(context);
        String sUid = (uid != null && !uid.isEmpty()) ? uid : String.valueOf(session.getUid());

        Uri.Builder builder = Uri.parse(ApiConfig.API_MANAGE_ATTENDANCE).buildUpon();
        if (sUid != null && !sUid.isEmpty() && !"0".equals(sUid)) {
            builder.appendQueryParameter("uid", sUid);
        }

        String targetProj = (projid != null && !projid.isEmpty()) ? projid : "all";
        builder.appendQueryParameter("projname", targetProj);

        if (day != null && !day.isEmpty()) {
            builder.appendQueryParameter("f_day", day);
        }
        if (month != null && !month.isEmpty()) {
            builder.appendQueryParameter("f_month", month);
        }
        if (year != null && !year.isEmpty()) {
            builder.appendQueryParameter("f_year", year);
        }

        if (isManageMode) {
            builder.appendQueryParameter("mode", "manage");
        } else {
            int sEmpId = session.getEmpId();
            if (sEmpId > 0) {
                builder.appendQueryParameter("empid", String.valueOf(sEmpId));
            }
            int sDeptId = session.getDeptId();
            if (sDeptId > 0) {
                builder.appendQueryParameter("dept_id", String.valueOf(sDeptId));
            }
            int sLocId = session.getLocationId();
            if (sLocId <= 0 && context != null) {
                com.app.fourscontracting.model.session.SessionPrefs sp = new com.app.fourscontracting.model.session.SessionPrefs(context);
                try {
                    sLocId = Integer.parseInt(sp.getLocationId());
                } catch (Exception ignored) {}
            }
            if (sLocId > 0) {
                builder.appendQueryParameter("location_id", String.valueOf(sLocId));
            }
        }

        String url = builder.build().toString();

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET,
                url,
                null,
                response -> {
                    if (callback == null) return;
                    try {
                        if (response == null || !"success".equalsIgnoreCase(response.optString("status", ""))) {
                            callback.onError(response != null ? response.optString("message", "Failed to fetch attendance data") : "Empty response from server");
                            return;
                        }

                        String userName = response.optString("user_name", "User");

                        // Parse allocated projects
                        List<AllocatedProjectModel> projects = new ArrayList<>();
                        JSONArray projArray = response.optJSONArray("allocated_projects");
                        if (projArray == null) {
                            projArray = response.optJSONArray("projects");
                        }
                        if (projArray != null) {
                            for (int i = 0; i < projArray.length(); i++) {
                                JSONObject pObj = projArray.optJSONObject(i);
                                if (pObj != null) {
                                    projects.add(new AllocatedProjectModel(
                                            pObj.optString("id", ""),
                                            pObj.optString("projname", "")
                                    ));
                                }
                            }
                        }

                        // Build photo URL map from move_records
                        Map<String, String> inPhotoMap = new HashMap<>();
                        Map<String, String> outPhotoMap = new HashMap<>();
                        JSONArray moveArrForPhotos = response.optJSONArray("move_records");
                        if (moveArrForPhotos != null) {
                            for (int m = 0; m < moveArrForPhotos.length(); m++) {
                                JSONObject mObj = moveArrForPhotos.optJSONObject(m);
                                if (mObj == null) continue;
                                String mAttId = optCleanString(mObj, "attendance_id", "attend_id");
                                String mEmpId = optCleanString(mObj, "employee_id", "empid");
                                String inPhotoName = optCleanString(mObj, "in_photo_file_name", "in_photo", "photo_in");
                                String outPhotoName = optCleanString(mObj, "out_photo_file_name", "out_photo", "photo_out");
                                int moveId = mObj.optInt("move_id", mObj.optInt("shift_id", 0));

                                if (!inPhotoName.isEmpty() && moveId > 0) {
                                    String inUrl = ApiConfig.FCM_APP + "/view_attendance_img.php?move_id=" + moveId + "&type=in&source=hrms";
                                    if (!mAttId.isEmpty()) inPhotoMap.put(mAttId, inUrl);
                                    if (!mEmpId.isEmpty()) inPhotoMap.put("emp_" + mEmpId, inUrl);
                                }
                                if (!outPhotoName.isEmpty() && moveId > 0) {
                                    String outUrl = ApiConfig.FCM_APP + "/view_attendance_img.php?move_id=" + moveId + "&type=out&source=hrms";
                                    if (!mAttId.isEmpty()) outPhotoMap.put(mAttId, outUrl);
                                    if (!mEmpId.isEmpty()) outPhotoMap.put("emp_" + mEmpId, outUrl);
                                }
                            }
                        }

                        // Parse attendance records without duplicates
                        // Extract query / response date for date-based restriction
                        String apiDate = optCleanString(response, "date", "attendance_date");
                        if (apiDate.isEmpty() && year != null && month != null && day != null && !year.trim().isEmpty() && !month.trim().isEmpty() && !day.trim().isEmpty()) {
                            apiDate = String.format(Locale.US, "%s-%s-%s", year.trim(), month.trim(), day.trim());
                        }

                        // Parse attendance records without duplicates
                        List<AttendanceRecordModel> attendanceRecords = new ArrayList<>();
                        java.util.Set<String> seenRecordKeys = new java.util.HashSet<>();

                        // 1. FIRST parse supervisor's self attendance ("own_attendance" JSON object) as authoritative Shift 1 only if not in manage mode
                        JSONObject ownObj = response.optJSONObject("own_attendance");
                        if (!isManageMode && ownObj != null && ownObj.length() > 0) {
                            String attendIdVal = optCleanString(ownObj, "attend_id", "attendance_id");
                            String timeInVal = optCleanString(ownObj, "timein", "time_in", "in_time");
                            String timeOutVal = optCleanString(ownObj, "timeout", "time_out", "out_time");
                            String projNameVal = optCleanString(ownObj, "projname", "project_name", "location_name");
                            String uIdVal = optCleanString(ownObj, "userid", "user_id", "uid");
                            String eIdVal = optCleanString(ownObj, "empid", "emp_id", "employee_id");
                            String idVal = optCleanString(ownObj, "id");

                            if (attendIdVal.isEmpty()) {
                                attendIdVal = idVal;
                            }
                            if (uIdVal.isEmpty()) {
                                uIdVal = !uid.isEmpty() ? uid : "";
                            }
                            if (eIdVal.isEmpty()) {
                                if (session != null && session.getEmpId() > 0) {
                                    eIdVal = String.valueOf(session.getEmpId());
                                } else {
                                    eIdVal = !uIdVal.isEmpty() ? uIdVal : uid;
                                }
                            }
                            if (uIdVal.isEmpty()) {
                                uIdVal = eIdVal;
                            }
                            String nameVal = optCleanString(ownObj, "first_name", "emp_name", "name");
                            if (nameVal.isEmpty()) {
                                String sName = session != null ? session.getEmpName() : null;
                                if (sName == null || sName.isEmpty()) sName = session != null ? session.getUsername() : null;
                                if (sName != null && !sName.isEmpty()) {
                                    nameVal = sName;
                                } else {
                                    nameVal = userName;
                                }
                            }

                            String dedupKey = (!attendIdVal.isEmpty()) ? ("att_" + attendIdVal) : ("emp_" + eIdVal);
                            if (!seenRecordKeys.contains(dedupKey) && (!attendIdVal.isEmpty() || !timeInVal.isEmpty())) {
                                seenRecordKeys.add(dedupKey);
                                if (!attendIdVal.isEmpty()) seenRecordKeys.add("att_" + attendIdVal);
                                if (!eIdVal.isEmpty()) seenRecordKeys.add("emp_" + eIdVal);

                                String inPhoto = optCleanString(ownObj, "in_photo_url", "in_photo", "photo_in", "in_image", "timein_photo", "time_in_photo", "photo", "photo_url");
                                String outPhoto = optCleanString(ownObj, "out_photo_url", "out_photo", "photo_out", "out_image", "timeout_photo", "time_out_photo");
                                if (inPhoto.isEmpty() && inPhotoMap.containsKey(attendIdVal)) {
                                    inPhoto = inPhotoMap.get(attendIdVal);
                                }
                                if (outPhoto.isEmpty() && outPhotoMap.containsKey(attendIdVal)) {
                                    outPhoto = outPhotoMap.get(attendIdVal);
                                }
                                int ownShiftNo = ownObj.optInt("shift_no", 1);
                                String ownDate = optCleanString(ownObj, "date", "attendance_date", "punch_date", "created_date");
                                if (ownDate.isEmpty()) ownDate = apiDate;

                                AttendanceRecordModel ownModel = new AttendanceRecordModel(
                                        attendIdVal,
                                        uIdVal,
                                        eIdVal,
                                        nameVal,
                                        projNameVal,
                                        timeInVal,
                                        timeOutVal,
                                        ownObj.optInt("break_hours", 0),
                                        ownObj.optBoolean("has_in", !timeInVal.isEmpty() && !"--".equals(timeInVal)),
                                        ownObj.optBoolean("has_out", !timeOutVal.isEmpty() && !"--".equals(timeOutVal)),
                                        inPhoto,
                                        outPhoto,
                                        ownShiftNo,
                                        ownDate
                                );
                                ownModel.setLocationId(optCleanString(ownObj, "location_id", "loc_id", "locationid", "matched_loc_id"));
                                ownModel.setLocationName(optCleanString(ownObj, "location_name", "locationname", "loc_name", "site_name"));
                                ownModel.setLocationBreakHours(optNullableInteger(ownObj, "location_break_hours"));
                                ownModel.setEmpNo(optCleanString(ownObj, "employee_number", "emp_no", "employee_no"));
                                attendanceRecords.add(ownModel);
                            }
                        }

                        // 2. THEN parse attendance records array (records or data)
                        JSONArray recArray = response.optJSONArray("records");
                        if (recArray == null || recArray.length() == 0) {
                            recArray = response.optJSONArray("data");
                        }
                        if (recArray != null) {
                            for (int i = 0; i < recArray.length(); i++) {
                                JSONObject rObj = recArray.optJSONObject(i);
                                if (rObj != null) {
                                    String attendIdVal = optCleanString(rObj, "attend_id", "attendance_id", "attendance_record_id", "attendanceid", "record_id");
                                    String empIdVal = resolveWorkerId(rObj, uid);
                                    String userIdVal = optCleanString(rObj, "userid", "user_id", "subadmin_id", "manager_uid", "manager_id", "supervisor_id");
                                    String createdByUserIdVal = optCleanNestedString(rObj, "created_by_user_id");
                                    String uidVal = optCleanString(rObj, "uid");
                                    String idVal = optCleanString(rObj, "id");

                                    if (attendIdVal.isEmpty() && !idVal.isEmpty()) {
                                        attendIdVal = idVal;
                                    }

                                    if (userIdVal.isEmpty()) {
                                        userIdVal = !uidVal.isEmpty() ? uidVal : "";
                                    }

                                    String firstNameVal = optCleanString(rObj, "first_name", "emp_name", "name", "employee_name", "username");
                                    String empNum = optCleanString(rObj, "employee_number", "emp_no", "employee_no");
                                    if (firstNameVal.isEmpty()) {
                                        if (!empNum.isEmpty()) {
                                            firstNameVal = "Worker #" + empNum;
                                        } else if (!empIdVal.isEmpty()) {
                                            firstNameVal = "Worker #" + empIdVal;
                                        } else {
                                            firstNameVal = "Worker";
                                        }
                                    } else if (!empNum.isEmpty() && !firstNameVal.contains(empNum)) {
                                        firstNameVal = firstNameVal + " (" + empNum + ")";
                                    }
                                    String projNameVal = optCleanString(rObj, "projname", "project_name", "project", "location_name");
                                    String timeInVal = optCleanString(rObj, "timein", "time_in", "in_time");
                                    String timeOutVal = optCleanString(rObj, "timeout", "time_out", "out_time");

                                    boolean hasIn = optCleanBoolean(rObj, "has_in", timeInVal);
                                    boolean hasOut = optCleanBoolean(rObj, "has_out", timeOutVal);

                                    // Skip envelope summary objects that lack actual punch times
                                    if (timeInVal.isEmpty() && timeOutVal.isEmpty() && !hasIn && !hasOut) {
                                        continue;
                                    }

                                    String inPhoto = optCleanString(rObj, "in_photo_url", "in_photo", "photo_in", "in_image", "timein_photo", "time_in_photo");
                                    String outPhoto = optCleanString(rObj, "out_photo_url", "out_photo", "photo_out", "out_image", "timeout_photo", "time_out_photo");

                                    if (inPhoto.isEmpty()) {
                                        if (inPhotoMap.containsKey(attendIdVal)) inPhoto = inPhotoMap.get(attendIdVal);
                                        else if (inPhotoMap.containsKey("emp_" + empIdVal)) inPhoto = inPhotoMap.get("emp_" + empIdVal);
                                    }
                                    if (outPhoto.isEmpty()) {
                                        if (outPhotoMap.containsKey(attendIdVal)) outPhoto = outPhotoMap.get(attendIdVal);
                                        else if (outPhotoMap.containsKey("emp_" + empIdVal)) outPhoto = outPhotoMap.get("emp_" + empIdVal);
                                    }

                                    String dedupKey = (!attendIdVal.isEmpty()) ? ("att_" + attendIdVal) : ("emp_" + empIdVal);
                                    if (seenRecordKeys.contains(dedupKey)) {
                                        continue;
                                    }
                                    seenRecordKeys.add(dedupKey);
                                    if (!attendIdVal.isEmpty()) seenRecordKeys.add("att_" + attendIdVal);
                                    if (!empIdVal.isEmpty()) seenRecordKeys.add("emp_" + empIdVal);

                                    int shiftNoVal = rObj.optInt("shift_no", rObj.optInt("shift", 1));
                                    String recordDate = optCleanString(rObj, "date", "attendance_date", "punch_date", "created_date");
                                    if (recordDate.isEmpty()) recordDate = apiDate;

                                    AttendanceRecordModel recModel = new AttendanceRecordModel(
                                            attendIdVal,
                                            userIdVal,
                                            empIdVal,
                                            firstNameVal,
                                            projNameVal,
                                            timeInVal,
                                            timeOutVal,
                                            rObj.optInt("break_hours", 0),
                                            hasIn,
                                            hasOut,
                                            inPhoto,
                                            outPhoto,
                                            shiftNoVal,
                                            recordDate
                                    );
                                    recModel.setLocationId(optCleanString(rObj, "location_id", "loc_id", "locationid", "matched_loc_id", "site_id"));
                                    recModel.setLocationName(optCleanString(rObj, "location_name", "locationname", "loc_name", "site_name"));
                                    recModel.setLocationBreakHours(optNullableInteger(rObj, "location_break_hours"));
                                    recModel.setEmpNo(empNum);
                                    recModel.setCreatedByUserId(createdByUserIdVal);
                                    attendanceRecords.add(recModel);
                                }
                            }
                        }

                        // Integrate punch in records from move_records if not already in attendanceRecords
                        if (moveArrForPhotos != null) {
                            for (int m = 0; m < moveArrForPhotos.length(); m++) {
                                JSONObject mObj = moveArrForPhotos.optJSONObject(m);
                                if (mObj == null) continue;
                                String mAttId = optCleanString(mObj, "attendance_id", "attend_id");
                                String mEmpId = optCleanString(mObj, "employee_id", "empid");
                                String dedupKey = !mAttId.isEmpty() ? ("att_" + mAttId) : ("emp_" + mEmpId);
                                if (!seenRecordKeys.contains(dedupKey) && (!mAttId.isEmpty() || !mEmpId.isEmpty())) {
                                    seenRecordKeys.add(dedupKey);
                                    if (!mAttId.isEmpty()) seenRecordKeys.add("att_" + mAttId);
                                    if (!mEmpId.isEmpty()) seenRecordKeys.add("emp_" + mEmpId);

                                    String fName = optCleanString(mObj, "first_name", "emp_name", "name", "employee_name");
                                    String pName = optCleanString(mObj, "projname", "project_name", "location_name");
                                    String tIn = optCleanString(mObj, "in_time", "timein", "time_in");
                                    String tOut = optCleanString(mObj, "out_time", "timeout", "time_out");
                                    boolean hIn = optCleanBoolean(mObj, "has_in", tIn);
                                    boolean hOut = optCleanBoolean(mObj, "has_out", tOut);
                                    if (tIn.isEmpty() && tOut.isEmpty() && !hIn && !hOut) {
                                        continue;
                                    }
                                    int mId = mObj.optInt("move_id", mObj.optInt("shift_id", 0));
                                    int mShiftNo = mObj.optInt("shift_no", mObj.optInt("shift", 2));
                                    String inP = "";
                                    String outP = "";
                                    if (!mAttId.isEmpty()) {
                                        inP = ApiConfig.attendancePhotoUrl(optCleanString(mObj, "in_photo_url"), mAttId, mShiftNo, "in");
                                        outP = ApiConfig.attendancePhotoUrl(optCleanString(mObj, "out_photo_url"), mAttId, mShiftNo, "out");
                                    } else if (mId > 0) {
                                        inP = ApiConfig.FCM_APP + "/view_attendance_img.php?move_id=" + mId + "&type=in&source=hrms";
                                        outP = ApiConfig.FCM_APP + "/view_attendance_img.php?move_id=" + mId + "&type=out&source=hrms";
                                    }
                                    String moveDate = optCleanString(mObj, "attendance_date", "date", "punch_date", "created_date");
                                    if (moveDate.isEmpty()) moveDate = apiDate;

                                    AttendanceRecordModel moveAttModel = new AttendanceRecordModel(
                                            mAttId,
                                            uid,
                                            mEmpId,
                                            fName,
                                            pName,
                                            tIn,
                                            tOut,
                                            mObj.optInt("break_hours", 0),
                                            hIn,
                                            hOut,
                                            inP,
                                            outP,
                                            mShiftNo,
                                            moveDate
                                    );
                                    moveAttModel.setLocationId(optCleanString(mObj, "location_id", "loc_id", "locationid", "matched_loc_id", "site_id"));
                                    moveAttModel.setLocationName(optCleanString(mObj, "location_name", "locationname", "loc_name", "site_name"));
                                    moveAttModel.setLocationBreakHours(optNullableInteger(mObj, "location_break_hours"));
                                    moveAttModel.setEmpNo(optCleanString(mObj, "employee_number", "emp_no", "employee_no"));
                                    attendanceRecords.add(moveAttModel);
                                }
                            }
                        }

                        // Parse move records
                        List<MoveRecordModel> moveRecords = new ArrayList<>();
                        JSONArray moveArray = response.optJSONArray("move_records");
                        if (moveArray != null) {
                            parseMoveRecordsJsonArray(moveArray, uid, moveRecords, false, apiDate);
                        }
                        JSONArray ownMoveArray = response.optJSONArray("own_move_records");
                        if (ownMoveArray != null) {
                            parseMoveRecordsJsonArray(ownMoveArray, uid, moveRecords, true, apiDate);
                        }

                        callback.onSuccess(userName, projects, attendanceRecords, moveRecords);

                    } catch (Exception e) {
                        Log.e(TAG, "Parsing error: " + e.getMessage(), e);
                        callback.onError("Data parsing error: " + e.getMessage());
                    }
                },
                error -> {
                    if (callback != null) {
                        Log.e(TAG, "Volley error: " + error.toString());
                        callback.onError("Network connection error: Check your internet.");
                    }
                }
        ) {
            @Override
            public Map<String, String> getHeaders() throws com.android.volley.AuthFailureError {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", com.app.fourscontracting.controller.util.Constants.USER_AGENT);
                headers.put("Accept", "application/json, text/plain, */*");
                headers.put("Cookie", "humans_21909=1");
                headers.put(ApiConfig.HEADER_X_API_KEY, ApiConfig.X_API_KEY);
                return headers;
            }
        };

        com.app.fourscontracting.model.api.MySingleton.getmInstance(context).addToRequestque(request);
    }

    public void updateBreakStatus(Context context, String attendId, boolean tookBreak, String uid,
                                  BreakUpdateCallback callback) {
        if (callback == null) return;
        if (context == null) {
            callback.onError("Unable to update break status without a valid screen context.");
            return;
        }
        if (attendId == null || attendId.trim().isEmpty() || uid == null || uid.trim().isEmpty()) {
            callback.onError("Attendance ID and supervisor UID are required to update break status.");
            return;
        }
        Uri.Builder builder = Uri.parse(ApiConfig.API_MANAGE_ATTENDANCE).buildUpon();
        builder.appendQueryParameter("action", "update_break");
        String url = builder.build().toString();

        com.android.volley.toolbox.StringRequest request = new com.android.volley.toolbox.StringRequest(
                Request.Method.POST,
                url,
                responseStr -> {
                    try {
                        JSONObject obj = new JSONObject(responseStr);
                        if ("success".equalsIgnoreCase(obj.optString("status", ""))) {
                            Integer breakMinutes;
                            try {
                                breakMinutes = optNullableInteger(obj, "break_hours");
                            } catch (IllegalArgumentException e) {
                                callback.onError("Break update response contained an invalid break_hours value.");
                                return;
                            }
                            if (breakMinutes == null) {
                                callback.onError("Break update response did not include break_hours (minutes).");
                                return;
                            }
                            callback.onSuccess(breakMinutes);
                        } else {
                            String message = obj.optString("message", "").trim();
                            callback.onError(message.isEmpty() ? "Error updating break status" : message);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Break update response parsing failed", e);
                        callback.onError("Response error while updating break status");
                    }
                },
                error -> callback.onError("Network error updating break status")
        ) {
            @Override
            public Map<String, String> getHeaders() throws com.android.volley.AuthFailureError {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", com.app.fourscontracting.controller.util.Constants.USER_AGENT);
                headers.put("Accept", "application/json, text/plain, */*");
                headers.put("Cookie", "humans_21909=1");
                headers.put(ApiConfig.HEADER_X_API_KEY, ApiConfig.X_API_KEY);
                return headers;
            }

            @Override
            protected Map<String, String> getParams() {
                Map<String, String> params = new HashMap<>();
                params.put("id", attendId.trim());
                params.put("took_break", tookBreak ? "1" : "0");
                params.put("uid", uid.trim());
                return params;
            }
        };

        com.app.fourscontracting.model.api.MySingleton.getmInstance(context).addToRequestque(request);
    }

    private static String optCleanString(JSONObject obj, String... keys) {
        if (obj == null) return "";
        for (String key : keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                String val = obj.optString(key, "").trim();
                if (!val.isEmpty() && !"null".equalsIgnoreCase(val) && !"--".equals(val)) {
                    return val;
                }
            }
        }
        return "";
    }

    private static Integer optNullableInteger(JSONObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return null;
        Object value = obj.opt(key);
        if (value instanceof Number) {
            int parsed = ((Number) value).intValue();
            if (parsed < 0 || ((Number) value).doubleValue() != parsed) {
                throw new IllegalArgumentException("Invalid non-negative integer for " + key);
            }
            return parsed;
        }
        if (value instanceof String) {
            String stringValue = ((String) value).trim();
            if (stringValue.isEmpty()) return null;
            int parsed = Integer.parseInt(stringValue);
            if (parsed < 0) {
                throw new IllegalArgumentException("Invalid non-negative integer for " + key);
            }
            return parsed;
        }
        throw new IllegalArgumentException("Invalid integer type for " + key);
    }

    private static String optCleanNestedString(JSONObject obj, String... keys) {
        String value = optCleanString(obj, keys);
        if (!value.isEmpty() || obj == null) return value;
        for (String nestedKey : new String[]{"employee", "worker", "labour", "labor", "user"}) {
            value = optCleanString(obj.optJSONObject(nestedKey), keys);
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static boolean optCleanBoolean(JSONObject obj, String key, String timeVal) {
        if (obj != null && obj.has(key) && !obj.isNull(key)) {
            Object val = obj.opt(key);
            if (val instanceof Boolean) {
                return (Boolean) val;
            }
            if (val instanceof Number) {
                return ((Number) val).intValue() != 0;
            }
            if (val instanceof String) {
                String s = ((String) val).trim().toLowerCase();
                if ("1".equals(s) || "true".equals(s) || "yes".equals(s)) return true;
                if ("0".equals(s) || "false".equals(s) || "no".equals(s) || "".equals(s)) return false;
            }
        }
        return timeVal != null && !timeVal.isEmpty() && !"--".equals(timeVal) && !"--:--".equals(timeVal) && !"00:00:00".equals(timeVal);
    }

    /** Resolves worker identity from JSON record. */
    public static String resolveWorkerId(JSONObject record, String supervisorUid) {
        if (record == null) return "";

        // 1. Direct explicit worker ID keys
        String workerId = optCleanString(record,
                "empid", "emp_id", "employee_id", "employeeid", "employeeId",
                "worker_id", "workerid", "workerId", "labor_id", "laborid",
                "labour_id", "labourid", "subcontractor_id", "subcontractorId",
                "sub_id", "employee_code", "emp_code", "employee_no",
                "employee_number", "emp_no", "member_id");
        if (!workerId.isEmpty()) {
            return workerId;
        }

        // 2. Nested objects containing employee info
        JSONObject workerObj = record.optJSONObject("employee");
        if (workerObj == null) workerObj = record.optJSONObject("worker");
        if (workerObj == null) workerObj = record.optJSONObject("employee_details");
        if (workerObj == null) workerObj = record.optJSONObject("labour");
        if (workerObj == null) workerObj = record.optJSONObject("labor");
        if (workerObj == null) workerObj = record.optJSONObject("user");
        workerId = optCleanString(workerObj, "id", "empid", "emp_id", "employee_id", "employeeid", "worker_id", "workerid");
        if (!workerId.isEmpty()) {
            return workerId;
        }

        // 3. If "attend_id" / "attendance_id" / "record_id" is present, then "id" is the worker ID!
        String attendIdKey = optCleanString(record, "attend_id", "attendance_id", "attendance_record_id", "attendanceid", "record_id");
        String rawId = optCleanString(record, "id");
        if (!attendIdKey.isEmpty() && !rawId.isEmpty() && !rawId.equalsIgnoreCase(attendIdKey)) {
            return rawId;
        }

        // 4. Check "uid", "userid", "user_id" (ignore if it equals supervisorUid)
        String uidVal = optCleanString(record, "uid");
        if (!uidVal.isEmpty()) {
            if (supervisorUid == null || supervisorUid.trim().isEmpty() || !uidVal.equalsIgnoreCase(supervisorUid.trim())) {
                return uidVal;
            }
        }

        String userIdVal = optCleanString(record, "userid", "user_id");
        if (!userIdVal.isEmpty()) {
            if (supervisorUid == null || supervisorUid.trim().isEmpty() || !userIdVal.equalsIgnoreCase(supervisorUid.trim())) {
                return userIdVal;
            }
        }

        // 5. Return rawId only if attend_id key was explicitly present and different from rawId
        if (!rawId.isEmpty() && !attendIdKey.isEmpty() && !rawId.equalsIgnoreCase(attendIdKey)) {
            return rawId;
        }

        return "";
    }

    private static void parseMoveRecordsJsonArray(JSONArray moveArray, String uid, List<MoveRecordModel> outList, boolean isOwnRecords, String fallbackDate) {
        if (moveArray == null || outList == null) return;
        for (int i = 0; i < moveArray.length(); i++) {
            JSONObject mObj = moveArray.optJSONObject(i);
            if (mObj != null) {
                String mId = optCleanString(mObj, "move_id", "moveid", "attend_id", "attendance_id", "record_id", "id");
                String idVal = optCleanString(mObj, "id");
                if (mId.isEmpty() && !idVal.isEmpty()) {
                    mId = idVal;
                }

                String eId = resolveWorkerId(mObj, uid);
                if (eId.isEmpty()) {
                    eId = optCleanString(mObj, "empid", "emp_id", "employee_id", "labor_id", "labour_id", "subcontractor_id", "sub_id", "employee_code", "emp_code", "member_id");
                }
                if (eId.isEmpty() && isOwnRecords && uid != null && !uid.trim().isEmpty()) {
                    eId = uid.trim();
                }

                String fName = optCleanString(mObj, "first_name", "emp_name", "name", "employee_name", "username");
                String pName = optCleanString(mObj, "projname", "project_name", "project", "location_name", "department_name", "site_name");
                String iTime = optCleanString(mObj, "in_time", "timein", "time_in");
                String oTime = optCleanString(mObj, "out_time", "timeout", "time_out");

                boolean hasIn = optCleanBoolean(mObj, "has_in", iTime);
                boolean hasOut = optCleanBoolean(mObj, "has_out", oTime);
                String inPhoto = optCleanString(mObj, "in_photo_url", "in_photo", "photo_in", "in_image", "timein_photo", "time_in_photo", "move_in_photo", "move_in_image", "move_photo_in", "move_in", "in_image_id", "in_photo_id", "move_in_image_id", "photo_in_id");
                String outPhoto = optCleanString(mObj, "out_photo_url", "out_photo", "photo_out", "out_image", "timeout_photo", "time_out_photo", "move_out_photo", "move_out_image", "move_photo_out", "move_out", "out_image_id", "out_photo_id", "move_out_image_id", "photo_out_id");

                String mAttId = optCleanString(mObj, "attendance_id", "attend_id");
                int sNo = mObj.optInt("shift_no", mObj.optInt("shift_id", mObj.optInt("shift", outList.size() + 2)));
                String mDate = optCleanString(mObj, "attendance_date", "date", "punch_date", "created_date");
                if (mDate.isEmpty() && fallbackDate != null && !fallbackDate.trim().isEmpty()) {
                    mDate = fallbackDate.trim();
                }
                MoveRecordModel moveRecord = new MoveRecordModel(
                        mId,
                        mAttId,
                        eId,
                        fName,
                        pName,
                        iTime,
                        oTime,
                        hasIn,
                        hasOut,
                        inPhoto,
                        outPhoto,
                        sNo,
                        mDate
                );
                moveRecord.setLocationId(optCleanString(mObj, "location_id", "loc_id", "locationid", "matched_loc_id", "site_id"));
                moveRecord.setLocationName(optCleanString(mObj, "location_name", "locationname", "loc_name", "site_name"));
                moveRecord.setBreakMinutes(mObj.optInt("break_hours", 0));
                moveRecord.setLocationBreakHours(optNullableInteger(mObj, "location_break_hours"));
                outList.add(moveRecord);
            }
        }
    }
}
