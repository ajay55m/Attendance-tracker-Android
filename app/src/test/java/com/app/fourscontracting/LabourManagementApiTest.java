package com.app.fourscontracting;

import com.android.volley.NetworkResponse;
import com.android.volley.NoConnectionError;
import com.android.volley.TimeoutError;
import com.android.volley.VolleyError;
import com.app.fourscontracting.model.api.LabourManagementApi;
import com.app.fourscontracting.model.domain.SiteAccessGuard;
import com.app.fourscontracting.model.entity.LocationModel;
import com.app.fourscontracting.model.entity.LabourEmployeeModel;
import com.app.fourscontracting.model.entity.Project;

import org.junit.Test;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Locale;
import java.util.TimeZone;
import java.text.SimpleDateFormat;

import static org.junit.Assert.assertEquals;

public class LabourManagementApiTest {

    @Test
    public void parsesOffDutyLabourEmployeeAsAvailable() throws Exception {
        JSONObject json = new JSONObject("{"
                + "\"id\":\"38\","
                + "\"name\":\"EMJEE KUMAR\","
                + "\"created_by_user_id\":\"85\","
                + "\"status_code\":\"OFF_DUTY\","
                + "\"display_text\":\"Not Clocked In\","
                + "\"can_in\":true,"
                + "\"can_out\":false,"
                + "\"photo\":\"https://4scontracting.com/photo.jpg\""
                + "}");

        LabourEmployeeModel employee = new LabourEmployeeModel(json);
        assertEquals("38", employee.getId());
        assertEquals("EMJEE KUMAR", employee.getName());
        assertEquals("85", employee.getCreatedByUserId());
        assertEquals(false, employee.isClockedIn());
        assertEquals(false, employee.isClockedOut());
        assertEquals(true, employee.isCanIn());
    }

    @Test
    public void plainLabourEmployeeConstructorDefaultsCreatedByUserIdToEmpty() {
        LabourEmployeeModel employee = new LabourEmployeeModel(
                "38", "EMJEE KUMAR", "OFF_DUTY", "Not Clocked In",
                "", "", true, false, "General");

        assertEquals("", employee.getCreatedByUserId());
    }

    @Test
    public void previousDayCheckInAndCheckoutResetForToday() throws Exception {
        Calendar yesterday = Calendar.getInstance(TimeZone.getTimeZone("Asia/Dubai"), Locale.US);
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        String yesterdayDate = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(yesterday.getTime());

        JSONObject json = new JSONObject("{"
                + "\"id\":\"38\","
                + "\"name\":\"EMJEE KUMAR\","
                + "\"attendance_date\":\"" + yesterdayDate + "\","
                + "\"status_code\":\"COMPLETED\","
                + "\"display_text\":\"Checked Out\","
                + "\"can_in\":false,"
                + "\"can_out\":false,"
                + "\"has_in\":true,"
                + "\"has_out\":true,"
                + "\"time_in\":\"08:00\","
                + "\"time_out\":\"17:00\""
                + "}");

        LabourEmployeeModel employee = new LabourEmployeeModel(json);
        assertEquals(false, employee.isClockedIn());
        assertEquals(false, employee.isClockedOut());
        assertEquals(true, employee.isCanIn());
        assertEquals(false, employee.isCanOut());
        assertEquals("", employee.getTimeIn());
        assertEquals("", employee.getTimeOut());
    }

    @Test
    public void currentDayCheckInAndCheckoutRemainUnchanged() throws Exception {
        Calendar today = Calendar.getInstance(TimeZone.getTimeZone("Asia/Dubai"), Locale.US);
        String todayDate = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(today.getTime());

        JSONObject json = new JSONObject("{"
                + "\"id\":\"38\","
                + "\"name\":\"EMJEE KUMAR\","
                + "\"attendance_date\":\"" + todayDate + "\","
                + "\"status_code\":\"IN_HERE\","
                + "\"display_text\":\"Time In Marked\","
                + "\"can_in\":false,"
                + "\"can_out\":true,"
                + "\"time_in\":\"08:00\""
                + "}");

        LabourEmployeeModel employee = new LabourEmployeeModel(json);
        assertEquals(true, employee.isClockedIn());
        assertEquals(true, employee.isCanOut());
    }

    @Test
    public void resolveErrorMessage_mapsTimeoutNoConnectionAndServerErrors() {
        assertEquals(
                "Server took too long to respond. Tap to retry.",
                LabourManagementApi.resolveErrorMessage(new TimeoutError(), "fallback"));

        assertEquals(
                "No internet connection. Check network and tap to retry.",
                LabourManagementApi.resolveErrorMessage(new NoConnectionError(), "fallback"));

        NetworkResponse server503 = new NetworkResponse(503, new byte[0], false, 0L, Collections.emptyList());
        assertEquals(
                "Server temporarily unavailable (503). Tap to retry.",
                LabourManagementApi.resolveErrorMessage(new VolleyError(server503), "fallback"));

        assertEquals(
                "fallback",
                LabourManagementApi.resolveErrorMessage(new VolleyError("other"), "fallback"));
    }

    @Test
    public void resolveNumericLocationId_resolvesNonNumericSiteNamesAndCodes() {
        LocationModel rst = new LocationModel();
        rst.id = 12;
        rst.project_code = "RST";
        rst.location_name = "RST";

        LocationModel shuaiba = new LocationModel();
        shuaiba.id = 32;
        shuaiba.project_code = "SHUAIBA";
        shuaiba.location_name = "Shuaiba";

        Project p = new Project("1", "FSCO/BCC/26/543", "30", "Shaab National Parking");

        assertEquals("12", SiteAccessGuard.resolveNumericLocationId("12", "RST", Arrays.asList(rst, shuaiba), Collections.singletonList(p)));
        assertEquals("12", SiteAccessGuard.resolveNumericLocationId("RST", "RST", Arrays.asList(rst, shuaiba), Collections.singletonList(p)));
        assertEquals("32", SiteAccessGuard.resolveNumericLocationId("0", "Shuaiba", Arrays.asList(rst, shuaiba), Collections.singletonList(p)));
        assertEquals("1", SiteAccessGuard.resolveNumericLocationId("", "Shaab National Parking", Arrays.asList(rst, shuaiba), Collections.singletonList(p)));
        assertEquals("", SiteAccessGuard.resolveNumericLocationId("0", "Unknown Site", Arrays.asList(rst, shuaiba), Collections.singletonList(p)));
        assertEquals("12", SiteAccessGuard.resolveNumericLocationId("1", "RST", Arrays.asList(rst, shuaiba), Collections.singletonList(p)));
    }

    @Test
    public void extractJsonObject_stripsBomNullBytesAndPhpNotices() throws Exception {
        String dirty = "\uFEFF\u0000  <br /><b>Notice</b>: minor\n{"
                + "\"stats\":{\"total_staff\":19,\"present_here\":0,\"absent\":19},"
                + "\"employees\":["
                + "{\"id\":\"38\",\"name\":\"EMJEE KUMAR\",\"status_code\":\"OFF_DUTY\",\"display_text\":\"Not Clocked In\",\"can_in\":true,\"can_out\":false,\"site_name\":\"\",\"photo\":\"https://4scontracting.com/SMCS_APP/subcontractor/get_photo.php?id=38\"}"
                + "]} trailing";

        JSONObject obj = LabourManagementApi.extractJsonObject(dirty);
        LabourManagementApi.ParsedEmployeesResult parsed = LabourManagementApi.parseEmployeesResponse(obj);

        assertEquals(19, parsed.totalCount);
        assertEquals(0, parsed.inCount);
        assertEquals(19, parsed.outCount);
        assertEquals(1, parsed.employees.size());
        assertEquals("38", parsed.employees.get(0).getId());
        assertEquals("EMJEE KUMAR", parsed.employees.get(0).getName());
        assertEquals(false, parsed.employees.get(0).isClockedIn());
        assertEquals(false, parsed.employees.get(0).isClockedOut());
        assertEquals(true, parsed.employees.get(0).isCanIn());
    }
}
