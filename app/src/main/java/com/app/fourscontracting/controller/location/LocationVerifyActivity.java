package com.app.fourscontracting.controller.location;

import com.app.fourscontracting.AppActivity;
import com.app.fourscontracting.R;
import com.app.fourscontracting.controller.dashboard.DashboardActivity;
import com.app.fourscontracting.controller.util.AppMessages;
import com.app.fourscontracting.controller.util.AppPermissions;
import com.app.fourscontracting.controller.util.RuntimeLogger;
import com.app.fourscontracting.model.api.MySingleton;
import com.app.fourscontracting.model.entity.Project;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.entity.UserLocation;
import com.app.fourscontracting.model.session.SessionPrefs;
import com.app.fourscontracting.model.session.UserLocalStore;
import com.app.fourscontracting.view.helper.LoadingManager;
import android.Manifest;
// ProgressDialog removed
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.location.Location;
import android.location.LocationManager;
import android.location.LocationListener;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Filter;
import android.widget.ProgressBar;
import android.widget.Toast;
import android.widget.TextView;
import android.widget.ImageView;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.tasks.OnSuccessListener;
import com.airbnb.lottie.LottieAnimationView;
import java.util.Collections;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.android.volley.Request;
import com.android.volley.toolbox.JsonArrayRequest;
import com.android.volley.toolbox.JsonObjectRequest;
import com.android.volley.toolbox.StringRequest;
import com.android.volley.toolbox.Volley;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class LocationVerifyActivity extends AppActivity {
    private static volatile boolean isVerificationActive = false;

    public static boolean isVerificationActive() {
        return isVerificationActive;
    }

    MaterialAutoCompleteTextView myProjectSpinner;
    Button btnVerify;
    private ProgressBar progressProjectsLoading;
    private TextView tvGpsLat;
    private TextView tvGpsLng;
    private TextView tvVerifyProgressPct;
    private ProgressBar progressVerifyBar;

    private double lastLiveLat = 0.0;
    private double lastLiveLng = 0.0;
    private boolean hasLiveGpsFix = false;

    private void updateGpsDisplay(Location loc) {
        if (loc == null || !isActivityAlive())
            return;
        lastLiveLat = loc.getLatitude();
        lastLiveLng = loc.getLongitude();
        hasLiveGpsFix = true;
        runOnUiThread(() -> {
            if (!isActivityAlive())
                return;
            if (tvGpsLat != null) {
                tvGpsLat.setText(String.format(Locale.US, "+%.5f° N", loc.getLatitude()));
            }
            if (tvGpsLng != null) {
                tvGpsLng.setText(String.format(Locale.US, "+%.5f° E", loc.getLongitude()));
            }
            if (tvVerifyProgressPct != null && progressVerifyBar != null) {
                int pct = Math.min(100, (int) (100.0f * Math.min(1.0f, 50.0f / Math.max(1.0f, loc.getAccuracy()))));
                pct = Math.max(30, pct);
                tvVerifyProgressPct.setText(pct + "%");
                progressVerifyBar.setProgress(pct);
            }
        });
    }

    List<JSONObject> locationData = new ArrayList<>();
    private final List<JSONObject> allLocationData = new ArrayList<>();
    private final List<Project> currentProjectList = new ArrayList<>();
    String empId = "", empName = "", projectId = "", deptId = "", type = "IN", managerUid = "";
    String selectedProjectId = "";
    private String selectedLocationName = "";
    private boolean hasManualSiteSelection = false;
    private String moveId = "";
    private String attendId = "";
    private boolean isMovement = false;
    private boolean isInitialVerify = false;
    private boolean isChangeSite = false;
    private boolean hasStartedAutoVerify = false;
    private boolean hasCompletedVerification = false;
    private boolean dismissingDuplicate = false;
    private String lockedLocationId = null;
    private FusedLocationProviderClient fusedLocationClient;
    private LoadingManager loadingManager;

    // Hybrid Sampling System Fields
    private final List<Location> locationSamples = new ArrayList<>();
    private boolean isSampling = false;
    /**
     * Max GPS reported-accuracy to accept a fix (lower = stricter). Raised to 350m
     * to handle indoor / initial cell-tower fixes during site matching.
     */
    private static final float ACCURACY_GUARD = 350.0f;
    /** Base geofence radius in metres. */
    private static final float GEOFENCE_RADIUS_M = 50.0f;
    /**
     * Extra buffer added to the geofence radius equal to GPS accuracy (capped).
     * Raised so jitter on 1st/2nd attempt does not cause false failures.
     */
    private static final float GEOFENCE_ACCURACY_BUFFER_CAP_M = 35.0f;
    /**
     * Total sampling window in ms. Reduced to 3s failsafe timeout max for single
     * verification.
     */
    private static final long SAMPLING_DURATION = 3000;
    /**
     * Early-exit accuracy threshold (lower = better fix). Relaxed to 120m for
     * realistic single mobile GPS verification.
     */
    private static final float EARLY_EXIT_ACCURACY_M = 120.0f;
    /**
     * Require only 1 good sample to early-exit — waiting for 2 was causing
     * timeouts.
     */
    private static final int EARLY_EXIT_MIN_GOOD_SAMPLES = 1;
    private int goodAccuracySampleCount = 0;
    private LocationCallback locationCallback;
    /**
     * Separate callback for silent GPS pre-warm — runs from onCreate until Verify
     * is tapped.
     */
    private LocationCallback warmUpCallback;
    private android.os.Handler samplingHandler;
    private Runnable samplingTimeoutRunnable;

    // Fallback LocationManager tracking fields
    private LocationManager fallbackLocationManager;
    private LocationListener fallbackListener;
    private Runnable fallbackTimeoutRunnable;
    private android.os.CountDownTimer countDownTimer;

    private void cancelCountDown() {
        if (countDownTimer != null) {
            countDownTimer.cancel();
            countDownTimer = null;
        }
    }

    private void stopProgressAnimation() {
        if (verifyProgress != null) {
            verifyProgress.clearAnimation();
            android.view.View icon = verifyProgress.findViewById(R.id.construction_icon);
            if (icon != null) {
                icon.clearAnimation();
            }
        }
    }

    // Blueprint Overlay Fields
    private View inputSelectionCard;
    private View blueprintOverlay;
    private android.view.View verifyProgress;
    private android.widget.ImageView verifyStatusIcon;
    private android.view.View verifyStatusBadge;
    private TextView blueprintStatus;
    private TextView tvAccuracyBadge;
    private TextView tvSelectedLocation;
    private View containerSuccess, containerFailure;
    private Button btnBlueprintProceed, btnBlueprintRetry, btnBlueprintLeave, btnBlueprintReselect, btnBlueprintViewMap;
    private double failureMapLat = Double.NaN;
    private double failureMapLon = Double.NaN;
    private String failureMapLabel = "";

    private TextView tvVerifyUserName;
    private TextView tvVerifyDateTime;
    private TextView tvVerifyProjectLocation;
    private TextView tvBlueprintEmpName;
    private TextView tvBlueprintDateTime;
    private TextView tvBlueprintProjectLocation;
    private View cardBlueprintEmpAvatar;
    private ImageView imgBlueprintEmpPhoto;
    private View imgBlueprintEmpAvatarFallback;
    private TextView tvBlueprintEmpSubtitle;
    private String photoUrl = "";
    private final android.os.Handler liveClockHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.os.Handler uiActionHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    private boolean isActivityAlive() {
        return !isFinishing() && !isDestroyed();
    }

    private void cacheSiteLocations(List<JSONObject> rawObjects) {
        if (rawObjects == null || rawObjects.isEmpty())
            return;
        try {
            List<com.app.fourscontracting.model.entity.LocationModel> models = new ArrayList<>();
            for (JSONObject obj : rawObjects) {
                if (obj == null)
                    continue;
                String idStr = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(obj, "id",
                        "location_id");
                int idVal = 0;
                try {
                    idVal = Integer.parseInt(idStr);
                } catch (Exception ignored) {
                }
                if (idVal <= 0)
                    continue;

                com.app.fourscontracting.model.entity.LocationModel lm = new com.app.fourscontracting.model.entity.LocationModel();
                lm.id = idVal;
                lm.projectid = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(obj,
                        "projectid", "project_id");
                lm.project_code = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(obj,
                        "project_code", "projname");
                lm.location_name = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(
                        obj, "location_name", "locationname", "loc_name", "site_name", "project_code", "projname");
                lm.latitude = obj.isNull("latitude") ? 0.0 : obj.optDouble("latitude", 0.0);
                lm.longitude = obj.isNull("longitude") ? 0.0 : obj.optDouble("longitude", 0.0);
                lm.max_latitude = com.app.fourscontracting.model.domain.ProjectPickerHelper.optMaxLatitude(obj);
                lm.max_longtitude = com.app.fourscontracting.model.domain.ProjectPickerHelper.optMaxLongitude(obj);
                models.add(lm);
            }
            if (!models.isEmpty()) {
                new SessionPrefs(LocationVerifyActivity.this).saveCachedSiteLocations(models);
            }
        } catch (Exception ignored) {
        }
    }

    private final Runnable liveClockRunnable = new Runnable() {
        @Override
        public void run() {
            String currentDateTime = new java.text.SimpleDateFormat("EEE, dd MMM yyyy | hh:mm:ss a",
                    java.util.Locale.getDefault()).format(new java.util.Date());
            if (tvVerifyDateTime != null) {
                tvVerifyDateTime.setText(currentDateTime);
            }
            if (tvBlueprintDateTime != null) {
                tvBlueprintDateTime.setText(currentDateTime);
            }
            liveClockHandler.postDelayed(this, 1000);
        }
    };

    private boolean isAutoStartVerify = false;
    private static final int REQUEST_CAPTURE_PHOTO = 1002;
    private String targetLocationId = null;
    private String pendingEid = null;
    private String pendingAction = null;

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("saved_emp_id", empId);
        outState.putString("saved_emp_name", empName);
        outState.putString("saved_photo_url", photoUrl);
        outState.putString("saved_project_id", projectId);
        outState.putString("saved_dept_id", deptId);
        outState.putString("saved_type", type);
        outState.putString("saved_selected_project_id", selectedProjectId);
        outState.putString("saved_selected_location_name", selectedLocationName);
        outState.putBoolean("saved_has_manual_site_selection", hasManualSiteSelection);
        outState.putString("saved_manager_uid", managerUid);
        outState.putBoolean("saved_is_initial_verify", isInitialVerify);
        outState.putString("saved_locked_location_id", lockedLocationId);
        outState.putBoolean("saved_is_auto_start_verify", isAutoStartVerify);
        outState.putBoolean("saved_has_started_auto_verify", hasStartedAutoVerify);
        outState.putBoolean("saved_has_completed_verification", hasCompletedVerification);
        outState.putString("saved_target_location_id", targetLocationId);
        outState.putString("saved_pending_eid", pendingEid);
        outState.putString("saved_pending_action", pendingAction);
        outState.putString("saved_move_id", moveId);
        outState.putString("saved_attend_id", attendId);
        outState.putBoolean("saved_is_movement", isMovement);
    }

    private void getIncomingData() {
        Intent intent = getIntent();
        if (intent != null) {
            isInitialVerify = intent.getBooleanExtra("IS_INITIAL_VERIFY", false);
            isChangeSite = intent.getBooleanExtra("IS_CHANGE_SITE", false)
                    || intent.getBooleanExtra("FROM_CHANGE_SITE", false);
            lockedLocationId = intent.getStringExtra("LOCKED_LOCATION_ID");
            targetLocationId = intent.getStringExtra("target_location_id");
            pendingEid = intent.getStringExtra("pending_eid");
            if (pendingEid == null || pendingEid.isEmpty())
                pendingEid = intent.getStringExtra("empid");
            if (pendingEid == null || pendingEid.isEmpty())
                pendingEid = intent.getStringExtra("emp_id");
            if (pendingEid == null || pendingEid.isEmpty())
                pendingEid = intent.getStringExtra("employee_id");
            if (pendingEid == null || pendingEid.isEmpty())
                pendingEid = intent.getStringExtra("worker_id");
            if (pendingEid == null || pendingEid.isEmpty())
                pendingEid = intent.getStringExtra("labour_id");

            pendingAction = intent.getStringExtra("pending_action");
            lockedLocationId = targetLocationId != null ? targetLocationId : lockedLocationId;
            selectedProjectId = intent.getStringExtra("selected_project_id");

            boolean sessionValid = new SessionPrefs(this).isLocationSessionValid();
            boolean isPunchAction = (pendingAction != null && !pendingAction.trim().isEmpty())
                    || (pendingEid != null && !pendingEid.trim().isEmpty() && !"--".equals(pendingEid.trim()));

            if (isChangeSite) {
                isAutoStartVerify = false;
            } else if (sessionValid && !isPunchAction) {
                isAutoStartVerify = false;
            } else if (intent.hasExtra("AUTO_START_VERIFY")) {
                isAutoStartVerify = intent.getBooleanExtra("AUTO_START_VERIFY", false);
            } else if (isPunchAction) {
                isAutoStartVerify = true;
            } else if (!sessionValid) {
                isAutoStartVerify = true;
            } else {
                isAutoStartVerify = false;
            }

            empId = intent.getStringExtra("empid");
            if (empId == null || empId.isEmpty())
                empId = intent.getStringExtra("pending_eid");
            if (empId == null || empId.isEmpty())
                empId = intent.getStringExtra("emp_id");
            if (empId == null || empId.isEmpty())
                empId = intent.getStringExtra("employee_id");
            if (empId == null || empId.isEmpty())
                empId = intent.getStringExtra("worker_id");
            if (empId == null || empId.isEmpty())
                empId = intent.getStringExtra("labour_id");
            if (empId == null)
                empId = "";

            managerUid = intent.getStringExtra("uid");
            if (managerUid == null || managerUid.isEmpty())
                managerUid = intent.getStringExtra("user_id");
            if (managerUid == null || managerUid.isEmpty())
                managerUid = intent.getStringExtra("userid");
            if (managerUid == null || managerUid.isEmpty())
                managerUid = intent.getStringExtra("manager_uid");
            if (managerUid == null)
                managerUid = "";

            empName = intent.getStringExtra("emp_name");
            if (empName == null || empName.isEmpty())
                empName = intent.getStringExtra("empname");
            if (empName == null || empName.isEmpty())
                empName = intent.getStringExtra("employee_name");
            if (empName == null || empName.isEmpty())
                empName = intent.getStringExtra("name");
            if (empName == null)
                empName = "";

            photoUrl = intent.getStringExtra("photo_url");
            if (photoUrl == null || photoUrl.isEmpty())
                photoUrl = intent.getStringExtra("photo");
            if (photoUrl == null || photoUrl.isEmpty())
                photoUrl = intent.getStringExtra("emp_photo");
            if ((photoUrl == null || photoUrl.isEmpty()) && empId != null && !empId.isEmpty()) {
                photoUrl = com.app.fourscontracting.model.api.ApiConfig.SUBCONTRACTOR + "/get_photo.php?id=" + empId;
            }
            projectId = intent.getStringExtra("projname") != null ? intent.getStringExtra("projname") : "";
            type = intent.getStringExtra("type") != null ? intent.getStringExtra("type") : "IN";
            moveId = intent.getStringExtra("move_id") != null ? intent.getStringExtra("move_id")
                    : (intent.getStringExtra("moveid") != null ? intent.getStringExtra("moveid") : "");
            attendId = intent.getStringExtra("attend_id") != null ? intent.getStringExtra("attend_id")
                    : (intent.getStringExtra("attendance_id") != null ? intent.getStringExtra("attendance_id") : "");
            if (intent.hasExtra("is_movement")) {
                isMovement = intent.getBooleanExtra("is_movement", false);
            } else {
                isMovement = "MOVE".equalsIgnoreCase(type);
            }
        }
    }

    private void finishWithVerifiedResult(Intent resultIntent) {
        if (!dismissingDuplicate) {
            isVerificationActive = false;
        }
        if (resultIntent != null) {
            setResult(RESULT_OK, resultIntent);
        }
        if (getCallingActivity() == null) {
            Intent dashboardIntent = new Intent(LocationVerifyActivity.this, DashboardActivity.class);
            dashboardIntent.putExtra("destination_id", R.id.nav_profile);
            dashboardIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(dashboardIntent);
        }
        finish();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isVerificationActive) {
            Log.w("LOCATION_VERIFY", "LocationVerifyActivity already active, dismissing duplicate instance.");
            dismissingDuplicate = true;
            finish();
            return;
        }
        isVerificationActive = true;
        try {
            setContentView(R.layout.activity_location_verify);

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                getWindow().setStatusBarColor(android.graphics.Color.parseColor("#F8FAFC"));
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                }
            }

            myProjectSpinner = findViewById(R.id.myProjectSpinner);
            btnVerify = findViewById(R.id.btnVerify);
            inputSelectionCard = findViewById(R.id.inputSelectionCard);
            progressProjectsLoading = findViewById(R.id.progress_projects_loading);
            View skeletonProjectsOverlay = findViewById(R.id.skeleton_verify_projects_overlay);
            tvVerifyUserName = findViewById(R.id.tv_verify_user_name);
            tvVerifyDateTime = findViewById(R.id.tv_verify_datetime);
            tvVerifyProjectLocation = findViewById(R.id.tv_verify_project_location);
            tvGpsLat = findViewById(R.id.tv_gps_lat);
            tvGpsLng = findViewById(R.id.tv_gps_lng);
            tvVerifyProgressPct = findViewById(R.id.tv_verify_progress_pct);
            progressVerifyBar = findViewById(R.id.progress_verify_bar);

            bindVerifyUserInfo();
            startLiveClock();

            if (myProjectSpinner == null || btnVerify == null) {
                throw new NullPointerException(
                        "XML Error: myProjectSpinner or btnVerify not found in activity_location_verify.xml");
            }

            if (savedInstanceState != null) {
                empId = savedInstanceState.getString("saved_emp_id", "");
                empName = savedInstanceState.getString("saved_emp_name", "");
                photoUrl = savedInstanceState.getString("saved_photo_url", "");
                projectId = savedInstanceState.getString("saved_project_id", "");
                deptId = savedInstanceState.getString("saved_dept_id", "");
                type = savedInstanceState.getString("saved_type", "IN");
                selectedProjectId = savedInstanceState.getString("saved_selected_project_id", "");
                selectedLocationName = savedInstanceState.getString("saved_selected_location_name", "");
                hasManualSiteSelection = savedInstanceState.getBoolean("saved_has_manual_site_selection", false);
                managerUid = savedInstanceState.getString("saved_manager_uid", "");
                isInitialVerify = savedInstanceState.getBoolean("saved_is_initial_verify", false);
                lockedLocationId = savedInstanceState.getString("saved_locked_location_id", null);
                isAutoStartVerify = savedInstanceState.getBoolean("saved_is_auto_start_verify", false);
                hasStartedAutoVerify = savedInstanceState.getBoolean("saved_has_started_auto_verify", false);
                hasCompletedVerification = savedInstanceState.getBoolean("saved_has_completed_verification", false);
                targetLocationId = savedInstanceState.getString("saved_target_location_id", null);
                pendingEid = savedInstanceState.getString("saved_pending_eid", null);
                pendingAction = savedInstanceState.getString("saved_pending_action", null);
                moveId = savedInstanceState.getString("saved_move_id", "");
                attendId = savedInstanceState.getString("saved_attend_id", "");
                isMovement = savedInstanceState.getBoolean("saved_is_movement", false);
            } else {
                getIncomingData();
            }

            SessionPrefs session = new SessionPrefs(this);
            boolean isPunchActionInOnCreate = (pendingAction != null && !pendingAction.trim().isEmpty())
                    || (pendingEid != null && !pendingEid.trim().isEmpty() && !"--".equals(pendingEid.trim()));
            boolean punchLocationMatchesSession = !isPunchActionInOnCreate
                    || lockedLocationId == null || lockedLocationId.trim().isEmpty()
                    || com.app.fourscontracting.model.domain.SiteAccessGuard.isSameLocationId(
                            session.getLocationId(), lockedLocationId);

            if (session.isLocationSessionValid() && !isChangeSite && punchLocationMatchesSession) {
                if (isPunchActionInOnCreate) {
                    Log.d("LOCATION_VERIFY",
                            "Location session already valid. Bypassing location re-scan for punch action.");
                    String freshToken = session.issueFreshVerificationToken();
                    Intent intent = new Intent(LocationVerifyActivity.this, LocationActivity.class);
                    Bundle extras = new Bundle();
                    String targetEmpId = (pendingEid != null && !pendingEid.trim().isEmpty()
                            && !"--".equals(pendingEid.trim())) ? pendingEid.trim()
                                    : (empId != null && !empId.trim().isEmpty() && !"--".equals(empId.trim()))
                                            ? empId.trim()
                                            : "";
                    if (targetEmpId.isEmpty()) {
                        Intent resultIntent = new Intent();
                        String savedId = session.getLocationId();
                        String savedName = session.getProjectName();
                        resultIntent.putExtra("location_id", savedId);
                        resultIntent.putExtra("project_name", savedName);
                        finishWithVerifiedResult(resultIntent);
                        return;
                    }
                    String targetAction = (pendingAction != null && !pendingAction.trim().isEmpty()) ? pendingAction
                            : type;
                    String targetDept = (selectedProjectId != null && !selectedProjectId.isEmpty()) ? selectedProjectId
                            : session.getProjectId();
                    String targetName = session.getProjectName();
                    String savedLocId = session.getLocationId();

                    extras.putString("empid", targetEmpId);
                    extras.putString("type", targetAction);
                    boolean movementPunch = isMovement
                            || "MOVE".equalsIgnoreCase(type)
                            || "MOVE".equalsIgnoreCase(targetAction)
                            || getIntent().getBooleanExtra("is_movement", false);
                    extras.putBoolean("is_movement", movementPunch);
                    intent.putExtra("is_movement", movementPunch);
                    if (moveId != null && !moveId.isEmpty()) {
                        extras.putString("move_id", moveId);
                        extras.putString("moveid", moveId);
                        intent.putExtra("move_id", moveId);
                        intent.putExtra("moveid", moveId);
                    }
                    if (attendId != null && !attendId.isEmpty()) {
                        extras.putString("attend_id", attendId);
                        extras.putString("attendance_id", attendId);
                        intent.putExtra("attend_id", attendId);
                        intent.putExtra("attendance_id", attendId);
                    }
                    extras.putString("uid", managerUid != null ? managerUid : empId);
                    extras.putString("project_id", targetDept);
                    extras.putString("departmentid", targetDept);
                    extras.putString("projname", targetName);
                    extras.putString("project_name", targetName);
                    extras.putString("VERIFIED", "true");
                    extras.putString("VERIFICATION_TOKEN", freshToken);
                    extras.putString("MATCHED_LOC_ID", savedLocId);
                    extras.putString("locationid", savedLocId);
                    extras.putString("loc_id", savedLocId);

                    intent.putExtras(extras);
                    intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(intent);
                    finish();
                    return;
                } else {
                    Log.d("LOCATION_VERIFY", "Location session already valid for today. Finishing immediately.");
                    Intent resultIntent = new Intent();
                    String savedId = session.getLocationId();
                    String savedName = session.getProjectName();
                    resultIntent.putExtra("location_id", savedId);
                    resultIntent.putExtra("locationid", savedId);
                    resultIntent.putExtra("loc_id", savedId);
                    resultIntent.putExtra("MATCHED_LOC_ID", savedId);
                    resultIntent.putExtra("project_id", session.getProjectId());
                    resultIntent.putExtra("departmentid", session.getProjectId());
                    resultIntent.putExtra("project_name", savedName);
                    resultIntent.putExtra("projname", savedName);
                    resultIntent.putExtra("VERIFIED", "true");
                    resultIntent.putExtra("VERIFICATION_TOKEN", session.getVerificationToken());
                    finishWithVerifiedResult(resultIntent);
                    return;
                }
            }

            getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
                @Override
                public void handleOnBackPressed() {
                    SessionPrefs session = new SessionPrefs(LocationVerifyActivity.this);
                    if (!session.isLocationSessionValid()) {
                        Toast.makeText(LocationVerifyActivity.this, "Supervisor location verification is required.",
                                Toast.LENGTH_SHORT).show();
                    }
                    finish();
                }
            });

            fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

            // ── GPS Pre-Warm ──────────────────────────────────────────────────────────
            // Start collecting GPS samples silently while the user selects a project.
            // By the time they tap Verify the chip is warm and samples are ready.
            // No background permission needed — this Activity is in the foreground.
            startGpsPreWarm();
            // ─────────────────────────────────────────────────────────────────────────

            loadingManager = new LoadingManager();

            blueprintOverlay = findViewById(R.id.blueprint_skeleton_overlay);
            if (blueprintOverlay != null) {
                verifyProgress = blueprintOverlay.findViewById(R.id.verify_progress);
                verifyStatusIcon = blueprintOverlay.findViewById(R.id.verify_status_icon);
                verifyStatusBadge = blueprintOverlay.findViewById(R.id.verify_status_icon_badge);
                blueprintStatus = blueprintOverlay.findViewById(R.id.blueprint_status);
                tvAccuracyBadge = blueprintOverlay.findViewById(R.id.tv_accuracy_badge);
                containerSuccess = blueprintOverlay.findViewById(R.id.container_blueprint_success);
                containerFailure = blueprintOverlay.findViewById(R.id.container_blueprint_failure);
                btnBlueprintProceed = blueprintOverlay.findViewById(R.id.btn_blueprint_proceed);
                btnBlueprintRetry = blueprintOverlay.findViewById(R.id.btn_blueprint_retry);
                btnBlueprintLeave = blueprintOverlay.findViewById(R.id.btn_blueprint_leave);
                btnBlueprintReselect = blueprintOverlay.findViewById(R.id.btn_blueprint_reselect);
                btnBlueprintViewMap = blueprintOverlay.findViewById(R.id.btn_blueprint_view_map);
                tvSelectedLocation = blueprintOverlay.findViewById(R.id.blueprint_selected_location);
                tvBlueprintEmpName = blueprintOverlay.findViewById(R.id.tv_blueprint_emp_name);
                tvBlueprintDateTime = blueprintOverlay.findViewById(R.id.tv_blueprint_datetime);
                tvBlueprintProjectLocation = blueprintOverlay.findViewById(R.id.tv_blueprint_project_location);
                cardBlueprintEmpAvatar = blueprintOverlay.findViewById(R.id.card_blueprint_emp_avatar);
                imgBlueprintEmpPhoto = blueprintOverlay.findViewById(R.id.img_blueprint_emp_photo);
                imgBlueprintEmpAvatarFallback = blueprintOverlay.findViewById(R.id.img_blueprint_emp_avatar_fallback);
                tvBlueprintEmpSubtitle = blueprintOverlay.findViewById(R.id.tv_blueprint_emp_subtitle);
                View btnTopBack = blueprintOverlay.findViewById(R.id.btn_blueprint_top_back);
                if (btnTopBack != null) {
                    btnTopBack.setOnClickListener(v -> finish());
                }
                if (cardBlueprintEmpAvatar != null) {
                    cardBlueprintEmpAvatar.setOnClickListener(v -> showWhatsAppProfileView());
                }
            }
            bindVerifyUserInfo();
            if (isAutoStartVerify) {
                setScanningLocationState();
            } else {
                updateSelectedLocationDisplay();
            }

            if (isAutoStartVerify) {
                if (inputSelectionCard != null) {
                    inputSelectionCard.setVisibility(View.GONE);
                }
                if (blueprintOverlay != null) {
                    blueprintOverlay.setVisibility(View.VISIBLE);

                    // Show progress and hide checkmark/error icon
                    if (verifyProgress != null) {
                        verifyProgress.setVisibility(View.VISIBLE);
                        verifyProgress.clearAnimation();
                        verifyProgress.startAnimation(
                                android.view.animation.AnimationUtils.loadAnimation(this, R.anim.anim_rotate_loading));
                        android.view.View icon = verifyProgress.findViewById(R.id.construction_icon);
                        if (icon != null) {
                            icon.clearAnimation();
                            icon.startAnimation(android.view.animation.AnimationUtils.loadAnimation(this,
                                    R.anim.anim_pulse_loading));
                        }
                    }
                    if (verifyStatusIcon != null) {
                        verifyStatusIcon.setVisibility(View.GONE);
                    }

                    // Text & Badge
                    if (blueprintStatus != null) {
                        blueprintStatus.setText("LOADING SITE COORDINATES...");
                        blueprintStatus.setTextColor(android.graphics.Color.parseColor("#0EA5E9"));
                    }
                    setScanningLocationState();
                    if (tvAccuracyBadge != null) {
                        tvAccuracyBadge.setVisibility(View.GONE);
                    }

                    // Hide action containers
                    if (containerSuccess != null)
                        containerSuccess.setVisibility(View.GONE);
                    if (containerFailure != null)
                        containerFailure.setVisibility(View.GONE);
                }
            }

            if (selectedProjectId == null || selectedProjectId.isEmpty()) {
                selectedProjectId = new SessionPrefs(this).getProjectId();
            }

            if (isAutoStartVerify) {
                if (inputSelectionCard != null)
                    inputSelectionCard.setVisibility(View.GONE);
                if (blueprintOverlay != null)
                    blueprintOverlay.setVisibility(View.VISIBLE);
                loadAllProjectNames();
            } else if (isChangeSite) {
                if (inputSelectionCard != null)
                    inputSelectionCard.setVisibility(View.VISIBLE);
                if (blueprintOverlay != null)
                    blueprintOverlay.setVisibility(View.GONE);
                loadAllProjectNames();
            } else if (selectedProjectId != null && !selectedProjectId.isEmpty()) {
                if (inputSelectionCard != null)
                    inputSelectionCard.setVisibility(View.GONE);
                if (blueprintOverlay != null)
                    blueprintOverlay.setVisibility(View.VISIBLE);
                fetchGeofenceBoundaries(selectedProjectId);
            } else {
                if (inputSelectionCard != null)
                    inputSelectionCard.setVisibility(View.VISIBLE);
                if (blueprintOverlay != null)
                    blueprintOverlay.setVisibility(View.GONE);
                loadAllProjectNames();
            }
            btnVerify.setEnabled(false); // always start disabled

            btnVerify.setOnClickListener(v -> performGpsCheck());
        } catch (Exception e) {
            android.util.Log.e("APP_ERROR", "Crash in LocationVerify", e);
            Toast.makeText(this, "System Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
            uiActionHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (isActivityAlive()) {
                        LocationVerifyActivity.this.finish();
                    }
                }
            }, 5000);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        getIncomingData();
        bindVerifyUserInfo();
        if (myProjectSpinner != null) {
            loadAllProjectNames();
        }
    }

    private void bindVerifyUserInfo() {
        String displayName = "";
        boolean isSelf = false;
        UserLocalStore userLocalStore = new UserLocalStore(this);
        User user = userLocalStore.getLoggedInUser();
        String val = (user != null && user.username != null) ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        String selfName = (val_list.length > 2 && !val_list[2].isEmpty()) ? val_list[2] : "";

        if (empName != null && !empName.trim().isEmpty()) {
            displayName = empName.trim();
            if (!selfName.isEmpty() && displayName.equalsIgnoreCase(selfName.trim())) {
                isSelf = true;
            }
        } else {
            displayName = !selfName.isEmpty() ? selfName : "Supervisor";
            isSelf = true;
        }

        String formattedName = isSelf ? displayName + " (You)" : displayName;

        if (tvVerifyUserName != null) {
            tvVerifyUserName.setText(displayName);
        }
        if (tvBlueprintEmpName != null) {
            tvBlueprintEmpName.setText(formattedName);
        }
        if (tvBlueprintEmpSubtitle != null) {
            tvBlueprintEmpSubtitle.setText("Supervisor Site Verification");
        }
        if (photoUrl != null && !photoUrl.trim().isEmpty()) {
            com.app.fourscontracting.view.helper.ImageLoaderHelper.loadImage(this, photoUrl, imgBlueprintEmpPhoto,
                    imgBlueprintEmpAvatarFallback);
        }
        if (blueprintOverlay != null) {
            TextView tvCardWorkerId = blueprintOverlay.findViewById(R.id.tv_card_worker_id);
            if (tvCardWorkerId != null) {
                String uidStr = (val_list.length > 0 && !val_list[0].isEmpty()) ? val_list[0] : "--";
                tvCardWorkerId.setText("UID #" + uidStr);
            }
        }
    }

    private void startLiveClock() {
        liveClockHandler.removeCallbacks(liveClockRunnable);
        liveClockHandler.post(liveClockRunnable);
    }

    @Override
    protected void onResume() {
        super.onResume();
        startLiveClock();
    }

    @Override
    protected void onPause() {
        if (isFinishing() && !dismissingDuplicate) {
            isVerificationActive = false;
        }
        super.onPause();
        liveClockHandler.removeCallbacks(liveClockRunnable);
    }

    private void loadAllProjectNames() {
        UserLocalStore userLocalStore = new UserLocalStore(this);
        User user = userLocalStore.getLoggedInUser();
        String val = (user != null && user.username != null) ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        String uid = val_list.length > 0 ? val_list[0] : "";

        // Instant UI load from local cache or assigned projects (0ms delay)
        SessionPrefs session = new SessionPrefs(this);
        java.util.List<Project> cached = session.getCachedProjectList(true);
        if (!cached.isEmpty()) {
            currentProjectList.clear();
            currentProjectList.addAll(cached);
            bindProjectDropdown(cached);
            autoSelectIfNeeded(cached);
        } else {
            List<Project> instantLocal = getInstantLocalProjects(val_list);
            if (!instantLocal.isEmpty()) {
                currentProjectList.clear();
                currentProjectList.addAll(instantLocal);
                bindProjectDropdown(instantLocal);
                autoSelectIfNeeded(instantLocal);
            } else if (myProjectSpinner != null) {
                myProjectSpinner.setText("Loading projects…", false);
                myProjectSpinner.setEnabled(false);
            }
        }

        if (progressProjectsLoading != null) {
            progressProjectsLoading.setVisibility(View.VISIBLE);
        }
        View skeletonVerifyProjects = findViewById(R.id.skeleton_verify_projects_overlay);
        if (currentProjectList.isEmpty()) {
            com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.showSkeleton(skeletonVerifyProjects);
        }

        if (uid.isEmpty()) {
            if (progressProjectsLoading != null) {
                progressProjectsLoading.setVisibility(View.GONE);
            }
            useFallbackLocalProjects(val_list);
            return;
        }

        // Silent background update from server
        String getProjectsUrl = com.app.fourscontracting.model.api.ApiConfig.APEX_GET_PROJECTS + "?uid=" + uid;

        JsonObjectRequest getProjectsRequest = new JsonObjectRequest(Request.Method.GET, getProjectsUrl, null,
                response -> {
                    if (!isActivityAlive())
                        return;
                    if (progressProjectsLoading != null) {
                        progressProjectsLoading.setVisibility(View.GONE);
                    }
                    com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                            findViewById(R.id.skeleton_verify_projects_overlay));
                    try {
                        String status = response.optString("status", "");
                        if (!"success".equalsIgnoreCase(status)) {
                            if (cached.isEmpty())
                                useFallbackLocalProjects(val_list);
                            return;
                        }

                        JSONArray projectsArray = response.optJSONArray("projects");
                        List<String> newProjectsList = new ArrayList<>();
                        List<Project> projectList = new ArrayList<>();
                        if (projectsArray != null) {
                            for (int i = 0; i < projectsArray.length(); i++) {
                                JSONObject projObj = projectsArray.optJSONObject(i);
                                if (projObj == null)
                                    continue;
                                String locName = com.app.fourscontracting.model.domain.ProjectPickerHelper
                                        .optCleanJsonString(
                                                projObj, "location_name", "locationname", "loc_name", "site_name");
                                String proj = com.app.fourscontracting.model.domain.ProjectPickerHelper
                                        .optCleanJsonString(
                                                projObj, "projname", "project_code");
                                if (proj.isEmpty())
                                    proj = locName;
                                String id = com.app.fourscontracting.model.domain.ProjectPickerHelper
                                        .optCleanJsonString(
                                                projObj, "id", "projectid");
                                if (proj.isEmpty())
                                    continue;
                                Project p = new Project(
                                        id,
                                        proj,
                                        com.app.fourscontracting.model.domain.ProjectPickerHelper
                                                .optCleanJsonString(projObj, "break_hours"),
                                        locName);
                                JSONArray boqsArray = projObj.optJSONArray("boq");
                                if (boqsArray == null) {
                                    boqsArray = projObj.optJSONArray("boqs");
                                }
                                if (boqsArray != null) {
                                    p.boqCount = boqsArray.length();
                                    for (int j = 0; j < boqsArray.length(); j++) {
                                        JSONObject bObj = boqsArray.optJSONObject(j);
                                        if (bObj == null)
                                            continue;
                                        p.boqs.add(new Project.Boq(
                                                bObj.optInt("id"),
                                                bObj.optString("boq_name"),
                                                bObj.optString("task_name")));
                                    }
                                }
                                String displayName = p.toString();
                                newProjectsList.add(!displayName.isEmpty() ? displayName : proj);
                                projectList.add(p);
                            }
                        }

                        new UserLocalStore(this).updateAssignedProjects(newProjectsList, this);

                        if (projectList.isEmpty()) {
                            if (cached.isEmpty())
                                useFallbackLocalProjects(val_list);
                            return;
                        }

                        if (!allLocationData.isEmpty()) {
                            com.app.fourscontracting.model.domain.ProjectPickerHelper
                                    .enrichProjectsWithLocationNames(projectList, allLocationData);
                        }
                        currentProjectList.clear();
                        currentProjectList.addAll(projectList);

                        session.saveProjectListCache(projectList);
                        if (myProjectSpinner != null)
                            myProjectSpinner.setEnabled(true);
                        bindProjectDropdown(projectList);
                        if (!hasStartedAutoVerify && !hasCompletedVerification) {
                            autoSelectIfNeeded(projectList);
                        }

                        // Optional: enrich break_hours in background (does not block dropdown)
                        enrichBreakHoursInBackground(projectList);
                    } catch (Exception e) {
                        e.printStackTrace();
                        if (cached.isEmpty())
                            useFallbackLocalProjects(val_list);
                    }
                },
                error -> {
                    if (!isActivityAlive())
                        return;
                    if (progressProjectsLoading != null) {
                        progressProjectsLoading.setVisibility(View.GONE);
                    }
                    com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                            findViewById(R.id.skeleton_verify_projects_overlay));
                    error.printStackTrace();
                    if (cached.isEmpty()) {
                        useFallbackLocalProjects(val_list);
                    } else if (myProjectSpinner != null) {
                        myProjectSpinner.setEnabled(true);
                    }
                });

        getProjectsRequest.setRetryPolicy(new com.android.volley.DefaultRetryPolicy(
                8000,
                1,
                com.android.volley.DefaultRetryPolicy.DEFAULT_BACKOFF_MULT));
        MySingleton.getmInstance(this).addToRequestque(getProjectsRequest);
    }

    private List<Project> getInstantLocalProjects(String[] val_list) {
        List<Project> list = new ArrayList<>();
        String assignedProjectsStr = val_list.length > 3 ? val_list[3] : "";
        if (!assignedProjectsStr.isEmpty()) {
            for (String p : assignedProjectsStr.split(",")) {
                String trimmed = p.trim();
                if (!trimmed.isEmpty() && !SessionPrefs.isStaleLegacyProject(trimmed)) {
                    list.add(new Project(trimmed, trimmed, ""));
                }
            }
        }
        return list;
    }

    private void autoSelectIfNeeded(List<Project> projectList) {
        if (projectList == null || projectList.isEmpty())
            return;

        int index = -1;
        if (projectId != null && !projectId.trim().isEmpty()) {
            String target = projectId.trim();
            for (int i = 0; i < projectList.size(); i++) {
                Project candidate = projectList.get(i);
                if (candidate == null)
                    continue;
                if ((candidate.name != null && candidate.name.trim().equalsIgnoreCase(target))
                        || (candidate.id != null && candidate.id.trim().equalsIgnoreCase(target))
                        || candidate.getLocationName().equalsIgnoreCase(target)) {
                    index = i;
                    break;
                }
            }
        }

        if (index == -1) {
            String savedId = new SessionPrefs(this).getProjectId();
            if (savedId != null && !savedId.trim().isEmpty()) {
                String targetSaved = savedId.trim();
                for (int i = 0; i < projectList.size(); i++) {
                    Project candidate = projectList.get(i);
                    if (candidate == null)
                        continue;
                    if ((candidate.id != null && candidate.id.trim().equalsIgnoreCase(targetSaved))
                            || (candidate.name != null && candidate.name.trim().equalsIgnoreCase(targetSaved))
                            || candidate.getLocationName().equalsIgnoreCase(targetSaved)) {
                        index = i;
                        break;
                    }
                }
            }
        }

        if (index == -1) {
            index = 0;
        }

        Project selectedProject = projectList.get(index);
        String displaySite = selectedProject.toString();
        if (myProjectSpinner != null) {
            myProjectSpinner.setText(displaySite, false);
        }
        selectedProjectId = selectedProject.id;
        selectedLocationName = selectedProject.getLocationName();
        projectId = !displaySite.isEmpty() ? displaySite : selectedProject.name;
        new SessionPrefs(this).saveProject(selectedProject.id, projectId, selectedProject.breakHours,
                selectedProject.getPrimaryBoqName());

        // Smart Multi-Project Fetch: Load site boundaries across ALL assigned projects
        // for automatic site matching
        if (lockedLocationId != null && !lockedLocationId.trim().isEmpty()) {
            fetchGeofenceBoundaries(selectedProjectId != null ? selectedProjectId : lockedLocationId);
        } else {
            fetchGeofenceBoundariesForAllProjects(projectList);
        }
    }

    private void fetchGeofenceBoundariesForAllProjects(final List<Project> projectList) {
        if (projectList == null || projectList.isEmpty()) {
            fetchGeofenceBoundaries("");
            return;
        }

        locationData.clear();
        btnVerify.setEnabled(false);
        btnVerify.setText("Scanning site locations...");

        String url = com.app.fourscontracting.model.api.ApiConfig.GET_LOCATIONS;

        // Fast batch fetch: get_locations.php returns all site locations in a single
        // call when project_id is empty
        StringRequest request = new StringRequest(Request.Method.POST, url, response -> {
            if (!isActivityAlive())
                return;
            try {
                JSONArray array = new JSONArray(response);
                allLocationData.clear();
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    allLocationData.add(obj);
                    if (!hasManualSiteSelection
                            || com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(
                                    obj, selectedProjectId, selectedLocationName)) {
                        if (extractSiteCoordinates(obj) == null) continue;
                        locationData.add(obj);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                if (!allLocationData.isEmpty()) {
                    cacheSiteLocations(allLocationData);
                    List<Project> targetList = !currentProjectList.isEmpty()
                            ? currentProjectList
                            : new ArrayList<>(projectList);
                    boolean changed = com.app.fourscontracting.model.domain.ProjectPickerHelper
                            .enrichProjectsWithLocationNames(targetList, allLocationData);
                    if (changed || currentProjectList.isEmpty()) {
                        currentProjectList.clear();
                        currentProjectList.addAll(targetList);
                        new SessionPrefs(LocationVerifyActivity.this).saveProjectListCache(targetList);
                        runOnUiThread(() -> {
                            if (!isActivityAlive())
                                return;
                            bindProjectDropdown(targetList);
                            syncSelectedProjectDisplay(targetList);
                        });
                    }
                }
                onAllGeofencesLoaded();
            }
        }, error -> {
            if (!isActivityAlive())
                return;
            error.printStackTrace();
            onAllGeofencesLoaded();
        }) {
            @Override
            protected Map<String, String> getParams() {
                Map<String, String> params = new HashMap<>();
                params.put("project_id", "");
                return params;
            }

            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", com.app.fourscontracting.controller.util.Constants.USER_AGENT);
                return headers;
            }
        };

        request.setRetryPolicy(new com.android.volley.DefaultRetryPolicy(
                12000, 1, com.android.volley.DefaultRetryPolicy.DEFAULT_BACKOFF_MULT));
        MySingleton.getmInstance(this).addToRequestque(request);
    }

    private void onAllGeofencesLoaded() {
        runOnUiThread(() -> {
            if (!isActivityAlive() || hasCompletedVerification)
                return;
            if (!locationData.isEmpty()) {
                btnVerify.setEnabled(true);
                btnVerify.setText("VERIFY GPS CHECK");
                if (isAutoStartVerify && !hasStartedAutoVerify) {
                    performGpsCheck();
                } else if (!isAutoStartVerify) {
                    Toast.makeText(LocationVerifyActivity.this, "Site locations loaded.", Toast.LENGTH_SHORT).show();
                }
            } else {
                if (isAutoStartVerify) {
                    showBlueprintFailure(AppMessages.NO_SITE_LOCATIONS, 0.0f);
                } else {
                    Toast.makeText(LocationVerifyActivity.this, AppMessages.NO_SITE_LOCATIONS, Toast.LENGTH_LONG)
                            .show();
                }
            }
        });
    }

    /**
     * Soft merge break_hours from get_project_name.php — dropdown already visible.
     */
    private void enrichBreakHoursInBackground(final List<Project> projectList) {
        String url = com.app.fourscontracting.model.api.ApiConfig.GET_PROJECT_NAME;
        JsonArrayRequest request = new JsonArrayRequest(Request.Method.GET, url, null,
                response -> {
                    try {
                        java.util.Map<String, String> breaks = new java.util.HashMap<>();
                        for (int i = 0; i < response.length(); i++) {
                            JSONObject obj = response.optJSONObject(i);
                            if (obj == null)
                                continue;
                            String name = obj.optString("projname", "").trim().toLowerCase();
                            if (name.isEmpty())
                                continue;
                            String bh = obj.optString("break_hours", "");
                            if (bh.isEmpty())
                                bh = obj.optString("city", "");
                            if (bh.isEmpty())
                                bh = obj.optString("district", "");
                            if (!bh.isEmpty())
                                breaks.put(name, bh);
                        }
                        boolean changed = false;
                        for (Project p : projectList) {
                            if (p == null || p.name == null)
                                continue;
                            if (p.breakHours != null && !p.breakHours.isEmpty())
                                continue;
                            String bh = breaks.get(p.name.trim().toLowerCase());
                            if (bh != null && !bh.isEmpty()) {
                                p.breakHours = bh;
                                changed = true;
                            }
                        }
                        if (changed) {
                            new SessionPrefs(this).saveProjectListCache(projectList);
                        }
                    } catch (Exception ignored) {
                    }
                },
                error -> {
                    /* ignore — dropdown already works */ });
        request.setRetryPolicy(new com.android.volley.DefaultRetryPolicy(
                10000, 0, 1f));
        MySingleton.getmInstance(this).addToRequestque(request);
    }

    private void useFallbackLocalProjects(String[] val_list) {
        // Fallback to get_locations.php (which queries hrms_location_master directly on
        // live server)
        fetchProjectsFromLocationMasterFallback();
    }

    private void fetchProjectsFromLocationMasterFallback() {
        if (progressProjectsLoading != null) {
            progressProjectsLoading.setVisibility(View.VISIBLE);
        }
        View skeletonVerifyProjects = findViewById(R.id.skeleton_verify_projects_overlay);
        if (currentProjectList.isEmpty()) {
            com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.showSkeleton(skeletonVerifyProjects);
        }
        String url = com.app.fourscontracting.model.api.ApiConfig.GET_LOCATIONS;

        StringRequest request = new StringRequest(Request.Method.POST, url,
                response -> {
                    if (!isActivityAlive())
                        return;
                    if (progressProjectsLoading != null) {
                        progressProjectsLoading.setVisibility(View.GONE);
                    }
                    com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                            findViewById(R.id.skeleton_verify_projects_overlay));
                    try {
                        JSONArray array = new JSONArray(response);
                        List<Project> projectList = new ArrayList<>();
                        List<String> newProjectsList = new ArrayList<>();
                        allLocationData.clear();

                        for (int i = 0; i < array.length(); i++) {
                            JSONObject obj = array.getJSONObject(i);
                            allLocationData.add(obj);

                            String locName = com.app.fourscontracting.model.domain.ProjectPickerHelper
                                    .optCleanJsonString(
                                            obj, "location_name", "locationname", "loc_name", "site_name");
                            String proj = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(
                                    obj, "project_code", "projname");
                            if (proj.isEmpty())
                                proj = locName;
                            if (proj.isEmpty() || SessionPrefs.isStaleLegacyProject(proj)
                                    || SessionPrefs.isStaleLegacyProject(locName))
                                continue;

                            String id = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(
                                    obj, "id", "projectid");
                            if (id.isEmpty())
                                id = String.valueOf(i + 1);

                            String breakHoursVal = com.app.fourscontracting.model.domain.ProjectPickerHelper
                                    .optCleanJsonString(obj, "break_hours");
                            if (breakHoursVal.isEmpty())
                                breakHoursVal = "0";
                            Project p = new Project(id, proj, breakHoursVal, locName);

                            JSONArray boqsArray = obj.optJSONArray("boq");
                            if (boqsArray == null) {
                                boqsArray = obj.optJSONArray("boqs");
                            }
                            if (boqsArray != null) {
                                p.boqCount = boqsArray.length();
                                for (int j = 0; j < boqsArray.length(); j++) {
                                    JSONObject bObj = boqsArray.optJSONObject(j);
                                    if (bObj == null)
                                        continue;
                                    p.boqs.add(new Project.Boq(
                                            bObj.optInt("id"),
                                            bObj.optString("boq_name"),
                                            bObj.optString("task_name")));
                                }
                            }

                            String displayName = p.toString();
                            newProjectsList.add(!displayName.isEmpty() ? displayName : proj);
                            projectList.add(p);
                        }

                        if (projectList.isEmpty()) {
                            if (isAutoStartVerify) {
                                showBlueprintFailure("No projects available for this account.", 0.0f);
                            } else {
                                Toast.makeText(this, "No projects found. Tap Verify card after retry.",
                                        Toast.LENGTH_LONG).show();
                                showRetryProjectsDialog();
                            }
                            return;
                        }

                        currentProjectList.clear();
                        currentProjectList.addAll(projectList);
                        cacheSiteLocations(allLocationData);
                        new UserLocalStore(this).updateAssignedProjects(newProjectsList, this);
                        bindProjectDropdown(projectList);
                        new SessionPrefs(this).saveProjectListCache(projectList);
                        autoSelectIfNeeded(projectList);

                    } catch (JSONException e) {
                        e.printStackTrace();
                        if (isAutoStartVerify) {
                            showBlueprintFailure("Failed to read project list.", 0.0f);
                        } else {
                            Toast.makeText(this, "Error reading projects. Retry.", Toast.LENGTH_LONG).show();
                            showRetryProjectsDialog();
                        }
                    }
                },
                error -> {
                    if (!isActivityAlive())
                        return;
                    if (progressProjectsLoading != null) {
                        progressProjectsLoading.setVisibility(View.GONE);
                    }
                    com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                            findViewById(R.id.skeleton_verify_projects_overlay));
                    int statusCode = error.networkResponse != null ? error.networkResponse.statusCode : 0;
                    String failureReason = statusCode > 0
                            ? "HTTP " + statusCode
                            : error instanceof com.android.volley.TimeoutError ? "request timed out" : "network unavailable";
                    Log.e("LOCATION_VERIFY", "Failed to load project details: " + failureReason, error);
                    if (isAutoStartVerify) {
                        showBlueprintFailure("Failed to load project details (" + failureReason
                                + "). Check your connection and retry.", 0.0f);
                    } else {
                        Toast.makeText(this, "Error loading projects", Toast.LENGTH_SHORT).show();
                        showRetryProjectsDialog();
                    }
                }) {
            @Override
            protected Map<String, String> getParams() {
                Map<String, String> params = new HashMap<>();
                params.put("project_id", "");
                return params;
            }

            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", com.app.fourscontracting.controller.util.Constants.USER_AGENT);
                return headers;
            }
        };

        request.setRetryPolicy(new com.android.volley.DefaultRetryPolicy(
                12000, 1, com.android.volley.DefaultRetryPolicy.DEFAULT_BACKOFF_MULT));
        MySingleton.getmInstance(this).addToRequestque(request);
    }

    /**
     * MIUI / Poco F5: default ArrayAdapter filtering + plain AutoCompleteTextView
     * often
     * opens an empty popup. Use a non-filtering adapter and force showDropDown on
     * tap.
     */
    private void bindProjectDropdown(final List<Project> projectList) {
        if (myProjectSpinner == null)
            return;
        if (projectList == null || projectList.isEmpty())
            return;

        final List<Project> masterList = new ArrayList<>(projectList);

        final ArrayAdapter<Project> adapter = new ArrayAdapter<Project>(
                this, android.R.layout.simple_dropdown_item_1line, new ArrayList<>(masterList)) {
            @NonNull
            @Override
            public Filter getFilter() {
                return new Filter() {
                    @Override
                    protected FilterResults performFiltering(CharSequence constraint) {
                        FilterResults results = new FilterResults();
                        results.values = masterList;
                        results.count = masterList.size();
                        return results;
                    }

                    @Override
                    protected void publishResults(CharSequence constraint, FilterResults results) {
                        // Do not clear/addAll/notifyDataSetChanged asynchronously here.
                        // The adapter already contains masterList, so updating it asynchronously
                        // triggers a dataset change that closes the dropdown popup on tap ("blink and
                        // go").
                    }
                };
            }
        };

        myProjectSpinner.setAdapter(adapter);
        myProjectSpinner.setEnabled(true);
        myProjectSpinner.setThreshold(1);
        myProjectSpinner.setKeyListener(null);
        // Keep current selection text if already chosen; otherwise clear loading
        // placeholder or stale legacy selection
        String current = myProjectSpinner.getText() != null ? myProjectSpinner.getText().toString() : "";
        if (current.startsWith("Loading") || current.isEmpty() || SessionPrefs.isStaleLegacyProject(current)) {
            myProjectSpinner.setText("", false);
        } else {
            myProjectSpinner.setText(current, false);
        }

        View.OnClickListener openPicker = v -> showSearchableProjectPicker(masterList);
        myProjectSpinner.setOnClickListener(openPicker);

        com.google.android.material.textfield.TextInputLayout projectInputLayout = findViewById(
                R.id.project_input_layout);
        if (projectInputLayout != null) {
            projectInputLayout.setOnClickListener(openPicker);
            projectInputLayout.setEndIconOnClickListener(openPicker);
        }

        myProjectSpinner.setOnFocusChangeListener((v, hasFocus) -> {
            // Picker opens on tap via BottomSheetDialog
        });

        myProjectSpinner.setOnItemClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item instanceof Project) {
                onProjectChosen((Project) item);
            }
        });
    }

    private void syncSelectedProjectDisplay(List<Project> projectList) {
        if (projectList == null || projectList.isEmpty())
            return;
        for (Project p : projectList) {
            if (p == null)
                continue;
            boolean idMatch = selectedProjectId != null && !selectedProjectId.isEmpty()
                    && selectedProjectId.equalsIgnoreCase(p.id != null ? p.id.trim() : "");
            boolean nameMatch = projectId != null && !projectId.isEmpty()
                    && (projectId.equalsIgnoreCase(p.name != null ? p.name.trim() : "")
                            || projectId.equalsIgnoreCase(p.getLocationName()));
            if (idMatch || nameMatch) {
                String displaySite = p.toString();
                if (!displaySite.isEmpty()) {
                    if (!p.getLocationName().isEmpty()) {
                        selectedLocationName = p.getLocationName();
                    }
                    projectId = displaySite;
                    if (myProjectSpinner != null) {
                        myProjectSpinner.setText(displaySite, false);
                    }
                    if (!isAutoStartVerify) {
                        updateSelectedLocationDisplay();
                    }
                    new SessionPrefs(this).saveProject(p.id, displaySite, p.breakHours, p.getPrimaryBoqName());
                }
                break;
            }
        }
    }

    private void onProjectChosen(Project selectedProject) {
        if (selectedProject == null)
            return;
        this.selectedProjectId = selectedProject.id;
        String displayName = selectedProject.toString();
        this.selectedLocationName = !selectedProject.getLocationName().isEmpty()
                ? selectedProject.getLocationName()
                : displayName;
        this.hasManualSiteSelection = true;
        this.projectId = !displayName.isEmpty() ? displayName : selectedProject.name;
        if (myProjectSpinner != null) {
            myProjectSpinner.setText(displayName, false);
        }
        updateSelectedLocationDisplay();
        new SessionPrefs(this).saveProject(
                selectedProject.id, this.projectId, selectedProject.breakHours, selectedProject.getPrimaryBoqName());
        fetchGeofenceBoundaries(this.selectedProjectId);
    }

    private void showSearchableProjectPicker(final List<Project> masterList) {
        if (masterList == null || masterList.isEmpty() || !isActivityAlive())
            return;

        boolean hasGps = hasLiveGpsFix;
        double refLat = lastLiveLat;
        double refLng = lastLiveLng;
        if (!hasGps) {
            double[] recent = new SessionPrefs(this).getRecentGpsIfFresh(15L * 60 * 1000);
            if (recent != null) {
                hasGps = true;
                refLat = recent[0];
                refLng = recent[1];
            }
        }

        final List<com.app.fourscontracting.model.domain.ProjectPickerHelper.ProjectEntry> sortedAll = com.app.fourscontracting.model.domain.ProjectPickerHelper
                .buildSortedList(
                        masterList, locationData, hasGps, refLat, refLng);

        if (!isActivityAlive())
            return;

        final com.google.android.material.bottomsheet.BottomSheetDialog dialog = new com.google.android.material.bottomsheet.BottomSheetDialog(
                this);
        View sheetView = getLayoutInflater().inflate(R.layout.bottom_sheet_project_picker, null);
        dialog.setContentView(sheetView);

        TextView tvSubtitle = sheetView.findViewById(R.id.tv_picker_subtitle);
        if (tvSubtitle != null) {
            tvSubtitle.setText(hasGps ? "Sorted with nearest sites at top" : "Search and select your assigned project");
        }
        View btnClose = sheetView.findViewById(R.id.btn_close_project_picker);
        if (btnClose != null) {
            btnClose.setOnClickListener(v -> dialog.dismiss());
        }

        android.widget.EditText etSearch = sheetView.findViewById(R.id.et_search_project_picker);
        TextView tvEmpty = sheetView.findViewById(R.id.tv_picker_empty);
        androidx.recyclerview.widget.RecyclerView rv = sheetView.findViewById(R.id.rv_project_picker);
        rv.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this));

        final List<com.app.fourscontracting.model.domain.ProjectPickerHelper.ProjectEntry> visibleList = new ArrayList<>(
                sortedAll);

        final androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder> pickerAdapter = new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            @NonNull
            @Override
            public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(
                    @NonNull android.view.ViewGroup parent, int viewType) {
                View row = getLayoutInflater().inflate(R.layout.item_project_picker_row, parent, false);
                return new androidx.recyclerview.widget.RecyclerView.ViewHolder(row) {
                };
            }

            @Override
            public void onBindViewHolder(@NonNull androidx.recyclerview.widget.RecyclerView.ViewHolder holder,
                    int position) {
                com.app.fourscontracting.model.domain.ProjectPickerHelper.ProjectEntry entry = visibleList
                        .get(position);
                TextView tvName = holder.itemView.findViewById(R.id.tv_row_project_name);
                TextView tvSub = holder.itemView.findViewById(R.id.tv_row_project_subtitle);
                TextView tvBadge = holder.itemView.findViewById(R.id.tv_row_distance_badge);

                tvName.setText(entry.getDisplayTitle());
                String sub = entry.getSubtitle();
                if (sub.isEmpty()) {
                    tvSub.setVisibility(View.GONE);
                } else {
                    tvSub.setVisibility(View.VISIBLE);
                    tvSub.setText(sub);
                }

                String distLabel = entry.getDistanceLabel();
                if (!distLabel.isEmpty()) {
                    tvBadge.setVisibility(View.VISIBLE);
                    if (entry.isNearest) {
                        tvBadge.setText("Nearest • " + distLabel);
                        tvBadge.setTextColor(android.graphics.Color.parseColor("#059669"));
                        tvBadge.setBackgroundResource(R.drawable.bg_glass_ready);
                    } else {
                        tvBadge.setText(distLabel);
                        tvBadge.setTextColor(android.graphics.Color.parseColor("#0284C7"));
                        tvBadge.setBackgroundResource(R.drawable.bg_glass_moving);
                    }
                } else {
                    tvBadge.setVisibility(View.GONE);
                }

                holder.itemView.setOnClickListener(v -> {
                    dialog.dismiss();
                    onProjectChosen(entry.project);
                });
            }

            @Override
            public int getItemCount() {
                return visibleList.size();
            }
        };

        rv.setAdapter(pickerAdapter);

        if (etSearch != null) {
            etSearch.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    visibleList.clear();
                    visibleList.addAll(com.app.fourscontracting.model.domain.ProjectPickerHelper.filter(sortedAll,
                            s != null ? s.toString() : ""));
                    pickerAdapter.notifyDataSetChanged();
                    if (tvEmpty != null) {
                        tvEmpty.setVisibility(visibleList.isEmpty() ? View.VISIBLE : View.GONE);
                    }
                }

                @Override
                public void afterTextChanged(android.text.Editable s) {
                }
            });
        }

        dialog.show();
    }

    private void fetchGeofenceBoundaries(String selectedProjectId) {
        final String projId = (selectedProjectId != null && !selectedProjectId.isEmpty())
                ? selectedProjectId
                : (this.selectedProjectId != null && !this.selectedProjectId.isEmpty())
                        ? this.selectedProjectId
                        : new SessionPrefs(this).getProjectId();

        locationData.clear();
        btnVerify.setEnabled(false);
        btnVerify.setText("Verify GPS Check");
        String url = com.app.fourscontracting.model.api.ApiConfig.GET_LOCATIONS;
        StringRequest request = new StringRequest(Request.Method.POST, url, response -> {
            if (!isActivityAlive())
                return;
            try {
                JSONArray array = new JSONArray(response);
                List<JSONObject> fetched = new ArrayList<>();
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    fetched.add(obj);
                }
                cacheSiteLocations(fetched);

                if (hasManualSiteSelection) {
                    for (JSONObject obj : fetched) {
                        if (com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(
                                obj, projId, selectedLocationName)
                                && extractSiteCoordinates(obj) != null) {
                            locationData.add(obj);
                        }
                    }
                    if (locationData.isEmpty() && !allLocationData.isEmpty()) {
                        for (JSONObject obj : allLocationData) {
                            if (com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(
                                    obj, projId, selectedLocationName)
                                    && extractSiteCoordinates(obj) != null) {
                                locationData.add(obj);
                            }
                        }
                    }
                } else {
                    for (JSONObject obj : fetched) {
                        if (extractSiteCoordinates(obj) != null) {
                            locationData.add(obj);
                        }
                    }
                }
                if (!locationData.isEmpty()) {
                    btnVerify.setEnabled(true);
                    if (isAutoStartVerify && !hasStartedAutoVerify && !hasCompletedVerification) {
                        performGpsCheck();
                    } else if (!isAutoStartVerify) {
                        Toast.makeText(this, "Locations loaded. You can verify GPS now.", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    if (isAutoStartVerify) {
                        showBlueprintFailure(AppMessages.NO_SITE_LOCATIONS, 0.0f);
                    } else {
                        Toast.makeText(this, AppMessages.NO_SITE_LOCATIONS, Toast.LENGTH_LONG).show();
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
                if (isAutoStartVerify) {
                    showBlueprintFailure("Error parsing site coordinates.", 0.0f);
                } else {
                    Toast.makeText(this, "Error parsing locations", Toast.LENGTH_SHORT).show();
                }
            }
        }, error -> {
            if (!isActivityAlive())
                return;
            android.util.Log.e("LOCATION_VERIFY", "Failed to load locations: " + error.toString());
            if (hasManualSiteSelection && !allLocationData.isEmpty()) {
                for (JSONObject obj : allLocationData) {
                    if (com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(
                            obj, projId, selectedLocationName)) {
                        locationData.add(obj);
                    }
                }
                if (!locationData.isEmpty()) {
                    btnVerify.setEnabled(true);
                    return;
                }
            }
            if (isAutoStartVerify) {
                showBlueprintFailure("Failed to load locations from server.", 0.0f);
            } else {
                Toast.makeText(this, "Failed to load locations", Toast.LENGTH_SHORT).show();
                showRetryLocationsDialog(projId);
            }
        }) {
            @Override
            protected Map<String, String> getParams() {
                Map<String, String> params = new HashMap<>();
                params.put("project_id", projId != null ? projId : "");
                return params;
            }

            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", com.app.fourscontracting.controller.util.Constants.USER_AGENT);
                return headers;
            }
        };

        request.setRetryPolicy(new com.android.volley.DefaultRetryPolicy(
                15000,
                2,
                com.android.volley.DefaultRetryPolicy.DEFAULT_BACKOFF_MULT));

        MySingleton.getmInstance(this).addToRequestque(request);
    }

    private void showPreciseLocationRequiredDialog() {
        if (!isActivityAlive())
            return;
        new MaterialAlertDialogBuilder(this)
                .setTitle("Precise Location Required")
                .setMessage(
                        "This app requires precise GPS location to verify that you are on the construction site. Please enable \"Precise Location\" in the app settings.")
                .setPositiveButton("Open Settings", (dialog, which) -> {
                    try {
                        Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        intent.setData(Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    } catch (Exception e) {
                        try {
                            Intent intent = new Intent(android.provider.Settings.ACTION_SETTINGS);
                            startActivity(intent);
                        } catch (Exception ex) {
                            Toast.makeText(this,
                                    "Unable to open Settings. Please enable Precise Location manually.",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .setCancelable(false)
                .show();
    }

    private void stopAllGpsTasks() {
        isSampling = false;
        cancelCountDown();
        stopGpsPreWarm();
        if (samplingHandler != null) {
            samplingHandler.removeCallbacksAndMessages(null);
        }
        cancelFallbackTimeout();
        if (fusedLocationClient != null) {
            if (locationCallback != null) {
                try {
                    fusedLocationClient.removeLocationUpdates(locationCallback);
                } catch (Exception ignored) {
                }
            }
            if (warmUpCallback != null) {
                try {
                    fusedLocationClient.removeLocationUpdates(warmUpCallback);
                } catch (Exception ignored) {
                }
            }
        }
        if (fallbackLocationManager != null && fallbackListener != null) {
            try {
                fallbackLocationManager.removeUpdates(fallbackListener);
            } catch (Exception ignored) {
            }
            fallbackListener = null;
        }
    }

    private void startBlueprintScanning() {
        if (!isActivityAlive() || hasCompletedVerification)
            return;
        if (inputSelectionCard != null) {
            inputSelectionCard.setVisibility(View.GONE);
        }
        if (blueprintOverlay != null) {
            blueprintOverlay.setVisibility(View.VISIBLE);

            // Show progress and hide checkmark/error icon
            if (verifyProgress != null) {
                verifyProgress.setVisibility(View.VISIBLE);
                verifyProgress.clearAnimation();
                verifyProgress.startAnimation(
                        android.view.animation.AnimationUtils.loadAnimation(this, R.anim.anim_rotate_loading));
                android.view.View icon = verifyProgress.findViewById(R.id.construction_icon);
                if (icon != null) {
                    icon.clearAnimation();
                    icon.startAnimation(
                            android.view.animation.AnimationUtils.loadAnimation(this, R.anim.anim_pulse_loading));
                }
            }
            if (verifyStatusIcon != null) {
                verifyStatusIcon.setVisibility(View.GONE);
            }
            if (verifyStatusBadge != null) {
                verifyStatusBadge.setVisibility(View.GONE);
            }

            // Text & Badge
            if (blueprintStatus != null) {
                blueprintStatus.setText("DRAFTING COORDINATES...");
                blueprintStatus.setTextColor(android.graphics.Color.parseColor("#0EA5E9"));
            }
            setScanningLocationState();
            if (tvAccuracyBadge != null) {
                tvAccuracyBadge.setVisibility(View.GONE);
            }

            // Hide action containers
            if (containerSuccess != null)
                containerSuccess.setVisibility(View.GONE);
            if (containerFailure != null)
                containerFailure.setVisibility(View.GONE);
        }
    }

    private void showBlueprintSuccess(String matchType, String matchedPointId, String matchedPointName, double liveLat,
            double liveLon, float accuracy) {
        if (hasCompletedVerification) {
            Log.d("LOCATION_VERIFY", "Verification already completed, ignoring duplicate showBlueprintSuccess call");
            return;
        }
        hasCompletedVerification = true;
        stopAllGpsTasks();

        if (inputSelectionCard != null) {
            inputSelectionCard.setVisibility(View.GONE);
        }
        if (blueprintOverlay != null) {
            blueprintOverlay.setVisibility(View.VISIBLE);

            // Hide progress and show success checkmark icon
            if (verifyProgress != null) {
                stopProgressAnimation();
                verifyProgress.setVisibility(View.GONE);
            }
            if (verifyStatusBadge != null) {
                verifyStatusBadge.setVisibility(View.VISIBLE);
                if (verifyStatusIcon != null) {
                    verifyStatusIcon.setVisibility(View.VISIBLE);
                    verifyStatusIcon.setImageResource(R.drawable.ic_baseline_check_24);
                    verifyStatusIcon.setImageTintList(
                            android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#16A34A")));
                }
                verifyStatusBadge.setScaleX(0f);
                verifyStatusBadge.setScaleY(0f);
                verifyStatusBadge.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(500)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f))
                        .start();
            } else if (verifyStatusIcon != null) {
                verifyStatusIcon.setVisibility(View.VISIBLE);
                verifyStatusIcon.setImageResource(R.drawable.ic_baseline_check_24);
                verifyStatusIcon.setImageTintList(
                        android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#22C55E")));

                // Spring overshoot animation on checkmark
                verifyStatusIcon.setScaleX(0f);
                verifyStatusIcon.setScaleY(0f);
                verifyStatusIcon.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(500)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f))
                        .start();
            }

            // Text & Badge
            if (matchedPointName != null && !matchedPointName.trim().isEmpty() && !isNumeric(matchedPointName.trim())) {
                projectId = matchedPointName.trim();
            }
            if (blueprintStatus != null) {
                blueprintStatus.setText("VERIFICATION SUCCESSFUL\n" + matchType);
                blueprintStatus.setTextColor(android.graphics.Color.parseColor("#22C55E"));
            }
            setVerifiedLocationState(matchedPointName);

            if (tvAccuracyBadge != null) {
                tvAccuracyBadge.setVisibility(View.VISIBLE);
                tvAccuracyBadge.setText("GPS ACCURACY: " + Math.round(accuracy) + "m");
                tvAccuracyBadge.setTextColor(android.graphics.Color.parseColor("#22C55E"));
            }

            // Setup buttons
            // Generate Secure verification token & Save Session (24h site + 5min punch
            // token)
            String secureToken = java.util.UUID.randomUUID().toString();
            String locIdToSave = (matchedPointId != null && !matchedPointId.trim().isEmpty())
                    ? matchedPointId.trim()
                    : ((selectedProjectId != null && !selectedProjectId.trim().isEmpty())
                            ? selectedProjectId.trim()
                            : ((projectId != null && !projectId.trim().isEmpty())
                                    ? projectId.trim() : ""));
            SessionPrefs prefs = new SessionPrefs(this);
            prefs.saveVerifiedLocation(locIdToSave, matchedPointName, secureToken);
            prefs.saveLastKnownGps(liveLat, liveLon, accuracy, System.currentTimeMillis());

            boolean isPunchAction = (pendingAction != null && !pendingAction.trim().isEmpty())
                    || (pendingEid != null && !pendingEid.trim().isEmpty() && !"--".equals(pendingEid.trim()));

            if (isAutoStartVerify) {
                if (isPunchAction) {
                    if (blueprintStatus != null) {
                        blueprintStatus.setText("VERIFICATION SUCCESSFUL!\nOpening Photo Submission...");
                    }
                    final Runnable autoRedirectTask = new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing() && !isDestroyed()) {
                                String targetEmpId = (pendingEid != null
                                        && !pendingEid.trim().isEmpty() && !"--".equals(pendingEid.trim()))
                                                ? pendingEid.trim()
                                                : (empId != null && !empId.trim().isEmpty()
                                                        && !"--".equals(empId.trim())) ? empId.trim()
                                                                : "";
                                if (targetEmpId.isEmpty()) {
                                    Intent resIntent = new Intent();
                                    resIntent.putExtra("location_id", locIdToSave);
                                    resIntent.putExtra("project_name", matchedPointName);
                                    resIntent.putExtra("VERIFICATION_TOKEN", secureToken);
                                    finishWithVerifiedResult(resIntent);
                                    return;
                                }

                                String targetAction = (pendingAction != null && !pendingAction.trim().isEmpty())
                                        ? pendingAction
                                        : (type != null && !type.trim().isEmpty()) ? type
                                                : "IN";

                                String targetDept = (selectedProjectId != null && !selectedProjectId.isEmpty())
                                        ? selectedProjectId
                                        : projectId;
                                String targetName = (matchedPointName != null && !matchedPointName.isEmpty())
                                        ? matchedPointName
                                        : projectId;
                                if (targetDept != null && targetName != null && !targetName.isEmpty()) {
                                    new SessionPrefs(LocationVerifyActivity.this).saveProject(targetDept, targetName,
                                            "");
                                }

                                Intent intent = new Intent(LocationVerifyActivity.this, LocationActivity.class);
                                Bundle extras = new Bundle();
                                extras.putString("empid", targetEmpId);
                                extras.putString("type", targetAction);
                                boolean movementPunch = isMovement
                                        || "MOVE".equalsIgnoreCase(type)
                                        || "MOVE".equalsIgnoreCase(targetAction)
                                        || getIntent().getBooleanExtra("is_movement", false);
                                extras.putBoolean("is_movement", movementPunch);
                                intent.putExtra("is_movement", movementPunch);
                                if (moveId != null && !moveId.isEmpty()) {
                                    extras.putString("move_id", moveId);
                                    extras.putString("moveid", moveId);
                                    intent.putExtra("move_id", moveId);
                                    intent.putExtra("moveid", moveId);
                                }
                                if (attendId != null && !attendId.isEmpty()) {
                                    extras.putString("attend_id", attendId);
                                    extras.putString("attendance_id", attendId);
                                    intent.putExtra("attend_id", attendId);
                                    intent.putExtra("attendance_id", attendId);
                                }
                                intent.putExtra("type", targetAction);
                                intent.putExtra("empid", targetEmpId);
                                if (managerUid != null) {
                                    extras.putString("uid", managerUid);
                                    intent.putExtra("uid", managerUid);
                                }
                                if (targetDept != null) {
                                    extras.putString("project_id", targetDept);
                                    extras.putString("departmentid", targetDept);
                                    intent.putExtra("project_id", targetDept);
                                    intent.putExtra("departmentid", targetDept);
                                }
                                if (targetName != null && !targetName.isEmpty()) {
                                    extras.putString("projname", targetName);
                                    extras.putString("project_name", targetName);
                                    intent.putExtra("projname", targetName);
                                    intent.putExtra("project_name", targetName);
                                }
                                extras.putString("VERIFIED", "true");
                                extras.putString("VERIFICATION_TOKEN", secureToken);
                                extras.putDouble("lat", liveLat);
                                extras.putDouble("lng", liveLon);
                                extras.putFloat("gps_accuracy", accuracy);

                                intent.putExtra("VERIFIED", "true");
                                intent.putExtra("VERIFICATION_TOKEN", secureToken);
                                intent.putExtra("lat", liveLat);
                                intent.putExtra("lng", liveLon);
                                intent.putExtra("gps_accuracy", accuracy);

                                if (matchedPointId != null) {
                                    extras.putString("MATCHED_LOC_ID", matchedPointId);
                                    extras.putString("locationid", matchedPointId);
                                    extras.putString("loc_id", matchedPointId);
                                    intent.putExtra("MATCHED_LOC_ID", matchedPointId);
                                    intent.putExtra("locationid", matchedPointId);
                                    intent.putExtra("loc_id", matchedPointId);
                                }
                                intent.putExtras(extras);
                                intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                startActivity(intent);
                                finish();
                            }
                        }
                    };
                    uiActionHandler.postDelayed(autoRedirectTask, 1000);
                } else {
                    // Initial Launch Auto Verification: Only lock location session for 24h &
                    // redirect to Dashboard
                    // Does NOT force camera / photo submit! Supervisor marks self attendance on
                    // Self Attendance page.
                    if (blueprintStatus != null) {
                        blueprintStatus.setText("LOCATION VERIFIED SUCCESSFULLY!\nNavigating to Labour Menu...");
                    }
                    String targetDept = (selectedProjectId != null && !selectedProjectId.isEmpty()) ? selectedProjectId
                            : projectId;
                    String targetName = (matchedPointName != null && !matchedPointName.isEmpty()) ? matchedPointName
                            : projectId;
                    if (targetDept != null && targetName != null && !targetName.isEmpty()) {
                        new SessionPrefs(LocationVerifyActivity.this).saveProject(targetDept, targetName, "");
                    }

                    final Intent resultIntent = new Intent();
                    resultIntent.putExtra("location_id", matchedPointId != null ? matchedPointId : "");
                    resultIntent.putExtra("locationid", matchedPointId != null ? matchedPointId : "");
                    resultIntent.putExtra("loc_id", matchedPointId != null ? matchedPointId : "");
                    resultIntent.putExtra("MATCHED_LOC_ID", matchedPointId != null ? matchedPointId : "");
                    resultIntent.putExtra("project_id", targetDept != null ? targetDept : "");
                    resultIntent.putExtra("departmentid", targetDept != null ? targetDept : "");
                    resultIntent.putExtra("selected_project_id", targetDept != null ? targetDept : "");
                    resultIntent.putExtra("project_name", targetName != null ? targetName : "");
                    resultIntent.putExtra("projname", targetName != null ? targetName : "");
                    resultIntent.putExtra("VERIFIED", "true");
                    resultIntent.putExtra("VERIFICATION_TOKEN", secureToken);
                    resultIntent.putExtra("lat", liveLat);
                    resultIntent.putExtra("lng", liveLon);
                    resultIntent.putExtra("gps_accuracy", accuracy);
                    setResult(RESULT_OK, resultIntent);

                    final Runnable finishTask = new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing() && !isDestroyed()) {
                                finishWithVerifiedResult(resultIntent);
                            }
                        }
                    };
                    uiActionHandler.postDelayed(finishTask, 1000);
                }
                return;
            }

            final Intent resultIntent = new Intent();
            String targetDept = (selectedProjectId != null && !selectedProjectId.isEmpty()) ? selectedProjectId
                    : projectId;
            String targetName = (matchedPointName != null && !matchedPointName.isEmpty()) ? matchedPointName
                    : projectId;
            resultIntent.putExtra("location_id", matchedPointId != null ? matchedPointId : "");
            resultIntent.putExtra("locationid", matchedPointId != null ? matchedPointId : "");
            resultIntent.putExtra("loc_id", matchedPointId != null ? matchedPointId : "");
            resultIntent.putExtra("MATCHED_LOC_ID", matchedPointId != null ? matchedPointId : "");
            resultIntent.putExtra("project_id", targetDept != null ? targetDept : "");
            resultIntent.putExtra("departmentid", targetDept != null ? targetDept : "");
            resultIntent.putExtra("selected_project_id", targetDept != null ? targetDept : "");
            resultIntent.putExtra("project_name", targetName != null ? targetName : "");
            resultIntent.putExtra("projname", targetName != null ? targetName : "");
            resultIntent.putExtra("VERIFIED", "true");
            resultIntent.putExtra("VERIFICATION_TOKEN", secureToken);
            resultIntent.putExtra("lat", liveLat);
            resultIntent.putExtra("lng", liveLon);
            resultIntent.putExtra("gps_accuracy", accuracy);

            if (isInitialVerify) {
                setResult(RESULT_OK, resultIntent);
                if (blueprintStatus != null) {
                    blueprintStatus.setText("SUPERVISOR LOCATION VERIFIED!\nSession locked for 24 hours.");
                }
                if (btnBlueprintProceed != null) {
                    btnBlueprintProceed.setText("PROCEED");
                }
                final Runnable finishTask = new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing() && !isDestroyed()) {
                            finishWithVerifiedResult(resultIntent);
                        }
                    }
                };
                uiActionHandler.postDelayed(finishTask, 1000);

                if (btnBlueprintProceed != null) {
                    btnBlueprintProceed.setOnClickListener(v -> {
                        uiActionHandler.removeCallbacks(finishTask);
                        finishTask.run();
                    });
                }
                return;
            }

            final Runnable redirectTask = new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !isDestroyed()) {
                        String targetEmpId = (pendingEid != null && !pendingEid.trim().isEmpty()
                                && !"--".equals(pendingEid.trim())) ? pendingEid.trim()
                                        : (empId != null && !empId.trim().isEmpty() && !"--".equals(empId.trim()))
                                                ? empId.trim()
                                                : "";
                        if (targetEmpId.isEmpty()) {
                            Intent resIntent = new Intent();
                            resIntent.putExtra("location_id", locIdToSave);
                            resIntent.putExtra("project_name", matchedPointName);
                            resIntent.putExtra("VERIFICATION_TOKEN", secureToken);
                            finishWithVerifiedResult(resIntent);
                            return;
                        }

                        Intent intent = new Intent(LocationVerifyActivity.this, LocationActivity.class);

                        Bundle extras = new Bundle();
                        if (targetEmpId != null)
                            extras.putString("empid", targetEmpId);
                        extras.putString("type", type != null ? type : "IN");
                        boolean movementPunch = isMovement || "MOVE".equalsIgnoreCase(type);
                        extras.putBoolean("is_movement", movementPunch);
                        intent.putExtra("is_movement", movementPunch);
                        if (moveId != null && !moveId.isEmpty()) {
                            extras.putString("move_id", moveId);
                            extras.putString("moveid", moveId);
                            intent.putExtra("move_id", moveId);
                            intent.putExtra("moveid", moveId);
                        }
                        if (attendId != null && !attendId.isEmpty()) {
                            extras.putString("attend_id", attendId);
                            extras.putString("attendance_id", attendId);
                            intent.putExtra("attend_id", attendId);
                            intent.putExtra("attendance_id", attendId);
                        }
                        if (managerUid != null)
                            extras.putString("uid", managerUid);

                        String targetDept = (selectedProjectId != null && !selectedProjectId.isEmpty())
                                ? selectedProjectId
                                : projectId;
                        if (targetDept != null) {
                            extras.putString("project_id", targetDept);
                            extras.putString("departmentid", targetDept);
                        }
                        String targetName = (matchedPointName != null && !matchedPointName.isEmpty()) ? matchedPointName
                                : projectId;
                        if (targetName != null && !targetName.isEmpty()) {
                            extras.putString("projname", targetName);
                            extras.putString("project_name", targetName);
                        }

                        extras.putString("VERIFIED", "true");
                        extras.putString("VERIFICATION_TOKEN", secureToken);
                        extras.putDouble("lat", liveLat);
                        extras.putDouble("lng", liveLon);
                        extras.putFloat("gps_accuracy", accuracy);
                        if (matchedPointId != null) {
                            extras.putString("MATCHED_LOC_ID", matchedPointId);
                            extras.putString("locationid", matchedPointId);
                            extras.putString("loc_id", matchedPointId);
                        }

                        intent.putExtras(extras);
                        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        startActivity(intent);
                        finish();
                    }
                }
            };

            uiActionHandler.postDelayed(redirectTask, 1500);

            if (btnBlueprintProceed != null) {
                btnBlueprintProceed.setOnClickListener(v -> {
                    uiActionHandler.removeCallbacks(redirectTask);
                    redirectTask.run();
                });
            }
        }
    }

    private void showBlueprintFailure(String statusMessage, float accuracy) {
        stopAllGpsTasks();
        if (!isActivityAlive())
            return;
        if (inputSelectionCard != null) {
            inputSelectionCard.setVisibility(View.GONE);
        }
        if (blueprintOverlay != null) {
            blueprintOverlay.setVisibility(View.VISIBLE);

            // Hide progress and show red warning icon
            if (verifyProgress != null) {
                stopProgressAnimation();
                verifyProgress.setVisibility(View.GONE);
            }
            if (verifyStatusBadge != null) {
                verifyStatusBadge.setVisibility(View.VISIBLE);
            }
            if (verifyStatusIcon != null) {
                verifyStatusIcon.setVisibility(View.VISIBLE);
                verifyStatusIcon.setImageResource(R.drawable.ic_warning_red);
                verifyStatusIcon.setImageTintList(
                        android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#EF4444")));

                // Shake animation on failure icon
                verifyStatusIcon.setScaleX(1.0f);
                verifyStatusIcon.setScaleY(1.0f);
                verifyStatusIcon.setTranslationX(0f);
                verifyStatusIcon.animate()
                        .translationXBy(15f)
                        .setDuration(50)
                        .withEndAction(() -> {
                            if (!isActivityAlive() || verifyStatusIcon == null)
                                return;
                            verifyStatusIcon.animate()
                                    .translationXBy(-30f)
                                    .setDuration(100)
                                    .withEndAction(() -> {
                                        if (!isActivityAlive() || verifyStatusIcon == null)
                                            return;
                                        verifyStatusIcon.animate()
                                                .translationXBy(15f)
                                                .setDuration(50)
                                                .start();
                                    })
                                    .start();
                        })
                        .start();
            }

            // Text & Badge
            if (blueprintStatus != null) {
                blueprintStatus.setText(statusMessage);
                blueprintStatus.setTextColor(android.graphics.Color.parseColor("#EF4444"));
            }
            if (isAutoStartVerify) {
                setFailedLocationState();
            } else {
                updateSelectedLocationDisplay();
            }

            if (tvAccuracyBadge != null) {
                if (accuracy > 0.0f) {
                    tvAccuracyBadge.setVisibility(View.VISIBLE);
                    tvAccuracyBadge.setText("GPS ACCURACY: " + Math.round(accuracy) + "m");
                    tvAccuracyBadge.setTextColor(android.graphics.Color.parseColor("#EF4444"));
                } else {
                    tvAccuracyBadge.setVisibility(View.GONE);
                }
            }

            // Setup buttons
            if (containerSuccess != null)
                containerSuccess.setVisibility(View.GONE);
            if (containerFailure != null)
                containerFailure.setVisibility(View.VISIBLE);

            if (btnBlueprintRetry != null) {
                btnBlueprintRetry.setOnClickListener(v -> {
                    hasCompletedVerification = false;
                    hasStartedAutoVerify = false;
                    if (blueprintOverlay != null)
                        blueprintOverlay.setVisibility(View.GONE);
                    if (inputSelectionCard != null)
                        inputSelectionCard.setVisibility(View.VISIBLE);
                    if (selectedProjectId == null || selectedProjectId.isEmpty()) {
                        loadAllProjectNames();
                    } else {
                        performGpsCheck();
                    }
                });
            }

            if (btnBlueprintReselect != null) {
                btnBlueprintReselect.setVisibility(View.VISIBLE);
                btnBlueprintReselect.setText("SELECT PROJECT");
                btnBlueprintReselect.setOnClickListener(v -> {
                    hasCompletedVerification = false;
                    hasStartedAutoVerify = false;
                    hasManualSiteSelection = false;
                    selectedLocationName = "";
                    if (blueprintOverlay != null)
                        blueprintOverlay.setVisibility(View.GONE);
                    if (inputSelectionCard != null)
                        inputSelectionCard.setVisibility(View.VISIBLE);
                    isAutoStartVerify = false;
                    isInitialVerify = false;
                    loadAllProjectNames();
                });
            }

            if (btnBlueprintViewMap != null) {
                if (!Double.isNaN(failureMapLat) && !Double.isNaN(failureMapLon)) {
                    btnBlueprintViewMap.setVisibility(View.VISIBLE);
                    btnBlueprintViewMap.setOnClickListener(
                            v -> openFailureLocationInMaps(failureMapLat, failureMapLon, failureMapLabel));
                } else {
                    btnBlueprintViewMap.setVisibility(View.GONE);
                }
            }

            if (btnBlueprintLeave != null) {
                btnBlueprintLeave.setOnClickListener(v -> {
                    Intent intent = new Intent(LocationVerifyActivity.this, DashboardActivity.class);
                    intent.putExtra("destination_id", R.id.nav_profile);
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(intent);
                    finish();
                });
            }
        }
    }

    private String getResolvedProjectName() {
        if (selectedProjectId != null && !selectedProjectId.trim().isEmpty()) {
            for (Project project : currentProjectList) {
                if (project != null && selectedProjectId.trim().equalsIgnoreCase(
                        project.id != null ? project.id.trim() : "")) {
                    String displayName = project.toString();
                    if (!displayName.isEmpty()) {
                        return displayName;
                    }
                }
            }
        }
        if (projectId != null && !projectId.trim().isEmpty() && !isNumeric(projectId.trim())) {
            return projectId.trim();
        }
        SessionPrefs session = new SessionPrefs(this);
        String savedName = session.getProjectName();
        if (savedName != null && !savedName.trim().isEmpty() && !isNumeric(savedName.trim())) {
            return savedName.trim();
        }
        UserLocalStore userLocalStore = new UserLocalStore(this);
        UserLocation loc = userLocalStore.getLoggedInUserLocation();
        if (loc != null && loc.locationname != null && !loc.locationname.trim().isEmpty()
                && !isNumeric(loc.locationname.trim())) {
            return loc.locationname.trim();
        }
        String targetId = (selectedProjectId != null && !selectedProjectId.isEmpty()) ? selectedProjectId
                : targetLocationId;
        if (targetId != null && !targetId.isEmpty()) {
            java.util.List<Project> cached = session.getCachedProjectList();
            for (Project p : cached) {
                if (p != null && (targetId.equalsIgnoreCase(p.id) || targetId.equalsIgnoreCase(p.name)
                        || targetId.equalsIgnoreCase(p.getLocationName()))) {
                    String display = p.toString();
                    if (!display.isEmpty()) {
                        return display;
                    }
                }
            }
        }
        if (projectId != null && !projectId.trim().isEmpty()) {
            return isNumeric(projectId.trim()) ? "Site " + projectId.trim() : projectId.trim();
        }
        if (targetId != null && !targetId.trim().isEmpty()) {
            return "Site " + targetId.trim();
        }
        return "Location Verification";
    }

    private static boolean isNumeric(String str) {
        if (str == null || str.isEmpty())
            return false;
        for (char c : str.toCharArray()) {
            if (!Character.isDigit(c))
                return false;
        }
        return true;
    }

    private void showWhatsAppProfileView() {
        if (!isActivityAlive())
            return;
        try {
            android.view.View dialogView = getLayoutInflater().inflate(R.layout.dialog_whatsapp_profile_view, null);
            ImageView imgDialogPhoto = dialogView.findViewById(R.id.img_dialog_photo);
            View imgDialogFallback = dialogView.findViewById(R.id.img_dialog_fallback);
            TextView tvDialogName = dialogView.findViewById(R.id.tv_dialog_name);
            TextView tvDialogSubtitle = dialogView.findViewById(R.id.tv_dialog_subtitle);
            TextView tvDialogLocation = dialogView.findViewById(R.id.tv_dialog_location);

            String name = tvBlueprintEmpName != null ? tvBlueprintEmpName.getText().toString() : "Employee";
            tvDialogName.setText(name);
            if (empId != null && !empId.isEmpty()) {
                tvDialogSubtitle.setText("Worker ID: #" + empId);
            } else {
                tvDialogSubtitle.setText("Supervisor / Worker Profile");
            }
            tvDialogLocation.setText("Location: " + getResolvedProjectName());

            if (photoUrl != null && !photoUrl.trim().isEmpty()) {
                com.app.fourscontracting.view.helper.ImageLoaderHelper.loadImage(this, photoUrl, imgDialogPhoto,
                        imgDialogFallback);
            }

            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setView(dialogView)
                    .setPositiveButton("Close", (dialog, which) -> dialog.dismiss())
                    .show();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private android.animation.ObjectAnimator locationPulseAnimator;

    private void setScanningLocationState() {
        if (hasCompletedVerification)
            return;
        if (tvBlueprintProjectLocation != null) {
            tvBlueprintProjectLocation.setText("Detecting Site...");
            startLocationPulseAnimation();
        }
        if (tvSelectedLocation != null) {
            tvSelectedLocation.setText("Selected Site: Detecting Site...");
            tvSelectedLocation.setVisibility(View.VISIBLE);
        }
        if (tvVerifyProjectLocation != null) {
            tvVerifyProjectLocation.setText("Project: Detecting Site...");
        }
    }

    private void startLocationPulseAnimation() {
        if (hasCompletedVerification)
            return;
        if (tvBlueprintProjectLocation == null)
            return;
        stopLocationPulseAnimation();
        locationPulseAnimator = android.animation.ObjectAnimator.ofFloat(tvBlueprintProjectLocation, "alpha", 0.35f,
                1.0f);
        locationPulseAnimator.setDuration(700);
        locationPulseAnimator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        locationPulseAnimator.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        locationPulseAnimator.start();
    }

    private void stopLocationPulseAnimation() {
        if (locationPulseAnimator != null) {
            locationPulseAnimator.cancel();
            locationPulseAnimator = null;
        }
        if (tvBlueprintProjectLocation != null) {
            tvBlueprintProjectLocation.setAlpha(1.0f);
        }
    }

    private void setVerifiedLocationState(String matchedName) {
        stopLocationPulseAnimation();

        String siteText = (matchedName != null && !matchedName.trim().isEmpty() && !isNumeric(matchedName.trim()))
                ? matchedName.trim()
                : getResolvedProjectName();

        if (tvBlueprintProjectLocation != null) {
            tvBlueprintProjectLocation.setText(siteText);
            tvBlueprintProjectLocation.setScaleX(0.7f);
            tvBlueprintProjectLocation.setScaleY(0.7f);
            tvBlueprintProjectLocation.setAlpha(0.2f);
            tvBlueprintProjectLocation.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .alpha(1.0f)
                    .setDuration(600)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.3f))
                    .start();
        }
        if (tvSelectedLocation != null) {
            tvSelectedLocation.setText("Selected Site: " + siteText);
            tvSelectedLocation.setVisibility(View.VISIBLE);
        }
        if (tvVerifyProjectLocation != null) {
            tvVerifyProjectLocation.setText("Project: " + siteText);
        }
    }

    private void setFailedLocationState() {
        stopLocationPulseAnimation();
        if (tvBlueprintProjectLocation != null) {
            tvBlueprintProjectLocation.setText("Unverified Site");
            tvBlueprintProjectLocation.setAlpha(1.0f);
        }
        if (tvSelectedLocation != null) {
            tvSelectedLocation.setText("Selected Site: Unverified");
            tvSelectedLocation.setVisibility(View.VISIBLE);
        }
        if (tvVerifyProjectLocation != null) {
            tvVerifyProjectLocation.setText("Project: Unverified");
        }
    }

    private void updateSelectedLocationDisplay() {
        String siteText = getResolvedProjectName();

        if (tvSelectedLocation != null) {
            tvSelectedLocation.setText("Selected Site: " + siteText);
            tvSelectedLocation.setVisibility(View.VISIBLE);
        }
        if (tvBlueprintProjectLocation != null) {
            tvBlueprintProjectLocation.setText(siteText);
        }
        if (tvVerifyProjectLocation != null) {
            tvVerifyProjectLocation.setText("Project: " + siteText);
        }
    }

    private static final int REQUEST_CHECK_SETTINGS = 1001;

    private void performGpsCheck() {
        try {
            if (hasCompletedVerification) {
                Log.d("LOCATION_VERIFY", "Verification already completed, ignoring performGpsCheck");
                return;
            }
            if (isSampling) {
                Log.d("LOCATION_VERIFY", "Sampling already in progress, ignoring performGpsCheck");
                return;
            }
            if (isAutoStartVerify && hasStartedAutoVerify) {
                Log.d("LOCATION_VERIFY", "Auto-start verification already initiated, ignoring performGpsCheck");
                return;
            }
            if (isAutoStartVerify) {
                hasStartedAutoVerify = true;
            }

            if (locationData.isEmpty()) {
                Toast.makeText(this, "No geofenced locations loaded for this project.", Toast.LENGTH_SHORT).show();
                return;
            }

            if (!AppPermissions.hasLocation(this)) {
                AppPermissions.ensureOrGuide(this, false, true);
                return;
            }

            boolean hasFineLocation = ActivityCompat.checkSelfPermission(this,
                    Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            boolean hasCoarseLocation = ActivityCompat.checkSelfPermission(this,
                    Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;

            if (!hasFineLocation && hasCoarseLocation) {
                showPreciseLocationRequiredDialog();
                return;
            }

            checkLocationSettings();
        } catch (Exception e) {
            e.printStackTrace();
            fallbackToLocationManager();
        }
    }

    private void checkLocationSettings() {
        com.google.android.gms.location.LocationRequest locationRequest = new com.google.android.gms.location.LocationRequest.Builder(
                com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY,
                1000).build();

        com.google.android.gms.location.LocationSettingsRequest.Builder builder = new com.google.android.gms.location.LocationSettingsRequest.Builder()
                .addLocationRequest(locationRequest);
        builder.setAlwaysShow(true);

        com.google.android.gms.location.SettingsClient client = com.google.android.gms.location.LocationServices
                .getSettingsClient(this);
        com.google.android.gms.tasks.Task<com.google.android.gms.location.LocationSettingsResponse> task = client
                .checkLocationSettings(builder.build());

        task.addOnSuccessListener(this,
                new com.google.android.gms.tasks.OnSuccessListener<com.google.android.gms.location.LocationSettingsResponse>() {
                    @Override
                    public void onSuccess(
                            com.google.android.gms.location.LocationSettingsResponse locationSettingsResponse) {
                        startHybridVerification();
                    }
                });

        task.addOnFailureListener(this, new com.google.android.gms.tasks.OnFailureListener() {
            @Override
            public void onFailure(@androidx.annotation.NonNull Exception e) {
                if (e instanceof com.google.android.gms.common.api.ResolvableApiException) {
                    try {
                        com.google.android.gms.common.api.ResolvableApiException resolvable = (com.google.android.gms.common.api.ResolvableApiException) e;
                        resolvable.startResolutionForResult(LocationVerifyActivity.this, REQUEST_CHECK_SETTINGS);
                    } catch (android.content.IntentSender.SendIntentException sendEx) {
                        startHybridVerification();
                    }
                } else {
                    startHybridVerification();
                }
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CHECK_SETTINGS) {
            if (resultCode == RESULT_OK) {
                Toast.makeText(this, "Location enabled. Starting verification...", Toast.LENGTH_SHORT).show();
                startHybridVerification();
            } else {
                Toast.makeText(this, AppMessages.GPS_DISABLED, Toast.LENGTH_LONG).show();
                showBlueprintFailure(AppMessages.GPS_DISABLED, 0.0f);
            }
        } else if (requestCode == REQUEST_CAPTURE_PHOTO) {
            if (resultCode == RESULT_OK && data != null) {
                final String photoPath = data.getStringExtra("photo_path");
                final String eid = data.getStringExtra("eid");
                final String action = data.getStringExtra("action");
                final String uid = data.getStringExtra("uid");
                final String projectId = data.getStringExtra("project_id");
                final String locationId = data.getStringExtra("location_id");
                final double lat = data.getDoubleExtra("lat", 0.0);
                final double lng = data.getDoubleExtra("lng", 0.0);

                if (photoPath == null || photoPath.isEmpty()) {
                    Toast.makeText(this, "Photo capture failed", Toast.LENGTH_SHORT).show();
                    return;
                }

                submitAttendance(eid, action, uid, projectId, locationId, lat, lng, photoPath);
            } else {
                Toast.makeText(this, "Photo capture cancelled", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void startHybridVerification() {
        if (hasCompletedVerification) {
            Log.d("LOCATION_VERIFY", "Verification already completed, ignoring startHybridVerification");
            return;
        }
        if (locationData.isEmpty()) {
            Toast.makeText(this, "No geofenced locations loaded for this project.", Toast.LENGTH_SHORT).show();
            return;
        }

        // Stop pre-warm before we take over with the full sampling request
        stopGpsPreWarm();

        // ── Fast-path: use pre-warm samples if they are good enough ───────────────
        // Count how many pre-warm samples already pass the early-exit accuracy or
        // site-match bar.
        int preWarmGoodCount = 0;
        for (Location s : locationSamples) {
            if (isSampleAcceptableForVerification(s))
                preWarmGoodCount++;
        }
        boolean hasEnoughPreWarmSamples = !locationSamples.isEmpty()
                && preWarmGoodCount >= EARLY_EXIT_MIN_GOOD_SAMPLES;

        if (hasEnoughPreWarmSamples) {
            Log.d("GPS_PREWARM", "Pre-warm gave " + locationSamples.size()
                    + " samples (" + preWarmGoodCount + " good). Single verification complete.");
            // Jump straight to result — no wait
            isSampling = true; // processBestLocation() guards on this
            if (blueprintStatus != null)
                blueprintStatus.setText("PROCESSING BEST LOCATION...");
            processBestLocation();
            return;
        }
        // ─────────────────────────────────────────────────────────────────────────

        // Normal path — start fresh sampling window
        startBlueprintScanning();
        if (blueprintStatus != null) {
            blueprintStatus.setText("VERIFYING SITE COORDINATES...");
        }

        locationSamples.clear();
        goodAccuracySampleCount = 0;
        isSampling = true;

        if (samplingHandler == null) {
            samplingHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        } else {
            samplingHandler.removeCallbacksAndMessages(null);
        }

        cancelCountDown();
        countDownTimer = new android.os.CountDownTimer(SAMPLING_DURATION, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                long secondsRemaining = Math.max(1, Math.round(millisUntilFinished / 1000.0));
                if (blueprintStatus != null && isSampling) {
                    blueprintStatus.setText("VERIFYING SITE COORDINATES... (" + secondsRemaining + "s)");
                }
            }

            @Override
            public void onFinish() {
                if (blueprintStatus != null && isSampling) {
                    blueprintStatus.setText("PROCESSING BEST LOCATION...");
                }
            }
        }.start();

        samplingTimeoutRunnable = new Runnable() {
            @Override
            public void run() {
                if (isSampling) {
                    cancelCountDown();
                    processBestLocation();
                }
            }
        };
        samplingHandler.postDelayed(samplingTimeoutRunnable, SAMPLING_DURATION);

        try {
            locationCallback = new LocationCallback() {
                @Override
                public void onLocationResult(@androidx.annotation.NonNull LocationResult locationResult) {
                    for (Location location : locationResult.getLocations()) {
                        if (location != null) {
                            // Ignore cached/stale fixes — raised to 60 s so valid first-fixes are not
                            // discarded
                            long ageMs = Math.abs(System.currentTimeMillis() - location.getTime());
                            if (ageMs > 60000L) {
                                Log.d("GPS_SAMPLING", "Skipping stale sample ageMs=" + ageMs);
                                continue;
                            }
                            Log.d("GPS_SAMPLING", "Acquired sample: Lat=" + location.getLatitude() + " Lng="
                                    + location.getLongitude() + " Accuracy=" + location.getAccuracy() + "m");
                            locationSamples.add(location);
                            updateGpsDisplay(location);

                            // Single verification exit as soon as sample has acceptable accuracy or matches
                            // site
                            if (isSampleAcceptableForVerification(location)) {
                                goodAccuracySampleCount++;
                                if (goodAccuracySampleCount >= EARLY_EXIT_MIN_GOOD_SAMPLES) {
                                    Log.d("GPS_SAMPLING", "Single verification signal acquired, completing sampling");
                                    samplingHandler.removeCallbacks(samplingTimeoutRunnable);
                                    cancelCountDown();
                                    processBestLocation();
                                    break;
                                }
                            }
                        }
                    }
                }
            };

            com.google.android.gms.location.LocationRequest request = new com.google.android.gms.location.LocationRequest.Builder(
                    com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY,
                    800 // poll every 800 ms — faster samples on first two attempts
            ).setMinUpdateIntervalMillis(400)
                    .setMaxUpdateAgeMillis(0)
                    .setWaitForAccurateLocation(false) // don't block; collect and pick best
                    .build();

            if (ActivityCompat.checkSelfPermission(this,
                    Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                fusedLocationClient.requestLocationUpdates(request, locationCallback,
                        android.os.Looper.getMainLooper());
            } else {
                fallbackToLocationManager();
            }
        } catch (Exception e) {
            e.printStackTrace();
            Log.e("GPS_SAMPLING", "Failed to start requestLocationUpdates, falling back", e);
            fallbackToLocationManager();
        }
    }

    private void processBestLocation() {
        if (!isSampling)
            return;
        isSampling = false;
        cancelCountDown();

        if (fusedLocationClient != null && locationCallback != null) {
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback);
            } catch (Exception ignored) {
            }
        }

        if (locationSamples.isEmpty()) {
            Log.d("GPS_SAMPLING", "No samples collected, falling back to LocationManager");
            fallbackToLocationManager();
            return;
        }

        // Find the sample with the lowest accuracy number (the most confident signal)
        Location bestLocation = Collections.min(locationSamples, new java.util.Comparator<Location>() {
            @Override
            public int compare(Location l1, Location l2) {
                return Float.compare(l1.getAccuracy(), l2.getAccuracy());
            }
        });

        float accuracy = bestLocation.getAccuracy();
        Log.d("GPS_SAMPLING", "Best sample selected: Accuracy=" + accuracy + "m");

        if (accuracy > ACCURACY_GUARD) {
            showBlueprintFailure(AppMessages.gpsWeakWithAccuracy(accuracy), accuracy);
        } else {
            // Process the best acquired location
            processFetchedLocation(bestLocation);
        }
    }

    private void fallbackToLocationManager() {
        try {
            fallbackLocationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (fallbackLocationManager == null) {
                showBlueprintFailure(AppMessages.GPS_SERVICES_UNAVAILABLE, 0.0f);
                return;
            }

            boolean isGpsEnabled = fallbackLocationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            boolean isNetworkEnabled = fallbackLocationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);

            if (!isGpsEnabled && !isNetworkEnabled) {
                showBlueprintFailure(AppMessages.GPS_DISABLED, 0.0f);
                return;
            }

            Location lastKnown = null;
            if (isNetworkEnabled) {
                if (ActivityCompat.checkSelfPermission(this,
                        Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    lastKnown = fallbackLocationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                }
            }

            if (lastKnown == null && isGpsEnabled) {
                if (ActivityCompat.checkSelfPermission(this,
                        Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    lastKnown = fallbackLocationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                }
            }

            // Never accept a stale lastKnown for worker #2 / MOVE — force a fresh lock
            // instead
            boolean lastKnownFresh = lastKnown != null
                    && Math.abs(System.currentTimeMillis() - lastKnown.getTime()) <= 30000L;

            if (lastKnownFresh) {
                processFetchedLocation(lastKnown);
            } else {
                // Cancel any pending fallback timeout first
                cancelFallbackTimeout();
                cancelCountDown();

                // Request a single update with timeout failsafe
                fallbackListener = new LocationListener() {
                    @Override
                    public void onLocationChanged(@androidx.annotation.NonNull Location location) {
                        cancelFallbackTimeout();
                        cancelCountDown();
                        if (fallbackLocationManager != null) {
                            fallbackLocationManager.removeUpdates(this);
                        }
                        fallbackListener = null;
                        processFetchedLocation(location);
                    }

                    @Override
                    public void onStatusChanged(String provider, int status, Bundle extras) {
                    }

                    @Override
                    public void onProviderEnabled(String provider) {
                    }

                    @Override
                    public void onProviderDisabled(String provider) {
                    }
                };

                // Setup timeout runnable
                fallbackTimeoutRunnable = new Runnable() {
                    @Override
                    public void run() {
                        if (fallbackListener != null && fallbackLocationManager != null) {
                            fallbackLocationManager.removeUpdates(fallbackListener);
                            fallbackListener = null;
                            cancelCountDown();
                            showBlueprintFailure(AppMessages.GPS_TIMEOUT, 0.0f);
                        }
                    }
                };

                if (samplingHandler == null) {
                    samplingHandler = new android.os.Handler(android.os.Looper.getMainLooper());
                }
                samplingHandler.postDelayed(fallbackTimeoutRunnable, 10000); // 10 seconds failsafe

                countDownTimer = new android.os.CountDownTimer(10000, 1000) {
                    @Override
                    public void onTick(long millisUntilFinished) {
                        long secondsRemaining = Math.max(1, Math.round(millisUntilFinished / 1000.0));
                        if (blueprintStatus != null && fallbackListener != null) {
                            blueprintStatus.setText("ACQUIRING GPS LOCK... (" + secondsRemaining + "s)");
                        }
                    }

                    @Override
                    public void onFinish() {
                        if (blueprintStatus != null && fallbackListener != null) {
                            blueprintStatus.setText("PROCESSING LOCATION...");
                        }
                    }
                }.start();

                if (isGpsEnabled && ActivityCompat.checkSelfPermission(this,
                        Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    fallbackLocationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0,
                            fallbackListener);
                } else if (isNetworkEnabled && ActivityCompat.checkSelfPermission(this,
                        Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    fallbackLocationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0, 0,
                            fallbackListener);
                } else {
                    cancelFallbackTimeout();
                    fallbackListener = null;
                    showBlueprintFailure("Location Permission Denied", 0.0f);
                }
            }
        } catch (Exception e) {
            cancelFallbackTimeout();
            fallbackListener = null;
            showBlueprintFailure("Failed to retrieve GPS location: " + e.getMessage(), 0.0f);
        }
    }

    private void cancelFallbackTimeout() {
        if (samplingHandler != null && fallbackTimeoutRunnable != null) {
            samplingHandler.removeCallbacks(fallbackTimeoutRunnable);
            fallbackTimeoutRunnable = null;
        }
    }

    private void processFetchedLocation(Location location) {
        if (hasCompletedVerification) {
            Log.d("LOCATION_VERIFY", "Verification already completed, ignoring processFetchedLocation");
            return;
        }
        if (location != null) {
            // Anti-cheat verification (Mock location detection)
            boolean isMock = false;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                isMock = location.isMock();
            } else {
                isMock = location.isFromMockProvider();
            }

            if (isMock) {
                showBlueprintFailure(AppMessages.GPS_MOCK, location.getAccuracy());
                return;
            }

            // Chronological Stale Location age check — relaxed to 90 s so valid fixes
            // aren't rejected
            long locationTime = location.getTime();
            long systemTime = System.currentTimeMillis();
            long ageInSeconds = Math.abs(systemTime - locationTime) / 1000;
            if (ageInSeconds > 90) {
                showBlueprintFailure(AppMessages.GPS_STALE, location.getAccuracy());
                return;
            }

            // Accuracy Guard: Raised threshold to 350m to allow site matching even during
            // indoor / initial cell-tower fixes
            if (location.getAccuracy() > 350.0f) {
                showBlueprintFailure("Weak GPS Signal (" + Math.round(location.getAccuracy())
                        + "m accuracy).\nStep near a window or outdoors and retry.", location.getAccuracy());
                return;
            }

            double liveLat = location.getLatitude();
            double liveLon = location.getLongitude();
            float liveAccuracy = location.getAccuracy();

            failureMapLat = Double.NaN;
            failureMapLon = Double.NaN;
            failureMapLabel = "";

            if (locationData.isEmpty()) {
                showBlueprintFailure(AppMessages.NO_SITE_LOCATIONS, liveAccuracy);
                return;
            }

            boolean verified = false;
            String matchedPointId = "";
            String matchType = "";
            String matchedPointName = "";

            float minDistanceToClosestSite = Float.MAX_VALUE;
            String closestSiteName = "";
            double closestCenterLat = Double.NaN;
            double closestCenterLon = Double.NaN;

            for (JSONObject loc : locationData) {
                try {
                    double[] coords = extractSiteCoordinates(loc);
                    if (coords == null) {
                        continue;
                    }
                    String tempId = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(loc,
                            "projectid", "id");

                    if (lockedLocationId != null && !lockedLocationId.trim().isEmpty()) {
                        String target = lockedLocationId.trim();
                        String locId = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(loc,
                                "id");
                        String projId = com.app.fourscontracting.model.domain.ProjectPickerHelper
                                .optCleanJsonString(loc, "projectid");
                        if (!tempId.equalsIgnoreCase(target) && !locId.equalsIgnoreCase(target)
                                && !projId.equalsIgnoreCase(target)) {
                            continue;
                        }
                    }

                    if (hasManualSiteSelection
                            && !com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(
                                    loc, selectedProjectId, selectedLocationName)) {
                        continue;
                    }

                    com.app.fourscontracting.model.domain.LocationVerifier.GeofenceEvaluation eval = com.app.fourscontracting.model.domain.LocationVerifier
                            .evaluateSiteBoundary(
                                    liveLat, liveLon, liveAccuracy,
                                    coords[0], coords[1], coords[2], coords[3]);

                    String locName = com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(
                            loc, "location_name", "locationname", "loc_name", "site_name", "projname", "project_code",
                            "name");

                    if (eval.distanceToCenter < minDistanceToClosestSite) {
                        minDistanceToClosestSite = eval.distanceToCenter;
                        closestSiteName = locName;
                        closestCenterLat = eval.centerLat;
                        closestCenterLon = eval.centerLon;
                    }

                    if (eval.matched) {
                        verified = true;
                        matchedPointId = com.app.fourscontracting.model.domain.ProjectPickerHelper
                                .optCleanJsonString(loc, "id");
                        if (matchedPointId.isEmpty()) {
                            matchedPointId = tempId;
                        }
                        matchedPointName = locName;
                        if (matchedPointName.isEmpty()) {
                            matchedPointName = projectId != null ? projectId : "";
                        }
                        selectedProjectId = matchedPointId;
                        selectedLocationName = matchedPointName;
                        projectId = matchedPointName;
                        if (myProjectSpinner != null) {
                            myProjectSpinner.setText(matchedPointName, false);
                        }
                        new SessionPrefs(this).saveProject(selectedProjectId, matchedPointName,
                                com.app.fourscontracting.model.domain.ProjectPickerHelper.optCleanJsonString(loc,
                                        "break_hours"));
                        matchType = eval.isBoxMatch ? "Authorized site matched: " + matchedPointName
                                : "Site matched: " + matchedPointName + " (" + Math.round(eval.distanceToCenter)
                                        + "m from center).";
                        Log.d("GPS", "Matched Site for ID " + tempId + " (" + matchedPointName + "): dist="
                                + eval.distanceToCenter + "m");
                        break;
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }

            String currentUserId = (empId != null && !empId.isEmpty()) ? empId
                    : ((managerUid != null && !managerUid.isEmpty()) ? managerUid : "unknown");
            if (verified) {
                RuntimeLogger.log(this, currentUserId, "DEBUG", "Geofence",
                        "MATCH: User successfully verified inside geofence at Point ID " + matchedPointId + " ("
                                + matchType + ")");
                showBlueprintSuccess(matchType, matchedPointId, matchedPointName, liveLat, liveLon, liveAccuracy);
            } else {
                RuntimeLogger.log(this, currentUserId, "DEBUG", "Geofence",
                        "FAIL: User outside boundary (GPS: " + liveLat + ", " + liveLon + ")");
                if (!Double.isNaN(closestCenterLat) && !Double.isNaN(closestCenterLon)) {
                    failureMapLat = closestCenterLat;
                    failureMapLon = closestCenterLon;
                    failureMapLabel = !closestSiteName.isEmpty() ? closestSiteName : "Project Site";
                } else {
                    failureMapLat = liveLat;
                    failureMapLon = liveLon;
                    failureMapLabel = "Current GPS";
                }
                String liveCoordsStr = String.format(java.util.Locale.US, "%.6f, %.6f", liveLat, liveLon);
                if (!closestSiteName.isEmpty() && minDistanceToClosestSite < 100000) {
                    showBlueprintFailure(
                            "OUTSIDE SITE BOUNDARY\nNearest Site: " + closestSiteName + " ("
                                    + Math.round(minDistanceToClosestSite) + "m away)\nGPS: " + liveCoordsStr,
                            liveAccuracy);
                } else if (lockedLocationId != null && !lockedLocationId.trim().isEmpty()) {
                    showBlueprintFailure(
                            "NOT AT LOCKED LOCATION\nYour location does not match the supervisor's verified site.\nGPS: "
                                    + liveCoordsStr,
                            liveAccuracy);
                } else if (!closestSiteName.isEmpty()) {
                    String kmDist = String.format(java.util.Locale.US, "%.1f km", minDistanceToClosestSite / 1000.0f);
                    showBlueprintFailure("OUTSIDE SITE BOUNDARY\nNearest configured site: " + closestSiteName + " ("
                            + kmDist + " away)\nGPS: " + liveCoordsStr, liveAccuracy);
                } else {
                    showBlueprintFailure(
                            "OUTSIDE SITE BOUNDARY\nSelected site has no GPS coordinates configured in server.\nGPS: "
                                    + liveCoordsStr,
                            liveAccuracy);
                }
            }
        } else {
            String currentUserId = (empId != null && !empId.isEmpty()) ? empId
                    : ((managerUid != null && !managerUid.isEmpty()) ? managerUid : "unknown");
            RuntimeLogger.log(this, currentUserId, "ERROR", "Geofence", "FAIL: Unable to get current location");
            showBlueprintFailure("Unable to get current location. Ensure GPS is ON.", 0.0f);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @androidx.annotation.NonNull String[] permissions,
            @androidx.annotation.NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Permission granted, starting verification...", Toast.LENGTH_SHORT).show();
                performGpsCheck();
            } else {
                Toast.makeText(this, "Location permission is required for verification.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void showRetryProjectsDialog() {
        if (!isActivityAlive())
            return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Connection Error")
                .setMessage("Failed to load projects from server. Please check your network connection.")
                .setPositiveButton("Retry", (dialog, which) -> {
                    dialog.dismiss();
                    loadAllProjectNames();
                })
                .setNegativeButton("Exit", (dialog, which) -> {
                    dialog.dismiss();
                    finish();
                })
                .setCancelable(false)
                .show();
    }

    private void showRetryLocationsDialog(String selectedProjId) {
        if (!isActivityAlive())
            return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Connection Error")
                .setMessage("Failed to load geofenced boundaries for selected project.")
                .setPositiveButton("Retry", (dialog, which) -> {
                    dialog.dismiss();
                    fetchGeofenceBoundaries(selectedProjId);
                })
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .setCancelable(false)
                .show();
    }

    private void submitAttendance(final String eid, final String action, final String uid, final String projectId,
            final String locationId, final double lat, final double lng, final String photoPath) {
        if (android.text.TextUtils.isEmpty(photoPath)) { // ← ADD
            Toast.makeText(this, "Photo file missing", Toast.LENGTH_SHORT).show();
            return;
        }
        if (loadingManager != null) {
            loadingManager.showLoading(this);
        }
        new Thread(() -> {
            try {
                String boundary = "----AndroidBridgeBoundary";
                String lineEnd = "\r\n";
                String twoHyphens = "--";
                java.io.File file = new java.io.File(photoPath);
                if (!file.exists()) {
                    runOnUiThread(() -> {
                        if (loadingManager != null)
                            loadingManager.hideLoading();
                        Toast.makeText(LocationVerifyActivity.this, "Photo file missing", Toast.LENGTH_SHORT).show();
                    });
                    return;
                }

                String urlString = com.app.fourscontracting.model.api.ApiConfig.SUBMIT_ATTENDANCE_LEGACY;
                java.net.HttpURLConnection connection = (java.net.HttpURLConnection) new java.net.URL(urlString)
                        .openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);
                connection.setDoInput(true);
                connection.setDoOutput(true);
                connection.setUseCaches(false);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Connection", "Keep-Alive");
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

                try (java.io.DataOutputStream outputStream = new java.io.DataOutputStream(
                        connection.getOutputStream())) {
                    writeFormField(outputStream, boundary, "eid", eid);
                    writeFormField(outputStream, boundary, "action", action);
                    writeFormField(outputStream, boundary, "location_id", locationId);
                    writeFormField(outputStream, boundary, "lat", String.valueOf(lat));
                    writeFormField(outputStream, boundary, "lng", String.valueOf(lng));
                    writeFormField(outputStream, boundary, "uid", uid);
                    writeFormField(outputStream, boundary, "project_id", projectId);
                    outputStream.writeBytes(twoHyphens + boundary + lineEnd);
                    outputStream.writeBytes(
                            "Content-Disposition: form-data; name=\"photo\"; filename=\"attendance.jpg\"" + lineEnd);
                    outputStream.writeBytes("Content-Type: image/jpeg" + lineEnd);
                    outputStream.writeBytes("Content-Transfer-Encoding: binary" + lineEnd + lineEnd);
                    try (java.io.FileInputStream fileInputStream = new java.io.FileInputStream(file)) {
                        byte[] buffer = new byte[8192];
                        int count;
                        while ((count = fileInputStream.read(buffer)) != -1) {
                            outputStream.write(buffer, 0, count);
                        }
                    }
                    outputStream.writeBytes(lineEnd);
                    outputStream.writeBytes(twoHyphens + boundary + twoHyphens + lineEnd);
                    outputStream.flush();
                }

                int responseCode = connection.getResponseCode();
                runOnUiThread(() -> {
                    if (loadingManager != null) {
                        loadingManager.hideLoading();
                    }
                    if (responseCode == java.net.HttpURLConnection.HTTP_OK) {
                        Toast.makeText(LocationVerifyActivity.this, "Attendance submitted", Toast.LENGTH_SHORT).show();
                        Intent intentHome = new Intent(LocationVerifyActivity.this, DashboardActivity.class);
                        intentHome.putExtra("attendance_submitted", true);
                        intentHome.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        startActivity(intentHome);
                        finish();
                    } else {
                        Toast.makeText(LocationVerifyActivity.this, "Attendance submission failed", Toast.LENGTH_LONG)
                                .show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (loadingManager != null) {
                        loadingManager.hideLoading();
                    }
                    Toast.makeText(LocationVerifyActivity.this, "Unable to submit attendance", Toast.LENGTH_LONG)
                            .show();
                });
            }
        }).start();
    }

    private void writeFormField(java.io.DataOutputStream outputStream, String boundary, String fieldName, String value)
            throws Exception {
        outputStream.writeBytes("--" + boundary + "\r\n");
        outputStream.writeBytes("Content-Disposition: form-data; name=\"" + fieldName + "\"\r\n\r\n");
        outputStream.write(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        outputStream.writeBytes("\r\n");
    }

    /**
     * Starts a silent GPS pre-warm request from screen open.
     * Samples are stored in the shared {@code locationSamples} list so that
     * {@link #startHybridVerification()} can skip the 15 s wait if good fixes
     * are already available when the user taps Verify.
     */
    private void startGpsPreWarm() {
        if (ActivityCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return; // no permission yet — Verify button will handle it
        }
        try {
            locationSamples.clear();
            goodAccuracySampleCount = 0;

            warmUpCallback = new LocationCallback() {
                @Override
                public void onLocationResult(@androidx.annotation.NonNull LocationResult result) {
                    if (isSampling || hasCompletedVerification || (isAutoStartVerify && hasStartedAutoVerify))
                        return; // actual verification already running or completed
                    for (Location location : result.getLocations()) {
                        if (location == null)
                            continue;
                        long ageMs = Math.abs(System.currentTimeMillis() - location.getTime());
                        if (ageMs > 60000L)
                            continue; // skip stale fixes
                        locationSamples.add(location);
                        updateGpsDisplay(location);
                        Log.d("GPS_PREWARM",
                                "Pre-warm sample: accuracy=" + location.getAccuracy() + "m age=" + ageMs + "ms");
                        if (isAutoStartVerify && !locationData.isEmpty() && !isSampling && !hasStartedAutoVerify
                                && !hasCompletedVerification) {
                            performGpsCheck();
                            break;
                        }
                    }
                }
            };

            // Use BALANCED_POWER during pre-warm to save battery; HIGH_ACCURACY kicks in at
            // verify time
            com.google.android.gms.location.LocationRequest preWarmRequest = new com.google.android.gms.location.LocationRequest.Builder(
                    com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY,
                    1500 // poll every 1.5 s — slower than verify, saves battery
            ).setMinUpdateIntervalMillis(800)
                    .setMaxUpdateAgeMillis(0)
                    .setWaitForAccurateLocation(false)
                    .build();

            fusedLocationClient.requestLocationUpdates(
                    preWarmRequest, warmUpCallback, android.os.Looper.getMainLooper());
            Log.d("GPS_PREWARM", "Pre-warm started.");
        } catch (Exception e) {
            Log.e("GPS_PREWARM", "Failed to start pre-warm", e);
        }
    }

    /**
     * Stops the silent pre-warm GPS request. Always call before starting actual
     * verification.
     */
    private void stopGpsPreWarm() {
        if (warmUpCallback != null && fusedLocationClient != null) {
            try {
                fusedLocationClient.removeLocationUpdates(warmUpCallback);
                Log.d("GPS_PREWARM", "Pre-warm stopped. " + locationSamples.size() + " samples collected.");
            } catch (Exception e) {
                Log.e("GPS_PREWARM", "Error stopping pre-warm", e);
            }
            warmUpCallback = null;
        }
    }

    private double[] extractSiteCoordinates(JSONObject siteObj) {
        if (siteObj == null)
            return null;
        double dbLat = siteObj.isNull("latitude") ? 0.0 : siteObj.optDouble("latitude", 0.0);
        double dbLon = siteObj.isNull("longitude") ? 0.0 : siteObj.optDouble("longitude", 0.0);
        double maxLat = com.app.fourscontracting.model.domain.ProjectPickerHelper.optMaxLatitude(siteObj);
        double maxLon = com.app.fourscontracting.model.domain.ProjectPickerHelper.optMaxLongitude(siteObj);
        if (Double.isNaN(dbLat))
            dbLat = 0.0;
        if (Double.isNaN(dbLon))
            dbLon = 0.0;
        if (dbLat == 0.0 && dbLon == 0.0) {
            return null;
        }
        return new double[] { dbLat, dbLon, maxLat, maxLon };
    }

    private void openFailureLocationInMaps(double lat, double lon, String label) {
        try {
            String encodedLabel = android.net.Uri.encode(label != null ? label : "Site");
            Uri geoUri = Uri
                    .parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", lat, lon, lat, lon, encodedLabel));
            Intent mapIntent = new Intent(Intent.ACTION_VIEW, geoUri);
            if (mapIntent.resolveActivity(getPackageManager()) != null) {
                startActivity(mapIntent);
                return;
            }
            Uri webUri = Uri.parse(String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", lat, lon));
            startActivity(new Intent(Intent.ACTION_VIEW, webUri));
        } catch (Exception e) {
            Toast.makeText(this, "No maps app available to open location", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isLocationInsideSite(Location loc, JSONObject siteObj) {
        if (loc == null || siteObj == null)
            return false;
        try {
            double[] coords = extractSiteCoordinates(siteObj);
            if (coords == null)
                return false;
            return com.app.fourscontracting.model.domain.LocationVerifier.evaluateSiteBoundary(
                    loc.getLatitude(), loc.getLongitude(), loc.getAccuracy(),
                    coords[0], coords[1], coords[2], coords[3]).matched;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isSampleAcceptableForVerification(Location loc) {
        if (loc == null)
            return false;
        long ageInSeconds = Math.abs(System.currentTimeMillis() - loc.getTime()) / 1000;
        if (ageInSeconds > 90)
            return false;

        float accuracy = loc.getAccuracy();
        if (accuracy <= 0.0f || accuracy > ACCURACY_GUARD)
            return false;

        if (accuracy <= EARLY_EXIT_ACCURACY_M)
            return true;

        if (locationData != null && !locationData.isEmpty()) {
            for (JSONObject site : locationData) {
                if (hasManualSiteSelection
                        && !com.app.fourscontracting.model.domain.ProjectPickerHelper.matchesSelectedSite(
                                site, selectedProjectId, selectedLocationName)) {
                    continue;
                }
                if (isLocationInsideSite(loc, site)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    protected void onDestroy() {
        if (!dismissingDuplicate) {
            isVerificationActive = false;
        }
        cancelCountDown();
        uiActionHandler.removeCallbacksAndMessages(null);
        liveClockHandler.removeCallbacksAndMessages(null);
        stopGpsPreWarm(); // always release pre-warm on exit
        stopLocationPulseAnimation();
        if (loadingManager != null) {
            loadingManager.hideLoading();
        }
        if (isSampling && fusedLocationClient != null && locationCallback != null) {
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        if (samplingHandler != null && samplingTimeoutRunnable != null) {
            samplingHandler.removeCallbacks(samplingTimeoutRunnable);
        }
        cancelFallbackTimeout();
        if (fallbackLocationManager != null && fallbackListener != null) {
            try {
                fallbackLocationManager.removeUpdates(fallbackListener);
            } catch (Exception e) {
                e.printStackTrace();
            }
            fallbackListener = null;
        }
        super.onDestroy();
    }
}
