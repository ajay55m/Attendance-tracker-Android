package com.app.fourscontracting.model.entity;

public class MoveRecordModel {
    private final String moveId;
    private final String attendanceId;
    private final String empId;
    private final String firstName;
    private final String projName;
    private final String inTime;
    private final String outTime;
    private final boolean hasIn;
    private final boolean hasOut;
    private final String inPhotoUrl;
    private final String outPhotoUrl;
    private int shiftNo = 2;
    private String date = "";
    private String locationId = "";
    private String locationName = "";
    private int breakMinutes;
    private Integer locationBreakHours;

    public MoveRecordModel(String moveId, String firstName, String projName, String inTime,
                           String outTime, boolean hasIn, boolean hasOut,
                           String inPhotoUrl, String outPhotoUrl) {
        this(moveId, "", "", firstName, projName, inTime, outTime, hasIn, hasOut, inPhotoUrl, outPhotoUrl, 2);
    }

    public MoveRecordModel(String moveId, String empId, String firstName, String projName, String inTime,
                           String outTime, boolean hasIn, boolean hasOut,
                           String inPhotoUrl, String outPhotoUrl) {
        this(moveId, "", empId, firstName, projName, inTime, outTime, hasIn, hasOut, inPhotoUrl, outPhotoUrl, 2);
    }

    public MoveRecordModel(String moveId, String attendanceId, String empId, String firstName, String projName, String inTime,
                           String outTime, boolean hasIn, boolean hasOut,
                           String inPhotoUrl, String outPhotoUrl, int shiftNo) {
        this(moveId, attendanceId, empId, firstName, projName, inTime, outTime, hasIn, hasOut, inPhotoUrl, outPhotoUrl, shiftNo, "");
    }

    public MoveRecordModel(String moveId, String attendanceId, String empId, String firstName, String projName, String inTime,
                           String outTime, boolean hasIn, boolean hasOut,
                           String inPhotoUrl, String outPhotoUrl, int shiftNo, String date) {
        this.moveId = moveId != null ? moveId : "";
        this.attendanceId = attendanceId != null ? attendanceId : "";
        this.empId = empId != null ? empId : "";
        this.firstName = firstName != null ? firstName : "";
        this.projName = projName != null ? projName : "";
        this.inTime = inTime != null ? inTime : "";
        this.outTime = outTime != null ? outTime : "";
        this.hasIn = hasIn;
        this.hasOut = hasOut;
        this.inPhotoUrl = inPhotoUrl != null ? inPhotoUrl : "";
        this.outPhotoUrl = outPhotoUrl != null ? outPhotoUrl : "";
        this.shiftNo = shiftNo > 0 ? shiftNo : 2;
        this.date = date != null ? date.trim() : "";
    }

    public String getMoveId() {
        return moveId;
    }

    public String getAttendanceId() {
        return attendanceId != null ? attendanceId : "";
    }

    public int getShiftNo() {
        return shiftNo > 0 ? shiftNo : 2;
    }

    public void setShiftNo(int shiftNo) {
        this.shiftNo = shiftNo > 0 ? shiftNo : 2;
    }

    public String getEmpId() {
        return empId != null ? empId.trim() : "";
    }

    public String getFirstName() {
        return firstName;
    }

    public String getProjName() {
        return projName;
    }

    public String getInTime() {
        return inTime;
    }

    public String getOutTime() {
        return outTime;
    }

    public boolean isHasIn() {
        return hasIn || (inTime != null && !inTime.trim().isEmpty() && !"--".equals(inTime.trim()) && !"--:--".equals(inTime.trim()));
    }

    public boolean isHasOut() {
        return hasOut || (outTime != null && !outTime.trim().isEmpty() && !"--".equals(outTime.trim()) && !"--:--".equals(outTime.trim()));
    }

    public String getInPhotoUrl() {
        if (inPhotoUrl != null && !inPhotoUrl.trim().isEmpty() && !"null".equalsIgnoreCase(inPhotoUrl.trim()) && !"0".equals(inPhotoUrl.trim())) {
            String val = inPhotoUrl.trim();
            if (isNumeric(val) && moveId != null && !moveId.trim().isEmpty()) {
                return "view_attendance_img.php?image_id=" + val + "&move_id=" + moveId.trim() + "&type=in&source=hrms";
            }
            return val;
        }
        if (moveId != null && !moveId.trim().isEmpty() && !"null".equalsIgnoreCase(moveId.trim()) && !"0".equals(moveId.trim())) {
            return "view_attendance_img.php?move_id=" + moveId.trim() + "&type=in&source=hrms";
        }
        return "";
    }

    public String getOutPhotoUrl() {
        if (outPhotoUrl != null && !outPhotoUrl.trim().isEmpty() && !"null".equalsIgnoreCase(outPhotoUrl.trim()) && !"0".equals(outPhotoUrl.trim())) {
            String val = outPhotoUrl.trim();
            if (isNumeric(val) && moveId != null && !moveId.trim().isEmpty()) {
                return "view_attendance_img.php?image_id=" + val + "&move_id=" + moveId.trim() + "&type=out&source=hrms";
            }
            return val;
        }
        if (moveId != null && !moveId.trim().isEmpty() && !"null".equalsIgnoreCase(moveId.trim()) && !"0".equals(moveId.trim())) {
            return "view_attendance_img.php?move_id=" + moveId.trim() + "&type=out&source=hrms";
        }
        return "";
    }

    private static boolean isNumeric(String str) {
        if (str == null || str.trim().isEmpty()) return false;
        for (char c : str.trim().toCharArray()) {
            if (!Character.isDigit(c)) return false;
        }
        return true;
    }

    public boolean isActive() {
        if (!hasOut) return true;
        if (outTime == null || outTime.trim().isEmpty() || "--".equals(outTime.trim())) {
            return true;
        }
        String t = outTime.trim();
        return "00:00:00".equals(t) || "00.00.00".equals(t) || "00:00".equals(t) || "12:00 AM".equalsIgnoreCase(t) || "12.00 AM".equalsIgnoreCase(t) || "null".equalsIgnoreCase(t);
    }

    public String getDate() {
        return date != null ? date : "";
    }

    public void setDate(String date) {
        this.date = date != null ? date.trim() : "";
    }

    public String getLocationId() {
        return locationId != null ? locationId : "";
    }

    public void setLocationId(String locationId) {
        this.locationId = cleanMeta(locationId);
    }

    public String getLocationName() {
        return locationName != null ? locationName : "";
    }

    public void setLocationName(String locationName) {
        this.locationName = cleanMeta(locationName);
    }

    public int getBreakMinutes() {
        return breakMinutes;
    }

    public void setBreakMinutes(int breakMinutes) {
        this.breakMinutes = Math.max(0, breakMinutes);
    }

    public Integer getLocationBreakHours() {
        return locationBreakHours;
    }

    public Integer getLocationBreakMinutes() {
        return locationBreakHours;
    }

    public void setLocationBreakHours(Integer locationBreakHours) {
        this.locationBreakHours = locationBreakHours != null && locationBreakHours >= 0
                ? locationBreakHours : null;
    }

    public void setLocationBreakMinutes(Integer locationBreakMinutes) {
        setLocationBreakHours(locationBreakMinutes);
    }

    private static String cleanMeta(String val) {
        if (val == null) return "";
        String t = val.trim();
        return ("null".equalsIgnoreCase(t) || "--".equals(t)) ? "" : t;
    }

    public boolean isPastDate() {
        if (date == null || date.trim().isEmpty()) {
            return false;
        }
        return AttendanceRecordModel.isDateBeforeToday(date);
    }

    public boolean canCheckOut() {
        if (!isActive()) return false;
        if (isPastDate()) return false;
        return true;
    }
}
