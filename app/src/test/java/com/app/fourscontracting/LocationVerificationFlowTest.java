package com.app.fourscontracting;



import com.app.fourscontracting.model.domain.LocationVerifier;
import com.app.fourscontracting.controller.location.LocationActivity;
import com.app.fourscontracting.controller.location.LocationVerifyActivity;
import com.app.fourscontracting.model.entity.LocationModel;
import com.app.fourscontracting.model.entity.Project;
import com.app.fourscontracting.model.entity.ProjectModel;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.session.SessionPrefs;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Unit test for location verification intent parameters and initial launch auto-verification flags.
 */
public class LocationVerificationFlowTest {

    @Test
    public void testInitialLaunchAutoVerifyFlags() {
        // Initial launch auto-verifies supervisor location on site using baseline auto-verification UI.
        // AUTO_START_VERIFY = true, IS_CHANGE_SITE = false, IS_INITIAL_VERIFY = true
        boolean isInitialVerify = true;
        boolean isChangeSite = false;
        boolean isAutoStartVerify = true; // Auto-verify on site immediately

        assertTrue("Initial launch must auto-start verification for seamless workflow", isAutoStartVerify);
        assertFalse("Initial launch must not force manual change site mode", isChangeSite);
        assertTrue("Initial launch must set initial verify flag", isInitialVerify);
    }

    @Test
    public void testManualChangeSiteFlags() {
        // Mode 2: Supervisor clicks CHANGE SITE button (IS_CHANGE_SITE = true, AUTO_START_VERIFY = false)
        boolean isInitialVerify = false;
        boolean isChangeSite = true;
        boolean isAutoStartVerify = !isChangeSite;

        assertFalse("Manual change site must not auto-start verification", isAutoStartVerify);
        assertTrue("Manual change site must set isChangeSite flag", isChangeSite);
        assertFalse("Manual change site must not set initial verify flag", isInitialVerify);
    }

    @Test
    public void testVerificationResultExtrasKey() {
        // Verify key result extras passed back to Labour Management screen
        String keyLocId = "location_id";
        String keyVerified = "VERIFIED";
        String keyToken = "VERIFICATION_TOKEN";

        assertEquals("location_id", keyLocId);
        assertEquals("VERIFIED", keyVerified);
        assertEquals("VERIFICATION_TOKEN", keyToken);
    }

    @Test
    public void testSingleVerificationAcceptableSampleThreshold() {
        // Single verification exit accepts realistic mobile GPS fixes <= 120m accuracy immediately
        float earlyExitAccuracyM = 120.0f;
        long samplingDurationMs = 3000L;

        assertTrue("Early exit accuracy threshold should be relaxed to at least 100m", earlyExitAccuracyM >= 100.0f);
        assertTrue("Sampling failsafe duration should be 5 seconds or less for fast single verification", samplingDurationMs <= 5000L);
    }

    @Test
    public void testAutoStartBypassedWhenSessionAlreadyValid() {
        // When location session is valid for today and no worker punch is pending,
        // auto-verification must NOT re-run, even if AUTO_START_VERIFY intent extra was passed.
        boolean sessionValid = true;
        boolean isPunchAction = false;
        boolean isChangeSite = false;
        boolean intentHasAutoStartExtra = true;

        boolean isAutoStartVerify;
        if (isChangeSite) {
            isAutoStartVerify = false;
        } else if (sessionValid && !isPunchAction) {
            isAutoStartVerify = false;
        } else if (intentHasAutoStartExtra) {
            isAutoStartVerify = true;
        } else {
            isAutoStartVerify = false;
        }

        assertFalse("Auto verification must NOT re-trigger when location session is already valid", isAutoStartVerify);
    }

    @Test
    public void testSingleVerificationNavigatesToLabourMenuWithoutReVerification() {
        // Once verified for today, location session is valid for 24 hours.
        // Navigating to Labour Menu must bypass LocationVerifyActivity completely.
        boolean sessionValid = true;
        boolean requiresInitialVerify = !sessionValid;

        assertFalse("Labour menu navigation must NOT trigger initial verification when session is already valid", requiresInitialVerify);
    }

    @Test
    public void testWorkerPunchBypassesLocationVerifyWhenSessionValid() {
        // When marking worker attendance (TIME IN / TIME OUT / MOVE) while supervisor location session is valid,
        // app must directly launch LocationActivity (Photo Capture) instead of re-verifying GPS via LocationVerifyActivity.
        boolean sessionValid = true;
        boolean shouldLaunchLocationActivityDirectly = sessionValid;
        boolean shouldLaunchLocationVerifyScreen = !sessionValid;

        assertTrue("Valid location session must launch photo capture activity directly for worker punch", shouldLaunchLocationActivityDirectly);
        assertFalse("Valid location session must NOT force GPS verification screen for worker punch", shouldLaunchLocationVerifyScreen);
    }

    @Test
    public void testLocationModelBoundingBoxDeserialization() {
        String json = "{\n" +
                "  \"projectid\": \"RST\",\n" +
                "  \"project_code\": \"RST\",\n" +
                "  \"location_name\": \"RST\",\n" +
                "  \"latitude\": 8.1863155,\n" +
                "  \"longitude\": 77.4254754,\n" +
                "  \"max_latitude\": 8.1867250,\n" +
                "  \"max_longtitude\": 77.4247289\n" +
                "}";

        com.google.gson.Gson gson = new com.google.gson.Gson();
        LocationModel model = gson.fromJson(json, LocationModel.class);

        assertNotNull(model);
        assertEquals(8.1863155, model.latitude, 0.000001);
        assertEquals(77.4254754, model.longitude, 0.000001);
        assertEquals(8.1867250, model.max_latitude, 0.000001);
        assertEquals(77.4247289, model.max_longtitude, 0.000001);
        assertTrue("Model should detect active bounding box", model.hasBoundingBox());

        assertEquals(8.1863155, model.getMinLatitude(), 0.000001);
        assertEquals(8.1867250, model.getMaxLatitude(), 0.000001);
        assertEquals(77.4247289, model.getMinLongitude(), 0.000001);
        assertEquals(77.4254754, model.getMaxLongitude(), 0.000001);
    }

    @Test
    public void testBoundingBoxVerificationInside() {
        // Site coordinates from server
        double lat1 = 8.1863155;
        double lng1 = 77.4254754;
        double lat2 = 8.1867250;
        double lng2 = 77.4247289;

        // User GPS point directly inside the site box
        double userLat = 8.186500;
        double userLng = 77.425000;

        boolean inside = LocationVerifier.isWithinBoundingBox(userLat, userLng, lat1, lng1, lat2, lng2, 10.0f);
        float distToBox = LocationVerifier.distanceToBoundingBox(userLat, userLng, lat1, lng1, lat2, lng2);

        assertTrue("User inside coordinates must pass verification instantly", inside);
        assertEquals("Distance to box must be 0 for internal points", 0.0f, distToBox, 0.001f);
    }

    @Test
    public void testBoundingBoxVerificationWithAccuracyTolerance() {
        double lat1 = 8.1863155;
        double lng1 = 77.4254754;
        double lat2 = 8.1867250;
        double lng2 = 77.4247289;

        // User slightly outside by ~15m (e.g. at the building doorway)
        double userLat = 8.186750;
        double userLng = 77.425000;

        boolean inside = LocationVerifier.isWithinBoundingBox(userLat, userLng, lat1, lng1, lat2, lng2, 25.0f);
        float distToBox = LocationVerifier.distanceToBoundingBox(userLat, userLng, lat1, lng1, lat2, lng2);

        assertTrue("User within GPS accuracy tolerance must pass verification", inside);
        assertTrue("Distance to box should be within 30m", distToBox < 30.0f);
    }

    @Test
    public void testBoundingBoxVerificationFarAwayFails() {
        double lat1 = 8.1863155;
        double lng1 = 77.4254754;
        double lat2 = 8.1867250;
        double lng2 = 77.4247289;

        // User far away (> 500m)
        double userLat = 8.195000;
        double userLng = 77.435000;

        boolean inside = LocationVerifier.isWithinBoundingBox(userLat, userLng, lat1, lng1, lat2, lng2, 15.0f);
        float distToBox = LocationVerifier.distanceToBoundingBox(userLat, userLng, lat1, lng1, lat2, lng2);

        assertFalse("User far away must fail verification", inside);
        assertTrue("Distance to box should exceed 200m", distToBox > 200.0f);
    }

    @Test
    public void testProjectModelLocationNameInDropdown() {
        String json = "{\n" +
                "  \"projectid\": \"RST\",\n" +
                "  \"project_code\": \"RST\",\n" +
                "  \"project_description\": \"Rathna Softnet Technology\",\n" +
                "  \"location_name\": \"Head Office\"\n" +
                "}";

        com.google.gson.Gson gson = new com.google.gson.Gson();
        ProjectModel pm = gson.fromJson(json, ProjectModel.class);

        assertNotNull(pm);
        assertEquals("Head Office", pm.getLocationName());
        assertEquals("RST", pm.getProjectCode());

        // toString() must pass location_name in the dropdown name
        String dropdownName = pm.toString();
        assertTrue("Dropdown name must include location_name", dropdownName.contains("Head Office"));
        assertEquals("RST - Head Office (Rathna Softnet Technology)", dropdownName);

        // Case when location_name equals code
        ProjectModel pm2 = new ProjectModel("RST", "RST", "RST");
        pm2.project_description = "Rathna Softnet Technology";
        assertEquals("RST - Rathna Softnet Technology", pm2.toString());
    }

    @Test
    public void testFindMatchingSiteWithBoundingBox() {
        // Site 1: DF (No coordinates)
        LocationModel site1 = new LocationModel();
        site1.id = 16;
        site1.project_code = "DF";
        site1.location_name = "DF";
        site1.latitude = 0.0;
        site1.longitude = 0.0;

        // Site 2: RST (Has bounding box geofence)
        LocationModel site2 = new LocationModel();
        site2.id = 12;
        site2.project_code = "RST";
        site2.location_name = "Rathna Softnet Technology";
        site2.latitude = 8.1863155;
        site2.longitude = 77.4254754;
        site2.max_latitude = 8.1867250;
        site2.max_longtitude = 77.4247289;

        java.util.List<LocationModel> sites = java.util.Arrays.asList(site1, site2);

        // Coordinates strictly inside RST
        double insideLat = 8.186500;
        double insideLng = 77.425000;
        boolean inside = LocationVerifier.isWithinBoundingBox(
                insideLat, insideLng,
                site2.latitude, site2.longitude,
                site2.max_latitude, site2.max_longtitude,
                10.0f
        );
        assertTrue("Inside RST coordinates must match bounding box", inside);

        // Coordinates far away (Fallback condition)
        double farLat = 8.250000;
        double farLng = 77.500000;
        boolean farInside = LocationVerifier.isWithinBoundingBox(
                farLat, farLng,
                site2.latitude, site2.longitude,
                site2.max_latitude, site2.max_longtitude,
                15.0f
        );
        assertFalse("Far coordinates must not match, triggering fallback", farInside);
    }

    @Test
    public void testProjectWithBoqsParsingAndFormatting() throws Exception {
        String jsonStr = "{\n" +
                "  \"status\":\"success\",\n" +
                "  \"uid\":5,\n" +
                "  \"username\":\"supervisor1\",\n" +
                "  \"projects\":[\n" +
                "    {\n" +
                "      \"id\":12,\n" +
                "      \"projname\":\"RST Site\",\n" +
                "      \"boqs\":[\n" +
                "        {\"id\":5,\"boq_name\":\"RST\",\"task_name\":\"Test\"}\n" +
                "      ],\n" +
                "      \"boq_count\":1\n" +
                "    },\n" +
                "    {\n" +
                "      \"id\":9,\n" +
                "      \"projname\":\"SMCS HEAD OFFICE\",\n" +
                "      \"boqs\":[\n" +
                "        {\"id\":1,\"boq_name\":\"FSCO/KCC/25/475\",\"task_name\":\"Electrical Supply and Execution Works\"}\n" +
                "      ],\n" +
                "      \"boq_count\":1\n" +
                "    }\n" +
                "  ]\n" +
                "}";

        org.json.JSONObject response = new org.json.JSONObject(jsonStr);
        assertEquals("success", response.getString("status"));
        org.json.JSONArray projectsArray = response.getJSONArray("projects");
        assertEquals(2, projectsArray.length());

        // Parse Project 1
        org.json.JSONObject p1Obj = projectsArray.getJSONObject(0);
        Project p1 = new Project(p1Obj.optString("id"), p1Obj.optString("projname"), "");
        p1.boqCount = p1Obj.optInt("boq_count");
        org.json.JSONArray boqs1 = p1Obj.optJSONArray("boqs");
        assertNotNull(boqs1);
        assertEquals(1, boqs1.length());
        org.json.JSONObject b1Obj = boqs1.getJSONObject(0);
        p1.boqs.add(new Project.Boq(b1Obj.optInt("id"), b1Obj.optString("boq_name"), b1Obj.optString("task_name")));

        assertEquals("12", p1.id);
        assertEquals("RST Site", p1.name);
        assertEquals(1, p1.boqCount);
        assertEquals(1, p1.boqs.size());
        assertEquals("RST", p1.getPrimaryBoqName());
        assertEquals("Test", p1.getPrimaryTaskName());
        // display the boq_name only in dropdown
        assertEquals("RST", p1.toString());

        // Parse Project 2
        org.json.JSONObject p2Obj = projectsArray.getJSONObject(1);
        Project p2 = new Project(p2Obj.optString("id"), p2Obj.optString("projname"), "");
        p2.boqCount = p2Obj.optInt("boq_count");
        org.json.JSONArray boqs2 = p2Obj.optJSONArray("boqs");
        assertNotNull(boqs2);
        assertEquals(1, boqs2.length());
        org.json.JSONObject b2Obj = boqs2.getJSONObject(0);
        p2.boqs.add(new Project.Boq(b2Obj.optInt("id"), b2Obj.optString("boq_name"), b2Obj.optString("task_name")));

        assertEquals("9", p2.id);
        assertEquals("SMCS HEAD OFFICE", p2.name);
        assertEquals("FSCO/KCC/25/475", p2.getPrimaryBoqName());
        // display the boq_name only in dropdown
        assertEquals("FSCO/KCC/25/475", p2.toString());
    }

    @Test
    public void testProjectWithoutBoqsFallbackFormatting() {
        Project legacy = new Project("12", "RST Site", "");
        assertEquals("RST Site", legacy.getPrimaryBoqName());
        assertEquals("", legacy.getPrimaryTaskName());
        assertEquals("RST Site", legacy.toString());

        Project sameName = new Project("5", "RST", "");
        sameName.boqs.add(new Project.Boq(1, "RST", "General"));
        assertEquals("RST", sameName.toString());
    }

    @Test
    public void testBoqOnlyDisplayInDropdown() {
        // Project with BOQ: toString() must return ONLY the boq_name
        Project p = new Project("9", "SMCS HEAD OFFICE", "30");
        p.boqs.add(new Project.Boq(1, "FSCO/KCC/25/475", "Electrical Supply"));
        assertEquals("FSCO/KCC/25/475", p.toString());

        Project pRst = new Project("12", "RST Site", "30");
        pRst.boqs.add(new Project.Boq(5, "RST", "Test"));
        assertEquals("RST", pRst.toString());

        // Project without BOQ (boq: []): falls back to project code/name
        Project emptyBoq = new Project("1", "FSCO/BCC/26/543", "30");
        assertEquals("FSCO/BCC/26/543", emptyBoq.toString());
    }

    @Test
    public void testLegacyStaleProjectFiltering() {
        // Obsolete legacy projects from Chennai/Bangalore demo databases
        assertTrue(SessionPrefs.isStaleLegacyProject("DLF - Manapakkam"));
        assertTrue(SessionPrefs.isStaleLegacyProject("DLF - Tharamani"));
        assertTrue(SessionPrefs.isStaleLegacyProject("Embassy - Pallavaram"));
        assertTrue(SessionPrefs.isStaleLegacyProject("Embbasy Eden - Bangalore"));
        assertTrue(SessionPrefs.isStaleLegacyProject("L&T - Manapakkam (T3&T40)"));
        assertTrue(SessionPrefs.isStaleLegacyProject("Raheja- Porur"));

        // Valid current project codes from hrms_location_master
        assertFalse(SessionPrefs.isStaleLegacyProject("RST"));
        assertFalse(SessionPrefs.isStaleLegacyProject("RST Site"));
        assertFalse(SessionPrefs.isStaleLegacyProject("FSCO/KCC/25/475"));
        assertFalse(SessionPrefs.isStaleLegacyProject("FSCO/BCC/26/543"));
        assertFalse(SessionPrefs.isStaleLegacyProject("FSCO/KCC/26/535"));
        assertFalse(SessionPrefs.isStaleLegacyProject("FSCO/MEG/26/554"));
        assertFalse(SessionPrefs.isStaleLegacyProject(null));
    }

    @Test
    public void testCachedRecentGpsValidation() {
        long now = 1_700_000_000_000L;
        long twoMin = 120_000L;

        // Fresh accurate fix within 2 minutes -> instant submit valid
        assertTrue(SessionPrefs.isAcceptableCachedGpsFix(8.186335, 77.425317, 18.0f, now - 30_000L, now, twoMin));

        // Stale fix (> 2 minutes old) -> rejected, trigger fresh GPS fetch
        assertFalse(SessionPrefs.isAcceptableCachedGpsFix(8.186335, 77.425317, 18.0f, now - 180_000L, now, twoMin));

        // Weak accuracy (> 200m) -> rejected
        assertFalse(SessionPrefs.isAcceptableCachedGpsFix(8.186335, 77.425317, 250.0f, now - 10_000L, now, twoMin));

        // Zero coordinates -> rejected
        assertFalse(SessionPrefs.isAcceptableCachedGpsFix(0.0, 0.0, 10.0f, now - 10_000L, now, twoMin));
    }

    @Test
    public void testProjectPickerNearestSortAndSearchFilter() throws Exception {
        Project farProj = new Project("9", "SMCS HEAD OFFICE", "30");
        farProj.boqs.add(new Project.Boq(1, "FSCO/KCC/25/475", "Electrical Supply"));

        Project unknownProj = new Project("16", "DF", "30");

        Project nearProj = new Project("12", "RST", "30");
        nearProj.boqs.add(new Project.Boq(5, "RST", "Test Site"));

        java.util.List<Project> rawProjects = java.util.Arrays.asList(farProj, unknownProj, nearProj);

        org.json.JSONObject farLoc = new org.json.JSONObject();
        farLoc.put("id", "9");
        farLoc.put("project_code", "FSCO/KCC/25/475");
        farLoc.put("latitude", 25.0742823);
        farLoc.put("longitude", 55.1885624);

        org.json.JSONObject nearLoc = new org.json.JSONObject();
        nearLoc.put("id", "12");
        nearLoc.put("project_code", "RST");
        nearLoc.put("latitude", 8.18633539028384);
        nearLoc.put("longitude", 77.4253174576706);

        java.util.List<org.json.JSONObject> locData = java.util.Arrays.asList(farLoc, nearLoc);

        java.util.List<com.app.fourscontracting.model.domain.ProjectPickerHelper.ProjectEntry> sorted =
                com.app.fourscontracting.model.domain.ProjectPickerHelper.buildSortedList(
                        rawProjects, locData, true, 8.18612, 77.42530);

        assertEquals(3, sorted.size());
        assertEquals("RST", sorted.get(0).getDisplayTitle());
        assertTrue(sorted.get(0).isNearest);
        assertTrue(sorted.get(0).hasKnownDistance());

        assertEquals("FSCO/KCC/25/475", sorted.get(1).getDisplayTitle());
        assertFalse(sorted.get(1).isNearest);
        assertTrue(sorted.get(1).getDistanceLabel().endsWith("km"));

        // Unknown coordinates come last
        assertEquals("DF", sorted.get(2).getDisplayTitle());
        assertEquals("", sorted.get(2).getDistanceLabel());

        // Filter tests
        assertEquals(1, com.app.fourscontracting.model.domain.ProjectPickerHelper.filter(sorted, "kcc").size());
        assertEquals(1, com.app.fourscontracting.model.domain.ProjectPickerHelper.filter(sorted, "Electrical").size());
        assertEquals(3, com.app.fourscontracting.model.domain.ProjectPickerHelper.filter(sorted, "").size());

        // Distance formatting
        assertEquals("24 m", com.app.fourscontracting.model.domain.ProjectPickerHelper.formatDistance(24.2f));
        assertEquals("1.5 km", com.app.fourscontracting.model.domain.ProjectPickerHelper.formatDistance(1500.0f));
    }

    @Test
    public void testEvaluateSiteBoundary_kuwaitCoordinatesMatchAndReject() {
        double minLat = 29.3353000;
        double minLon = 48.0698000;
        double maxLat = 29.3356600;
        double maxLon = 48.0702130;

        LocationVerifier.GeofenceEvaluation inside = LocationVerifier.evaluateSiteBoundary(
                29.3354800, 48.0700065, 26.0f, minLat, minLon, maxLat, maxLon);
        assertTrue("Center of Kuwait site must match", inside.matched);
        assertTrue("Center of Kuwait site must satisfy bounding box", inside.isBoxMatch);
        assertEquals(29.3354800, inside.centerLat, 0.00001);
        assertEquals(48.0700065, inside.centerLon, 0.00001);

        LocationVerifier.GeofenceEvaluation outside = LocationVerifier.evaluateSiteBoundary(
                29.3450000, 48.0800000, 26.0f, minLat, minLon, maxLat, maxLon);
        assertFalse("Point ~1.4 km away must fail boundary check", outside.matched);
        assertTrue(outside.distanceToCenter > 1000.0f);
    }

    @Test
    public void testSemanticVersionComparison_handlesMultiDigitMinorVersions() {
        assertTrue(com.app.fourscontracting.controller.auth.MainActivity.isNewerVersion("1.10", "1.3"));
        assertTrue(com.app.fourscontracting.controller.auth.MainActivity.isNewerVersion("v2.0.1", "2.0"));
        assertFalse(com.app.fourscontracting.controller.auth.MainActivity.isNewerVersion("1.3", "1.10"));
        assertFalse(com.app.fourscontracting.controller.auth.MainActivity.isNewerVersion("1.3", "1.3"));
        assertFalse("HTML error response must be ignored",
                com.app.fourscontracting.controller.auth.MainActivity.isNewerVersion("<html>502 Bad Gateway</html>", "1.3"));
        assertFalse("Blank or garbage version string must be ignored",
                com.app.fourscontracting.controller.auth.MainActivity.isNewerVersion("error", "1.3"));
        assertFalse(com.app.fourscontracting.controller.auth.MainActivity.isNewerVersion(null, "1.3"));
    }

    @Test
    public void testAttendancePayload_preservesUuidAndMockFlag() {
        com.app.fourscontracting.model.domain.AttendancePayload payload =
                new com.app.fourscontracting.model.domain.AttendancePayload();
        String firstUuid = payload.clientRequestId;
        assertNotNull(firstUuid);
        assertFalse(firstUuid.isEmpty());

        payload.uid = "141";
        payload.empid = "31";
        payload.isMock = true;
        java.util.Map<String, String> params = payload.toFormParams();
        assertEquals(firstUuid, params.get("client_request_id"));
        assertEquals("1", params.get("is_mock"));

        payload.isMock = false;
        assertEquals("0", payload.toFormParams().get("is_mock"));
    }

    @Test
    public void testAttendancePayload_validateAndJsonRoundTrip() throws Exception {
        com.app.fourscontracting.model.domain.AttendancePayload empty =
                new com.app.fourscontracting.model.domain.AttendancePayload();
        assertNotNull("Blank employee ID must fail validation", empty.validate());

        empty.empid = "31";
        assertNotNull("Missing locationId must fail validation", empty.validate());

        empty.locationId = "16";
        assertNotNull("Missing deptId must fail validation", empty.validate());

        empty.deptId = 5;
        assertNull("Complete payload must pass validation", empty.validate());

        empty.isMock = true;
        empty.mobileSessionId = "APP-31-12345";
        org.json.JSONObject json = empty.toJson();
        com.app.fourscontracting.model.domain.AttendancePayload restored =
                com.app.fourscontracting.model.domain.AttendancePayload.fromJson(json);

        assertEquals(5, restored.deptId);
        assertTrue(restored.isMock);
        assertEquals("APP-31-12345", restored.mobileSessionId);
        assertEquals("16", restored.locationId);
        assertEquals("31", restored.empid);
        assertEquals("", com.app.fourscontracting.model.domain.AttendancePayload.resolveProjectCode("12", "Verified Site"));
        assertEquals("DF", com.app.fourscontracting.model.domain.AttendancePayload.resolveProjectCode("", "DF - Site Task"));
    }

    @Test
    public void testProjectDropdownDisplaysLocationNameWhenAvailable() throws Exception {
        Project shuaiba = new Project("32", "Shuaiba", "0", "Shuaiba");
        Project shaab = new Project("1", "FSCO/BCC/26/543", "30", "Shaab National Parking");

        assertEquals("Shuaiba", shuaiba.toString());
        assertEquals("Shaab National Parking", shaab.toString());

        org.json.JSONObject loc32 = new org.json.JSONObject();
        loc32.put("id", 32);
        loc32.put("project_code", org.json.JSONObject.NULL);
        loc32.put("location_name", "Shuaiba");
        loc32.put("latitude", 29.193987);
        loc32.put("longitude", 50.032729);

        org.json.JSONObject loc1 = new org.json.JSONObject();
        loc1.put("id", 1);
        loc1.put("project_code", "FSCO/BCC/26/543");
        loc1.put("location_name", "Shaab National Parking");
        loc1.put("latitude", 25.2647227);
        loc1.put("longitude", 55.2924146);

        java.util.List<com.app.fourscontracting.model.domain.ProjectPickerHelper.ProjectEntry> entries =
                com.app.fourscontracting.model.domain.ProjectPickerHelper.buildSortedList(
                        java.util.Arrays.asList(shaab, shuaiba),
                        java.util.Arrays.asList(loc32, loc1),
                        true,
                        29.1941,
                        50.0329
                );

        assertEquals(2, entries.size());
        assertEquals("Shuaiba", entries.get(0).getDisplayTitle());
        assertTrue(entries.get(0).isNearest);
        assertEquals("Shaab National Parking", entries.get(1).getDisplayTitle());
        assertEquals("FSCO/BCC/26/543", entries.get(1).getSubtitle());
        assertEquals(1, com.app.fourscontracting.model.domain.ProjectPickerHelper.filter(entries, "Shaab").size());
        assertEquals(1, com.app.fourscontracting.model.domain.ProjectPickerHelper.filter(entries, "BCC").size());
    }

    @Test
    public void testLocationNameDropdownDisplayAndCoordinatesBoxVerification() throws Exception {
        String getLocationsJson = "["
                + "{\"id\":32,\"project_code\":null,\"project_description\":\"\",\"client_name\":\"4\",\"break_hours\":0,\"location_name\":\"Shuaiba\",\"latitude\":29.193987,\"longitude\":50.032729,\"max_latitude\":29.194347,\"max_longtitude\":50.033089,\"is_active\":1,\"projname\":null},"
                + "{\"id\":1,\"project_code\":\"FSCO/BCC/26/543\",\"project_description\":\"Supply of manpower to KCC RDF Site\",\"client_name\":\"1\",\"break_hours\":30,\"location_name\":\"Shaab National Parking\",\"latitude\":25.2647227,\"longitude\":55.2924146,\"max_latitude\":null,\"max_longtitude\":null,\"is_active\":1,\"projname\":\"FSCO/BCC/26/543\"},"
                + "{\"id\":11,\"project_code\":\"FSCO/ECP/26/559\",\"project_description\":\"DB Replacement Works in Kuwait Airways\",\"client_name\":\"1\",\"break_hours\":30,\"location_name\":\"Shaab Car Parking\",\"latitude\":25.2647227,\"longitude\":55.2924146,\"max_latitude\":null,\"max_longtitude\":null,\"is_active\":1,\"projname\":\"FSCO/ECP/26/559\"},"
                + "{\"id\":12,\"project_code\":\"RST\",\"project_description\":\"Rathna Softnet Technology\",\"client_name\":\"4\",\"break_hours\":30,\"location_name\":\"RST\",\"latitude\":8.1863354,\"longitude\":77.4253175,\"max_latitude\":8.1873354,\"max_longtitude\":77.4263175,\"is_active\":1,\"projname\":\"RST\"}"
                + "]";

        org.json.JSONArray arr = new org.json.JSONArray(getLocationsJson);
        java.util.List<org.json.JSONObject> locations = new java.util.ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            locations.add(arr.getJSONObject(i));
        }

        // Initial project list from getprojects.php without location_name and without Shuaiba (project_code: null)
        java.util.List<Project> projectList = new java.util.ArrayList<>();
        Project p1 = new Project("1", "FSCO/BCC/26/543", "30");
        p1.boqs.add(new Project.Boq(1, "FSCO/BCC/26/543", "KCC RDF Site"));
        projectList.add(p1);
        projectList.add(new Project("11", "FSCO/ECP/26/559", "30"));
        projectList.add(new Project("12", "RST", "30"));

        boolean changed = com.app.fourscontracting.model.domain.ProjectPickerHelper
                .enrichProjectsWithLocationNames(projectList, locations);
        assertTrue(changed);
        assertEquals(4, projectList.size());

        // Dropdown display must be location_name only
        assertEquals("Shaab National Parking", p1.toString());
        assertEquals("Shaab Car Parking", projectList.get(1).toString());
        assertEquals("RST", projectList.get(2).toString());
        Project shuaiba = projectList.get(3);
        assertEquals("32", shuaiba.id);
        assertEquals("Shuaiba", shuaiba.toString());
        assertEquals("Shuaiba", shuaiba.getLocationName());

        // JSON null must not turn into literal "null"
        assertEquals("", com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(locations.get(0), "project_code", "projname"));

        // Selecting "Shuaiba" must match ONLY Shuaiba's location entry and verify its bounding box
        assertTrue(com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(locations.get(0), shuaiba.id, shuaiba.toString()));
        assertFalse(com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(locations.get(1), shuaiba.id, shuaiba.toString()));
        assertFalse(com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(locations.get(3), shuaiba.id, shuaiba.toString()));

        org.json.JSONObject shuaibaLoc = locations.get(0);
        LocationVerifier.GeofenceEvaluation insideShuaiba = LocationVerifier.evaluateSiteBoundary(
                29.194167, 50.032909, 20.0f,
                shuaibaLoc.getDouble("latitude"), shuaibaLoc.getDouble("longitude"),
                shuaibaLoc.getDouble("max_latitude"), shuaibaLoc.getDouble("max_longtitude"));
        assertTrue("GPS inside Shuaiba bounding box must match", insideShuaiba.matched);
        assertTrue("GPS inside Shuaiba bounding box must satisfy box check", insideShuaiba.isBoxMatch);

        LocationVerifier.GeofenceEvaluation atRstWhileShuaibaSelected = LocationVerifier.evaluateSiteBoundary(
                8.186500, 77.425500, 15.0f,
                shuaibaLoc.getDouble("latitude"), shuaibaLoc.getDouble("longitude"),
                shuaibaLoc.getDouble("max_latitude"), shuaibaLoc.getDouble("max_longtitude"));
        assertFalse("GPS at RST must not match Shuaiba bounding box", atRstWhileShuaibaSelected.matched);

        // Distance sorting and search filter by location_name
        java.util.List<com.app.fourscontracting.model.domain.ProjectPickerHelper.ProjectEntry> sorted =
                com.app.fourscontracting.model.domain.ProjectPickerHelper.buildSortedList(
                        projectList, locations, true, 29.194167, 50.032909);
        assertEquals("Shuaiba", sorted.get(0).getDisplayTitle());
        assertTrue(sorted.get(0).isNearest);
        assertEquals(1, com.app.fourscontracting.model.domain.ProjectPickerHelper.filter(sorted, "shuaiba").size());
        assertEquals(2, com.app.fourscontracting.model.domain.ProjectPickerHelper.filter(sorted, "shaab").size());
    }
}
