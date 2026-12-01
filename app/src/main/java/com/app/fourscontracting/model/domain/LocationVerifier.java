package com.app.fourscontracting.model.domain;

import android.location.Location;
import android.os.Build;

import com.app.fourscontracting.model.entity.LocationModel;

import java.util.List;

public class LocationVerifier {
    public static boolean isMockLocation(Location location) {
        if (location == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return location.isMock();
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            return location.isFromMockProvider();
        }
        return false;
    }

    public static float distanceBetween(double lat1, double lng1, double lat2, double lng2) {
        if (lat1 == lat2 && lng1 == lng2) return 0.0f;
        try {
            float[] results = new float[1];
            Location.distanceBetween(lat1, lng1, lat2, lng2, results);
            if (results[0] > 0.0f) {
                return results[0];
            }
        } catch (Throwable ignored) {}
        // Pure Java Haversine fallback (e.g. JVM unit tests where android.jar returns default or is not mocked)
        return (float) computeHaversineMeters(lat1, lng1, lat2, lng2);
    }

    public static double computeHaversineMeters(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371000.0; // Earth radius in meters
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return R * c;
    }

    /**
     * Checks if a GPS coordinate is inside the bounding box defined by [lat1, lng1] and [lat2, lng2].
     * Includes a GPS accuracy tolerance buffer in meters so slight satellite drift does not falsely fail.
     */
    public static boolean isWithinBoundingBox(double userLat, double userLng,
                                             double lat1, double lng1,
                                             double lat2, double lng2,
                                             float accuracyMeters) {
        double minLat = Math.min(lat1, lat2);
        double maxLat = Math.max(lat1, lat2);
        double minLng = Math.min(lng1, lng2);
        double maxLng = Math.max(lng1, lng2);

        // Immediate check: strictly inside coordinates
        if (userLat >= minLat && userLat <= maxLat && userLng >= minLng && userLng <= maxLng) {
            return true;
        }

        // Add GPS accuracy buffer (at least 25 meters, up to 100 meters)
        float bufferMeters = Math.max(25.0f, Math.min(accuracyMeters * 0.75f, 100.0f));
        double latBuffer = bufferMeters / 111139.0;
        double cosLat = Math.cos(Math.toRadians(userLat));
        double lngBuffer = bufferMeters / (111139.0 * Math.max(0.1, cosLat));

        return (userLat >= (minLat - latBuffer) && userLat <= (maxLat + latBuffer)
                && userLng >= (minLng - lngBuffer) && userLng <= (maxLng + lngBuffer));
    }

    /**
     * Calculates the shortest distance in meters from a user GPS point to the bounding box.
     * Returns 0.0f if the user point is inside the bounding box.
     */
    public static float distanceToBoundingBox(double userLat, double userLng,
                                             double lat1, double lng1,
                                             double lat2, double lng2) {
        double minLat = Math.min(lat1, lat2);
        double maxLat = Math.max(lat1, lat2);
        double minLng = Math.min(lng1, lng2);
        double maxLng = Math.max(lng1, lng2);

        if (userLat >= minLat && userLat <= maxLat && userLng >= minLng && userLng <= maxLng) {
            return 0.0f;
        }

        double clampedLat = Math.max(minLat, Math.min(userLat, maxLat));
        double clampedLng = Math.max(minLng, Math.min(userLng, maxLng));

        return distanceBetween(userLat, userLng, clampedLat, clampedLng);
    }

    /**
     * Scans candidate site locations and finds the first site whose geofence / bounding box matches user's GPS.
     * Returns the matched LocationModel, or null if no site matches or if mock location is detected.
     */
    public static LocationModel findMatchingSite(Location userLoc, List<LocationModel> candidateSites) {
        if (userLoc == null || candidateSites == null || candidateSites.isEmpty()) return null;
        if (isMockLocation(userLoc)) return null;

        for (LocationModel site : candidateSites) {
            if (site == null) continue;
            if (site.hasBoundingBox()) {
                boolean strictlyInside = isWithinBoundingBox(
                        userLoc.getLatitude(), userLoc.getLongitude(),
                        site.latitude, site.longitude,
                        site.max_latitude, site.max_longtitude,
                        userLoc.getAccuracy()
                );
                if (strictlyInside) return site;
                float boxDist = distanceToBoundingBox(
                        userLoc.getLatitude(), userLoc.getLongitude(),
                        site.latitude, site.longitude,
                        site.max_latitude, site.max_longtitude
                );
                float buffer = Math.min(userLoc.getAccuracy() * 0.75f, 150.0f);
                if (boxDist <= (200.0f + buffer)) return site;
            } else {
                float dist = distanceBetween(
                        userLoc.getLatitude(), userLoc.getLongitude(),
                        site.latitude, site.longitude
                );
                float buffer = Math.min(userLoc.getAccuracy() * 0.75f, 150.0f);
                if (dist <= (200.0f + buffer)) return site;
            }
        }
        return null;
    }

    /** Result of evaluating a GPS point against a single site bounding box or point. */
    public static final class GeofenceEvaluation {
        public final boolean matched;
        public final boolean isBoxMatch;
        public final float distanceToCenter;
        public final double centerLat;
        public final double centerLon;

        public GeofenceEvaluation(boolean matched, boolean isBoxMatch, float distanceToCenter,
                                  double centerLat, double centerLon) {
            this.matched = matched;
            this.isBoxMatch = isBoxMatch;
            this.distanceToCenter = distanceToCenter;
            this.centerLat = centerLat;
            this.centerLon = centerLon;
        }
    }

    /**
     * Unified boundary evaluator used by both live sampling and final site verification.
     * Combines center-radius matching and bounding-box edge tolerance using adaptive GPS accuracy.
     */
    public static GeofenceEvaluation evaluateSiteBoundary(double liveLat, double liveLon, float liveAccuracy,
                                                            double dbLat, double dbLon,
                                                            double maxLat, double maxLon) {
        boolean hasBoundaryBox = (maxLat != 0.0) && (maxLon != 0.0);

        double minLat = hasBoundaryBox ? Math.min(dbLat, maxLat) : dbLat;
        double maxLatBound = hasBoundaryBox ? Math.max(dbLat, maxLat) : dbLat;
        double minLon = hasBoundaryBox ? Math.min(dbLon, maxLon) : dbLon;
        double maxLonBound = hasBoundaryBox ? Math.max(dbLon, maxLon) : dbLon;

        double centerLat = hasBoundaryBox ? (minLat + maxLatBound) / 2.0 : dbLat;
        double centerLon = hasBoundaryBox ? (minLon + maxLonBound) / 2.0 : dbLon;

        float distanceToCenter = distanceBetween(liveLat, liveLon, centerLat, centerLon);
        float boxHalfDiagonal = hasBoundaryBox
                ? distanceBetween(centerLat, centerLon, maxLatBound, maxLonBound)
                : 0f;

        float accuracyBuffer = Math.min(Math.max(0f, liveAccuracy) * 0.75f, 150.0f);
        float effectiveRadius = (hasBoundaryBox ? boxHalfDiagonal : 0f) + 30.0f + accuracyBuffer;
        boolean isCenterMatch = distanceToCenter <= effectiveRadius;

        double bufferMeters = 30.0 + accuracyBuffer;
        double latBuffer = bufferMeters / 111111.0;
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(liveLat)));
        double lngBuffer = bufferMeters / (111111.0 * cosLat);

        boolean isBoxMatch = hasBoundaryBox
                && liveLat >= (minLat - latBuffer) && liveLat <= (maxLatBound + latBuffer)
                && liveLon >= (minLon - lngBuffer) && liveLon <= (maxLonBound + lngBuffer);

        return new GeofenceEvaluation(isCenterMatch || isBoxMatch, isBoxMatch, distanceToCenter, centerLat, centerLon);
    }
}

