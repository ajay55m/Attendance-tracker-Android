package com.app.fourscontracting;

import com.app.fourscontracting.model.domain.EmployeeSearchHelper;
import com.app.fourscontracting.model.entity.AttendanceRecordModel;
import com.app.fourscontracting.model.entity.LabourEmployeeModel;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class EmployeeSearchHelperTest {

    @Test
    public void buildFromAttendanceRecords_deduplicatesAndFormatsEmpNo() {
        AttendanceRecordModel r1 = new AttendanceRecordModel(
                "1", "10", "12", "MOHAN RAMALINGAM", "FSCO/1", "08:52 AM", "", 0, true, false, "", "");
        r1.setEmpNo("E12");
        AttendanceRecordModel r2 = new AttendanceRecordModel(
                "2", "10", "12", "MOHAN RAMALINGAM", "FSCO/1", "09:10 AM", "", 0, true, false, "", "");
        r2.setEmpNo("E12");
        AttendanceRecordModel r3 = new AttendanceRecordModel(
                "3", "11", "62", "Abdul Martin", "RST", "08:09 AM", "08:40 AM", 0, true, true, "", "");

        List<EmployeeSearchHelper.SearchOption> options =
                EmployeeSearchHelper.buildFromAttendanceRecords(Arrays.asList(r1, r2, r3));

        assertEquals(2, options.size());
        assertEquals("MOHAN RAMALINGAM (E12)", options.get(0).displayLabel);
        assertEquals("Abdul Martin (#62)", options.get(1).displayLabel);
    }

    @Test
    public void filterOptions_supportsSubstringNameAndId() {
        LabourEmployeeModel e1 = new LabourEmployeeModel(
                "62", "Abdul Martin", "READY", "Ready", "", "", true, false, "Electrical");
        LabourEmployeeModel e2 = new LabourEmployeeModel(
                "12", "Mohan Ramalingam", "READY", "Ready", "", "", true, false, "Civil");

        List<EmployeeSearchHelper.SearchOption> options =
                EmployeeSearchHelper.buildFromLabourEmployees(Arrays.asList(e1, e2));

        assertEquals(1, EmployeeSearchHelper.filterOptions(options, "ram").size());
        assertEquals("Mohan Ramalingam (#12)", EmployeeSearchHelper.filterOptions(options, "ram").get(0).displayLabel);
        assertEquals(1, EmployeeSearchHelper.filterOptions(options, "62").size());
        assertEquals(2, EmployeeSearchHelper.filterOptions(options, "").size());
    }

    @Test
    public void filterAttendanceAndLabour_matchesSelectedDropdownLabel() {
        AttendanceRecordModel r1 = new AttendanceRecordModel(
                "1", "10", "12", "MOHAN RAMALINGAM", "FSCO/1", "08:52 AM", "", 0, true, false, "", "");
        r1.setEmpNo("E12");
        AttendanceRecordModel r2 = new AttendanceRecordModel(
                "2", "11", "6", "Aswathi Mani", "FSCO/1", "08:50 AM", "", 0, true, false, "", "");
        r2.setEmpNo("E6");

        List<AttendanceRecordModel> matchedAttendance = EmployeeSearchHelper.filterAttendanceRecords(
                Arrays.asList(r1, r2), "MOHAN RAMALINGAM (E12)");
        assertEquals(1, matchedAttendance.size());
        assertEquals("12", matchedAttendance.get(0).getEmpId());

        LabourEmployeeModel l1 = new LabourEmployeeModel(
                "62", "Abdul Martin", "READY", "Ready", "", "", true, false, "Electrical");
        LabourEmployeeModel l2 = new LabourEmployeeModel(
                "12", "Mohan Ramalingam", "READY", "Ready", "", "", true, false, "Civil");

        List<LabourEmployeeModel> matchedLabour = EmployeeSearchHelper.filterLabourEmployees(
                Arrays.asList(l1, l2), "Abdul Martin (#62)");
        assertEquals(1, matchedLabour.size());
        assertEquals("62", matchedLabour.get(0).getId());
    }
}
