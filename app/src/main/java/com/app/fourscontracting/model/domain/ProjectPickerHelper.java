package com.app.fourscontracting.model.domain;

import com.app.fourscontracting.controller.util.LocationHelper;
import com.app.fourscontracting.model.entity.Project;
import com.app.fourscontracting.model.session.SessionPrefs;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure helper to enrich, distance-sort (nearest-first), and search-filter projects
 * for the Location Verification searchable picker bottom sheet.
 */
public final class ProjectPickerHelper {

    public static final float UNKNOWN_DISTANCE = Float.MAX_VALUE;

    private ProjectPickerHelper() {}

    public static final class ProjectEntry {
        public final Project project;
        public final float distanceMeters;
        public final boolean isNearest;

        public ProjectEntry(Project project, float distanceMeters, boolean isNearest) {
            this.project = project;
            this.distanceMeters = distanceMeters;
            this.isNearest = isNearest;
        }

        public String getDisplayTitle() {
            return project != null ? project.toString() : "";
        }

        public String getSubtitle() {
            if (project == null) return "";
            String task = project.getPrimaryTaskName();
            if (task != null && !task.isEmpty()) {
                return task;
            }
            String title = getDisplayTitle();
            if (project.locationName != null && !project.locationName.isEmpty()
                    && !"null".equalsIgnoreCase(project.locationName.trim())
                    && project.name != null && !project.name.isEmpty()
                    && !"null".equalsIgnoreCase(project.name.trim())
                    && !project.name.equalsIgnoreCase(title)) {
                return project.name;
            }
            if (project.name != null && !project.name.isEmpty()
                    && !"null".equalsIgnoreCase(project.name.trim())
                    && !project.name.equalsIgnoreCase(title)) {
                return "Site: " + project.name;
            }
            return "";
        }

        public String getDistanceLabel() {
            return formatDistance(distanceMeters);
        }

        public boolean hasKnownDistance() {
            return distanceMeters >= 0f && distanceMeters < UNKNOWN_DISTANCE / 2f;
        }
    }

    /**
     * Builds entries sorted with known closest sites at the top, followed by sites
     * without coordinates (preserving their original order).
     */
    public static List<ProjectEntry> buildSortedList(
            List<Project> projects,
            List<JSONObject> locationData,
            boolean hasGps,
            double userLat,
            double userLng) {
        if (projects == null || projects.isEmpty()) {
            return new ArrayList<>();
        }

        List<ProjectEntry> entries = new ArrayList<>(projects.size());
        float bestDistance = UNKNOWN_DISTANCE;

        for (Project p : projects) {
            if (p == null) continue;
            float dist = hasGps ? computeMinDistanceMeters(p, locationData, userLat, userLng) : UNKNOWN_DISTANCE;
            if (dist < bestDistance) {
                bestDistance = dist;
            }
            entries.add(new ProjectEntry(p, dist, false));
        }

        Collections.sort(entries, new Comparator<ProjectEntry>() {
            @Override
            public int compare(ProjectEntry a, ProjectEntry b) {
                boolean aKnown = a.hasKnownDistance();
                boolean bKnown = b.hasKnownDistance();
                if (aKnown && !bKnown) return -1;
                if (!aKnown && bKnown) return 1;
                if (aKnown && bKnown) {
                    return Float.compare(a.distanceMeters, b.distanceMeters);
                }
                return 0;
            }
        });

        List<ProjectEntry> result = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            ProjectEntry e = entries.get(i);
            boolean nearest = (i == 0 && e.hasKnownDistance());
            result.add(new ProjectEntry(e.project, e.distanceMeters, nearest));
        }
        return result;
    }

    /**
     * Filters entries case-insensitively across BOQ name, project code/name, task name, and ID.
     */
    public static List<ProjectEntry> filter(List<ProjectEntry> all, String query) {
        if (all == null) return new ArrayList<>();
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>(all);
        }
        String q = query.trim().toLowerCase(Locale.US);
        List<ProjectEntry> out = new ArrayList<>();
        for (ProjectEntry entry : all) {
            if (entry == null || entry.project == null) continue;
            String title = entry.getDisplayTitle().toLowerCase(Locale.US);
            String name = entry.project.name != null ? entry.project.name.toLowerCase(Locale.US) : "";
            String locName = entry.project.getLocationName().toLowerCase(Locale.US);
            String id = entry.project.id != null ? entry.project.id.toLowerCase(Locale.US) : "";
            String task = entry.project.getPrimaryTaskName().toLowerCase(Locale.US);
            if (title.contains(q) || name.contains(q) || locName.contains(q) || id.contains(q) || task.contains(q)) {
                out.add(entry);
            }
        }
        return out;
    }

    public static String formatDistance(float meters) {
        if (meters < 0f || meters >= UNKNOWN_DISTANCE / 2f || Float.isNaN(meters)) {
            return "";
        }
        if (meters < 1000f) {
            return Math.round(meters) + " m";
        }
        return String.format(Locale.US, "%.1f km", meters / 1000.0f);
    }

    private static float computeMinDistanceMeters(
            Project project,
            List<JSONObject> locationData,
            double userLat,
            double userLng) {
        if (project == null || locationData == null || locationData.isEmpty()) {
            return UNKNOWN_DISTANCE;
        }
        float minDist = UNKNOWN_DISTANCE;
        String pId = project.id != null ? project.id.trim() : "";
        String pName = project.name != null ? project.name.trim() : "";
        String pBoq = project.getPrimaryBoqName() != null ? project.getPrimaryBoqName().trim() : "";
        String pLocName = project.getLocationName();

        for (JSONObject loc : locationData) {
            if (loc == null) continue;
            if (!matchesProject(loc, pId, pName, pBoq, pLocName)) continue;

            double lat = loc.isNull("latitude") ? 0.0 : loc.optDouble("latitude", 0.0);
            double lon = loc.isNull("longitude") ? 0.0 : loc.optDouble("longitude", 0.0);
            if (Double.isNaN(lat) || Double.isNaN(lon) || (Math.abs(lat) < 0.0001 && Math.abs(lon) < 0.0001)) continue;

            double maxLat = loc.isNull("max_latitude") ? 0.0 : loc.optDouble("max_latitude", 0.0);
            double maxLon = loc.isNull("max_longtitude") ? 0.0 : loc.optDouble("max_longtitude", 0.0);
            if (Double.isNaN(maxLat)) maxLat = 0.0;
            if (Double.isNaN(maxLon) || maxLon == 0.0) {
                maxLon = loc.isNull("max_longitude") ? 0.0 : loc.optDouble("max_longitude", 0.0);
                if (Double.isNaN(maxLon)) maxLon = 0.0;
            }

            double targetLat = (maxLat != 0.0 && maxLon != 0.0) ? (lat + maxLat) / 2.0 : lat;
            double targetLon = (maxLat != 0.0 && maxLon != 0.0) ? (lon + maxLon) / 2.0 : lon;

            float d = (float) LocationHelper.distanceBetween(userLat, userLng, targetLat, targetLon);
            if (d < minDist) {
                minDist = d;
            }
        }
        return minDist;
    }

    public static String optCleanJsonString(JSONObject obj, String... keys) {
        if (obj == null || keys == null) return "";
        for (String key : keys) {
            String val = cleanOpt(obj, key);
            if (!val.isEmpty()) {
                return val;
            }
        }
        return "";
    }

    /**
     * Matches a location JSON object against the site selected by the user in the dropdown,
     * prioritizing location_name and falling back to ID / project_code / projname.
     */
    public static boolean matchesSelectedSite(JSONObject loc, String targetProjectId, String targetLocationName) {
        if (loc == null) return false;
        String locId = cleanOpt(loc, "id");
        String locProjId = cleanOpt(loc, "projectid");
        String locCode = cleanOpt(loc, "project_code");
        String locProjName = cleanOpt(loc, "projname");
        String locName = optCleanJsonString(loc, "location_name", "locationname", "loc_name", "name");

        String tName = targetLocationName != null ? targetLocationName.trim() : "";
        String tId = targetProjectId != null ? targetProjectId.trim() : "";

        if (!tName.isEmpty()) {
            if (!locName.isEmpty() && locName.equalsIgnoreCase(tName)) {
                return true;
            }
            if ((!locCode.isEmpty() && locCode.equalsIgnoreCase(tName))
                    || (!locProjName.isEmpty() && locProjName.equalsIgnoreCase(tName))) {
                return true;
            }
            if (locName.isEmpty() && !tId.isEmpty()
                    && (tId.equalsIgnoreCase(locId) || tId.equalsIgnoreCase(locProjId)
                    || tId.equalsIgnoreCase(locCode) || tId.equalsIgnoreCase(locProjName))) {
                return true;
            }
            return false;
        }

        if (!tId.isEmpty()) {
            return tId.equalsIgnoreCase(locId)
                    || tId.equalsIgnoreCase(locProjId)
                    || tId.equalsIgnoreCase(locCode)
                    || tId.equalsIgnoreCase(locProjName);
        }
        return false;
    }

    /**
     * Enriches dropdown projects with location_name from get_locations.php and appends any
     * active locations (such as rows without project_code) missing from the initial project list.
     */
    public static boolean enrichProjectsWithLocationNames(List<Project> projectList, List<JSONObject> locations) {
        if (projectList == null || locations == null || locations.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (Project p : projectList) {
            if (p == null) continue;
            for (JSONObject loc : locations) {
                if (loc == null) continue;
                if (matchesProject(loc,
                        p.id != null ? p.id.trim() : "",
                        p.name != null ? p.name.trim() : "",
                        p.getPrimaryBoqName() != null ? p.getPrimaryBoqName().trim() : "",
                        p.getLocationName())) {
                    String locName = optCleanJsonString(loc, "location_name", "locationname", "loc_name");
                    if (!locName.isEmpty() && !locName.equals(p.locationName)) {
                        p.locationName = locName;
                        changed = true;
                    }
                    String breakHrs = cleanOpt(loc, "break_hours");
                    if ((p.breakHours == null || p.breakHours.trim().isEmpty()) && !breakHrs.isEmpty()) {
                        p.breakHours = breakHrs;
                        changed = true;
                    }
                    break;
                }
            }
        }

        for (JSONObject loc : locations) {
            if (loc == null || loc.optInt("is_active", 1) == 0) continue;
            String locName = optCleanJsonString(loc, "location_name", "locationname", "loc_name");
            String code = optCleanJsonString(loc, "project_code", "projname");
            String id = optCleanJsonString(loc, "id", "projectid");
            String effectiveName = !locName.isEmpty() ? locName : code;
            if (effectiveName.isEmpty()
                    || SessionPrefs.isStaleLegacyProject(effectiveName)
                    || SessionPrefs.isStaleLegacyProject(code)) {
                continue;
            }
            boolean exists = false;
            for (Project p : projectList) {
                if (p == null) continue;
                if (matchesProject(loc,
                        p.id != null ? p.id.trim() : "",
                        p.name != null ? p.name.trim() : "",
                        p.getPrimaryBoqName() != null ? p.getPrimaryBoqName().trim() : "",
                        p.getLocationName())) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                Project added = new Project(id, !code.isEmpty() ? code : locName, cleanOpt(loc, "break_hours"));
                added.locationName = locName;
                projectList.add(added);
                changed = true;
            }
        }
        return changed;
    }

    private static String cleanOpt(JSONObject obj, String key) {
        if (obj == null || key == null || obj.isNull(key)) return "";
        String val = obj.optString(key, "").trim();
        return "null".equalsIgnoreCase(val) ? "" : val;
    }

    private static boolean matchesProject(JSONObject loc, String pId, String pName, String pBoq, String pLocName) {
        String locId = cleanOpt(loc, "id");
        String projId = cleanOpt(loc, "projectid");
        String locCode = cleanOpt(loc, "project_code");
        String locProjName = cleanOpt(loc, "projname");
        String locName = cleanOpt(loc, "location_name");
        if (locName.isEmpty()) locName = cleanOpt(loc, "locationname");

        if (!pId.isEmpty() && (pId.equalsIgnoreCase(locId) || pId.equalsIgnoreCase(projId))) {
            return true;
        }
        if (!pLocName.isEmpty() && !locName.isEmpty() && pLocName.equalsIgnoreCase(locName)) {
            return true;
        }
        if (!pName.isEmpty() && (pName.equalsIgnoreCase(locCode) || pName.equalsIgnoreCase(locProjName) || pName.equalsIgnoreCase(locName))) {
            return true;
        }
        return !pBoq.isEmpty() && (pBoq.equalsIgnoreCase(locCode) || pBoq.equalsIgnoreCase(locProjName));
    }
}
