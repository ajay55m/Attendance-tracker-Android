package com.app.fourscontracting;


import com.app.fourscontracting.model.entity.Project;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.entity.AllocatedProjectModel;
import com.app.fourscontracting.model.api.ApiConfig;
import com.app.fourscontracting.model.domain.AttendancePayload;
import com.app.fourscontracting.model.entity.AttendanceRecordModel;
import com.app.fourscontracting.view.helper.ImageLoaderHelper;
import com.app.fourscontracting.model.entity.MoveRecordModel;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class ManageAttendanceTest {

    @Test
    public void testWorkerIdResolution_keepsWorkerSeparateFromSupervisor() throws Exception {
        JSONObject record = new JSONObject();
        record.put("empid", "301");
        record.put("userid", "85");
        record.put("emp_name", "Worker");

        assertEquals("301", com.app.fourscontracting.model.api.ManageAttendanceApi.resolveWorkerId(record, "85"));
    }

    @Test
    public void testWorkerIdResolution_prefersExplicitWorkerId() throws Exception {
        JSONObject record = new JSONObject();
        record.put("id", "9001");
        record.put("empid", "301");
        record.put("userid", "85");

        assertEquals("301", com.app.fourscontracting.model.api.ManageAttendanceApi.resolveWorkerId(record, "85"));
    }

    @Test
    public void testWorkerIdResolution_readsNestedEmployeeObject() throws Exception {
        JSONObject record = new JSONObject();
        record.put("id", "9001");
        record.put("userid", "85");
        record.put("employee", new JSONObject().put("id", "301"));

        assertEquals("301", com.app.fourscontracting.model.api.ManageAttendanceApi.resolveWorkerId(record, "85"));
    }

    @Test
    public void testWorkerIdResolution_rejectsRowIdAsWorkerId() throws Exception {
        JSONObject record = new JSONObject();
        record.put("id", "2244");
        record.put("userid", "85");

        assertEquals("", com.app.fourscontracting.model.api.ManageAttendanceApi.resolveWorkerId(record, "85"));
    }

    @Test
    public void testAttendanceRecordModel_activeState() {
        AttendanceRecordModel activeRecord = new AttendanceRecordModel(
                "101", "John", "Site A", "08:00:00", "", 0.0, true, false, "in.jpg", ""
        );
        assertTrue(activeRecord.isActive());
        assertEquals("101", activeRecord.getAttendId());
        assertEquals("John", activeRecord.getFirstName());
        assertEquals("Site A", activeRecord.getProjName());

        AttendanceRecordModel completedRecord = new AttendanceRecordModel(
                "102", "Jane", "Site B", "08:00:00", "17:00:00", 1.0, true, true, "in.jpg", "out.jpg"
        );
        assertFalse(completedRecord.isActive());
        assertEquals(1.0, completedRecord.getBreakHours(), 0.001);

        completedRecord.setBreakHours(0.0);
        assertEquals(0.0, completedRecord.getBreakHours(), 0.001);
    }

    @Test
    public void testBreakMinutesAndNullableLocationBreak() {
        AttendanceRecordModel attendance = new AttendanceRecordModel(
                "101", "John", "Site A", "08:00:00", "", 0, true, false, "in.jpg", ""
        );
        assertNull(attendance.getLocationBreakMinutes());
        attendance.setBreakMinutes(30);
        attendance.setLocationBreakMinutes(0);
        assertEquals(30, attendance.getBreakMinutes());
        assertEquals(Integer.valueOf(0), attendance.getLocationBreakMinutes());

        MoveRecordModel move = new MoveRecordModel(
                "201", "John", "Site B", "09:00:00", "", true, false, "in.jpg", ""
        );
        move.setBreakMinutes(15);
        move.setLocationBreakMinutes(null);
        assertEquals(15, move.getBreakMinutes());
        assertNull(move.getLocationBreakMinutes());
    }

    @Test
    public void testOnlySupervisorWhoCheckedInWorkerCanCheckOut() {
        AttendanceRecordModel record = new AttendanceRecordModel(
                "101", "85", "301", "John", "Site A",
                "08:00:00", "", 0.0, true, false, "in.jpg", ""
        );

        assertTrue(record.wasCheckedInBy("85"));
        assertTrue(record.wasCheckedInBy("101", "85"));
        assertFalse(record.wasCheckedInBy("101"));
        assertFalse(record.wasCheckedInBy("101", "102"));
        assertFalse(record.wasCheckedInBy(""));
        assertFalse(record.wasCheckedInBy(null));
    }

    @Test
    public void testCreatedByUserCanCheckOutWhenFeedOwnerIdIsDifferent() {
        AttendanceRecordModel record = new AttendanceRecordModel(
                "101", "legacy-owner", "301", "John", "Site A",
                "08:00:00", "", 0.0, true, false, "in.jpg", ""
        );
        record.setCreatedByUserId("85");

        assertTrue(record.wasCheckedInBy("85", "0"));
        assertFalse(record.wasCheckedInBy("86", "0"));
    }

    @Test
    public void testMoveRecordModel_activeState() {
        MoveRecordModel activeMove = new MoveRecordModel(
                "201", "Alex", "Site Move 1", "10:30:00", "", true, false, "move_in.jpg", ""
        );
        assertTrue(activeMove.isActive());
        assertEquals("201", activeMove.getMoveId());
        assertEquals("Alex", activeMove.getFirstName());

        MoveRecordModel completedMove = new MoveRecordModel(
                "202", "Sam", "Site Move 2", "10:30:00", "14:00:00", true, true, "move_in.jpg", "move_out.jpg"
        );
        assertFalse(completedMove.isActive());
    }

    @Test
    public void testAllocatedProjectModel() {
        AllocatedProjectModel project = new AllocatedProjectModel("12", "Central Station Project");
        assertEquals("12", project.getId());
        assertEquals("Central Station Project", project.getProjname());
        assertEquals("Central Station Project", project.toString());

        AllocatedProjectModel nullProject = new AllocatedProjectModel(null, null);
        assertEquals("", nullProject.getId());
        assertEquals("", nullProject.getProjname());
    }

    @Test
    public void testJsonFeedParsing_supportsBothKeyNames() throws Exception {
        String jsonWithProjects = "{\n" +
                "  \"status\": \"success\",\n" +
                "  \"user_name\": \"Admin User\",\n" +
                "  \"projects\": [\n" +
                "    {\"id\": \"1\", \"projname\": \"Project 1\"},\n" +
                "    {\"id\": \"2\", \"projname\": \"Project 2\"}\n" +
                "  ],\n" +
                "  \"records\": [\n" +
                "    {\n" +
                "      \"attend_id\": \"50\",\n" +
                "      \"first_name\": \"Dave\",\n" +
                "      \"projname\": \"Project 1\",\n" +
                "      \"timein\": \"07:45:00\",\n" +
                "      \"timeout\": \"\",\n" +
                "      \"break_hours\": 0,\n" +
                "      \"has_in\": true,\n" +
                "      \"has_out\": false,\n" +
                "      \"in_photo_url\": \"view_attendance_img.php?attendance_id=50&type=in\",\n" +
                "      \"out_photo_url\": \"\"\n" +
                "    }\n" +
                "  ],\n" +
                "  \"move_records\": []\n" +
                "}";

        JSONObject root = new JSONObject(jsonWithProjects);
        assertEquals("success", root.optString("status"));

        JSONArray projArray = root.optJSONArray("allocated_projects");
        if (projArray == null) {
            projArray = root.optJSONArray("projects");
        }
        assertNotNull(projArray);
        assertEquals(2, projArray.length());

        List<AttendanceRecordModel> records = new ArrayList<>();
        JSONArray recArray = root.optJSONArray("records");
        if (recArray != null) {
            for (int i = 0; i < recArray.length(); i++) {
                JSONObject rObj = recArray.optJSONObject(i);
                if (rObj != null) {
                    records.add(new AttendanceRecordModel(
                            rObj.optString("attend_id", ""),
                            rObj.optString("first_name", ""),
                            rObj.optString("projname", ""),
                            rObj.optString("timein", ""),
                            rObj.optString("timeout", ""),
                            rObj.optDouble("break_hours", 0.0),
                            rObj.optBoolean("has_in", false),
                            rObj.optBoolean("has_out", false),
                            rObj.optString("in_photo_url", ""),
                            rObj.optString("out_photo_url", "")
                    ));
                }
            }
        }

        assertEquals(1, records.size());
        AttendanceRecordModel rec = records.get(0);
        assertEquals("50", rec.getAttendId());
        assertEquals("Dave", rec.getFirstName());
        assertTrue(rec.isActive());
    }

    @Test
    public void testBreakUpdateJsonResponseParsing() throws Exception {
        String responseStr = "{\"status\":\"success\",\"message\":\"Break status updated successfully\",\"attend_id\":\"101\",\"break_hours\":1}";
        JSONObject obj = new JSONObject(responseStr);

        assertEquals("success", obj.optString("status"));
        assertEquals(1.0, obj.optDouble("break_hours"), 0.001);
        assertEquals("101", obj.optString("attend_id"));
    }

    @Test
    public void testManageAttendanceNullSafety() {
        AttendanceRecordModel nullRecord = new AttendanceRecordModel(null, null, null, null, null, 0.0, false, false, null, null);
        assertNotNull(nullRecord.getAttendId());
        assertNotNull(nullRecord.getFirstName());
        assertNotNull(nullRecord.getProjName());
        assertNotNull(nullRecord.getTimeIn());
        assertNotNull(nullRecord.getTimeOut());
        assertNotNull(nullRecord.getInPhotoUrl());
        assertNotNull(nullRecord.getOutPhotoUrl());
        assertEquals("", nullRecord.getAttendId());

        MoveRecordModel nullMove = new MoveRecordModel(null, null, null, null, null, false, false, null, null);
        assertNotNull(nullMove.getMoveId());
        assertNotNull(nullMove.getFirstName());
        assertEquals("", nullMove.getMoveId());
    }

    @Test
    public void testSupervisorCheckinJsonParsing_alternateKeys() throws Exception {
        String supervisorCheckinJson = "{\n" +
                "  \"status\": \"success\",\n" +
                "  \"user_name\": \"4S-Contracting\",\n" +
                "  \"records\": [\n" +
                "    {\n" +
                "      \"id\": \"85001\",\n" +
                "      \"uid\": \"85\",\n" +
                "      \"emp_name\": \"4S-Contracting\",\n" +
                "      \"project_name\": \"RST/001\",\n" +
                "      \"time_in\": \"09:15:00\",\n" +
                "      \"time_out\": \"\",\n" +
                "      \"has_in\": true\n" +
                "    }\n" +
                "  ]\n" +
                "}";

        JSONObject root = new JSONObject(supervisorCheckinJson);
        assertEquals("success", root.optString("status"));

        JSONArray recArray = root.optJSONArray("records");
        assertNotNull(recArray);
        assertEquals(1, recArray.length());

        JSONObject rObj = recArray.getJSONObject(0);
        String attendIdVal = rObj.optString("attend_id", "");
        if (attendIdVal.isEmpty()) attendIdVal = rObj.optString("id", "");

        String empIdVal = rObj.optString("empid", "");
        if (empIdVal.isEmpty()) empIdVal = rObj.optString("emp_id", "");
        if (empIdVal.isEmpty()) empIdVal = rObj.optString("employee_id", "");
        if (empIdVal.isEmpty()) empIdVal = rObj.optString("uid", "");

        String firstNameVal = rObj.optString("first_name", "");
        if (firstNameVal.isEmpty()) firstNameVal = rObj.optString("emp_name", "");

        String projNameVal = rObj.optString("projname", "");
        if (projNameVal.isEmpty()) projNameVal = rObj.optString("project_name", "");

        String timeInVal = rObj.optString("timein", "");
        if (timeInVal.isEmpty()) timeInVal = rObj.optString("time_in", "");

        String timeOutVal = rObj.optString("timeout", "");
        if (timeOutVal.isEmpty()) timeOutVal = rObj.optString("time_out", "");

        AttendanceRecordModel model = new AttendanceRecordModel(
                attendIdVal, empIdVal, firstNameVal, projNameVal, timeInVal, timeOutVal, 0.0, true, false, "", ""
        );

        assertEquals("85001", model.getAttendId());
        assertEquals("85", model.getEmpId());
        assertEquals("4S-Contracting", model.getFirstName());
        assertEquals("RST/001", model.getProjName());
        assertEquals("09:15:00", model.getTimeIn());
        assertTrue(model.isActive());
    }

    @Test
    public void testSupervisorIdNumericalMatching() {
        String supervisorUid = "85";
        String recordEmpId = "085";

        boolean match = false;
        if (supervisorUid.equalsIgnoreCase(recordEmpId)) {
            match = true;
        } else {
            try {
                match = Integer.parseInt(supervisorUid.trim()) == Integer.parseInt(recordEmpId.trim());
            } catch (Exception ignored) {}
        }

        assertTrue(match);
    }

    @Test
    public void testEmployeeIdExtractionWithIdAndAttendId() throws Exception {
        String jsonStr = "{\"id\": \"85\", \"attend_id\": \"50\", \"first_name\": \"Worker Dave\"}";
        JSONObject obj = new JSONObject(jsonStr);

        String attendIdVal = obj.has("attend_id") && !obj.isNull("attend_id") ? obj.optString("attend_id", "").trim() : "";
        String userIdVal = obj.has("user_id") && !obj.isNull("user_id") ? obj.optString("user_id", "").trim() : "";
        String empIdVal = obj.has("empid") && !obj.isNull("empid") ? obj.optString("empid", "").trim() : "";

        if (!attendIdVal.isEmpty()) {
            String idVal = obj.has("id") && !obj.isNull("id") ? obj.optString("id", "").trim() : "";
            if (userIdVal.isEmpty()) userIdVal = idVal;
            if (empIdVal.isEmpty()) empIdVal = idVal;
        }

        if (empIdVal.isEmpty()) empIdVal = userIdVal;

        AttendanceRecordModel record = new AttendanceRecordModel(
                attendIdVal, userIdVal, empIdVal, obj.optString("first_name"), "Site A", "08:00:00", "", 0.0, true, false, "", ""
        );

        assertEquals("50", record.getAttendId());
        assertEquals("85", record.getEmpId());
        assertEquals("85", record.getUserId());
    }

    @Test
    public void testRecordWithOnlyIdFieldMapsToBothAttendIdAndEmpId() throws Exception {
        String jsonStr = "{\"id\": \"85\", \"first_name\": \"Worker Dave\"}";
        JSONObject obj = new JSONObject(jsonStr);

        String attendIdVal = obj.has("attend_id") && !obj.isNull("attend_id") ? obj.optString("attend_id", "").trim() : "";
        String userIdVal = obj.has("user_id") && !obj.isNull("user_id") ? obj.optString("user_id", "").trim() : "";
        String empIdVal = obj.has("empid") && !obj.isNull("empid") ? obj.optString("empid", "").trim() : "";
        String idVal = obj.has("id") && !obj.isNull("id") ? obj.optString("id", "").trim() : "";

        if (!attendIdVal.isEmpty()) {
            if (userIdVal.isEmpty()) userIdVal = idVal;
            if (empIdVal.isEmpty()) empIdVal = idVal;
        } else {
            attendIdVal = idVal;
            if (userIdVal.isEmpty()) userIdVal = idVal;
            if (empIdVal.isEmpty()) empIdVal = idVal;
        }

        if (empIdVal.isEmpty()) empIdVal = userIdVal;
        if (userIdVal.isEmpty()) userIdVal = empIdVal;

        AttendanceRecordModel record = new AttendanceRecordModel(
                attendIdVal, userIdVal, empIdVal, obj.optString("first_name"), "Site A", "08:00:00", "", 0.0, true, false, "", ""
        );

        assertEquals("85", record.getAttendId());
        assertEquals("85", record.getEmpId());
        assertEquals("85", record.getUserId());
    }

    @Test
    public void testRecordWithNullAndDashLiteralEmpIdFiltering() {
        AttendanceRecordModel recordNull = new AttendanceRecordModel(
                "50", "null", "85", "Worker John", "Site A", "08:00:00", "", 0.0, true, false, "", ""
        );
        assertEquals("85", recordNull.getEmpId());

        AttendanceRecordModel recordDash = new AttendanceRecordModel(
                "50", "--", "85", "Worker Sam", "Site A", "08:00:00", "", 0.0, true, false, "", ""
        );
        assertEquals("85", recordDash.getEmpId());
    }

    @Test
    public void testWorkerTargetEmpIdStrictlyUsesWorkerEmpId() {
        AttendanceRecordModel workerRecord = new AttendanceRecordModel(
                "2241", "85", "43", "Worker Name", "Site A", "11:14:00", "", 0.0, true, false, "", ""
        );
        String targetEmpId = workerRecord.getEmpId();
        assertEquals("43", targetEmpId);
        assertNotEquals("85", targetEmpId);
    }

    @Test
    public void testTargetEmpIdFallbackResolution() {
        // Case 1: empId is "--" or empty, but userId is valid "102"
        AttendanceRecordModel recordWithUserIdOnly = new AttendanceRecordModel(
                "501", "102", "--", "Worker Name", "Site A", "08:00:00", "", 0.0, true, false, "", ""
        );
        String resolvedId1 = recordWithUserIdOnly.getEmpId();
        if (resolvedId1 == null || resolvedId1.trim().isEmpty() || "--".equals(resolvedId1.trim()) || "null".equalsIgnoreCase(resolvedId1.trim())) {
            resolvedId1 = recordWithUserIdOnly.getUserId();
        }
        assertEquals("102", resolvedId1);

        // Case 2: empId and userId are missing/invalid, attendId is "2244". attendId MUST NOT be used as worker ID.
        AttendanceRecordModel recordWithAttendIdOnly = new AttendanceRecordModel(
                "2244", "--", "", "Worker Name", "Site A", "08:00:00", "", 0.0, true, false, "", ""
        );
        String resolvedId2 = com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(recordWithAttendIdOnly, "85");
        assertEquals("", resolvedId2);
        assertNotEquals("2244", resolvedId2);
    }

    @Test
    public void testResolveTargetWorkerId_prefersEmpIdOverUserId() {
        AttendanceRecordModel record = new AttendanceRecordModel(
                "1001", "85", "RST/001", "Standard Worker", "Site A", "09:00:00", "", 0.0, true, false, "", ""
        );
        String resolvedFragmentId = com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(record);
        String resolvedActivityId = com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(record);

        assertEquals("RST/001", resolvedFragmentId);
        assertEquals("RST/001", resolvedActivityId);
    }

    @Test
    public void testResolveTargetWorkerId_fallsBackToUserIdWhenEmpIdMissing() {
        AttendanceRecordModel record = new AttendanceRecordModel(
                "1002", "43", "--", "Standard Worker", "Site A", "09:00:00", "", 0.0, true, false, "", ""
        );
        String resolvedFragmentId = com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(record, "85");
        String resolvedActivityId = com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(record, "85");

        assertEquals("43", resolvedFragmentId);
        assertEquals("43", resolvedActivityId);
    }

    @Test
    public void testResolveTargetWorkerId_rejectsSupervisorUidAsWorkerId() {
        String supervisorUid = "85";
        AttendanceRecordModel record = new AttendanceRecordModel(
                "--", supervisorUid, "--", "Standard Worker", "Site A", "09:00:00", "", 0.0, true, false, "", ""
        );

        String resolvedId = com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(record, supervisorUid);
        assertEquals("", resolvedId);
    }

    @Test
    public void testManageAttendanceCheckOut_perfectIdPassingForEmployeeOut() {
        String supervisorUid = "85";
        String workerEmpId = "43";
        String attendId = "555";

        AttendanceRecordModel record = new AttendanceRecordModel(
                attendId, supervisorUid, workerEmpId, "Standard Worker", "Site A", "08:30:00", "", 0.0, true, false, "", ""
        );

        String targetWorkerId = com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(record);
        assertEquals(workerEmpId, targetWorkerId);

        // Verify checkout payload params construction for employee out:
        AttendancePayload payload = new AttendancePayload();
        payload.uid = supervisorUid;
        payload.empid = targetWorkerId;
        payload.attendId = record.getAttendId();
        payload.type = "OUT";

        java.util.Map<String, String> params = payload.toFormParams();
        assertEquals("43", params.get("empid"));
        assertEquals("43", params.get("emp_id"));
        assertEquals("43", params.get("employee_id"));
        assertEquals("43", params.get("eid"));
        assertEquals("85", params.get("uid"));
        assertEquals("85", params.get("user_id"));
        assertEquals("OUT", params.get("type"));
        assertEquals("555", params.get("attend_id"));
    }

    @Test
    public void testSelfVsManageAttendanceCheckOut_idPassingDifference() {
        String supervisorUid = "85";
        String workerEmpId = "43";

        // Manage Attendance Checkout: supervisorUid (85) in uid, workerEmpId (43) in empid
        AttendancePayload managePayload = new AttendancePayload();
        managePayload.uid = supervisorUid;
        managePayload.empid = workerEmpId;
        managePayload.type = "OUT";

        // Self Attendance Checkout: supervisorUid (85) in BOTH uid and empid
        AttendancePayload selfPayload = new AttendancePayload();
        selfPayload.uid = supervisorUid;
        selfPayload.empid = supervisorUid;
        selfPayload.type = "OUT";

        assertNotEquals(managePayload.empid, selfPayload.empid);
        assertEquals("43", managePayload.empid);
        assertEquals("85", selfPayload.empid);
        assertEquals("85", managePayload.uid);
        assertEquals("85", selfPayload.uid);
    }

    @Test
    public void testAttendancePhotoUrlResolution_fcmAppEndpoint() {
        // Attendance record with attend_id = 1489
        AttendanceRecordModel record = new AttendanceRecordModel(
                "1489", "141", "31", "gurdeepsinghpiara", "RST",
                "09:28 AM", "03:02 PM", 0.0, true, true, "", ""
        );

        String expectedInUrl = ApiConfig.FCM_APP + "/view_attendance_img.php?attendance_id=1489&type=in";
        String expectedOutUrl = ApiConfig.FCM_APP + "/view_attendance_img.php?attendance_id=1489&type=out";

        assertEquals(expectedInUrl, record.getInPhotoUrl());
        assertEquals(expectedOutUrl, record.getOutPhotoUrl());

        // Verify ImageLoaderHelper sanitizes it cleanly to the exact fcm_app URL
        assertEquals(expectedInUrl, ImageLoaderHelper.sanitizeUrl(record.getInPhotoUrl()));
        assertEquals(expectedOutUrl, ImageLoaderHelper.sanitizeUrl(record.getOutPhotoUrl()));

        // Legacy /subcontractor/ URL rewrites to fcm_app
        String legacyUrl = "https://www.4scontracting.com/SMCS_APP/subcontractor/view_attendance_img.php?attendance_id=1489&type=in";
        assertEquals(expectedInUrl, ImageLoaderHelper.sanitizeUrl(legacyUrl));
    }

    @Test
    public void testSupervisorFilteredFromManageAttendanceAndOtherEmployeesPreserved() {
        AttendanceRecordModel supervisorRecord = new AttendanceRecordModel(
                "1493", "141", "31", "Worker #31", "RST",
                "09:28 AM", "03:02 PM", 0.0, true, true, "", ""
        );
        AttendanceRecordModel workerRecord1 = new AttendanceRecordModel(
                "1495", "141", "38", "EMJEE KUMAR", "RST",
                "08:00 AM", "05:00 PM", 1.0, true, true, "", ""
        );
        AttendanceRecordModel workerRecord2 = new AttendanceRecordModel(
                "1496", "141", "34", "HAZUR MASIH", "RST",
                "08:15 AM", "", 0.0, true, false, "", ""
        );

        // Supervisor matches ID 31
        assertEquals("31", supervisorRecord.getEmpId());
        // Worker records have their own IDs and distinct names
        assertEquals("38", workerRecord1.getEmpId());
        assertEquals("EMJEE KUMAR", workerRecord1.getFirstName());
        assertEquals("34", workerRecord2.getEmpId());
        assertEquals("HAZUR MASIH", workerRecord2.getFirstName());

        assertTrue(workerRecord1.isActive() == false); // Has out, so completed
        assertTrue(workerRecord2.isActive() == true);  // No out, so active
    }

    @Test
    public void testManageAttendanceRecordsParsing_integratesWorkersForCheckout() throws Exception {
        String manageApiResponse = "{\n" +
                "  \"status\": \"success\",\n" +
                "  \"date\": \"2026-11-11\",\n" +
                "  \"uid\": 141,\n" +
                "  \"empid\": 31,\n" +
                "  \"records\": [\n" +
                "    {\n" +
                "      \"attend_id\": 1630,\n" +
                "      \"empid\": 38,\n" +
                "      \"first_name\": \"Aksir Miah\",\n" +
                "      \"employee_number\": \"E038\",\n" +
                "      \"timein\": \"02:18 PM\",\n" +
                "      \"timeout\": \"\",\n" +
                "      \"break_hours\": 30,\n" +
                "      \"projname\": \"RST\",\n" +
                "      \"has_in\": true,\n" +
                "      \"has_out\": false,\n" +
                "      \"in_photo_url\": \"https://www.4scontracting.com/SMCS_APP/fcm_app/view_attendance_img.php?attendance_id=1630&shift_no=1&type=in\"\n" +
                "    },\n" +
                "    {\n" +
                "      \"attend_id\": 1631,\n" +
                "      \"empid\": 34,\n" +
                "      \"first_name\": \"HAZUR MASIH\",\n" +
                "      \"employee_number\": \"E034\",\n" +
                "      \"timein\": \"08:15 AM\",\n" +
                "      \"timeout\": \"05:00 PM\",\n" +
                "      \"break_hours\": 60,\n" +
                "      \"projname\": \"RST\",\n" +
                "      \"has_in\": true,\n" +
                "      \"has_out\": true,\n" +
                "      \"in_photo_url\": \"https://www.4scontracting.com/SMCS_APP/fcm_app/view_attendance_img.php?attendance_id=1631&shift_no=1&type=in\"\n" +
                "    },\n" +
                "    {\n" +
                "      \"attend_id\": 1632,\n" +
                "      \"empid\": 31,\n" +
                "      \"first_name\": \"GURDEEP SINGH PIARA\",\n" +
                "      \"employee_number\": \"E031\",\n" +
                "      \"timein\": \"09:34 AM\",\n" +
                "      \"timeout\": \"\",\n" +
                "      \"break_hours\": 0,\n" +
                "      \"projname\": \"RST\",\n" +
                "      \"has_in\": true,\n" +
                "      \"has_out\": false\n" +
                "    }\n" +
                "  ]\n" +
                "}";

        JSONObject root = new JSONObject(manageApiResponse);
        assertEquals("success", root.optString("status"));
        JSONArray recordsArray = root.getJSONArray("records");
        assertEquals(3, recordsArray.length());

        List<AttendanceRecordModel> parsedList = new ArrayList<>();
        for (int i = 0; i < recordsArray.length(); i++) {
            JSONObject rObj = recordsArray.getJSONObject(i);
            String attendIdVal = rObj.optString("attend_id", "");
            String empIdVal = com.app.fourscontracting.model.api.ManageAttendanceApi.resolveWorkerId(rObj, "141");
            String firstNameVal = rObj.optString("first_name", "");
            String projNameVal = rObj.optString("projname", "");
            String timeInVal = rObj.optString("timein", "");
            String timeOutVal = rObj.optString("timeout", "");
            boolean hasIn = rObj.optBoolean("has_in", false);
            boolean hasOut = rObj.optBoolean("has_out", false);
            String inPhoto = rObj.optString("in_photo_url", "");

            parsedList.add(new AttendanceRecordModel(
                    attendIdVal, "141", empIdVal, firstNameVal, projNameVal,
                    timeInVal, timeOutVal, rObj.optDouble("break_hours", 0.0),
                    hasIn, hasOut, inPhoto, "", 1
            ));
        }

        assertEquals(3, parsedList.size());

        // First worker: Aksir Miah (Active, ready for check out)
        AttendanceRecordModel worker1 = parsedList.get(0);
        assertEquals("1630", worker1.getAttendId());
        assertEquals("38", worker1.getEmpId());
        assertEquals("Aksir Miah", worker1.getFirstName());
        assertTrue(worker1.isActive());
        assertEquals("38", com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(worker1, "141"));

        // Second worker: HAZUR MASIH (Completed)
        AttendanceRecordModel worker2 = parsedList.get(1);
        assertEquals("1631", worker2.getAttendId());
        assertEquals("34", worker2.getEmpId());
        assertFalse(worker2.isActive());

        // Third record: Supervisor GURDEEP SINGH PIARA
        AttendanceRecordModel supervisor = parsedList.get(2);
        assertEquals("31", supervisor.getEmpId());
        assertTrue(supervisor.getFirstName().toLowerCase().contains("gurdeep"));
    }

    @Test
    public void testCheckoutRestriction_pastDateCannotCheckOut() {
        // Employee timed in on 11-11-2026 but forgot to check out
        AttendanceRecordModel pastRecord = new AttendanceRecordModel(
                "1588", "141", "38", "Worker 38", "Site A",
                "09:34 AM", "", 0.0, true, false, "in.jpg", "", 1, "2026-11-11"
        );

        assertTrue("Past record with no timeout is marked active", pastRecord.isActive());
        assertTrue("Past record date must be recognized as past", pastRecord.isPastDate());
        assertFalse("Worker who forgot to check out on 11-11-2026 cannot check out on next date", pastRecord.canCheckOut());
    }

    @Test
    public void testCheckoutRestriction_todayCanCheckOut() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String todayStr = String.format(java.util.Locale.US, "%04d-%02d-%02d",
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH));

        AttendanceRecordModel todayRecord = new AttendanceRecordModel(
                "1589", "141", "38", "Worker 38", "Site A",
                "09:34 AM", "", 0.0, true, false, "in.jpg", "", 1, todayStr
        );

        assertTrue("Today active record is active", todayRecord.isActive());
        assertFalse("Today is not past date", todayRecord.isPastDate());
        assertTrue("Today active record can check out", todayRecord.canCheckOut());
    }

    @Test
    public void testCheckoutRestriction_moveRecordPastDate() {
        MoveRecordModel pastMove = new MoveRecordModel(
                "501", "1588", "38", "Worker 38", "Site B",
                "10:00 AM", "", true, false, "in.jpg", "", 2, "2026-11-11"
        );

        assertTrue("Past move with no timeout is marked active", pastMove.isActive());
        assertTrue("Past move date must be recognized as past", pastMove.isPastDate());
        assertFalse("Move record from past date cannot check out", pastMove.canCheckOut());
    }

    @Test
    public void testDateComparisonHelpers() {
        assertTrue(AttendanceRecordModel.isDateBeforeToday("2020-01-01"));
        assertTrue(AttendanceRecordModel.isDateBeforeToday("01-01-2020"));
        assertFalse(AttendanceRecordModel.isDateBeforeToday("2099-12-31"));

        java.util.Calendar dubaiToday = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("Asia/Dubai"));
        String today = String.format(java.util.Locale.US, "%04d-%02d-%02d",
                dubaiToday.get(java.util.Calendar.YEAR),
                dubaiToday.get(java.util.Calendar.MONTH) + 1,
                dubaiToday.get(java.util.Calendar.DAY_OF_MONTH));
        assertTrue(AttendanceRecordModel.isDateToday(today));
        dubaiToday.add(java.util.Calendar.DAY_OF_YEAR, -1);
        String yesterday = String.format(java.util.Locale.US, "%04d-%02d-%02d",
                dubaiToday.get(java.util.Calendar.YEAR),
                dubaiToday.get(java.util.Calendar.MONTH) + 1,
                dubaiToday.get(java.util.Calendar.DAY_OF_MONTH));
        assertFalse(AttendanceRecordModel.isDateToday(yesterday));
    }

    @Test
    public void testManageAttendance_hidesOtherLocationCheckIns() {
        java.util.Set<String> rstAliases = new java.util.HashSet<>(java.util.Arrays.asList("12", "rst"));
        com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope rstScope =
                new com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope(true, "12", "RST", rstAliases);

        AttendanceRecordModel dfWorker1 = new AttendanceRecordModel(
                "2001", "141", "12", "MOHAN RAMALINGAM (E12)", "DF",
                "08:52 AM", "", 1.0, true, false, "", ""
        );
        AttendanceRecordModel dfWorker2 = new AttendanceRecordModel(
                "2002", "141", "6", "MRS. ASWATHI CHELLAKAVI MANI (E6)", "DF",
                "08:50 AM", "", 1.0, true, false, "", ""
        );
        AttendanceRecordModel rstWorker = new AttendanceRecordModel(
                "2003", "141", "62", "Abdul Martin (E62)", "RST",
                "08:09 AM", "08:40 AM", 1.0, true, true, "", ""
        );

        assertFalse("DF worker E12 must be hidden when verified at RST",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isRecordAtVerifiedSite(
                        rstScope, dfWorker1.getLocationId(), dfWorker1.getLocationName(), dfWorker1.getProjName()));
        assertFalse("DF worker E6 must be hidden when verified at RST",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isRecordAtVerifiedSite(
                        rstScope, dfWorker2.getLocationId(), dfWorker2.getLocationName(), dfWorker2.getProjName()));
        assertTrue("RST worker E62 must be visible when verified at RST",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isRecordAtVerifiedSite(
                        rstScope, rstWorker.getLocationId(), rstWorker.getLocationName(), rstWorker.getProjName()));

        // Alias matching with Shaab National Parking vs Shaab Car Parking (must NOT false-match)
        java.util.Set<String> shaabNationalAliases = new java.util.HashSet<>(
                java.util.Arrays.asList("1", "shaab national parking", "fsco/bcc/26/543"));
        com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope shaabScope =
                new com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope(
                        true, "1", "Shaab National Parking", shaabNationalAliases);

        assertTrue("Project code alias of verified site must be allowed",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isRecordAtVerifiedSite(
                        shaabScope, "", "", "FSCO/BCC/26/543"));
        assertTrue("Non-numeric location code matching the verified site must be allowed",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isRecordAtVerifiedSite(
                        rstScope, "RST", "", "RST"));
        assertFalse("Different site Shaab Car Parking must be hidden",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isRecordAtVerifiedSite(
                        shaabScope, "11", "Shaab Car Parking", "FSCO/ECP/26/559"));
        assertFalse("Explicit numeric location mismatch must remain blocked",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isRecordAtVerifiedSite(
                        rstScope, "13", "RST", "RST"));

        // Unverified session hides all records
        com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope unverifiedScope =
                new com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope(
                        false, "", "", java.util.Collections.emptySet());
        assertFalse(com.app.fourscontracting.model.domain.SiteAccessGuard.isRecordAtVerifiedSite(
                unverifiedScope, "12", "RST", "RST"));
    }

    @Test
    public void testCheckoutRequiresExactCheckInLocationId() {
        assertTrue(com.app.fourscontracting.model.domain.SiteAccessGuard
                .isSameLocationId("12", "12"));
        assertTrue(com.app.fourscontracting.model.domain.SiteAccessGuard
                .isSameLocationId("012", "12"));
        assertFalse(com.app.fourscontracting.model.domain.SiteAccessGuard
                .isSameLocationId("12", "13"));
        assertFalse(com.app.fourscontracting.model.domain.SiteAccessGuard
                .isSameLocationId("12", ""));
    }

    @Test
    public void testLabourTimeIn_hidesOtherSiteCheckedInEmployees() throws Exception {
        java.util.Set<String> rstAliases = new java.util.HashSet<>(java.util.Arrays.asList("12", "rst"));
        com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope rstScope =
                new com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope(true, "12", "RST", rstAliases);

        // 1. Explicit LOCKED_OTHER / IN_OTHER status
        JSONObject lockedOther = new JSONObject();
        lockedOther.put("id", "12");
        lockedOther.put("name", "MOHAN RAMALINGAM");
        lockedOther.put("status_code", "IN_OTHER");
        lockedOther.put("display_text", "Checked in at DF");
        lockedOther.put("site_name", "DF");
        lockedOther.put("can_in", false);
        assertTrue(com.app.fourscontracting.model.domain.SiteAccessGuard.isCheckedInAtOtherSite(
                rstScope, new com.app.fourscontracting.model.entity.LabourEmployeeModel(lockedOther)));

        // 2. Even if can_in=true, checked-in location_id != current site hides worker
        JSONObject wrongLocId = new JSONObject();
        wrongLocId.put("id", "6");
        wrongLocId.put("name", "MRS. ASWATHI");
        wrongLocId.put("status_code", "IN");
        wrongLocId.put("site_name", "DF");
        wrongLocId.put("location_id", "16");
        wrongLocId.put("can_in", true);
        wrongLocId.put("has_in", true);
        assertTrue(com.app.fourscontracting.model.domain.SiteAccessGuard.isCheckedInAtOtherSite(
                rstScope, new com.app.fourscontracting.model.entity.LabourEmployeeModel(wrongLocId)));

        // 3. Genuinely unmarked worker with default home site_name remains available for Time In
        JSONObject unmarked = new JSONObject();
        unmarked.put("id", "99");
        unmarked.put("name", "Available Worker");
        unmarked.put("status_code", "NOT_MARKED");
        unmarked.put("display_text", "Not Marked");
        unmarked.put("site_name", "Main Site");
        unmarked.put("can_in", true);
        unmarked.put("can_out", false);
        assertFalse(com.app.fourscontracting.model.domain.SiteAccessGuard.isCheckedInAtOtherSite(
                rstScope, new com.app.fourscontracting.model.entity.LabourEmployeeModel(unmarked)));

        // 4. Cross-referencing today's ManageAttendance feed hides E12 (checked in at DF) from RST Time In
        String todayKey = com.app.fourscontracting.model.domain.SiteAccessGuard.getTodayDateKey();
        AttendanceRecordModel dfActive = new AttendanceRecordModel(
                "2001", "141", "12", "MOHAN RAMALINGAM (E12)", "DF",
                "08:52 AM", "", 1.0, true, false, "", "", 1, todayKey
        );
        dfActive.setEmpNo("E12");
        AttendanceRecordModel rstCompleted = new AttendanceRecordModel(
                "2003", "141", "62", "Abdul Martin (E62)", "RST",
                "08:09 AM", "08:40 AM", 1.0, true, true, "", "", 1, todayKey
        );
        java.util.List<AttendanceRecordModel> todayRecords = java.util.Arrays.asList(dfActive, rstCompleted);

        assertTrue("Worker 12 checked in at DF today must be hidden from RST Time In",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isWorkerCheckedInAtOtherSite(
                        rstScope, "12", "141", todayRecords));
        assertTrue("Worker E12 matched by empNo at DF today must be hidden from RST Time In",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isWorkerCheckedInAtOtherSite(
                        rstScope, "E12", "141", todayRecords));
        assertFalse("Worker 62 at same verified site RST is not treated as other-site",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isWorkerCheckedInAtOtherSite(
                        rstScope, "62", "141", todayRecords));
        assertFalse("Unchecked worker 99 is allowed for Time In",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isWorkerCheckedInAtOtherSite(
                        rstScope, "99", "141", todayRecords));

        // 5. OFF_DUTY outside employee with home location_id != current site or "Not Checked In" text must NOT be blocked
        JSONObject offDutyOutside = new JSONObject();
        offDutyOutside.put("id", "45");
        offDutyOutside.put("name", "AJAZ");
        offDutyOutside.put("status_code", "OFF_DUTY");
        offDutyOutside.put("display_text", "Not Checked In");
        offDutyOutside.put("site_name", "DF");
        offDutyOutside.put("location_id", "16");
        offDutyOutside.put("can_in", true);
        offDutyOutside.put("can_out", false);
        assertFalse("OFF_DUTY worker with other home site/location_id must NOT be blocked for Time In",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isCheckedInAtOtherSite(
                        rstScope, new com.app.fourscontracting.model.entity.LabourEmployeeModel(offDutyOutside)));

        // 6. Unpunched row (no timeIn/timeOut) or other worker's record submitted by UID 45 must NOT block worker 45
        AttendanceRecordModel emptyRow = new AttendanceRecordModel(
                "3001", "141", "45", "AJAZ", "DF",
                "", "", 0.0, false, false, "", "", 1, todayKey
        );
        AttendanceRecordModel submittedByMgr45 = new AttendanceRecordModel(
                "3002", "45", "38", "EMJEE KUMAR", "DF",
                "08:00 AM", "", 0.0, true, false, "", "", 1, todayKey
        );
        assertFalse("Blank row and manager UID collision must NOT block worker 45",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isWorkerCheckedInAtOtherSite(
                        rstScope, "45", "141", java.util.Arrays.asList(emptyRow, submittedByMgr45)));

        // 7. Empty ManageAttendance feed for today clears stale other-site lock cache, and findOtherSiteCheckInName resolves DF
        com.app.fourscontracting.model.domain.SiteAccessGuard.updateTodayAttendanceRecords(
                todayKey, java.util.Collections.singletonList(dfActive));
        assertTrue(com.app.fourscontracting.model.domain.SiteAccessGuard.isWorkerCheckedInAtOtherSiteToday(
                rstScope, "12", "141"));
        assertEquals("DF", com.app.fourscontracting.model.domain.SiteAccessGuard.findOtherSiteCheckInName(
                rstScope, null, "12", "141"));

        com.app.fourscontracting.model.domain.SiteAccessGuard.updateTodayAttendanceRecords(
                todayKey, java.util.Collections.emptyList());
        assertFalse("Empty today Manage feed must clear stale other-site block for worker 12",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isWorkerCheckedInAtOtherSiteToday(
                        rstScope, "12", "141"));
        assertEquals("", com.app.fourscontracting.model.domain.SiteAccessGuard.findOtherSiteCheckInName(
                rstScope, null, "12", "141"));

        // 8. Site-less punch record must NOT trigger generic "another site" lock on JASIM (18)
        AttendanceRecordModel sitelessRecord = new AttendanceRecordModel(
                "4001", "141", "18", "JASIM", "",
                "09:00 AM", "", 0.0, true, false, "", "", 1, todayKey
        );
        assertFalse("Record without location or project site must not falsely block JASIM",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isWorkerCheckedInAtOtherSite(
                        rstScope, "18", "141", java.util.Collections.singletonList(sitelessRecord)));

        // 9. Logged-in supervisor matching excludes Gurdeep (31) without hiding worker 18
        assertTrue(com.app.fourscontracting.model.domain.SiteAccessGuard.isSupervisorSelfWorker(
                "31", "GURDEEP SINGH PIARA", "31", "141", "Gurdeepsinghpiara", ""));
        assertFalse(com.app.fourscontracting.model.domain.SiteAccessGuard.isSupervisorSelfWorker(
                "18", "JASIM", "31", "141", "Gurdeepsinghpiara", ""));

        // 10. Explicit IN_OTHER with can_in=true and empty site_name still blocks,
        // and !can_in && !can_out && !site.isEmpty() blocks even with unverified scope
        JSONObject explicitInOtherOnly = new JSONObject();
        explicitInOtherOnly.put("id", "77");
        explicitInOtherOnly.put("name", "Worker In Other");
        explicitInOtherOnly.put("status_code", "IN_OTHER");
        explicitInOtherOnly.put("can_in", true);
        explicitInOtherOnly.put("site_name", "");
        assertTrue("IN_OTHER status code must block even when can_in=true and site_name is empty",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isCheckedInAtOtherSite(
                        rstScope, new com.app.fourscontracting.model.entity.LabourEmployeeModel(explicitInOtherOnly)));

        JSONObject lockedAtSiteUnverified = new JSONObject();
        lockedAtSiteUnverified.put("id", "78");
        lockedAtSiteUnverified.put("name", "Worker Site Lock");
        lockedAtSiteUnverified.put("status_code", "CUSTOM");
        lockedAtSiteUnverified.put("site_name", "RST");
        lockedAtSiteUnverified.put("can_in", false);
        lockedAtSiteUnverified.put("can_out", false);
        com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope unverifiedScope =
                new com.app.fourscontracting.model.domain.SiteAccessGuard.VerifiedSiteScope(
                        false, "", "", java.util.Collections.emptySet());
        assertTrue("!can_in && !can_out && non-empty site must block even on unverified scope",
                com.app.fourscontracting.model.domain.SiteAccessGuard.isCheckedInAtOtherSite(
                        unverifiedScope, new com.app.fourscontracting.model.entity.LabourEmployeeModel(lockedAtSiteUnverified)));
    }
}
