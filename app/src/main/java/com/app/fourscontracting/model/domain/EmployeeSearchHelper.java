package com.app.fourscontracting.model.domain;

import com.app.fourscontracting.model.entity.AttendanceRecordModel;
import com.app.fourscontracting.model.entity.LabourEmployeeModel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure domain helper for building deduplicated employee auto-search dropdown options
 * and performing case-insensitive substring matching across Manage Attendance and Labour screens.
 */
public final class EmployeeSearchHelper {

    private EmployeeSearchHelper() {}

    public static final class SearchOption {
        public final String displayLabel;
        public final String searchableText;

        public SearchOption(String displayLabel, String searchableText) {
            this.displayLabel = displayLabel != null ? displayLabel : "";
            this.searchableText = searchableText != null ? searchableText.toLowerCase(Locale.US) : "";
        }

        @Override
        public String toString() {
            return displayLabel;
        }
    }

    /** Formats e.g. "MOHAN RAMALINGAM (E12)" or "Worker Name (#45)". */
    public static String formatOptionLabel(String name, String empNo, String empId) {
        String cleanName = clean(name);
        String cleanNo = clean(empNo);
        String cleanId = clean(empId);
        if (cleanName.isEmpty()) {
            if (!cleanNo.isEmpty()) return cleanNo;
            return !cleanId.isEmpty() ? "#" + cleanId : "";
        }
        if (!cleanNo.isEmpty()) {
            return cleanName + " (" + cleanNo + ")";
        }
        if (!cleanId.isEmpty()) {
            return cleanName + " (#" + cleanId + ")";
        }
        return cleanName;
    }

    public static List<SearchOption> buildFromAttendanceRecords(List<AttendanceRecordModel> records) {
        Map<String, SearchOption> dedup = new LinkedHashMap<>();
        if (records == null) return new ArrayList<>();
        for (AttendanceRecordModel r : records) {
            if (r == null) continue;
            String label = formatOptionLabel(r.getFirstName(), r.getEmpNo(), r.getEmpId());
            if (label.isEmpty()) continue;
            String key = label.toLowerCase(Locale.US);
            if (!dedup.containsKey(key)) {
                String searchable = buildSearchable(r.getFirstName(), r.getEmpNo(), r.getEmpId(), r.getUserId(), label);
                dedup.put(key, new SearchOption(label, searchable));
            }
        }
        return new ArrayList<>(dedup.values());
    }

    public static List<SearchOption> buildFromLabourEmployees(List<LabourEmployeeModel> employees) {
        Map<String, SearchOption> dedup = new LinkedHashMap<>();
        if (employees == null) return new ArrayList<>();
        for (LabourEmployeeModel m : employees) {
            if (m == null) continue;
            String label = formatOptionLabel(m.getName(), "", m.getId());
            if (label.isEmpty()) continue;
            String key = label.toLowerCase(Locale.US);
            if (!dedup.containsKey(key)) {
                String searchable = buildSearchable(m.getName(), "", m.getId(), "", label);
                dedup.put(key, new SearchOption(label, searchable));
            }
        }
        return new ArrayList<>(dedup.values());
    }

    public static List<SearchOption> filterOptions(List<SearchOption> all, String query) {
        if (all == null || all.isEmpty()) return new ArrayList<>();
        String q = clean(query).toLowerCase(Locale.US);
        if (q.isEmpty()) {
            return new ArrayList<>(all);
        }
        List<SearchOption> matches = new ArrayList<>();
        for (SearchOption option : all) {
            if (option == null) continue;
            if (option.searchableText.contains(q)
                    || option.displayLabel.toLowerCase(Locale.US).contains(q)) {
                matches.add(option);
            }
        }
        return matches;
    }

    public static List<AttendanceRecordModel> filterAttendanceRecords(List<AttendanceRecordModel> records, String query) {
        if (records == null) return new ArrayList<>();
        String q = clean(query).toLowerCase(Locale.US);
        if (q.isEmpty()) {
            return new ArrayList<>(records);
        }
        List<AttendanceRecordModel> filtered = new ArrayList<>();
        for (AttendanceRecordModel r : records) {
            if (r == null) continue;
            String formatted = formatOptionLabel(r.getFirstName(), r.getEmpNo(), r.getEmpId());
            if (matchesAnyField(q, r.getFirstName(), r.getEmpNo(), r.getEmpId(), r.getUserId(), formatted)) {
                filtered.add(r);
            }
        }
        return filtered;
    }

    public static List<LabourEmployeeModel> filterLabourEmployees(List<LabourEmployeeModel> employees, String query) {
        if (employees == null) return new ArrayList<>();
        String q = clean(query).toLowerCase(Locale.US);
        if (q.isEmpty()) {
            return new ArrayList<>(employees);
        }
        List<LabourEmployeeModel> filtered = new ArrayList<>();
        for (LabourEmployeeModel m : employees) {
            if (m == null) continue;
            String formatted = formatOptionLabel(m.getName(), "", m.getId());
            if (matchesAnyField(q, m.getName(), m.getId(), formatted)) {
                filtered.add(m);
            }
        }
        return filtered;
    }

    private static boolean matchesAnyField(String lowerQuery, String... fields) {
        if (lowerQuery == null || lowerQuery.isEmpty()) return true;
        if (fields == null) return false;
        for (String f : fields) {
            if (f != null && !f.isEmpty() && f.toLowerCase(Locale.US).contains(lowerQuery)) {
                return true;
            }
        }
        return false;
    }

    private static String buildSearchable(String name, String empNo, String empId, String userId, String label) {
        StringBuilder sb = new StringBuilder();
        appendPart(sb, name);
        appendPart(sb, empNo);
        appendPart(sb, empId);
        appendPart(sb, userId);
        appendPart(sb, label);
        return sb.toString();
    }

    private static void appendPart(StringBuilder sb, String part) {
        String c = clean(part);
        if (!c.isEmpty()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(c.toLowerCase(Locale.US));
        }
    }

    private static String clean(String value) {
        if (value == null) return "";
        String t = value.trim();
        return ("null".equalsIgnoreCase(t) || "--".equals(t)) ? "" : t;
    }
}
