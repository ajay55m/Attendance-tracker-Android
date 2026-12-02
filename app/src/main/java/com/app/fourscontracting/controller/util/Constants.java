package com.app.fourscontracting.controller.util;

public final class Constants {
    private Constants() {
    }

    public static final String HOST = "https://www.4scontracting.com";
    public static final String BASE_URL = "https://www.4scontracting.com/SMCS_APP/fcm_app/";
    public static final String FCM_APP = HOST + "/SMCS_APP/fcm_app";
    public static final String SUBCONTRACTOR = HOST + "/SMCS_APP/subcontractor";

    public static final String API_KEY_HEADER = "x-api-key";
    public static final String API_KEY_VALUE = "4S_Secure_Access_Token_2024_#$";
    public static final String BYPASS_COOKIE = "humans_21909=1";
    public static final String USER_AGENT = "PostmanRuntime/7.39.0";

    /** When true, punches without a location id / department id are rejected instead of guessed. */
    public static final boolean STRICT_ID_VALIDATION = true;

    public static final String PREF_NAME = "app";
    public static final String KEY_UID = "uid";
    public static final String KEY_EMPID = "empid";
    public static final String KEY_STAFFID = "staffid";
    public static final String KEY_USERNAME = "username";
    public static final String KEY_LOCATION_ID = "location_id";
    public static final String KEY_DEPT_ID = "dept_id";
    public static final String KEY_PROJECT_ALLOCATION = "has_project_allocation";
}
