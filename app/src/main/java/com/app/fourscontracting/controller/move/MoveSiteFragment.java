package com.app.fourscontracting.controller.move;


import com.app.fourscontracting.view.adapter.MoveEmployeeAdapter;
import com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.app.fourscontracting.controller.util.AppMessages;
import com.app.fourscontracting.controller.location.LocationActivity;
import com.app.fourscontracting.controller.location.LocationVerifyActivity;
import com.app.fourscontracting.model.entity.Project;
import com.app.fourscontracting.model.domain.SiteAccessGuard;
import com.app.fourscontracting.R;
import com.app.fourscontracting.model.session.SessionPrefs;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.session.UserLocalStore;
import com.app.fourscontracting.model.entity.UserLocation;
import com.app.fourscontracting.model.entity.UserProject;
import com.app.fourscontracting.model.entity.DepartmentModel;
import com.app.fourscontracting.model.entity.MoveEmployeeModel;
import com.app.fourscontracting.model.api.MoveSiteApi;

import java.util.ArrayList;
import java.util.List;

/**
 * 100% Native Move Site Fragment UI and Controller.
 * Displays site location status, ready/moving summary statistics,
 * department filter dropdown, and employee move cards.
 */
public class MoveSiteFragment extends Fragment implements MoveEmployeeAdapter.Listener {

    private static final int REQUEST_CODE_SUPERVISOR_VERIFY = 1001;
    private static final int REQUEST_CODE_MOVE_PUNCH = 1002;

    private UserLocalStore userLocalStore;
    private final MoveSiteApi api = new MoveSiteApi();
    private MoveEmployeeAdapter adapter;

    private TextView tvLocation;
    private TextView tvReadyCount;
    private TextView tvMovingCount;
    private TextView tvProjectName;
    private TextView tvEmpty;
    private View emptyContainer;
    private ProgressBar progress;
    private View skeletonMoveSiteOverlay;
    private Spinner spinnerDept;
    private RecyclerView recyclerView;

    private String uid = "";
    private String projId = "";
    private String selectedDeptId = "";
    private boolean isVerifyAutoLaunchInFlight = false;

    private final List<MoveEmployeeModel> moveEmployeeList = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_move_site, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        userLocalStore = new UserLocalStore(requireContext());
        User user = userLocalStore.getLoggedInUser();
        String val = user != null ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        uid = val_list.length > 0 ? val_list[0] : "";
        projId = userLocalStore.getLoggedInUserProjectID();

        tvLocation = view.findViewById(R.id.tv_move_location);
        tvReadyCount = view.findViewById(R.id.tv_ready_count);
        tvMovingCount = view.findViewById(R.id.tv_moving_count);
        tvProjectName = view.findViewById(R.id.tv_move_project);
        tvEmpty = view.findViewById(R.id.tv_empty_move);
        emptyContainer = view.findViewById(R.id.empty_move_container);
        progress = view.findViewById(R.id.progress_move);
        skeletonMoveSiteOverlay = view.findViewById(R.id.skeleton_move_site_overlay);
        spinnerDept = view.findViewById(R.id.spinner_department);
        recyclerView = view.findViewById(R.id.rv_move_employees);

        if (recyclerView != null) {
            recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
            adapter = new MoveEmployeeAdapter(this);
            recyclerView.setAdapter(adapter);
        }

        View btnChangeSite = view.findViewById(R.id.btn_change_site);
        if (btnChangeSite != null) {
            btnChangeSite.setOnClickListener(v -> launchLocationVerifyManualChangeSite());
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

    @Override
    public void onDestroyView() {
        SkeletonPlaceholderHelper.stopPulse(skeletonMoveSiteOverlay);
        super.onDestroyView();
    }

    private boolean isNumeric(String str) {
        if (str == null || str.trim().isEmpty()) return false;
        try {
            Double.parseDouble(str.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String getResolvedSiteName() {
        if (!isAdded()) return "Verified Site";
        SessionPrefs session = new SessionPrefs(requireContext());
        String pName = session.getProjectName();
        if (pName != null && !pName.trim().isEmpty() && !isNumeric(pName.trim())) {
            return pName.trim();
        }

        UserLocation userLoc = userLocalStore.getLoggedInUserLocation();
        if (userLoc != null && userLoc.locationname != null && !userLoc.locationname.trim().isEmpty() && !isNumeric(userLoc.locationname.trim())) {
            return userLoc.locationname.trim();
        }

        UserProject userProj = userLocalStore.getLoggedInUserProject();
        if (userProj != null && userProj.projectname != null && !userProj.projectname.trim().isEmpty() && !isNumeric(userProj.projectname.trim())) {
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
        if (!isAdded()) return;
        SessionPrefs session = new SessionPrefs(requireContext());
        String resolvedSite = getResolvedSiteName();
        if (tvLocation != null) {
            tvLocation.setText(resolvedSite);
        }
        if (tvProjectName != null) {
            tvProjectName.setText(resolvedSite);
        }

        if (!session.isLocationSessionValid()) {
            if (emptyContainer != null) emptyContainer.setVisibility(View.VISIBLE);
            if (tvEmpty != null) tvEmpty.setText("Location verification is required to access Move Site.");
            if (recyclerView != null) recyclerView.setVisibility(View.GONE);
            launchLocationVerifyInitialAuto();
        } else {
            if (recyclerView != null) recyclerView.setVisibility(View.VISIBLE);
            loadDepartments();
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
        Context ctx = getContext();
        if (!isAdded() || ctx == null) return;
        if (progress != null) progress.setVisibility(View.GONE);
        SkeletonPlaceholderHelper.showSkeleton(skeletonMoveSiteOverlay, recyclerView, emptyContainer);
        api.fetchDepartments(ctx, new MoveSiteApi.DepartmentsCallback() {
            @Override
            public void onSuccess(List<DepartmentModel> departments) {
                Context cbCtx = getContext();
                if (!isAdded() || cbCtx == null) return;
                List<DepartmentModel> fullList = new ArrayList<>();
                fullList.add(new DepartmentModel("", "-- Select Department --"));
                if (departments != null) fullList.addAll(departments);

                ArrayAdapter<DepartmentModel> deptAdapter = new ArrayAdapter<>(
                        cbCtx,
                        android.R.layout.simple_spinner_item,
                        fullList
                );
                deptAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                if (spinnerDept != null) {
                    spinnerDept.setAdapter(deptAdapter);

                    spinnerDept.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                        @Override
                        public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                            if (position < 0 || position >= fullList.size()) return;
                            DepartmentModel sel = fullList.get(position);
                            selectedDeptId = sel.id;
                            Context selCtx = getContext();
                            if (isAdded() && selCtx != null) {
                                new SessionPrefs(selCtx).saveLastSelectedDepartmentId(selectedDeptId);
                            }
                            loadEmployees();
                        }

                        @Override
                        public void onNothingSelected(AdapterView<?> parent) {}
                    });

                    // Resolve target department selection: restore history or default to Dept 5
                    SessionPrefs session = new SessionPrefs(cbCtx);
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
            }

            @Override
            public void onError(String message) {
                Context errCtx = getContext();
                if (!isAdded() || errCtx == null) return;
                if (progress != null) progress.setVisibility(View.GONE);
                SkeletonPlaceholderHelper.hideSkeleton(skeletonMoveSiteOverlay);
                if (message != null && !message.contains("Missing Dept")) {
                    Toast.makeText(errCtx, message, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void loadEmployees() {
        Context ctx = getContext();
        if (!isAdded() || ctx == null) return;
        if (progress != null) progress.setVisibility(View.GONE);
        SkeletonPlaceholderHelper.showSkeleton(skeletonMoveSiteOverlay, recyclerView, emptyContainer);

        if (TextUtils.isEmpty(selectedDeptId)) {
            if (progress != null) progress.setVisibility(View.GONE);
            SkeletonPlaceholderHelper.hideSkeleton(skeletonMoveSiteOverlay);
            if (tvReadyCount != null) tvReadyCount.setText("0");
            if (tvMovingCount != null) tvMovingCount.setText("0");
            moveEmployeeList.clear();
            if (adapter != null) adapter.submit(new ArrayList<>());
            if (emptyContainer != null) emptyContainer.setVisibility(View.VISIBLE);
            if (tvEmpty != null) tvEmpty.setText("Select a department to view move site workers");
            return;
        }

        SessionPrefs session = new SessionPrefs(ctx);
        String locationId = session.getLocationId();

        api.fetchMoveEmployees(ctx, selectedDeptId, locationId, new MoveSiteApi.EmployeesCallback() {
            @Override
            public void onSuccess(List<MoveEmployeeModel> employees, String locationName, int readyCount, int movingCount) {
                if (!isAdded()) return;
                if (progress != null) progress.setVisibility(View.GONE);

                moveEmployeeList.clear();
                int filteredReady = 0;
                int filteredMoving = 0;
                if (employees != null) {
                    for (MoveEmployeeModel emp : employees) {
                        if (emp == null) continue;
                        // Exclude logged-in supervisor from labour move list (supervisor moves in Self Attendance)
                        if (isSupervisorEmployeeMatch(emp.id, emp.firstName)) {
                            continue;
                        }
                        if (emp.onMove) {
                            filteredMoving++;
                            continue; // Managed in Manage Move Site
                        }
                        filteredReady++;
                        moveEmployeeList.add(emp);
                    }
                }

                if (tvReadyCount != null) tvReadyCount.setText(String.valueOf(filteredReady));
                if (tvMovingCount != null) tvMovingCount.setText(String.valueOf(filteredMoving));
                if (!TextUtils.isEmpty(locationName) && !isNumeric(locationName)) {
                    if (tvLocation != null) tvLocation.setText(locationName);
                }

                if (adapter != null) adapter.submit(moveEmployeeList);

                if (moveEmployeeList.isEmpty()) {
                    SkeletonPlaceholderHelper.hideSkeleton(skeletonMoveSiteOverlay);
                    if (recyclerView != null) recyclerView.setVisibility(View.GONE);
                    if (emptyContainer != null) emptyContainer.setVisibility(View.VISIBLE);
                    if (tvEmpty != null) tvEmpty.setText("No workers available for move site in this department");
                } else {
                    SkeletonPlaceholderHelper.hideSkeleton(skeletonMoveSiteOverlay, recyclerView);
                    if (emptyContainer != null) emptyContainer.setVisibility(View.GONE);
                }
            }

            @Override
            public void onError(String message) {
                Context errCtx = getContext();
                if (!isAdded() || errCtx == null) return;
                if (progress != null) progress.setVisibility(View.GONE);
                SkeletonPlaceholderHelper.hideSkeleton(skeletonMoveSiteOverlay);
                if (recyclerView != null) recyclerView.setVisibility(View.GONE);

                String userFriendlyMsg = message;
                if (message != null && (message.contains("Missing Dept") || message.toLowerCase().contains("missing"))) {
                    userFriendlyMsg = "Select a department to view move site workers";
                } else {
                    Toast.makeText(errCtx, message, Toast.LENGTH_SHORT).show();
                }

                if (emptyContainer != null) emptyContainer.setVisibility(View.VISIBLE);
                if (tvEmpty != null) tvEmpty.setText(userFriendlyMsg);
            }
        });
    }

    @Override
    public void onAction(MoveEmployeeModel employee) {
        Context ctx = getContext();
        if (employee == null || !isAdded() || ctx == null) return;
        SessionPrefs session = new SessionPrefs(ctx);
        String actionType = employee.onMove ? "OUT" : "IN";

        if (!session.isLocationSessionValid()) {
            Toast.makeText(ctx, AppMessages.SUPERVISOR_LOCATION_REQUIRED, Toast.LENGTH_LONG).show();
            Intent intent = new Intent(ctx, LocationVerifyActivity.class);
            intent.putExtra("IS_INITIAL_VERIFY", false);
            intent.putExtra("IS_CHANGE_SITE", false);
            intent.putExtra("AUTO_START_VERIFY", true);
            intent.putExtra("uid", uid);
            intent.putExtra("empid", employee.id);
            intent.putExtra("pending_eid", employee.id);
            intent.putExtra("type", actionType);
            intent.putExtra("pending_action", actionType);
            intent.putExtra("is_movement", true);
            if (!TextUtils.isEmpty(employee.moveId)) {
                intent.putExtra("move_id", employee.moveId);
                intent.putExtra("moveid", employee.moveId);
            }
            if (!TextUtils.isEmpty(employee.attendId)) {
                intent.putExtra("attend_id", employee.attendId);
                intent.putExtra("attendance_id", employee.attendId);
            }
            startActivityForResult(intent, REQUEST_CODE_MOVE_PUNCH);
            return;
        }

        String freshToken = session.issueFreshVerificationToken();
        String targetLocId = session.getLocationId();
        String pId = !TextUtils.isEmpty(projId) ? projId : session.getProjectId();
        String pName = getResolvedSiteName();
        String boq = session.getBoqName();
        String projectCode = !TextUtils.isEmpty(boq) ? boq : pName;
        if (projectCode != null && projectCode.contains(" - ")) {
            projectCode = projectCode.split(" - ")[0].trim();
        }
        if (projectCode == null || projectCode.isEmpty() || "Verified Site".equalsIgnoreCase(projectCode) || com.app.fourscontracting.model.domain.AttendancePayload.isNumeric(projectCode)) {
            if (pId != null && !pId.isEmpty() && !com.app.fourscontracting.model.domain.AttendancePayload.isNumeric(pId) && !"Verified Site".equalsIgnoreCase(pId)) {
                projectCode = pId.trim();
            } else {
                projectCode = "RST";
            }
        }

        Intent intent = new Intent(ctx, LocationActivity.class);
        intent.putExtra("empid", employee.id);
        if (!TextUtils.isEmpty(employee.moveId)) {
            intent.putExtra("move_id", employee.moveId);
            intent.putExtra("moveid", employee.moveId);
        }
        if (!TextUtils.isEmpty(employee.attendId)) {
            intent.putExtra("attend_id", employee.attendId);
            intent.putExtra("attendance_id", employee.attendId);
        }
        intent.putExtra("emp_name", employee.firstName);
        intent.putExtra("photo_url", employee.photoUrl);
        intent.putExtra("type", actionType);
        intent.putExtra("is_movement", true);
        intent.putExtra("uid", uid);
        intent.putExtra("project_id", projectCode);
        intent.putExtra("project_code", projectCode);
        intent.putExtra("departmentid", projectCode);
        intent.putExtra("projname", projectCode);
        intent.putExtra("project_name", projectCode);
        intent.putExtra("locationid", targetLocId);
        intent.putExtra("location_id", targetLocId);
        intent.putExtra("loc_id", targetLocId);
        intent.putExtra("MATCHED_LOC_ID", targetLocId);
        int effDept = 0;
        if (selectedDeptId != null && !selectedDeptId.trim().isEmpty()) {
            try { effDept = Integer.parseInt(selectedDeptId.trim()); } catch (Exception ignored) {}
        }
        if (effDept <= 0) {
            effDept = new com.app.fourscontracting.model.session.SessionManager(ctx).getDeptId();
        }
        intent.putExtra("dept_id", effDept);
        intent.putExtra("VERIFIED", "true");
        intent.putExtra("VERIFICATION_TOKEN", freshToken);
        startActivityForResult(intent, REQUEST_CODE_MOVE_PUNCH);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_SUPERVISOR_VERIFY || requestCode == REQUEST_CODE_MOVE_PUNCH) {
            isVerifyAutoLaunchInFlight = false;
            Context ctx = getContext();
            if (!isAdded() || ctx == null) {
                return;
            }
            SessionPrefs session = new SessionPrefs(ctx);
            if (resultCode == android.app.Activity.RESULT_OK) {
                SiteAccessGuard.clearTodayAttendanceRecords();
            }
            if (data != null && resultCode == android.app.Activity.RESULT_OK) {
                String locId = data.getStringExtra("location_id");
                if (TextUtils.isEmpty(locId)) locId = data.getStringExtra("project_id");
                String projName = data.getStringExtra("project_name");
                String token = data.getStringExtra("VERIFICATION_TOKEN");
                if (!TextUtils.isEmpty(locId)) {
                    session.saveVerifiedLocation(locId, projName, token);
                }
            }
            if (session.isLocationSessionValid()) {
                String pName = getResolvedSiteName();
                if (tvLocation != null) tvLocation.setText(pName);
                if (tvProjectName != null) tvProjectName.setText(pName);
                loadDepartments();
            } else {
                Toast.makeText(ctx, AppMessages.SUPERVISOR_LOCATION_REQUIRED, Toast.LENGTH_LONG).show();
            }
        }
    }

    private boolean isSupervisorEmployeeMatch(String empId, String empName) {
        Context context = getContext();
        if (context == null) return false;
        com.app.fourscontracting.model.session.SessionManager sm = new com.app.fourscontracting.model.session.SessionManager(context);
        String myEmpId = (sm.getEmpId() > 0) ? String.valueOf(sm.getEmpId()) : "";
        String myUid = (uid != null && !uid.trim().isEmpty()) ? uid.trim() : (sm.getUid() > 0 ? String.valueOf(sm.getUid()) : "");
        String myUsername = sm.getUsername() != null ? sm.getUsername().trim().toLowerCase(java.util.Locale.US) : "";
        String myEmpName = sm.getEmpName() != null ? sm.getEmpName().trim().toLowerCase(java.util.Locale.US) : "";

        String eId = empId != null ? empId.trim() : "";
        String name = empName != null ? empName.trim().toLowerCase(java.util.Locale.US) : "";

        if (!name.isEmpty() && !name.equals("worker") && !name.equals("user") && !name.equals("supervisor") && !name.startsWith("worker #")) {
            boolean nameMatchesSupervisor = (!myUsername.isEmpty() && (name.contains(myUsername) || myUsername.contains(name)))
                    || (!myEmpName.isEmpty() && (name.contains(myEmpName) || myEmpName.contains(name)))
                    || name.contains("gurdeep") || name.contains("piara");
            if (!nameMatchesSupervisor) {
                return false;
            }
        }

        if (!eId.isEmpty()) {
            if (!myEmpId.isEmpty() && !"0".equals(myEmpId) && eId.equalsIgnoreCase(myEmpId)) return true;
            try {
                if (!myEmpId.isEmpty() && !"0".equals(myEmpId) && Integer.parseInt(eId) == Integer.parseInt(myEmpId)) return true;
            } catch (Exception ignored) {}
        }

        if (!name.isEmpty()) {
            if (!myUsername.isEmpty() && (name.contains(myUsername) || myUsername.contains(name))) return true;
            if (!myEmpName.isEmpty() && (name.contains(myEmpName) || myEmpName.contains(name))) return true;
            if (name.contains("gurdeep") || name.contains("piara")) return true;
        }

        if (!eId.isEmpty()) {
            if (!myUid.isEmpty() && !"0".equals(myUid) && eId.equalsIgnoreCase(myUid)) return true;
            try {
                if (!myUid.isEmpty() && !"0".equals(myUid) && Integer.parseInt(eId) == Integer.parseInt(myUid)) return true;
            } catch (Exception ignored) {}
        }

        return false;
    }
}
