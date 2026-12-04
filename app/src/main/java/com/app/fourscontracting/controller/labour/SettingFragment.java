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
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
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
import com.app.fourscontracting.view.helper.EmployeeAutoSearchBinder;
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
    private Spinner spinnerDept;
    private AutoCompleteTextView etSearch;
    private EmployeeAutoSearchBinder searchBinder;
    private RecyclerView recyclerView;
    private View cardSelfCheckInReminder;
    private View btnSelfCheckInNow;

    private String uid = "";
    private String projId = "";
    private String selectedDeptId = "";
    private boolean isVerifyAutoLaunchInFlight = false;
    private boolean isDepartmentsLoading = false;
    private int employeeLoadSeq = 0;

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
        User user = userLocalStore.getLoggedInUser();
        String val = user != null ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        uid = val_list.length > 0 ? val_list[0] : "";
        if (!isNumeric(uid)) {
            int smUid = new SessionManager(requireContext()).getUid();
            if (smUid > 0) {
                uid = String.valueOf(smUid);
            } else {
                String storedUid = userLocalStore.getUid();
                if (!TextUtils.isEmpty(storedUid)) {
                    uid = storedUid;
                }
            }
        }
        projId = userLocalStore.getLoggedInUserProjectID();

        tvLocation = view.findViewById(R.id.tv_labour_location);
        tvTotalCount = view.findViewById(R.id.tv_total_count);
        tvInCount = view.findViewById(R.id.tv_in_count);
        tvOutCount = view.findViewById(R.id.tv_out_count);
        tvEmpty = view.findViewById(R.id.tv_empty_labour);
        emptyContainer = view.findViewById(R.id.empty_labour_container);
        progress = view.findViewById(R.id.progress_labour);
        spinnerDept = view.findViewById(R.id.spinner_department);
        etSearch = view.findViewById(R.id.et_search_worker);
        recyclerView = view.findViewById(R.id.rv_labour_employees);

        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new LabourEmployeeAdapter(this);
        recyclerView.setAdapter(adapter);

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

        // Live Auto-Search Dropdown Filter
        if (etSearch != null) {
            View btnClearSearch = view.findViewById(R.id.btn_clear_worker_search);
            View btnDropdownSearch = view.findViewById(R.id.btn_dropdown_worker_search);
            searchBinder = new EmployeeAutoSearchBinder(
                    etSearch,
                    btnClearSearch,
                    btnDropdownSearch,
                    this::filterEmployees);
        }
    }

    public void refreshList() {
        loadEmployees();
    }

    @Override
    public void onResume() {
        super.onResume();
        checkLocationSessionAndInit();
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

    private static int parseSafeInt(String value) {
        if (value == null) return 0;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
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
        if (!isAdded())
            return;
        SessionPrefs session = new SessionPrefs(requireContext());
        if (tvLocation != null) {
            tvLocation.setText(getResolvedSiteName());
        }

        if (!session.isLocationSessionValid()) {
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
            loadDepartments();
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

        java.util.Calendar cal = java.util.Calendar.getInstance();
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
                            if (body.own_attendance != null) {
                                String inT = !TextUtils.isEmpty(body.own_attendance.timein) ? body.own_attendance.timein : body.own_attendance.in_time;
                                String outT = !TextUtils.isEmpty(body.own_attendance.timeout) ? body.own_attendance.timeout : body.own_attendance.out_time;
                                hasIn = body.own_attendance.has_in || (!TextUtils.isEmpty(inT) && !"--".equals(inT) && !"--:--".equals(inT));
                                hasOut = body.own_attendance.has_out || (!TextUtils.isEmpty(outT) && !"--".equals(outT) && !"--:--".equals(outT));
                            }
                            if (!hasIn && body.own_move_records != null) {
                                for (ManageAttendanceResponse.OwnMoveRecord mr : body.own_move_records) {
                                    if (mr != null && mr.has_in) {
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

    private void updateSelfReminderUi(boolean needsSelfCheckIn) {
        if (cardSelfCheckInReminder != null) {
            cardSelfCheckInReminder.setVisibility(needsSelfCheckIn ? View.VISIBLE : View.GONE);
        }
        if (getActivity() instanceof DashboardActivity) {
            ((DashboardActivity) getActivity()).updateSelfBadge(needsSelfCheckIn);
        }
    }

    private void launchLocationVerifyInitialAuto() {
        if (isVerifyAutoLaunchInFlight || LocationVerifyActivity.isVerificationActive()) {
            return;
        }
        isVerifyAutoLaunchInFlight = true;
        Intent intent = new Intent(requireContext(), LocationVerifyActivity.class);
        intent.putExtra("IS_INITIAL_VERIFY", true);
        intent.putExtra("IS_CHANGE_SITE", false);
        intent.putExtra("AUTO_START_VERIFY", true);
        intent.putExtra("uid", uid);
        startActivityForResult(intent, REQUEST_CODE_SUPERVISOR_VERIFY);
    }

    private void launchLocationVerifyManualChangeSite() {
        if (LocationVerifyActivity.isVerificationActive()) {
            return;
        }
        Intent intent = new Intent(requireContext(), LocationVerifyActivity.class);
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
            progress.setVisibility(View.VISIBLE);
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

                ArrayAdapter<DepartmentModel> deptAdapter = new ArrayAdapter<>(
                        requireContext(),
                        android.R.layout.simple_spinner_item,
                        fullList);
                deptAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                spinnerDept.setAdapter(deptAdapter);

                spinnerDept.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                        DepartmentModel sel = fullList.get(position);
                        selectedDeptId = sel.id;
                        if (isAdded()) {
                            new SessionPrefs(requireContext()).saveLastSelectedDepartmentId(selectedDeptId);
                        }
                        loadEmployees();
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                });

                // Resolve target department selection:
                // 1. If memory/session has a previously selected department, restore it.
                // 2. Otherwise default to department 5 (4s Contracting Employees) on initial
                // app launch.
                SessionPrefs session = new SessionPrefs(requireContext());
                String targetDeptId = !TextUtils.isEmpty(selectedDeptId)
                        ? selectedDeptId
                        : session.getLastSelectedDepartmentId();

                int targetPos = -1;
                if (!TextUtils.isEmpty(targetDeptId)) {
                    for (int i = 0; i < fullList.size(); i++) {
                        if (targetDeptId.equalsIgnoreCase(fullList.get(i).id)) {
                            targetPos = i;
                            break;
                        }
                    }
                }

                if (targetPos < 0 && fullList.size() > 1) {
                    for (int i = 0; i < fullList.size(); i++) {
                        if ("5".equals(fullList.get(i).id)) {
                            targetPos = i;
                            break;
                        }
                    }
                    if (targetPos < 0 && fullList.size() > 1) {
                        targetPos = 1;
                    }
                }

                if (targetPos > 0 && targetPos < fullList.size()) {
                    spinnerDept.setSelection(targetPos);
                }
            }

            @Override
            public void onError(String message) {
                isDepartmentsLoading = false;
                if (!isAdded() || getContext() == null)
                    return;
                if (progress != null)
                    progress.setVisibility(View.GONE);
                if (message != null && !message.contains("Missing Dept")) {
                    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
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

        String eId = m.getId() != null ? m.getId().trim() : "";
        String fName = m.getName() != null ? m.getName().trim().toLowerCase(java.util.Locale.US) : "";
        String sNameLower = sName != null ? sName.trim().toLowerCase(java.util.Locale.US) : "";
        String sEmpNameLower = sEmpName.toLowerCase(java.util.Locale.US);

        String fNameClean = fName.replace(" ", "");
        String sNameClean = sNameLower.replace(" ", "");
        String sEmpNameClean = sEmpNameLower.replace(" ", "");

        // If the record has a distinct name that belongs to another worker (e.g. "Worker #38"),
        // it is definitely an employee, NOT the supervisor!
        if (!fName.isEmpty() && !fName.equals("worker") && !fName.equals("user") && !fName.equals("supervisor") && !fName.startsWith("worker #")) {
            boolean nameMatchesSupervisor = (!sNameClean.isEmpty() && (fNameClean.contains(sNameClean) || sNameClean.contains(fNameClean)))
                    || (!sEmpNameClean.isEmpty() && (fNameClean.contains(sEmpNameClean) || sEmpNameClean.contains(fNameClean)))
                    || fName.contains("gurdeep") || fName.contains("piara");
            if (!nameMatchesSupervisor) {
                return false;
            }
        }

        // 1. Direct eId match against supervisor empId (e.g. 31)
        if (!eId.isEmpty() && !"--".equals(eId) && !"null".equalsIgnoreCase(eId)) {
            if (!sEmpId.isEmpty() && !"0".equals(sEmpId) && eId.equalsIgnoreCase(sEmpId)) return true;
            try {
                if (!sEmpId.isEmpty() && !"0".equals(sEmpId) && Integer.parseInt(eId) == Integer.parseInt(sEmpId)) return true;
            } catch (Exception ignored) {}
        }

        // 2. Direct eId match against supervisor uid (e.g. 141)
        if (!eId.isEmpty() && !"--".equals(eId) && !"null".equalsIgnoreCase(eId)) {
            if (!sUid.isEmpty() && !"0".equals(sUid) && eId.equalsIgnoreCase(sUid)) return true;
            try {
                if (!sUid.isEmpty() && !"0".equals(sUid) && Integer.parseInt(eId) == Integer.parseInt(sUid)) return true;
            } catch (Exception ignored) {}
        }

        // 3. Supervisor name match
        if (!fName.isEmpty()) {
            if (!sNameClean.isEmpty() && (fNameClean.contains(sNameClean) || sNameClean.contains(fNameClean))) return true;
            if (!sEmpNameClean.isEmpty() && (fNameClean.contains(sEmpNameClean) || sEmpNameClean.contains(fNameClean))) return true;
            if (fName.contains("gurdeep") || fName.contains("piara")) return true;
        }

        return false;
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
            if (m == null) continue;

            // Exclude supervisor's self attendance from Labour screen (managed in Self Attendance)
            if (isSupervisorSelfEmployee(m)) {
                continue;
            }

            // Completely hide employees checked-in at another location
            if (isLockedOtherSite(m)) {
                continue;
            }

            visibleTotal++;

            // Don't display completed/shift-finished employees on Labour page (managed in Manage Attendance)
            if (m.isClockedOut()) {
                visibleOut++; // Track OUT count for top metric strip
                continue; // Do NOT add completed employees to the active worker list
            }

            // Don't display already checked-in employees on Labour page (check-out is managed in Manage Attendance)
            if (m.isClockedIn()) {
                visibleIn++; // Track IN count for top metric strip
                continue; // Do NOT add checked-in employees to the Labour check-in queue
            }

            fullEmployeeList.add(m);
        }

        if (tvTotalCount != null) tvTotalCount.setText(String.valueOf(visibleTotal));
        if (tvInCount != null) tvInCount.setText(String.valueOf(visibleIn));
        if (tvOutCount != null) tvOutCount.setText(String.valueOf(visibleOut));

        if (getActivity() instanceof DashboardActivity) {
            ((DashboardActivity) getActivity()).updateManageBadge(visibleIn);
        }

        if (searchBinder != null) {
            searchBinder.updateOptions(EmployeeSearchHelper.buildFromLabourEmployees(fullEmployeeList));
        }

        String currentQuery = searchBinder != null ? searchBinder.getCurrentQuery() : "";
        filterEmployees(currentQuery);
    }

    private void loadEmployees() {
        if (!isAdded() || getContext() == null)
            return;
        if (progress != null)
            progress.setVisibility(View.VISIBLE);
        if (emptyContainer != null) {
            emptyContainer.setVisibility(View.GONE);
            emptyContainer.setOnClickListener(null);
        }

        final int requestSeq = ++employeeLoadSeq;
        final String requestedDeptId = selectedDeptId != null ? selectedDeptId : "";

        if (TextUtils.isEmpty(requestedDeptId)) {
            if (progress != null)
                progress.setVisibility(View.GONE);
            tvTotalCount.setText("0");
            tvInCount.setText("0");
            tvOutCount.setText("0");
            rawServerEmployees.clear();
            fullEmployeeList.clear();
            if (searchBinder != null) {
                searchBinder.updateOptions(new ArrayList<>());
            }
            adapter.setItems(new ArrayList<>());
            if (emptyContainer != null)
                emptyContainer.setVisibility(View.VISIBLE);
            if (tvEmpty != null)
                tvEmpty.setText("Select a department to view workers");
            return;
        }

        SessionPrefs session = new SessionPrefs(requireContext());
        String locationId = session.getLocationId();

        syncTodayOtherSiteCheckIns();

        api.fetchEmployees(requireContext(), uid, locationId, requestedDeptId,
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

                        rawServerEmployees.clear();
                        if (employees != null) {
                            rawServerEmployees.addAll(employees);
                        }
                        applyEmployeeFiltersAndUpdateUi();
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

                        rawServerEmployees.clear();
                        fullEmployeeList.clear();
                        if (searchBinder != null) {
                            searchBinder.updateOptions(new ArrayList<>());
                        }
                        adapter.setItems(new ArrayList<>());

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
                            Toast.makeText(requireContext(), userFriendlyMsg, Toast.LENGTH_SHORT).show();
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

    private void filterEmployees(String query) {
        if (fullEmployeeList.isEmpty()) {
            adapter.setItems(new ArrayList<>());
            if (emptyContainer != null) {
                emptyContainer.setOnClickListener(null);
                emptyContainer.setVisibility(View.VISIBLE);
            }
            if (tvEmpty != null) {
                int activeOrDone = parseSafeInt(tvInCount != null ? tvInCount.getText().toString() : "0")
                        + parseSafeInt(tvOutCount != null ? tvOutCount.getText().toString() : "0");
                tvEmpty.setText(activeOrDone > 0
                        ? "All workers for this department are already marked in Manage Attendance"
                        : "No workers found for this location");
            }
            return;
        }

        if (TextUtils.isEmpty(query)) {
            adapter.setItems(fullEmployeeList);
            if (emptyContainer != null) {
                emptyContainer.setOnClickListener(null);
                emptyContainer.setVisibility(View.GONE);
            }
            return;
        }

        List<LabourEmployeeModel> filtered = EmployeeSearchHelper.filterLabourEmployees(fullEmployeeList, query);

        adapter.setItems(filtered);
        if (filtered.isEmpty()) {
            if (emptyContainer != null) {
                emptyContainer.setOnClickListener(null);
                emptyContainer.setVisibility(View.VISIBLE);
            }
            if (tvEmpty != null)
                tvEmpty.setText("No matching workers found");
        } else {
            if (emptyContainer != null) {
                emptyContainer.setOnClickListener(null);
                emptyContainer.setVisibility(View.GONE);
            }
        }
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
        SessionPrefs session = new SessionPrefs(requireContext());
        if (!session.isLocationSessionValid()) {
            Toast.makeText(requireContext(), AppMessages.SUPERVISOR_LOCATION_REQUIRED, Toast.LENGTH_LONG).show();
            launchLocationVerifyInitialAuto();
            return;
        }

        if ("IN".equalsIgnoreCase(actionType) && item != null && isLockedOtherSite(item)) {
            new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                    .setTitle("Time In Restricted")
                    .setMessage(item.getName() + " is already checked in at another site today and cannot be marked Time In here.")
                    .setPositiveButton("OK", null)
                    .show();
            loadEmployees();
            return;
        }

        String freshToken = session.issueFreshVerificationToken();
        String targetLocId = session.getLocationId();
        String pName = com.app.fourscontracting.model.domain.AttendancePayload.resolveProjectCode(
                session.getBoqName(), getResolvedSiteName());
        if (targetLocId == null || "0".equals(targetLocId.trim())) {
            targetLocId = "";
        }

        int effUid = 0;
        try {
            effUid = Integer.parseInt(uid);
        } catch (Exception ignored) {
        }
        if (effUid <= 0)
            effUid = new com.app.fourscontracting.model.session.SessionManager(requireContext()).getUid();

        int effDept = 0;
        try { effDept = Integer.parseInt(selectedDeptId); } catch (Exception ignored) {}
        if (effDept <= 0) effDept = new com.app.fourscontracting.model.session.SessionManager(requireContext()).getDeptId();

        Intent intent = new Intent(requireContext(), LocationActivity.class);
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
            if (!isAdded() || getContext() == null) {
                return;
            }
            SessionPrefs session = new SessionPrefs(requireContext());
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
                }
            }
            if (session.isLocationSessionValid()) {
                String pName = session.getProjectName();
                if (tvLocation != null && pName != null && !pName.isEmpty())
                    tvLocation.setText(pName);
                // onResume() -> checkLocationSessionAndInit() triggers loadDepartments() immediately after this callback
            } else {
                Toast.makeText(requireContext(), AppMessages.SUPERVISOR_LOCATION_REQUIRED, Toast.LENGTH_LONG).show();
            }
        }
    }
}