package com.app.fourscontracting.controller.labour;



import com.app.fourscontracting.model.api.ApiClient;
import com.app.fourscontracting.model.session.SessionManager;
import com.app.fourscontracting.R;
import com.app.fourscontracting.controller.dashboard.DashboardActivity;
import com.app.fourscontracting.controller.location.LocationActivity;
import com.app.fourscontracting.controller.location.LocationVerifyActivity;
import com.app.fourscontracting.controller.util.AppMessages;
import com.app.fourscontracting.model.entity.ManageAttendanceResponse;
import com.app.fourscontracting.model.entity.Project;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.entity.UserLocation;
import com.app.fourscontracting.model.entity.UserProject;
import com.app.fourscontracting.model.session.SessionPrefs;
import com.app.fourscontracting.model.session.UserLocalStore;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.app.fourscontracting.model.entity.DepartmentModel;
import com.app.fourscontracting.model.domain.EmployeeSearchHelper;
import com.app.fourscontracting.model.domain.SiteAccessGuard;
import com.app.fourscontracting.view.adapter.LabourEmployeeAdapter;
import com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper;
import com.app.fourscontracting.model.entity.LabourEmployeeModel;
import com.app.fourscontracting.model.api.LabourManagementApi;
import com.app.fourscontracting.model.api.ManageAttendanceApi;

import java.util.ArrayList;
import java.util.List;

/**
 * Fully native Labour Management screen (no WebView, no employee_details.php).
 * Displays site status, stats strip, department filter, and worker list with
 * IN/OUT buttons.
 */
public class SettingFragment extends Fragment implements LabourEmployeeAdapter.Listener {

    private static final int REQUEST_CODE_SUPERVISOR_VERIFY = 999;
    private static final int REQUEST_CODE_ATTENDANCE_PUNCH = 1005;

    private UserLocalStore userLocalStore;
    private final LabourManagementApi api = new LabourManagementApi();
    private LabourEmployeeAdapter adapter;

    private TextView tvLocation;
    private TextView tvTotalCount;
    private TextView tvInCount;
    private TextView tvOutCount;
    private TextView tvEmpty;
    private View emptyContainer;
    private ProgressBar progress;
    private View skeletonLabourOverlay;
    private Spinner spinnerDept;
    private EditText etSearchWorker;
    private ImageView btnClearWorkerSearch;
    private RecyclerView recyclerView;
    private View cardSelfCheckInReminder;
    private View btnSelfCheckInNow;

    private String uid = "";
    private String labourApiUid = "";
    private String projId = "";
    private String loginDeptId = "";
    private String selectedDeptId = "";
    private boolean isVerifyAutoLaunchInFlight = false;
    private boolean isDepartmentsLoading = false;
    private boolean departmentsLoaded = false;
    private int employeeLoadSeq = 0;
    private String lastVerifiedScopeKey = "";
    private String lastLoadedDateKey = "";
    private String currentSearchQuery = "";

    private final List<LabourEmployeeModel> fullEmployeeList = new ArrayList<>();
    private final List<LabourEmployeeModel> rawServerEmployees = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_setting, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        userLocalStore = new UserLocalStore(requireContext());
        User loginUser = userLocalStore.getLoggedInUser();
        SessionManager sessionManager = new SessionManager(requireContext());
        String employeeId = loginUser != null ? loginUser.staffId : "";
        String loginUid = loginUser != null ? loginUser.uid : "";
        labourApiUid = parseSafeInt(loginUid) > 0
                ? loginUid.trim()
                : (sessionManager.getUid() > 0 ? String.valueOf(sessionManager.getUid()) : "");
        if (TextUtils.isEmpty(labourApiUid) && parseSafeInt(employeeId) > 0) {
            labourApiUid = employeeId.trim();
        }
        String val = loginUser != null ? loginUser.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        uid = val_list.length > 0 ? val_list[0] : "";
        if (!isNumeric(uid)) {
            int smUid = sessionManager.getUid();
            if (smUid > 0) {
                uid = String.valueOf(smUid);
            } else {
                String storedUid = userLocalStore.getUid();
                if (!TextUtils.isEmpty(storedUid)) {
                    uid = storedUid;
                }
            }
        }
        if (TextUtils.isEmpty(uid)) {
            uid = labourApiUid;
        }
        int departmentId = loginUser != null ? loginUser.deptId : 0;
        loginDeptId = departmentId > 0 ? String.valueOf(departmentId) : "";
        selectedDeptId = loginDeptId;
        projId = userLocalStore.getLoggedInUserProjectID();

        tvLocation = view.findViewById(R.id.tv_labour_location);
        tvTotalCount = view.findViewById(R.id.tv_total_count);
        tvInCount = view.findViewById(R.id.tv_in_count);
        tvOutCount = view.findViewById(R.id.tv_out_count);
        tvEmpty = view.findViewById(R.id.tv_empty_labour);
        emptyContainer = view.findViewById(R.id.empty_labour_container);
        progress = view.findViewById(R.id.progress_labour);
        skeletonLabourOverlay = view.findViewById(R.id.skeleton_labour_overlay);
        spinnerDept = view.findViewById(R.id.spinner_department);
        etSearchWorker = view.findViewById(R.id.et_search_worker);
        btnClearWorkerSearch = view.findViewById(R.id.btn_clear_worker_search);
        recyclerView = view.findViewById(R.id.rv_labour_employees);

        if (etSearchWorker != null) {
            etSearchWorker.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    currentSearchQuery = s != null ? s.toString() : "";
                    updateSearchClearButton();
                    displayLabourSearchResults();
                }

                @Override
                public void afterTextChanged(Editable s) {}
            });
        }
        if (btnClearWorkerSearch != null) {
            btnClearWorkerSearch.setOnClickListener(v -> {
                if (etSearchWorker != null) {
                    etSearchWorker.setText("");
                    etSearchWorker.requestFocus();
                }
            });
        }

        if (recyclerView != null) {
            recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
            adapter = new LabourEmployeeAdapter(this);
            recyclerView.setAdapter(adapter);
        }

        View btnChangeSite = view.findViewById(R.id.btn_change_site);
        if (btnChangeSite != null) {
            btnChangeSite.setOnClickListener(v -> launchLocationVerifyManualChangeSite());
        }

        cardSelfCheckInReminder = view.findViewById(R.id.card_self_checkin_reminder);
        btnSelfCheckInNow = view.findViewById(R.id.btn_self_checkin_now);
        View.OnClickListener openSelfTab = v -> {
            if (getActivity() instanceof DashboardActivity) {
                ((DashboardActivity) getActivity()).navigateToTab(R.id.nav_supervisor_attendance);
            }
        };
        if (btnSelfCheckInNow != null) btnSelfCheckInNow.setOnClickListener(openSelfTab);
        if (cardSelfCheckInReminder != null) cardSelfCheckInReminder.setOnClickListener(openSelfTab);

    }

    public void refreshList() {
        checkLocationSessionAndInit();
    }

    @Override
    public void onResume() {
        super.onResume();
        checkLocationSessionAndInit();
    }

    @Override
    public void onDestroyView() {
        SkeletonPlaceholderHelper.stopPulse(skeletonLabourOverlay);
        super.onDestroyView();
    }

    private static int parseSafeInt(String value) {
        if (value == null) return 0;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private boolean isNumeric(String str) {
        if (str == null || str.trim().isEmpty())
            return false;
        try {
            Double.parseDouble(str.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String getResolvedSiteName() {
        if (!isAdded())
            return "Verified Site";
        SessionPrefs session = new SessionPrefs(requireContext());
        String pName = session.getProjectName();
        if (pName != null && !pName.trim().isEmpty() && !isNumeric(pName.trim())) {
            return pName.trim();
        }

        UserLocation userLoc = userLocalStore.getLoggedInUserLocation();
        if (userLoc != null && userLoc.locationname != null && !userLoc.locationname.trim().isEmpty()
                && !isNumeric(userLoc.locationname.trim())) {
            return userLoc.locationname.trim();
        }

        UserProject userProj = userLocalStore.getLoggedInUserProject();
        if (userProj != null && userProj.projectname != null && !userProj.projectname.trim().isEmpty()
                && !isNumeric(userProj.projectname.trim())) {
            return userProj.projectname.trim();
        }

        String targetId = (projId != null && !projId.trim().isEmpty()) ? projId.trim() : session.getProjectId();
        List<Project> cachedProjects = session.getCachedProjectList(true);
        if (cachedProjects != null) {
            for (Project p : cachedProjects) {
                if (p != null && p.name != null && !isNumeric(p.name.trim())) {
                    if ((p.id != null && p.id.trim().equalsIgnoreCase(targetId)) ||
                            (p.name != null && p.name.trim().equalsIgnoreCase(targetId))) {
                        return p.name.trim();
                    }
                }
            }
        }

        return "Verified Site";
    }

    private void checkLocationSessionAndInit() {
        Context reqCtx = getContext();
        if (!isAdded() || reqCtx == null)
            return;
        SessionPrefs session = new SessionPrefs(reqCtx);
        if (tvLocation != null) {
            tvLocation.setText(getResolvedSiteName());
        }

        if (!session.isLocationSessionValid()) {
            departmentsLoaded = false;
            lastVerifiedScopeKey = "";
            if (emptyContainer != null)
                emptyContainer.setVisibility(View.VISIBLE);
            if (tvEmpty != null)
                tvEmpty.setText("Location verification is required to access Labour Management.");
            if (recyclerView != null)
                recyclerView.setVisibility(View.GONE);
            launchLocationVerifyInitialAuto();
        } else {
            if (recyclerView != null)
                recyclerView.setVisibility(View.VISIBLE);
            resolveApiLocationId(reqCtx, session);
            SiteAccessGuard.VerifiedSiteScope currentScope = SiteAccessGuard.fromContext(reqCtx);
            String scopeKey = currentScope.hasVerifiedLocation + "|" + currentScope.verifiedLocationId + "|" + currentScope.displaySiteName;
            String todayKey = SiteAccessGuard.getTodayDateKey();
            boolean siteChanged = !TextUtils.isEmpty(lastVerifiedScopeKey) && !lastVerifiedScopeKey.equals(scopeKey);
            boolean dateChanged = !TextUtils.isEmpty(lastLoadedDateKey) && !lastLoadedDateKey.equals(todayKey);
            if (siteChanged || dateChanged) {
                SiteAccessGuard.clearTodayAttendanceRecords();
                departmentsLoaded = false;
                rawServerEmployees.clear();
            }
            lastVerifiedScopeKey = scopeKey;
            lastLoadedDateKey = todayKey;

            boolean hasSpinnerDepts = departmentsLoaded && spinnerDept != null
                    && spinnerDept.getAdapter() != null
                    && spinnerDept.getAdapter().getCount() > 1
                    && !TextUtils.isEmpty(selectedDeptId);
            if (hasSpinnerDepts) {
                loadEmployees();
            } else {
                loadDepartments();
            }
            syncTodayOtherSiteCheckIns();
            checkSelfAttendanceReminder();
        }
    }

    private void checkSelfAttendanceReminder() {
        if (!isAdded() || getContext() == null) return;
        final SessionPrefs session = new SessionPrefs(requireContext());
        if (session.hasSelfStatusCheckedToday()) {
            boolean clockedIn = session.isSelfClockedInToday();
            updateSelfReminderUi(!clockedIn);
            if (clockedIn) return;
        }

        SessionManager sm = new SessionManager(requireContext());
        int uidVal = sm.getUid();
        if (uidVal <= 0) {
            try { uidVal = Integer.parseInt(uid); } catch (Exception ignored) {}
        }
        if (uidVal <= 0) return;

        int empIdVal = sm.getEmpId();
        Integer queryEmpId = (empIdVal > 0 && empIdVal != uidVal) ? empIdVal : null;
        int deptIdVal = sm.getDeptId();
        int locIdVal = sm.getLocationId();

        java.util.Calendar cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Dubai"));
        String d = String.format(java.util.Locale.US, "%02d", cal.get(java.util.Calendar.DAY_OF_MONTH));
        String m = String.format(java.util.Locale.US, "%02d", cal.get(java.util.Calendar.MONTH) + 1);
        String y = String.valueOf(cal.get(java.util.Calendar.YEAR));

        ApiClient.getService().getSelfAttendance(uidVal, queryEmpId, deptIdVal > 0 ? deptIdVal : null, locIdVal > 0 ? locIdVal : null, d, m, y, 0)
                .enqueue(new retrofit2.Callback<ManageAttendanceResponse>() {
                    @Override
                    public void onResponse(@NonNull retrofit2.Call<ManageAttendanceResponse> call, @NonNull retrofit2.Response<ManageAttendanceResponse> response) {
                        if (!isAdded()) return;
                        ManageAttendanceResponse body = response.body();
                        if (body != null && body.isSuccess()) {
                            boolean hasIn = false;
                            boolean hasOut = false;
                            String recordDate = "";
                            if (body.own_attendance != null) {
                                String inT = !TextUtils.isEmpty(body.own_attendance.timein) ? body.own_attendance.timein : body.own_attendance.in_time;
                                String outT = !TextUtils.isEmpty(body.own_attendance.timeout) ? body.own_attendance.timeout : body.own_attendance.out_time;
                                hasIn = body.own_attendance.has_in || (!TextUtils.isEmpty(inT) && !"--".equals(inT) && !"--:--".equals(inT));
                                hasOut = body.own_attendance.has_out || (!TextUtils.isEmpty(outT) && !"--".equals(outT) && !"--:--".equals(outT));
                                recordDate = !TextUtils.isEmpty(body.own_attendance.date) ? body.own_attendance.date
                                        : !TextUtils.isEmpty(body.own_attendance.attendance_date) ? body.own_attendance.attendance_date
                                        : !TextUtils.isEmpty(body.own_attendance.punch_date) ? body.own_attendance.punch_date
                                        : !TextUtils.isEmpty(body.own_attendance.created_date) ? body.own_attendance.created_date : "";
                            }
                            if (TextUtils.isEmpty(recordDate)) recordDate = body.date;
                            boolean isToday = TextUtils.isEmpty(recordDate)
                                    || com.app.fourscontracting.model.entity.AttendanceRecordModel.isDateToday(recordDate);
                            hasIn = hasIn && isToday;
                            hasOut = hasOut && isToday;
                            if (!hasIn && body.own_move_records != null) {
                                for (ManageAttendanceResponse.OwnMoveRecord mr : body.own_move_records) {
                                    if (mr != null && mr.has_in) {
                                        String moveDate = !TextUtils.isEmpty(mr.date) ? mr.date
                                                : !TextUtils.isEmpty(mr.attendance_date) ? mr.attendance_date
                                                : !TextUtils.isEmpty(mr.punch_date) ? mr.punch_date
                                                : !TextUtils.isEmpty(mr.created_date) ? mr.created_date : recordDate;
                                        if (!TextUtils.isEmpty(moveDate)
                                                && !com.app.fourscontracting.model.entity.AttendanceRecordModel.isDateToday(moveDate)) {
                                            continue;
                                        }
                                        hasIn = true;
                                        break;
                                    }
                                }
                            }
                            session.saveSelfAttendanceStatus(hasIn, hasOut);
                            updateSelfReminderUi(!hasIn);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull retrofit2.Call<ManageAttendanceResponse> call, @NonNull Throwable t) {
                    }
                });
    }

    private boolean isUiAlive() {
        android.app.Activity act = getActivity();
        return isAdded() && getContext() != null && act != null && !act.isFinishing() && !act.isDestroyed();
    }

    private void updateSelfReminderUi(boolean needsSelfCheckIn) {
        if (!isAdded()) return;
        if (cardSelfCheckInReminder != null) {
            cardSelfCheckInReminder.setVisibility(needsSelfCheckIn ? View.VISIBLE : View.GONE);
        }
        android.app.Activity act = getActivity();
        if (act instanceof DashboardActivity && !act.isFinishing() && !act.isDestroyed()) {
            ((DashboardActivity) act).updateSelfBadge(needsSelfCheckIn);
        }
    }

    private void launchLocationVerifyInitialAuto() {
        Context ctx = getContext();
        if (!isAdded() || ctx == null || isVerifyAutoLaunchInFlight || LocationVerifyActivity.isVerificationActive()) {
            return;
        }
        isVerifyAutoLaunchInFlight = true;
        Intent intent = new Intent(ctx, LocationVerifyActivity.class);
        intent.putExtra("IS_INITIAL_VERIFY", true);
        intent.putExtra("IS_CHANGE_SITE", false);
        intent.putExtra("AUTO_START_VERIFY", true);
        intent.putExtra("uid", uid);
        startActivityForResult(intent, REQUEST_CODE_SUPERVISOR_VERIFY);
    }

    private void launchLocationVerifyManualChangeSite() {
        Context ctx = getContext();
        if (!isAdded() || ctx == null || LocationVerifyActivity.isVerificationActive()) {
            return;
        }
        Intent intent = new Intent(ctx, LocationVerifyActivity.class);
        intent.putExtra("IS_INITIAL_VERIFY", false);
        intent.putExtra("IS_CHANGE_SITE", true);
        intent.putExtra("AUTO_START_VERIFY", false);
        intent.putExtra("uid", uid);
        startActivityForResult(intent, REQUEST_CODE_SUPERVISOR_VERIFY);
    }

    private void loadDepartments() {
        if (!isAdded() || getContext() == null || isDepartmentsLoading)
            return;
        isDepartmentsLoading = true;
        if (progress != null)
            progress.setVisibility(View.GONE);
        SkeletonPlaceholderHelper.showSkeleton(skeletonLabourOverlay, recyclerView, emptyContainer);
        if (emptyContainer != null)
            emptyContainer.setOnClickListener(null);
        api.fetchDepartments(requireContext(), new LabourManagementApi.DepartmentsCallback() {
            @Override
            public void onSuccess(List<DepartmentModel> departments) {
                isDepartmentsLoading = false;
                if (!isAdded() || getContext() == null)
                    return;
                List<DepartmentModel> fullList = new ArrayList<>();
                fullList.add(new DepartmentModel("", "-- Select Department --"));
                if (departments != null)
                    fullList.addAll(departments);

                // Prefer the current account's department; never restore a stale department from a previous login.
                SessionPrefs session = new SessionPrefs(requireContext());
                String targetDeptId = !TextUtils.isEmpty(selectedDeptId)
                        ? selectedDeptId
                        : loginDeptId;

                int targetPos = -1;
                if (!TextUtils.isEmpty(targetDeptId)) {
                    for (int i = 0; i < fullList.size(); i++) {
                        if (targetDeptId.equalsIgnoreCase(fullList.get(i).id)) {
                            targetPos = i;
                            break;
                        }
                    }
                }

                if (spinnerDept != null) {
                    ArrayAdapter<DepartmentModel> deptAdapter = new ArrayAdapter<>(
                            requireContext(),
                            android.R.layout.simple_spinner_item,
                            fullList);
                    deptAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                    spinnerDept.setOnItemSelectedListener(null);
                    spinnerDept.setAdapter(deptAdapter);

                    if (targetPos > 0 && targetPos < fullList.size()) {
                        spinnerDept.setSelection(targetPos, false);
                        selectedDeptId = fullList.get(targetPos).id;
                        session.saveLastSelectedDepartmentId(selectedDeptId);
                    } else {
                        // Login department may not be present in the live department list.
                        // Select the first available department instead of stopping with a blank filter.
                        DepartmentModel fallback = null;
                        for (int i = 1; i < fullList.size(); i++) {
                            if (!TextUtils.isEmpty(fullList.get(i).id)) {
                                fallback = fullList.get(i);
                                break;
                            }
                        }
                        if (fallback != null) {
                            spinnerDept.setSelection(fullList.indexOf(fallback), false);
                            selectedDeptId = fallback.id;
                            session.saveLastSelectedDepartmentId(selectedDeptId);
                        } else {
                            selectedDeptId = "";
                        }
                    }

                    spinnerDept.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                        @Override
                        public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                            if (position < 0 || position >= fullList.size()) return;
                            DepartmentModel sel = fullList.get(position);
                            String newDeptId = sel.id != null ? sel.id : "";
                            if (newDeptId.equals(selectedDeptId) && (!rawServerEmployees.isEmpty() || employeeLoadSeq > 0)) {
                                return;
                            }
                            selectedDeptId = newDeptId;
                            Context ctx = getContext();
                            if (isAdded() && ctx != null && !TextUtils.isEmpty(selectedDeptId)) {
                                new SessionPrefs(ctx).saveLastSelectedDepartmentId(selectedDeptId);
                            }
                            loadEmployees();
                        }

                        @Override
                        public void onNothingSelected(AdapterView<?> parent) {
                        }
                    });
                }

                departmentsLoaded = fullList.size() > 1;
                lastLoadedDateKey = SiteAccessGuard.getTodayDateKey();
                loadEmployees();
            }

            @Override
            public void onError(String message) {
                isDepartmentsLoading = false;
                departmentsLoaded = false;
                Context ctx = getContext();
                if (!isAdded() || ctx == null)
                    return;
                if (progress != null)
                    progress.setVisibility(View.GONE);
                SkeletonPlaceholderHelper.hideSkeleton(skeletonLabourOverlay);
                if (message != null && !message.contains("Missing Dept")) {
                    Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
                }
                if (emptyContainer != null) {
                    emptyContainer.setVisibility(View.VISIBLE);
                    emptyContainer.setOnClickListener(v -> loadDepartments());
                }
                if (tvEmpty != null) {
                    tvEmpty.setText((message != null && !message.isEmpty())
                            ? message
                            : "Unable to load departments. Tap to retry.");
                }
            }
        });
    }

    private boolean isSupervisorSelfEmployee(LabourEmployeeModel m) {
        if (m == null)
            return false;
        Context context = getContext();
        if (context == null)
            return false;

        SessionManager sm = new SessionManager(context);
        String sEmpId = sm.getEmpId() > 0 ? String.valueOf(sm.getEmpId()) : "";
        String sUid = sm.getUid() > 0 ? String.valueOf(sm.getUid()) : (uid != null ? uid.trim() : "");
        String sName = sm.getUsername();
        String sEmpName = sm.getEmpName() != null ? sm.getEmpName().trim() : "";
        if (TextUtils.isEmpty(sName) || "Supervisor".equalsIgnoreCase(sName)) {
            if (userLocalStore != null) {
                User user = userLocalStore.getLoggedInUser();
                String val = user != null ? user.username : "";
                String[] val_list = UserLocalStore.parseUserInfo(val);
                if (val_list.length > 2 && !val_list[2].isEmpty()) {
                    sName = val_list[2];
                }
            }
        }

        return SiteAccessGuard.isSupervisorSelfWorker(
                m.getId(), m.getName(), sEmpId, sUid, sName, sEmpName);
    }

    private boolean isLockedOtherSite(LabourEmployeeModel item) {
        if (item == null)
            return false;
        SiteAccessGuard.VerifiedSiteScope scope = SiteAccessGuard.fromContext(getContext());
        if (SiteAccessGuard.isCheckedInAtOtherSite(scope, item)) {
            return true;
        }
        return SiteAccessGuard.isWorkerCheckedInAtOtherSiteToday(scope, item.getId(), uid);
    }

    private void syncTodayOtherSiteCheckIns() {
        Context context = getContext();
        if (context == null || !isAdded() || TextUtils.isEmpty(uid)) {
            return;
        }
        java.util.Calendar cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Dubai"));
        String d = String.format(java.util.Locale.US, "%02d", cal.get(java.util.Calendar.DAY_OF_MONTH));
        String m = String.format(java.util.Locale.US, "%02d", cal.get(java.util.Calendar.MONTH) + 1);
        String y = String.valueOf(cal.get(java.util.Calendar.YEAR));
        final String todayKey = y + "-" + m + "-" + d;

        new ManageAttendanceApi().fetchFeed(context, uid, "all", d, m, y,
                new ManageAttendanceApi.FeedCallback() {
                    @Override
                    public void onSuccess(String userName,
                                          List<com.app.fourscontracting.model.entity.AllocatedProjectModel> projects,
                                          List<com.app.fourscontracting.model.entity.AttendanceRecordModel> attendanceRecords,
                                          List<com.app.fourscontracting.model.entity.MoveRecordModel> moveRecords) {
                        if (!isAdded() || getContext() == null) return;
                        if (attendanceRecords != null) {
                            SiteAccessGuard.updateTodayAttendanceRecords(todayKey, attendanceRecords);
                            if (!rawServerEmployees.isEmpty()) {
                                applyEmployeeFiltersAndUpdateUi();
                            }
                        }
                    }

                    @Override
                    public void onError(String message) {
                        // Best-effort cross-site check; primary backend flags still apply
                    }
                });
    }

    private void applyEmployeeFiltersAndUpdateUi() {
        if (!isAdded() || getContext() == null) return;
        fullEmployeeList.clear();
        int visibleTotal = 0;
        int visibleIn = 0;
        int visibleOut = 0;

        for (LabourEmployeeModel m : rawServerEmployees) {
            if (m == null || isSupervisorSelfEmployee(m)) continue;

            visibleTotal++;

            if (m.isClockedOut()) {
                visibleOut++;
            } else if (m.isClockedIn()) {
                visibleIn++;
            }

            fullEmployeeList.add(m);
        }

        if (tvTotalCount != null) tvTotalCount.setText(String.valueOf(visibleTotal));
        if (tvInCount != null) tvInCount.setText(String.valueOf(visibleIn));
        if (tvOutCount != null) tvOutCount.setText(String.valueOf(visibleOut));

        android.app.Activity act = getActivity();
        if (act instanceof DashboardActivity && !act.isFinishing() && !act.isDestroyed()) {
            ((DashboardActivity) act).updateManageBadge(visibleIn);
        }

        displayLabourSearchResults(visibleIn, visibleOut);
    }

    private void updateSearchClearButton() {
        if (btnClearWorkerSearch != null) {
            btnClearWorkerSearch.setVisibility(TextUtils.isEmpty(currentSearchQuery) ? View.GONE : View.VISIBLE);
        }
    }

    private void displayLabourSearchResults() {
        displayLabourSearchResults(
                parseSafeInt(tvInCount != null ? tvInCount.getText().toString() : "0"),
                parseSafeInt(tvOutCount != null ? tvOutCount.getText().toString() : "0"));
    }

    private void displayLabourSearchResults(int visibleIn, int visibleOut) {
        if (skeletonLabourOverlay != null
                && skeletonLabourOverlay.getVisibility() == View.VISIBLE) {
            return;
        }
        List<LabourEmployeeModel> filteredEmployees =
                EmployeeSearchHelper.filterLabourEmployees(fullEmployeeList, currentSearchQuery);
        if (adapter != null) {
            adapter.setItems(filteredEmployees);
        }

        boolean hasResults = !filteredEmployees.isEmpty();
        if (recyclerView != null) {
            recyclerView.setVisibility(hasResults ? View.VISIBLE : View.GONE);
        }
        SkeletonPlaceholderHelper.hideSkeleton(skeletonLabourOverlay, hasResults ? recyclerView : null);

        if (emptyContainer == null) return;
        if (hasResults) {
            emptyContainer.setVisibility(View.GONE);
            emptyContainer.setOnClickListener(null);
            return;
        }

        emptyContainer.setVisibility(View.VISIBLE);
        if (!TextUtils.isEmpty(currentSearchQuery)) {
            emptyContainer.setOnClickListener(null);
            if (tvEmpty != null) tvEmpty.setText("No workers match your search");
        } else {
            emptyContainer.setOnClickListener(rawServerEmployees.isEmpty() ? v -> loadEmployees() : null);
            if (tvEmpty != null) {
                if (visibleIn > 0 || visibleOut > 0) {
                    tvEmpty.setText("All workers are already marked at this site");
                } else if (!rawServerEmployees.isEmpty()) {
                    tvEmpty.setText("No available workers for this site");
                } else {
                    tvEmpty.setText("No workers found for this department. Tap to retry.");
                }
            }
        }
    }

    private void loadEmployees() {
        if (!isAdded() || getContext() == null)
            return;
        if (progress != null)
            progress.setVisibility(View.GONE);
        SkeletonPlaceholderHelper.showSkeleton(skeletonLabourOverlay, recyclerView, emptyContainer);
        if (emptyContainer != null) {
            emptyContainer.setOnClickListener(null);
        }

        final int requestSeq = ++employeeLoadSeq;
        final String requestedDeptId = selectedDeptId != null ? selectedDeptId : "";

        if (TextUtils.isEmpty(requestedDeptId)) {
            if (progress != null)
                progress.setVisibility(View.GONE);
            SkeletonPlaceholderHelper.hideSkeleton(skeletonLabourOverlay);
            if (recyclerView != null)
                recyclerView.setVisibility(View.GONE);
            if (tvTotalCount != null) tvTotalCount.setText("0");
            if (tvInCount != null) tvInCount.setText("0");
            if (tvOutCount != null) tvOutCount.setText("0");
            rawServerEmployees.clear();
            fullEmployeeList.clear();
            if (adapter != null) adapter.setItems(new ArrayList<>());
            if (emptyContainer != null)
                emptyContainer.setVisibility(View.VISIBLE);
            if (tvEmpty != null)
                tvEmpty.setText("Select a department to view workers");
            return;
        }

        Context reqCtx = getContext();
        if (reqCtx == null) return;
        SessionPrefs session = new SessionPrefs(reqCtx);
        String locationId = resolveApiLocationId(reqCtx, session);
        if (TextUtils.isEmpty(locationId)) {
            if (progress != null)
                progress.setVisibility(View.GONE);
            SkeletonPlaceholderHelper.hideSkeleton(skeletonLabourOverlay);
            if (recyclerView != null)
                recyclerView.setVisibility(View.GONE);
            rawServerEmployees.clear();
            fullEmployeeList.clear();
            if (adapter != null) adapter.setItems(new ArrayList<>());
            if (emptyContainer != null) {
                emptyContainer.setVisibility(View.VISIBLE);
                emptyContainer.setOnClickListener(v -> launchLocationVerifyManualChangeSite());
            }
            if (tvEmpty != null) {
                tvEmpty.setText("Verified site ID missing. Tap here to verify site location.");
            }
            return;
        }

        android.util.Log.d("LABOUR_API", "Fetching employees: uid=" + labourApiUid + ", locId=" + locationId + ", deptId=" + requestedDeptId);
        api.fetchEmployees(requireContext(), labourApiUid, locationId, requestedDeptId,
                new LabourManagementApi.EmployeesCallback() {
                    @Override
                    public void onSuccess(List<LabourEmployeeModel> employees, int totalCount, int inCount,
                            int outCount) {
                        if (!isAdded() || getContext() == null)
                            return;
                        if (requestSeq != employeeLoadSeq || !requestedDeptId.equals(selectedDeptId)) {
                            return;
                        }
                        if (progress != null)
                            progress.setVisibility(View.GONE);
                        SkeletonPlaceholderHelper.hideSkeleton(skeletonLabourOverlay);

                        rawServerEmployees.clear();
                        if (employees != null) {
                            rawServerEmployees.addAll(employees);
                        }
                        android.util.Log.d("LABOUR_API", "Loaded " + rawServerEmployees.size() + " raw workers for dept=" + requestedDeptId + ", loc=" + locationId);
                        applyEmployeeFiltersAndUpdateUi();
                        if (rawServerEmployees.isEmpty() && tvEmpty != null) {
                            // Server answered OK but sent zero workers: show the exact IDs so it is traceable.
                            tvEmpty.setText("Server returned 0 workers (uid=" + labourApiUid + ", site=" + locationId
                                    + ", dept=" + requestedDeptId + "). Tap to retry.");
                            if (emptyContainer != null) emptyContainer.setOnClickListener(v -> loadEmployees());
                        }
                    }

                    @Override
                    public void onError(String message) {
                        if (!isAdded() || getContext() == null)
                            return;
                        if (requestSeq != employeeLoadSeq || !requestedDeptId.equals(selectedDeptId)) {
                            return;
                        }
                        if (progress != null)
                            progress.setVisibility(View.GONE);
                        SkeletonPlaceholderHelper.hideSkeleton(skeletonLabourOverlay);

                        rawServerEmployees.clear();
                        fullEmployeeList.clear();
                        if (adapter != null) adapter.setItems(new ArrayList<>());

                        String userFriendlyMsg = message;
                        boolean isMissingDept = TextUtils.isEmpty(requestedDeptId)
                                || (message != null && (message.contains("Missing Dept") || message.contains("Missing Dept ID"))
                                        && !message.contains("Location ID"));
                        if (isMissingDept) {
                            userFriendlyMsg = "Select a department to view workers";
                        } else {
                            if (userFriendlyMsg == null || userFriendlyMsg.trim().isEmpty()) {
                                userFriendlyMsg = "Unable to load workers. Tap to retry.";
                            }
                            Context ctx = getContext();
                            if (ctx != null) {
                                Toast.makeText(ctx, userFriendlyMsg, Toast.LENGTH_SHORT).show();
                            }
                        }

                        if (emptyContainer != null) {
                            emptyContainer.setVisibility(View.VISIBLE);
                            emptyContainer.setOnClickListener(isMissingDept ? null : v -> loadEmployees());
                        }
                        if (tvEmpty != null)
                            tvEmpty.setText(userFriendlyMsg);
                    }
                });
    }

    private String resolveApiLocationId(Context context, SessionPrefs session) {
        if (context == null || session == null) return "";
        String fallbackSiteName = !TextUtils.isEmpty(session.getProjectName())
                ? session.getProjectName()
                : (!TextUtils.isEmpty(session.getProjectId()) ? session.getProjectId() : projId);
        String resolved = SiteAccessGuard.resolveNumericLocationId(
                session.getLocationId(),
                fallbackSiteName,
                session.getCachedSiteLocations(),
                session.getCachedProjectList(true));
        if (!TextUtils.isEmpty(resolved)) {
            if (!resolved.equals(session.getLocationId())) {
                session.saveLocationId(resolved);
            }
            return resolved;
        }
        int smLocId = new SessionManager(context).getLocationId();
        String fallbackId = smLocId > 0 ? String.valueOf(smLocId) : "";
        if (!TextUtils.isEmpty(fallbackId) && !fallbackId.equals(session.getLocationId())) {
            session.saveLocationId(fallbackId);
        }
        return fallbackId;
    }

    @Override
    public void onTimeInClicked(LabourEmployeeModel item) {
        markAttendanceNative(item, "IN");
    }

    @Override
    public void onTimeOutClicked(LabourEmployeeModel item) {
        markAttendanceNative(item, "OUT");
    }

    private void markAttendanceNative(LabourEmployeeModel item, String actionType) {
        Context ctx = getContext();
        if (item == null || !isAdded() || ctx == null) {
            return;
        }
        SessionPrefs session = new SessionPrefs(ctx);
        if (!session.isLocationSessionValid()) {
            Toast.makeText(ctx, AppMessages.SUPERVISOR_LOCATION_REQUIRED, Toast.LENGTH_LONG).show();
            launchLocationVerifyInitialAuto();
            return;
        }

        if ("IN".equalsIgnoreCase(actionType) && isLockedOtherSite(item)) {
            if (isUiAlive()) {
                SiteAccessGuard.VerifiedSiteScope scope = SiteAccessGuard.fromContext(ctx);
                String otherSite = SiteAccessGuard.findOtherSiteCheckInName(scope, item, item.getId(), uid);
                String siteLabel = !TextUtils.isEmpty(otherSite) ? otherSite : "another site";
                new androidx.appcompat.app.AlertDialog.Builder(ctx)
                        .setTitle("Time In Restricted")
                        .setMessage(item.getName() + " is already checked in at " + siteLabel + " today and cannot be marked Time In here.")
                        .setPositiveButton("OK", null)
                        .show();
            }
            syncTodayOtherSiteCheckIns();
            loadEmployees();
            return;
        }

        String freshToken = session.issueFreshVerificationToken();
        String targetLocId = session.getLocationId();
        String pName = getResolvedSiteName();
        String boqName = session.getBoqName();
        if (!TextUtils.isEmpty(boqName)) {
            pName = boqName;
        } else if (pName != null && pName.contains(" - ")) {
            pName = pName.split(" - ")[0].trim();
        }
        if ("Verified Site".equalsIgnoreCase(pName)
                || com.app.fourscontracting.model.domain.AttendancePayload.isNumeric(pName)) pName = "";
        if ("0".equals(targetLocId)) targetLocId = "";

        int effUid = 0;
        try {
            effUid = Integer.parseInt(uid);
        } catch (Exception ignored) {
        }
        if (effUid <= 0)
            effUid = new com.app.fourscontracting.model.session.SessionManager(ctx).getUid();

        int effDept = 0;
        try { effDept = Integer.parseInt(selectedDeptId); } catch (Exception ignored) {}
        if (effDept <= 0) effDept = new com.app.fourscontracting.model.session.SessionManager(ctx).getDeptId();

        Intent intent = new Intent(ctx, LocationActivity.class);
        intent.putExtra("empid", item.getId());
        intent.putExtra("emp_name", item.getName());
        intent.putExtra("photo_url", item.getPhotoUrl());
        intent.putExtra("type", actionType);
        intent.putExtra("uid", String.valueOf(effUid));
        intent.putExtra("project_id", pName);
        intent.putExtra("project_code", pName);
        intent.putExtra("departmentid", pName);
        intent.putExtra("projname", pName);
        intent.putExtra("project_name", pName);
        intent.putExtra("locationid", targetLocId);
        intent.putExtra("location_id", targetLocId);
        intent.putExtra("loc_id", targetLocId);
        intent.putExtra("MATCHED_LOC_ID", targetLocId);
        intent.putExtra("dept_id", String.valueOf(effDept));
        intent.putExtra("department_id", String.valueOf(effDept));
        intent.putExtra("VERIFIED", "true");
        intent.putExtra("VERIFICATION_TOKEN", freshToken);
        startActivityForResult(intent, REQUEST_CODE_ATTENDANCE_PUNCH);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_SUPERVISOR_VERIFY || requestCode == REQUEST_CODE_ATTENDANCE_PUNCH) {
            isVerifyAutoLaunchInFlight = false;
            Context ctx = getContext();
            if (!isAdded() || ctx == null) {
                return;
            }
            SessionPrefs session = new SessionPrefs(ctx);
            if (resultCode == android.app.Activity.RESULT_OK) {
                SiteAccessGuard.clearTodayAttendanceRecords();
                if (requestCode == REQUEST_CODE_SUPERVISOR_VERIFY) {
                    departmentsLoaded = false;
                }
            }
            if (data != null && resultCode == android.app.Activity.RESULT_OK) {
                String locId = data.getStringExtra("location_id");
                if (TextUtils.isEmpty(locId))
                    locId = data.getStringExtra("project_id");
                String projName = data.getStringExtra("project_name");
                if (TextUtils.isEmpty(projName))
                    projName = data.getStringExtra("location_name");
                if (TextUtils.isEmpty(projName))
                    projName = data.getStringExtra("projname");
                String token = data.getStringExtra("VERIFICATION_TOKEN");
                if (!TextUtils.isEmpty(locId)) {
                    session.saveVerifiedLocation(locId, projName, token);
                    resolveApiLocationId(ctx, session);
                }
            }
            if (session.isLocationSessionValid()) {
                String pName = session.getProjectName();
                if (tvLocation != null && pName != null && !pName.isEmpty())
                    tvLocation.setText(pName);
                // onResume() -> checkLocationSessionAndInit() triggers loadDepartments() immediately after this callback
            } else {
                Toast.makeText(ctx, AppMessages.SUPERVISOR_LOCATION_REQUIRED, Toast.LENGTH_LONG).show();
            }
        }
    }
}