package com.app.fourscontracting.controller.move;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.app.fourscontracting.controller.location.LocationActivity;
import com.app.fourscontracting.R;
import com.app.fourscontracting.model.session.SessionPrefs;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.session.UserLocalStore;
import com.app.fourscontracting.model.entity.AllocatedProjectModel;
import com.app.fourscontracting.model.entity.AttendanceRecordModel;
import com.app.fourscontracting.view.helper.ImageLoaderHelper;
import com.app.fourscontracting.model.api.ManageAttendanceApi;
import com.app.fourscontracting.model.domain.SiteAccessGuard;
import com.app.fourscontracting.view.adapter.MoveFeedAdapter;
import com.app.fourscontracting.model.entity.MoveRecordModel;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public class ManageMoveSiteFragment extends Fragment
        implements MoveFeedAdapter.Listener {

    private static final int REQUEST_CODE_MOVE_PUNCH = 1006;

    private UserLocalStore userLocalStore;
    private final ManageAttendanceApi api = new ManageAttendanceApi();

    private Spinner spinnerProjects;
    private Spinner spinnerDay;
    private Spinner spinnerMonth;
    private Spinner spinnerYear;
    private SwipeRefreshLayout swipeRefreshLayout;
    private RecyclerView recyclerView;
    private LinearLayout llEmptyState;
    private TextView tvEmptyMessage;
    private TextView tvStatTotal;
    private TextView tvStatActive;
    private TextView tvStatCompleted;
    private ProgressBar progressBar;
    private View skeletonManageMoveOverlay;

    private MoveFeedAdapter moveAdapter;

    private String uid = "";
    private String selectedProjectId = "all";
    private String selDay = "";
    private String selMonth = "";
    private String selYear = "";
    private String defaultTodayDateKey = "";
    private boolean projectSpinnerInitialized = false;
    private boolean isInitializingDateSpinners = true;
    private boolean isUpdatingProjects = false;
    private int lastServerProjectCount = -1;
    private String lastVerifiedScopeKey = "";

    private final List<AllocatedProjectModel> allocatedProjects = new ArrayList<>();
    private final List<MoveRecordModel> currentMoveList = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_manage_move_site, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Context context = getContext();
        if (context == null) return;

        userLocalStore = new UserLocalStore(context);
        User user = userLocalStore.getLoggedInUser();
        String val = user != null ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        uid = (val_list != null && val_list.length > 0) ? val_list[0] : "";

        initViews(view);
        setupDateSpinners();

        moveAdapter = new MoveFeedAdapter(this);

        if (recyclerView != null) {
            recyclerView.setLayoutManager(new LinearLayoutManager(context));
            recyclerView.setAdapter(moveAdapter);
        }
        if (swipeRefreshLayout != null) {
            swipeRefreshLayout.setOnRefreshListener(this::loadData);
        }

        loadData();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (isAdded() && !isInitializingDateSpinners) {
            ensureTodayDateFreshIfRolledOver();
            loadData();
        }
    }

    @Override
    public void onDestroyView() {
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.stopPulse(skeletonManageMoveOverlay);
        super.onDestroyView();
    }

    public void refreshList() {
        ensureTodayDateFreshIfRolledOver();
        loadData();
    }

    private void ensureTodayDateFreshIfRolledOver() {
        String latestTodayKey = SiteAccessGuard.getTodayDateKey();
        if (!TextUtils.isEmpty(defaultTodayDateKey) && !defaultTodayDateKey.equals(latestTodayKey)) {
            String currentSelectedKey = selYear + "-" + selMonth + "-" + selDay;
            if (currentSelectedKey.equals(defaultTodayDateKey)) {
                setupDateSpinners();
            } else {
                defaultTodayDateKey = latestTodayKey;
            }
        }
    }

    private void initViews(View view) {
        if (view == null) return;
        ImageView imgBack = view.findViewById(R.id.img_back_button);
        TextView tvTitle = view.findViewById(R.id.tv_header_title);
        ImageView btnRefresh = view.findViewById(R.id.btn_refresh_feed);

        if (imgBack != null) {
            imgBack.setVisibility(View.GONE);
        }
        if (tvTitle != null) {
            tvTitle.setVisibility(View.GONE);
        }
        if (btnRefresh != null) {
            btnRefresh.setOnClickListener(v -> {
                if (isAdded()) loadData();
            });
        }

        spinnerProjects = view.findViewById(R.id.spinner_projects);
        spinnerDay = view.findViewById(R.id.spinner_day);
        spinnerMonth = view.findViewById(R.id.spinner_month);
        spinnerYear = view.findViewById(R.id.spinner_year);
        swipeRefreshLayout = view.findViewById(R.id.swipe_refresh_layout);
        recyclerView = view.findViewById(R.id.rv_manage_move_site);
        llEmptyState = view.findViewById(R.id.ll_empty_state);
        tvEmptyMessage = view.findViewById(R.id.tv_empty_message);
        tvStatTotal = view.findViewById(R.id.tv_stat_total);
        tvStatActive = view.findViewById(R.id.tv_stat_active);
        tvStatCompleted = view.findViewById(R.id.tv_stat_completed);
        progressBar = view.findViewById(R.id.progress_manage_move_site);
        skeletonManageMoveOverlay = view.findViewById(R.id.skeleton_manage_move_overlay);
    }

    private void setupDateSpinners() {
        Context context = getContext();
        if (context == null || spinnerDay == null || spinnerMonth == null || spinnerYear == null) return;

        isInitializingDateSpinners = true;

        Calendar cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Dubai"));
        int currentDay = cal.get(Calendar.DAY_OF_MONTH);
        int currentMonth = cal.get(Calendar.MONTH) + 1;
        int currentYear = cal.get(Calendar.YEAR);

        selDay = String.format(Locale.US, "%02d", currentDay);
        selMonth = String.format(Locale.US, "%02d", currentMonth);
        selYear = String.valueOf(currentYear);
        defaultTodayDateKey = selYear + "-" + selMonth + "-" + selDay;

        List<String> days = new ArrayList<>();
        int dayIndexToSelect = 0;
        for (int i = 1; i <= 31; i++) {
            String d = String.format(Locale.US, "%02d", i);
            days.add(d);
            if (i == currentDay) {
                dayIndexToSelect = i - 1;
            }
        }
        ArrayAdapter<String> dayAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, days);
        dayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerDay.setAdapter(dayAdapter);
        spinnerDay.setSelection(dayIndexToSelect, false);

        String[] monthNames = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"};
        List<String> monthsList = new ArrayList<>();
        for (String m : monthNames) {
            monthsList.add(m);
        }
        ArrayAdapter<String> monthAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, monthsList);
        monthAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerMonth.setAdapter(monthAdapter);
        spinnerMonth.setSelection(currentMonth - 1, false);

        List<String> years = new ArrayList<>();
        years.add(String.valueOf(currentYear - 1));
        years.add(String.valueOf(currentYear));
        years.add(String.valueOf(currentYear + 1));
        ArrayAdapter<String> yearAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, years);
        yearAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerYear.setAdapter(yearAdapter);
        spinnerYear.setSelection(1, false);

        AdapterView.OnItemSelectedListener dateChangeListener = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (isInitializingDateSpinners) return;

                if (spinnerDay != null && spinnerMonth != null && spinnerYear != null && spinnerYear.getSelectedItem() != null) {
                    selDay = String.format(Locale.US, "%02d", spinnerDay.getSelectedItemPosition() + 1);
                    selMonth = String.format(Locale.US, "%02d", spinnerMonth.getSelectedItemPosition() + 1);
                    selYear = spinnerYear.getSelectedItem().toString();
                    loadData();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        };

        spinnerDay.setOnItemSelectedListener(dateChangeListener);
        spinnerMonth.setOnItemSelectedListener(dateChangeListener);
        spinnerYear.setOnItemSelectedListener(dateChangeListener);

        if (getView() != null) {
            getView().post(() -> isInitializingDateSpinners = false);
        } else {
            isInitializingDateSpinners = false;
        }
    }

    private boolean isSupervisorSelfMoveRecord(MoveRecordModel r) {
        if (r == null) return false;
        Context context = getContext();
        com.app.fourscontracting.model.session.SessionManager sm = (context != null) ? new com.app.fourscontracting.model.session.SessionManager(context) : null;
        String sUid = uid != null ? uid.trim() : "";
        if (sUid.isEmpty() && sm != null && sm.getUid() > 0) sUid = String.valueOf(sm.getUid());
        String sEmpId = (sm != null && sm.getEmpId() > 0) ? String.valueOf(sm.getEmpId()) : "";
        String sUsername = (sm != null && sm.getUsername() != null) ? sm.getUsername().trim().toLowerCase(java.util.Locale.US) : "";
        String sEmpName = (sm != null && sm.getEmpName() != null) ? sm.getEmpName().trim().toLowerCase(java.util.Locale.US) : "";

        String eId = r.getEmpId() != null ? r.getEmpId().trim() : "";
        String fName = r.getFirstName() != null ? r.getFirstName().trim().toLowerCase(java.util.Locale.US) : "";

        // If the record has a distinct name that belongs to another worker, it's NOT the supervisor
        if (!fName.isEmpty() && !fName.equals("worker") && !fName.equals("user") && !fName.equals("supervisor") && !fName.startsWith("worker #")) {
            boolean nameMatchesSupervisor = (!sUsername.isEmpty() && (fName.contains(sUsername) || sUsername.contains(fName)))
                    || (!sEmpName.isEmpty() && (fName.contains(sEmpName) || sEmpName.contains(fName)))
                    || fName.contains("gurdeep") || fName.contains("piara");
            if (!nameMatchesSupervisor) {
                return false;
            }
        }

        if (!eId.isEmpty() && !"--".equals(eId) && !"null".equalsIgnoreCase(eId)) {
            if (!sEmpId.isEmpty() && eId.equalsIgnoreCase(sEmpId)) return true;
            try {
                if (!sEmpId.isEmpty() && Integer.parseInt(eId) == Integer.parseInt(sEmpId)) return true;
            } catch (Exception ignored) {}
        }

        if (!fName.isEmpty() && !sUsername.isEmpty() && (fName.contains(sUsername) || sUsername.contains(fName))) return true;
        if (!fName.isEmpty() && !sEmpName.isEmpty() && (fName.contains(sEmpName) || sEmpName.contains(fName))) return true;
        if (!fName.isEmpty() && (fName.contains("gurdeep") || fName.contains("piara"))) return true;

        if (!eId.isEmpty() && !"--".equals(eId) && !"null".equalsIgnoreCase(eId)) {
            if (!sUid.isEmpty() && eId.equalsIgnoreCase(sUid)) return true;
            try {
                if (!sUid.isEmpty() && Integer.parseInt(eId) == Integer.parseInt(sUid)) return true;
            } catch (Exception ignored) {}
        }

        return false;
    }

    private List<MoveRecordModel> filterRecordsBySelectedProject(List<MoveRecordModel> inputRecords) {
        if (inputRecords == null) return new ArrayList<>();

        SiteAccessGuard.VerifiedSiteScope scope = SiteAccessGuard.fromContext(getContext());

        String targetName = "";
        if (!"all".equalsIgnoreCase(selectedProjectId) && !TextUtils.isEmpty(selectedProjectId)) {
            for (AllocatedProjectModel p : allocatedProjects) {
                if (selectedProjectId.equalsIgnoreCase(p.getId())) {
                    targetName = p.getProjname() != null ? p.getProjname().trim().toLowerCase() : "";
                    break;
                }
            }
            if (targetName.isEmpty()) {
                targetName = selectedProjectId.trim().toLowerCase();
            }
        }

        List<MoveRecordModel> filtered = new ArrayList<>();
        for (MoveRecordModel record : inputRecords) {
            if (record == null) continue;

            if (isSupervisorSelfMoveRecord(record)) continue;

            if (!SiteAccessGuard.isRecordAtVerifiedSite(
                    scope, record.getLocationId(), record.getLocationName(), record.getProjName())) {
                continue;
            }

            if ("all".equalsIgnoreCase(selectedProjectId) || TextUtils.isEmpty(selectedProjectId)) {
                filtered.add(record);
            } else {
                String recProjName = record.getProjName() != null ? record.getProjName().trim().toLowerCase() : "";
                if (recProjName.contains(targetName) || targetName.contains(recProjName) || selectedProjectId.equalsIgnoreCase(record.getProjName())) {
                    filtered.add(record);
                }
            }
        }
        return filtered;
    }

    private void loadData() {
        Context context = getContext();
        if (context == null || !isAdded()) return;

        if (TextUtils.isEmpty(uid)) {
            if (swipeRefreshLayout != null) swipeRefreshLayout.setRefreshing(false);
            return;
        }

        boolean isSwipeRefreshing = swipeRefreshLayout != null && swipeRefreshLayout.isRefreshing();
        if (progressBar != null) {
            progressBar.setVisibility(View.GONE);
        }
        if (!isSwipeRefreshing) {
            com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.showSkeleton(
                    skeletonManageMoveOverlay, swipeRefreshLayout, llEmptyState);
        }

        String projParam = selectedProjectId;
        if (!"all".equalsIgnoreCase(selectedProjectId) && !TextUtils.isEmpty(selectedProjectId)) {
            for (AllocatedProjectModel p : allocatedProjects) {
                if (selectedProjectId.equalsIgnoreCase(p.getId())) {
                    if (!TextUtils.isEmpty(p.getProjname())) {
                        projParam = p.getProjname();
                    }
                    break;
                }
            }
        }

        api.fetchFeed(context, uid, projParam, selDay, selMonth, selYear, new ManageAttendanceApi.FeedCallback() {
            @Override
            public void onSuccess(String userName,
                                  List<AllocatedProjectModel> projects,
                                  List<com.app.fourscontracting.model.entity.AttendanceRecordModel> attendanceRecords,
                                  List<MoveRecordModel> moveRecords) {
                if (!isAdded() || getContext() == null) return;

                if (progressBar != null) progressBar.setVisibility(View.GONE);
                if (swipeRefreshLayout != null) swipeRefreshLayout.setRefreshing(false);
                com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                        skeletonManageMoveOverlay, swipeRefreshLayout);

                SiteAccessGuard.VerifiedSiteScope scope = SiteAccessGuard.fromContext(getContext());
                String scopeKey = scope.hasVerifiedLocation + "|" + scope.verifiedLocationId + "|" + scope.displaySiteName;
                int serverCount = projects != null ? projects.size() : 0;
                if (!projectSpinnerInitialized
                        || serverCount != lastServerProjectCount
                        || !scopeKey.equals(lastVerifiedScopeKey)) {
                    lastServerProjectCount = serverCount;
                    lastVerifiedScopeKey = scopeKey;
                    updateProjectSpinner(projects);
                }

                currentMoveList.clear();
                if (moveRecords != null) {
                    List<MoveRecordModel> filtered = filterRecordsBySelectedProject(moveRecords);
                    currentMoveList.addAll(filtered);
                }
                if (moveAdapter != null) {
                    moveAdapter.setItems(currentMoveList);
                }

                updateSummaryMetrics();
                updateEmptyStateView();
            }

            @Override
            public void onError(String message) {
                if (!isAdded() || getContext() == null) return;
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                if (swipeRefreshLayout != null) swipeRefreshLayout.setRefreshing(false);
                com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                        skeletonManageMoveOverlay, swipeRefreshLayout);
                if (message != null) {
                    Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
                }
                currentMoveList.clear();
                if (moveAdapter != null) {
                    moveAdapter.setItems(currentMoveList);
                }
                updateSummaryMetrics();
                updateEmptyStateView();
            }
        });
    }

    private void updateProjectSpinner(List<AllocatedProjectModel> projects) {
        Context context = getContext();
        if (context == null || spinnerProjects == null) return;

        isUpdatingProjects = true;
        allocatedProjects.clear();
        allocatedProjects.add(new AllocatedProjectModel("all", "All Locations (Allocated)"));
        SiteAccessGuard.VerifiedSiteScope scope = SiteAccessGuard.fromContext(context);
        if (projects != null) {
            for (AllocatedProjectModel p : projects) {
                if (p == null) continue;
                if (!scope.hasVerifiedLocation || SiteAccessGuard.isAllocatedProjectAtVerifiedSite(scope, p)) {
                    allocatedProjects.add(p);
                }
            }
        }
        if (scope.hasVerifiedLocation && allocatedProjects.size() <= 1 && !scope.displaySiteName.isEmpty()) {
            allocatedProjects.add(new AllocatedProjectModel(
                    !scope.verifiedLocationId.isEmpty() ? scope.verifiedLocationId : scope.displaySiteName,
                    scope.displaySiteName));
        }

        int selectedIndex = 0;
        if (!TextUtils.isEmpty(selectedProjectId)) {
            for (int i = 0; i < allocatedProjects.size(); i++) {
                if (selectedProjectId.equalsIgnoreCase(allocatedProjects.get(i).getId())) {
                    selectedIndex = i;
                    break;
                }
            }
        }

        spinnerProjects.setOnItemSelectedListener(null);

        ArrayAdapter<AllocatedProjectModel> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, allocatedProjects);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerProjects.setAdapter(adapter);
        spinnerProjects.setSelection(selectedIndex, false);

        spinnerProjects.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (isUpdatingProjects) return;
                if (position >= 0 && position < allocatedProjects.size()) {
                    AllocatedProjectModel selected = allocatedProjects.get(position);
                    if (selected != null && !selectedProjectId.equalsIgnoreCase(selected.getId())) {
                        selectedProjectId = selected.getId();
                        loadData();
                    }
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        spinnerProjects.post(() -> {
            isUpdatingProjects = false;
            projectSpinnerInitialized = true;
        });
    }

    private void updateEmptyStateView() {
        if (llEmptyState == null || tvEmptyMessage == null) return;

        SiteAccessGuard.VerifiedSiteScope scope = SiteAccessGuard.fromContext(getContext());
        if (!scope.hasVerifiedLocation) {
            llEmptyState.setVisibility(View.VISIBLE);
            tvEmptyMessage.setText("Location verification is required to view and manage site movement.");
            return;
        }

        if (allocatedProjects.size() <= 1 && projectSpinnerInitialized) {
            llEmptyState.setVisibility(View.VISIBLE);
            tvEmptyMessage.setText("No projects are currently allocated to you.");
            return;
        }

        if (currentMoveList.isEmpty()) {
            llEmptyState.setVisibility(View.VISIBLE);
            tvEmptyMessage.setText("No move site records found at " + scope.displaySiteName + " for " + selDay + "/" + selMonth + "/" + selYear);
        } else {
            llEmptyState.setVisibility(View.GONE);
        }
    }

    private void updateSummaryMetrics() {
        int total = currentMoveList.size();
        int active = 0;
        int completed = 0;

        for (MoveRecordModel record : currentMoveList) {
            if (record.isActive()) {
                active++;
            } else {
                completed++;
            }
        }

        if (tvStatTotal != null) tvStatTotal.setText(String.valueOf(total));
        if (tvStatActive != null) tvStatActive.setText(String.valueOf(active));
        if (tvStatCompleted != null) tvStatCompleted.setText(String.valueOf(completed));
    }

    @Override
    public void onPhotoClicked(String photoUrl) {
        showLightboxDialog(photoUrl);
    }

    @Override
    public void onMoveOutClicked(MoveRecordModel record) {
        Context context = getContext();
        if (context == null || record == null || !isAdded()) return;

        if (record.isPastDate() || AttendanceRecordModel.isDateBeforeToday(selDay, selMonth, selYear)) {
            String d = (record.getDate() != null && !record.getDate().isEmpty()) ? record.getDate() : (selDay + "/" + selMonth + "/" + selYear);
            Toast.makeText(context, "Check-out restricted: Cannot check out a past site move from " + d, Toast.LENGTH_LONG).show();
            return;
        }

        SessionPrefs session = new SessionPrefs(context);
        if (!session.isLocationSessionValid()) {
            Toast.makeText(context, "Location verification is required before marking move out.", Toast.LENGTH_LONG).show();
            Intent intent = new Intent(context, com.app.fourscontracting.controller.location.LocationVerifyActivity.class);
            intent.putExtra("IS_INITIAL_VERIFY", false);
            intent.putExtra("IS_CHANGE_SITE", false);
            intent.putExtra("AUTO_START_VERIFY", true);
            intent.putExtra("uid", uid);
            intent.putExtra("empid", record.getEmpId());
            intent.putExtra("pending_eid", record.getEmpId());
            intent.putExtra("move_id", record.getMoveId());
            intent.putExtra("moveid", record.getMoveId());
            intent.putExtra("type", "OUT");
            intent.putExtra("pending_action", "OUT");
            intent.putExtra("is_movement", true);
            startActivityForResult(intent, REQUEST_CODE_MOVE_PUNCH);
            return;
        }

        SiteAccessGuard.VerifiedSiteScope scope = SiteAccessGuard.fromContext(context);
        if (!SiteAccessGuard.isRecordAtVerifiedSite(
                scope, record.getLocationId(), record.getLocationName(), record.getProjName())) {
            Toast.makeText(context, "Restricted: Cannot move out a worker from another site.", Toast.LENGTH_LONG).show();
            loadData();
            return;
        }

        String freshToken = session.issueFreshVerificationToken();
        String targetLocId = session.getLocationId();
        String pName = session.getProjectName();
        if (pName == null || pName.trim().isEmpty()) pName = record.getProjName();
        String projectCode = pName;
        if (projectCode != null && projectCode.contains(" - ")) {
            projectCode = projectCode.split(" - ")[0].trim();
        }
        if (projectCode == null || projectCode.isEmpty() || "Verified Site".equalsIgnoreCase(projectCode) || com.app.fourscontracting.model.domain.AttendancePayload.isNumeric(projectCode)) {
            projectCode = "RST";
        }

        Intent intent = new Intent(context, LocationActivity.class);
        intent.putExtra("empid", record.getEmpId());
        intent.putExtra("move_id", record.getMoveId());
        intent.putExtra("emp_name", record.getFirstName());
        intent.putExtra("photo_url", record.getInPhotoUrl());
        intent.putExtra("type", "OUT");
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
        intent.putExtra("dept_id", new com.app.fourscontracting.model.session.SessionManager(context).getDeptId());
        intent.putExtra("VERIFIED", "true");
        intent.putExtra("VERIFICATION_TOKEN", freshToken);
        startActivityForResult(intent, REQUEST_CODE_MOVE_PUNCH);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_MOVE_PUNCH) {
            if (resultCode == android.app.Activity.RESULT_OK) {
                SiteAccessGuard.clearTodayAttendanceRecords();
            }
            if (isAdded()) {
                loadData();
            }
        }
    }

    private void showLightboxDialog(String photoUrl) {
        Context context = getContext();
        android.app.Activity act = getActivity();
        if (!isAdded() || context == null || act == null || act.isFinishing() || act.isDestroyed() || TextUtils.isEmpty(photoUrl)) return;

        Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.setContentView(R.layout.dialog_image_lightbox);

        ImageView imgTarget = dialog.findViewById(R.id.img_lightbox_target);
        ImageButton btnClose = dialog.findViewById(R.id.btn_close_lightbox);
        ProgressBar progress = dialog.findViewById(R.id.progress_lightbox);

        if (btnClose != null) {
            btnClose.setOnClickListener(v -> dialog.dismiss());
        }

        if (imgTarget != null) {
            imgTarget.setOnClickListener(v -> dialog.dismiss());
            ImageLoaderHelper.loadImage(context, photoUrl, imgTarget, progress);
        }

        if (!isAdded() || act.isFinishing() || act.isDestroyed()) return;
        dialog.show();
    }
}
