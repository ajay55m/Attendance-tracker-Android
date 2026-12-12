package com.app.fourscontracting.model.domain;

import android.content.Context;

import com.app.fourscontracting.model.entity.AllocatedProjectModel;
import com.app.fourscontracting.model.entity.AttendanceRecordModel;
import com.app.fourscontracting.model.entity.LabourEmployeeModel;
import com.app.fourscontracting.model.entity.LocationModel;
import com.app.fourscontracting.model.entity.Project;
import com.app.fourscontracting.model.entity.UserLocation;
import com.app.fourscontracting.model.session.SessionPrefs;
import com.app.fourscontracting.model.session.UserLocalStore;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Enforces site-level attendance isolation:
 * 1) Manage Attendance & Manage Move Site only expose records belonging to the
 * supervisor's
 * currently verified site so check-outs/breaks cannot be misused for other
 * locations.
 * 2) Labour Time In hides employees who are already checked in / marked at
 * another site today
 * so they cannot be checked in again at a second location.
 */
public final class SiteAccessGuard {

    private static final Object CACHE_LOCK = new Object();
    private static String cachedDateKey = "";
    private static List<AttendanceRecordModel> cachedTodayRecords = new ArrayList<>();

    private SiteAccessGuard() {
    }

    public static final class VerifiedSiteScope {
        public final boolean hasVerifiedLocation;
        public final String verifiedLocationId;
        public final String displaySiteName;
        public final Set<String> verifiedSiteAliases;

        public VerifiedSiteScope(boolean hasVerifiedLocation,
                String verifiedLocationId,
                String displaySiteName,
                Set<String> verifiedSiteAliases) {
            this.hasVerifiedLocation = hasVerifiedLocation;
            this.verifiedLocationId = cleanValue(verifiedLocationId);
            this.displaySiteName = cleanValue(displaySiteName);
            Set<String> aliases = new HashSet<>();
            if (verifiedSiteAliases != null) {
                for (String a : verifiedSiteAliases) {
                    addAlias(aliases, a);
                }
            }
            addAlias(aliases, this.verifiedLocationId);
            addAlias(aliases, this.displaySiteName);
            this.verifiedSiteAliases = Collections.unmodifiableSet(aliases);
        }
    }

    public static VerifiedSiteScope fromContext(Context context) {
        if (context == null) {
            return new VerifiedSiteScope(false, "", "", Collections.emptySet());
        }

        SessionPrefs session = new SessionPrefs(context);
        boolean hasValidSession = session.isLocationSessionValid();
        String locId = cleanValue(session.getLocationId());
        String projName = cleanValue(session.getProjectName());
        String boqName = cleanValue(session.getBoqName());
        String projId = cleanValue(session.getProjectId());

        String userLocName = "";
        try {
            UserLocation userLoc = new UserLocalStore(context).getLoggedInUserLocation();
            if (userLoc != null) {
                userLocName = cleanValue(userLoc.locationname);
            }
        } catch (Throwable ignored) {
        }

        Set<String> aliases = new HashSet<>();
        addAlias(aliases, locId);
        addAlias(aliases, projName);
        addAlias(aliases, boqName);
        addAlias(aliases, projId);
        addAlias(aliases, userLocName);

        String displayName = !isGenericPlaceholder(projName) ? projName
                : (!isGenericPlaceholder(userLocName) ? userLocName : "Verified Site");

        List<Project> cachedProjects = session.getCachedProjectList(true);
        if (cachedProjects != null) {
            for (Project p : cachedProjects) {
                if (p == null)
                    continue;
                String pId = cleanValue(p.id);
                String pName = cleanValue(p.name);
                String pLoc = cleanValue(p.getLocationName());
                String pBoq = cleanValue(p.getPrimaryBoqName());
                if (matchesAnyCandidate(aliases, locId, pId, pName, pLoc, pBoq)) {
                    addAlias(aliases, pId);
                    addAlias(aliases, pName);
                    addAlias(aliases, pLoc);
                    addAlias(aliases, pBoq);
                    if (isGenericPlaceholder(displayName) && !isGenericPlaceholder(pLoc)) {
                        displayName = pLoc;
                    }
                }
            }
        }

        List<LocationModel> cachedLocations = session.getCachedSiteLocations();
        if (cachedLocations != null) {
            for (LocationModel lm : cachedLocations) {
                if (lm == null)
                    continue;
                String lmId = lm.id > 0 ? String.valueOf(lm.id) : "";
                String lmProjId = cleanValue(lm.projectid);
                String lmCode = cleanValue(lm.project_code);
                String lmName = cleanValue(lm.location_name);
                if (matchesAnyCandidate(aliases, locId, lmId, lmProjId, lmCode, lmName)) {
                    addAlias(aliases, lmId);
                    addAlias(aliases, lmProjId);
                    addAlias(aliases, lmCode);
                    addAlias(aliases, lmName);
                    if (isGenericPlaceholder(displayName) && !isGenericPlaceholder(lmName)) {
                        displayName = lmName;
                    }
                }
            }
        }

        return new VerifiedSiteScope(hasValidSession, locId, displayName, aliases);
    }

    /**
     * Resolves a numeric site/location ID for API endpoints (such as
     * api_labour_manager.php)
     * when SessionPrefs holds a project code or site name instead of a numeric
     * hrms_location_master ID.
     */
    public static String resolveNumericLocationId(String rawLocationId,
            String fallbackProjectOrName,
            List<LocationModel> cachedLocations,
            List<Project> cachedProjects) {
        String cleanRaw = cleanValue(rawLocationId);
        String cleanFallback = cleanValue(fallbackProjectOrName);

        // Prefer a cached location match when the numeric ID conflicts with the selected site.
        if (!cleanRaw.isEmpty() && !"0".equals(cleanRaw) && isNumeric(cleanRaw)) {
            if (cachedLocations != null && !cleanFallback.isEmpty()) {
                boolean rawMatchesFallback = false;
                String matchedFallbackId = "";
                for (LocationModel lm : cachedLocations) {
                    if (lm == null || lm.id <= 0)
                        continue;
                    String lmId = String.valueOf(lm.id);
                    String lmName = cleanValue(lm.location_name);
                    String lmCode = cleanValue(lm.project_code);
                    String lmProjId = cleanValue(lm.projectid);
                    boolean nameMatchesFallback = cleanFallback.equalsIgnoreCase(lmName)
                            || cleanFallback.equalsIgnoreCase(lmCode)
                            || cleanFallback.equalsIgnoreCase(lmProjId);
                    if (sameId(cleanRaw, lmId) && nameMatchesFallback) {
                        rawMatchesFallback = true;
                        break;
                    }
                    if (nameMatchesFallback && matchedFallbackId.isEmpty()) {
                        matchedFallbackId = lmId;
                    }
                }
                if (!rawMatchesFallback && !matchedFallbackId.isEmpty()) {
                    return matchedFallbackId;
                }
            }
            return cleanRaw;
        }

        String candidateName = !cleanRaw.isEmpty() && !"0".equals(cleanRaw)
                ? cleanRaw
                : cleanFallback;
        if (candidateName.isEmpty()) {
            return "";
        }

        if (cachedLocations != null) {
            for (LocationModel lm : cachedLocations) {
                if (lm == null || lm.id <= 0)
                    continue;
                String lmName = cleanValue(lm.location_name);
                String lmCode = cleanValue(lm.project_code);
                String lmProjId = cleanValue(lm.projectid);
                if (candidateName.equalsIgnoreCase(lmName)
                        || candidateName.equalsIgnoreCase(lmCode)
                        || candidateName.equalsIgnoreCase(lmProjId)) {
                    return String.valueOf(lm.id);
                }
            }
        }

        if (cachedProjects != null) {
            for (Project p : cachedProjects) {
                if (p == null)
                    continue;
                String pId = cleanValue(p.id);
                if (!isNumeric(pId) || "0".equals(pId))
                    continue;
                String pName = cleanValue(p.name);
                String pLoc = cleanValue(p.getLocationName());
                if (candidateName.equalsIgnoreCase(pName)
                        || candidateName.equalsIgnoreCase(pLoc)
                        || candidateName.equalsIgnoreCase(cleanValue(p.getPrimaryBoqName()))) {
                    return pId;
                }
            }
        }

        return "";
    }

    public static String getTodayDateKey() {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Dubai"));
        return String.format(Locale.US, "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH));
    }

    public static void updateTodayAttendanceRecords(String dateKey, List<AttendanceRecordModel> records) {
        if (dateKey == null || dateKey.trim().isEmpty() || records == null)
            return;
        synchronized (CACHE_LOCK) {
            cachedDateKey = dateKey.trim();
            cachedTodayRecords = new ArrayList<>(records);
        }
    }

    public static void clearTodayAttendanceRecords() {
        synchronized (CACHE_LOCK) {
            cachedDateKey = "";
            cachedTodayRecords = new ArrayList<>();
        }
    }

    public static List<AttendanceRecordModel> getTodayAttendanceRecords(String dateKey) {
        if (dateKey == null || dateKey.trim().isEmpty())
            return Collections.emptyList();
        synchronized (CACHE_LOCK) {
            if (!dateKey.trim().equals(cachedDateKey)) {
                return Collections.emptyList();
            }
            return new ArrayList<>(cachedTodayRecords);
        }
    }

    /**
     * Returns true ONLY if the record belongs to the supervisor's currently
     * verified site.
     * Records from other sites (or when location is unverified) return false so
     * they are hidden in Manage.
     */
    public static boolean isRecordAtVerifiedSite(VerifiedSiteScope scope,
            String recLocationId,
            String recLocationName,
            String recProjName) {
        if (scope == null || !scope.hasVerifiedLocation) {
            return false;
        }

        String rLocId = cleanValue(recLocationId);
        String rLocName = cleanValue(recLocationName);
        String rProjName = cleanValue(recProjName);

        if (!rLocId.isEmpty() && !"0".equals(rLocId) && !scope.verifiedLocationId.isEmpty()) {
            if (sameId(rLocId, scope.verifiedLocationId)) {
                return true;
            }
            if (isNumeric(rLocId)) {
                return false;
            }
        }

        if (matchesAliasOrParts(rLocId, scope.verifiedSiteAliases)) {
            return true;
        }

        if (matchesAliasOrParts(rLocName, scope.verifiedSiteAliases)) {
            return true;
        }
        if (matchesAliasOrParts(rProjName, scope.verifiedSiteAliases)) {
            return true;
        }
        return false;
    }

    public static boolean isSameLocationId(String firstLocationId, String secondLocationId) {
        String first = cleanValue(firstLocationId);
        String second = cleanValue(secondLocationId);
        return !first.isEmpty() && !"0".equals(first)
                && !second.isEmpty() && !"0".equals(second)
                && sameId(first, second);
    }

    public static boolean isAllocatedProjectAtVerifiedSite(VerifiedSiteScope scope, AllocatedProjectModel project) {
        if (scope == null || !scope.hasVerifiedLocation || project == null) {
            return false;
        }
        String pId = cleanValue(project.getId());
        String pName = cleanValue(project.getProjname());
        if ("all".equalsIgnoreCase(pId)) {
            return true;
        }
        if (!pId.isEmpty() && !scope.verifiedLocationId.isEmpty() && sameId(pId, scope.verifiedLocationId)) {
            return true;
        }
        return matchesAliasOrParts(pName, scope.verifiedSiteAliases);
    }

    /**
     * Returns true if the employee record from Labour Management indicates the
     * worker is
     * checked in / locked / busy / marked at another site.
     */
    public static boolean isCheckedInAtOtherSite(VerifiedSiteScope scope, LabourEmployeeModel item) {
        if (item == null) {
            return false;
        }

        String code = cleanValue(item.getStatusCode()).toUpperCase(Locale.US);
        String text = cleanValue(item.getDisplayText()).toUpperCase(Locale.US);
        String site = cleanSiteValue(item.getSiteName());
        String locId = cleanValue(item.getLocationId());

        boolean hasNegativeUnmarkedText = text.contains("NOT CLOCKED")
                || text.contains("NOT CHECKED")
                || text.contains("NOT MARKED")
                || text.contains("NOT PRESENT")
                || "UNMARKED".equals(text)
                || "ABSENT".equals(text);
        boolean isExplicitOffDutyCode = "OFF_DUTY".equals(code)
                || "NOT_MARKED".equals(code)
                || "AVAILABLE".equals(code)
                || "ABSENT".equals(code);

        if ("LOCKED_OTHER".equals(code)
                || "BUSY_OTHER".equals(code)
                || "IN_OTHER".equals(code)
                || "OUT_OTHER".equals(code)
                || "OTHER_SITE".equals(code)
                || "CHECKED_IN_OTHER".equals(code)
                || "SHIFT_OTHER".equals(code)
                || "LOCKED".equals(code)
                || "BUSY".equals(code)) {
            return true;
        }

        if (!hasNegativeUnmarkedText && !isExplicitOffDutyCode) {
            if (text.contains("BUSY AT")
                    || text.matches(".*\\bLOCKED\\b.*")
                    || text.contains("OTHER SITE")
                    || text.contains("ANOTHER SITE")
                    || text.contains("CHECKED IN AT")
                    || text.contains("ALREADY IN")
                    || text.contains("WORKING AT")
                    || text.contains("PRESENT AT")
                    || text.contains("MARKED AT")
                    || text.contains("SHIFT STARTED AT")) {
                return true;
            }
        }
        if (!item.isCanIn() && !item.isCanOut() && !site.isEmpty() && !isExplicitOffDutyCode
                && !hasNegativeUnmarkedText) {
            return true;
        }

        boolean hasCheckedInSignal = item.isClockedIn()
                || item.isClockedOut()
                || item.isHasIn()
                || item.isHasOut()
                || hasValidTime(item.getTimeIn())
                || hasValidTime(item.getTimeOut())
                || (!item.isCanIn() && !isExplicitOffDutyCode && !hasNegativeUnmarkedText);

        if (scope != null && scope.hasVerifiedLocation) {
            if (!locId.isEmpty() && !"0".equals(locId) && !scope.verifiedLocationId.isEmpty()) {
                if (!sameId(locId, scope.verifiedLocationId) && hasCheckedInSignal) {
                    return true;
                }
            }

            if (!site.isEmpty() && !isRecordAtVerifiedSite(scope, locId, site, site)) {
                if (hasCheckedInSignal
                        || (!hasNegativeUnmarkedText && (text.contains("TIME IN")
                                || text.contains("CHECKED IN")
                                || text.contains("CHECKED OUT")
                                || text.contains("PRESENT")
                                || text.contains(" AT ")))) {
                    return true;
                }
            }
        }

        return false;
    }

    public static boolean isWorkerCheckedInAtOtherSiteToday(VerifiedSiteScope scope,
            String workerId,
            String supervisorUid) {
        return isWorkerCheckedInAtOtherSite(scope, workerId, supervisorUid,
                getTodayAttendanceRecords(getTodayDateKey()));
    }

    /**
     * Resolves a human-readable name of the other site where a worker is checked in
     * today, or "".
     */
    public static String findOtherSiteCheckInName(VerifiedSiteScope scope,
            LabourEmployeeModel item,
            String workerId,
            String supervisorUid) {
        if (item != null && isCheckedInAtOtherSite(scope, item)) {
            String site = cleanSiteValue(item.getSiteName());
            if (!site.isEmpty() && !isRecordAtVerifiedSite(scope, item.getLocationId(), site, site)) {
                return site;
            }
        }
        List<AttendanceRecordModel> todayRecords = getTodayAttendanceRecords(getTodayDateKey());
        if (scope == null || !scope.hasVerifiedLocation || todayRecords.isEmpty()) {
            return "";
        }
        String targetId = cleanValue(workerId);
        if (targetId.isEmpty()) {
            return "";
        }
        String supUid = cleanValue(supervisorUid);
        for (AttendanceRecordModel rec : todayRecords) {
            if (rec == null || rec.isPastDate())
                continue;
            if (!rec.isHasIn() && !rec.isHasOut())
                continue;
            if (!matchesWorkerRecord(targetId, supUid, rec))
                continue;
            boolean hasKnownSite = !cleanValue(rec.getLocationId()).isEmpty()
                    || !cleanSiteValue(rec.getLocationName()).isEmpty()
                    || !cleanSiteValue(rec.getProjName()).isEmpty();
            if (!hasKnownSite)
                continue;
            if (!isRecordAtVerifiedSite(scope, rec.getLocationId(), rec.getLocationName(), rec.getProjName())) {
                String recLoc = cleanSiteValue(rec.getLocationName());
                if (!recLoc.isEmpty())
                    return recLoc;
                String recProj = cleanSiteValue(rec.getProjName());
                if (!recProj.isEmpty())
                    return recProj;
            }
        }
        return "";
    }

    /**
     * Cross-references today's attendance records to detect if a worker already has
     * a check-in
     * at a site other than the supervisor's currently verified site.
     */
    public static boolean isWorkerCheckedInAtOtherSite(VerifiedSiteScope scope,
            String workerId,
            String supervisorUid,
            List<AttendanceRecordModel> todayRecords) {
        if (scope == null || !scope.hasVerifiedLocation || todayRecords == null || todayRecords.isEmpty()) {
            return false;
        }
        String targetId = cleanValue(workerId);
        if (targetId.isEmpty()) {
            return false;
        }
        String supUid = cleanValue(supervisorUid);

        for (AttendanceRecordModel rec : todayRecords) {
            if (rec == null || rec.isPastDate())
                continue;
            // Require real punch evidence (hasIn/hasOut or valid punch timestamp);
            // isActive() is true even on blank rows.
            if (!rec.isHasIn() && !rec.isHasOut())
                continue;

            if (!matchesWorkerRecord(targetId, supUid, rec)) {
                continue;
            }

            boolean hasKnownSite = !cleanValue(rec.getLocationId()).isEmpty()
                    || !cleanSiteValue(rec.getLocationName()).isEmpty()
                    || !cleanSiteValue(rec.getProjName()).isEmpty();
            if (!hasKnownSite) {
                continue;
            }

            if (!isRecordAtVerifiedSite(scope, rec.getLocationId(), rec.getLocationName(), rec.getProjName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Identifies whether a Labour worker row belongs to the currently logged-in
     * supervisor so
     * self-attendance does not appear inside the Labour management queue.
     */
    public static boolean isSupervisorSelfWorker(String workerId,
            String workerName,
            String supervisorEmpId,
            String supervisorUid,
            String supervisorUsername,
            String supervisorEmpName) {
        String eId = cleanValue(workerId);
        String sEmpId = cleanValue(supervisorEmpId);
        if (!eId.isEmpty() && !sEmpId.isEmpty() && !"0".equals(sEmpId) && sameId(eId, sEmpId)) {
            return true;
        }

        String fName = cleanValue(workerName).toLowerCase(Locale.US);
        String fNameClean = fName.replace(" ", "");
        String sUserClean = cleanValue(supervisorUsername).toLowerCase(Locale.US).replace(" ", "");
        String sEmpClean = cleanValue(supervisorEmpName).toLowerCase(Locale.US).replace(" ", "");

        if (!fNameClean.isEmpty()) {
            if (!sUserClean.isEmpty() && fNameClean.equals(sUserClean))
                return true;
            if (!sEmpClean.isEmpty() && fNameClean.equals(sEmpClean))
                return true;
        }

        boolean hasDistinctWorkerName = !fName.isEmpty()
                && !"worker".equals(fName)
                && !"user".equals(fName)
                && !"supervisor".equals(fName)
                && !fName.startsWith("worker #");
        if (hasDistinctWorkerName) {
            return false;
        }

        String sUid = cleanValue(supervisorUid);
        return !eId.isEmpty() && !sUid.isEmpty() && !"0".equals(sUid) && sameId(eId, sUid);
    }

    private static boolean matchesWorkerRecord(String targetId, String supervisorUid, AttendanceRecordModel rec) {
        String recEmpId = cleanValue(rec.getEmpId());
        if (!recEmpId.isEmpty() && sameId(targetId, recEmpId)) {
            return true;
        }
        String recEmpNo = cleanValue(rec.getEmpNo());
        if (!recEmpNo.isEmpty() && targetId.equalsIgnoreCase(recEmpNo)) {
            return true;
        }
        String recUserId = cleanValue(rec.getUserId());
        if (recEmpId.isEmpty() && recEmpNo.isEmpty()
                && !recUserId.isEmpty() && (supervisorUid.isEmpty() || !sameId(recUserId, supervisorUid))) {
            return sameId(targetId, recUserId);
        }
        return false;
    }

    private static boolean matchesAnyCandidate(Set<String> existingAliases, String targetLocId, String... candidates) {
        if (candidates == null)
            return false;
        for (String c : candidates) {
            String cleaned = cleanValue(c);
            if (isGenericPlaceholder(cleaned))
                continue;
            if (!targetLocId.isEmpty() && sameId(cleaned, targetLocId)) {
                return true;
            }
            if (existingAliases.contains(cleaned.toLowerCase(Locale.US))) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAliasOrParts(String value, Set<String> aliases) {
        String cleaned = cleanValue(value);
        if (isGenericPlaceholder(cleaned) || aliases == null || aliases.isEmpty()) {
            return false;
        }
        String lower = cleaned.toLowerCase(Locale.US);
        if (aliases.contains(lower)) {
            return true;
        }
        if (cleaned.contains(" - ")) {
            String[] parts = cleaned.split(" - ");
            for (String part : parts) {
                String p = cleanValue(part);
                if (!isGenericPlaceholder(p) && aliases.contains(p.toLowerCase(Locale.US))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void addAlias(Set<String> aliases, String raw) {
        String cleaned = cleanValue(raw);
        if (isGenericPlaceholder(cleaned))
            return;
        aliases.add(cleaned.toLowerCase(Locale.US));
        if (cleaned.contains(" - ")) {
            for (String part : cleaned.split(" - ")) {
                String p = cleanValue(part);
                if (!isGenericPlaceholder(p)) {
                    aliases.add(p.toLowerCase(Locale.US));
                }
            }
        }
    }

    private static boolean sameId(String id1, String id2) {
        if (id1.equalsIgnoreCase(id2)) {
            return true;
        }
        if (isNumeric(id1) && isNumeric(id2)) {
            try {
                return Integer.parseInt(id1) == Integer.parseInt(id2);
            } catch (NumberFormatException ignored) {
            }
        }
        return false;
    }

    private static boolean hasValidTime(String timeVal) {
        String t = cleanValue(timeVal);
        return !t.isEmpty() && !"--:--".equals(t) && !"00:00:00".equals(t) && !"00:00".equals(t);
    }

    private static String cleanSiteValue(String raw) {
        String cleaned = cleanValue(raw);
        return isGenericPlaceholder(cleaned) ? "" : cleaned;
    }

    private static String cleanValue(String raw) {
        if (raw == null)
            return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed) || "--".equals(trimmed)) {
            return "";
        }
        return trimmed;
    }

    private static boolean isGenericPlaceholder(String value) {
        if (value == null || value.trim().isEmpty())
            return true;
        String lower = value.trim().toLowerCase(Locale.US);
        return "0".equals(lower)
                || "all".equals(lower)
                || "null".equals(lower)
                || "--".equals(lower)
                || "verified site".equals(lower)
                || "assigned site".equals(lower)
                || "not marked".equals(lower)
                || "unmarked".equals(lower)
                || "available".equals(lower)
                || "none".equals(lower)
                || "n/a".equals(lower);
    }

    private static boolean isNumeric(String value) {
        if (value == null || value.isEmpty())
            return false;
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i)))
                return false;
        }
        return true;
    }
}
