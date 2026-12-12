package com.app.fourscontracting.controller.labour;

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
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.graphics.Color;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.app.fourscontracting.model.api.ApiClient;
import com.app.fourscontracting.model.domain.SiteAccessGuard;
import com.app.fourscontracting.controller.util.AppMessages;
import com.app.fourscontracting.controller.dashboard.DashboardActivity;
import com.app.fourscontracting.controller.location.LocationActivity;
import com.app.fourscontracting.controller.location.LocationVerifyActivity;
import com.app.fourscontracting.model.entity.ManageAttendanceResponse;
import com.app.fourscontracting.R;
import com.app.fourscontracting.model.session.SessionManager;
import com.app.fourscontracting.model.session.SessionPrefs;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.session.UserLocalStore;
import com.app.fourscontracting.model.entity.UserLocation;
import com.app.fourscontracting.model.entity.UserProject;
import com.app.fourscontracting.model.entity.AllocatedProjectModel;
import com.app.fourscontracting.view.adapter.AttendanceFeedAdapter;
import com.app.fourscontracting.model.entity.AttendanceRecordModel;
import com.app.fourscontracting.view.helper.ImageLoaderHelper;
import com.app.fourscontracting.model.api.ManageAttendanceApi;
import com.app.fourscontracting.model.entity.MoveEmployeeModel;
import com.app.fourscontracting.view.adapter.MoveFeedAdapter;
import com.app.fourscontracting.model.entity.MoveRecordModel;
import com.app.fourscontracting.model.api.MoveSiteApi;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Native Supervisor Self Attendance & Past Punch History Fragment.
 * Allows logged-in supervisors to perform Self TIME IN, Self TIME OUT, and Self MOVE SITE,
 * while viewing past attendance history records with date filtering.
 */
public class SupervisorAttendanceFragment extends Fragment
        implements AttendanceFeedAdapter.Listener, MoveFeedAdapter.Listener {

    private static final int REQUEST_CODE_SELF_PUNCH = 2001;

    private UserLocalStore userLocalStore;
    private SessionPrefs sessionPrefs;
    private final ManageAttendanceApi api = new ManageAttendanceApi();
    private final MoveSiteApi moveSiteApi = new MoveSiteApi();

    private TextView tvSupervisorName;
    private TextView tvSupervisorEmpId;
    private TextView tvSupervisorSite;
    private TextView tvSelfStatusBadge;
    private TextView tvSelfTimeIn;
    private TextView tvSelfTimeOut;
    private TextView tvSelfProject;
    private Button btnSelfTimeIn;
    private Button btnSelfTimeOut;
    private Button btnSelfMoveSite;
    private ProgressBar progress;
    private View skeletonSelfCardOverlay;
    private View llSupervisorSelfContent;
    private View skeletonSupervisorHistoryOverlay;

    // History Manage Section Views
    private Spinner spinnerHistoryDay;
    private Spinner spinnerHistoryMonth;
    private Spinner spinnerHistoryYear;
    private TextView tvHistoryStatTotal;
    private TextView tvHistoryStatActive;
    private TextView tvHistoryStatCompleted;
    private ProgressBar progressHistory;
    private View llHistoryEmpty;
    private TextView tvHistoryEmptyMsg;
    private RecyclerView rvPastHistory;
    private AttendanceFeedAdapter historyAdapter;

    // Move Site History Views
    private TextView tvMoveHistoryStatCount;
    private View llMoveHistoryEmpty;
    private TextView tvMoveHistoryEmptyMsg;
    private RecyclerView rvSupervisorMoveHistory;
    private MoveFeedAdapter moveHistoryAdapter;

    private String supervisorUid = "";
    private String supervisorEmpId = "";
    private String supervisorName = "";
    private String projId = "";
    private String projName = "";
    private String locationId = "";

    private String selHistoryDay = "";
    private String defaultHistoryTodayKey = "";
    private String selHistoryMonth = "";
    private String selHistoryYear = "";
    private boolean isInitializingHistoryDateSpinners = true;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_supervisor_attendance, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Context context = getContext();
        if (context == null) return;

        userLocalStore = new UserLocalStore(context);
        sessionPrefs = new SessionPrefs(context);

        User user = userLocalStore.getLoggedInUser();
        String val = user != null ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        supervisorUid = val_list.length > 0 ? val_list[0] : "";
        supervisorName = (val_list.length > 2 && !val_list[2].isEmpty()) ? val_list[2] : "Supervisor";
        projId = userLocalStore.getLoggedInUserProjectID();

        UserProject up = userLocalStore.getLoggedInUserProject();
        projName = up != null ? up.projectname : "";

        initViews(view);
        bindHeaderData();

        btnSelfTimeIn.setOnClickListener(v -> performSelfPunch("IN"));
        btnSelfTimeOut.setOnClickListener(v -> {
    if (currentActiveMoveRecord != null && currentActiveMoveRecord.isActive()) {
        performSupervisorMoveOut(currentActiveMoveRecord);
    } else {
        performSelfPunch("OUT");
    }
});
        btnSelfMoveSite.setOnClickListener(v -> performSelfMove());

        historyAdapter = new AttendanceFeedAdapter(this, false);
        rvPastHistory.setLayoutManager(new LinearLayoutManager(context));
        rvPastHistory.setAdapter(historyAdapter);

        moveHistoryAdapter = new MoveFeedAdapter(this, false);
        if (rvSupervisorMoveHistory != null) {
            rvSupervisorMoveHistory.setLayoutManager(new LinearLayoutManager(context));
            rvSupervisorMoveHistory.setAdapter(moveHistoryAdapter);
        }

        setupHistoryDateSpinners();

        loadSupervisorAttendanceData();
        loadSupervisorHistoryData();
    }

    private void initViews(View view) {
        tvSupervisorName = view.findViewById(R.id.tv_supervisor_name);
        tvSupervisorEmpId = view.findViewById(R.id.tv_supervisor_emp_id);
        tvSupervisorSite = view.findViewById(R.id.tv_supervisor_site);
        tvSelfStatusBadge = view.findViewById(R.id.tv_self_status_badge);
        tvSelfTimeIn = view.findViewById(R.id.tv_self_time_in);
        tvSelfTimeOut = view.findViewById(R.id.tv_self_time_out);
        tvSelfProject = view.findViewById(R.id.tv_self_project);
        btnSelfTimeIn = view.findViewById(R.id.btn_self_time_in);
        btnSelfTimeOut = view.findViewById(R.id.btn_self_time_out);
        btnSelfMoveSite = view.findViewById(R.id.btn_self_move_site);
        progress = view.findViewById(R.id.progress_supervisor_self);
        skeletonSelfCardOverlay = view.findViewById(R.id.skeleton_self_card_overlay);
        llSupervisorSelfContent = view.findViewById(R.id.ll_supervisor_self_content);
        skeletonSupervisorHistoryOverlay = view.findViewById(R.id.skeleton_supervisor_history_overlay);

        View btnChangeSite = view.findViewById(R.id.btn_supervisor_change_site);
        if (btnChangeSite != null) {
            btnChangeSite.setOnClickListener(v -> launchLocationVerifyForSession());
        }

        // History Views Initialization
        spinnerHistoryDay = view.findViewById(R.id.spinner_supervisor_history_day);
        spinnerHistoryMonth = view.findViewById(R.id.spinner_supervisor_history_month);
        spinnerHistoryYear = view.findViewById(R.id.spinner_supervisor_history_year);
        tvHistoryStatTotal = view.findViewById(R.id.tv_supervisor_history_stat_total);
        tvHistoryStatActive = view.findViewById(R.id.tv_supervisor_history_stat_active);
        tvHistoryStatCompleted = view.findViewById(R.id.tv_supervisor_history_stat_completed);
        progressHistory = view.findViewById(R.id.progress_supervisor_history);
        llHistoryEmpty = view.findViewById(R.id.ll_supervisor_history_empty);
        tvHistoryEmptyMsg = view.findViewById(R.id.tv_supervisor_history_empty_msg);
        rvPastHistory = view.findViewById(R.id.rv_supervisor_past_history);

        // Move Site History Views Initialization
        tvMoveHistoryStatCount = view.findViewById(R.id.tv_move_history_stat_count);
        llMoveHistoryEmpty = view.findViewById(R.id.ll_move_history_empty);
        tvMoveHistoryEmptyMsg = view.findViewById(R.id.tv_move_history_empty_msg);
        rvSupervisorMoveHistory = view.findViewById(R.id.rv_supervisor_move_history);

        View btnHistoryRefresh = view.findViewById(R.id.btn_supervisor_history_refresh);
        if (btnHistoryRefresh != null) {
            btnHistoryRefresh.setOnClickListener(v -> {
                if (isAdded()) loadSupervisorHistoryData();
            });
        }
    }

    private void bindHeaderData() {
        if (userLocalStore != null) {
            User user = userLocalStore.getLoggedInUser();
            String val = user != null ? user.username : "";
            String[] val_list = UserLocalStore.parseUserInfo(val);
            if (val_list.length > 0 && !val_list[0].isEmpty()) {
                supervisorUid = val_list[0];
            }
            if (val_list.length > 2 && !val_list[2].isEmpty()) {
                supervisorName = val_list[2];
            }
        }
        Context ctx = getContext();
        if (ctx != null) {
            SessionManager sm = new SessionManager(ctx);
            supervisorEmpId = String.valueOf(sm.getEmpId());
            if (TextUtils.isEmpty(supervisorName) || "Supervisor".equalsIgnoreCase(supervisorName)) {
                String smName = sm.getUsername();
                if (!TextUtils.isEmpty(smName)) supervisorName = smName;
            }
        }

        if (tvSupervisorName != null) {
            tvSupervisorName.setText(!TextUtils.isEmpty(supervisorName) ? supervisorName : "Supervisor");
        }
        if (tvSupervisorEmpId != null) {
            tvSupervisorEmpId.setText("Supervisor ID: #" + (!TextUtils.isEmpty(supervisorUid) ? supervisorUid : "--"));
        }

        locationId = sessionPrefs != null ? sessionPrefs.getLocationId() : "";
        String siteName = sessionPrefs != null ? sessionPrefs.getProjectName() : "";
        if (TextUtils.isEmpty(siteName)) {
            siteName = projName;
        }

        if (tvSupervisorSite != null) {
            tvSupervisorSite.setText("Verified Site: " + (TextUtils.isEmpty(siteName) ? "Main Location" : siteName));
        }
    }

    private void setupHistoryDateSpinners() {
        Context context = getContext();
        if (context == null || spinnerHistoryDay == null || spinnerHistoryMonth == null || spinnerHistoryYear == null) return;

        isInitializingHistoryDateSpinners = true;

        Calendar cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Dubai"));
        int curDay = cal.get(Calendar.DAY_OF_MONTH);
        int curMonth = cal.get(Calendar.MONTH);
        int curYear = cal.get(Calendar.YEAR);

        List<String> days = new ArrayList<>();
        days.add("Day");
        for (int i = 1; i <= 31; i++) {
            days.add(String.format(Locale.US, "%02d", i));
        }

        List<String> months = new ArrayList<>();
        months.add("Month");
        String[] monthNames = new String[]{"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        for (String m : monthNames) {
            months.add(m);
        }

        List<String> years = new ArrayList<>();
        years.add("Year");
        for (int y = curYear - 2; y <= curYear + 1; y++) {
            years.add(String.valueOf(y));
        }

        ArrayAdapter<String> dayAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, days);
        dayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerHistoryDay.setAdapter(dayAdapter);

        ArrayAdapter<String> monthAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, months);
        monthAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerHistoryMonth.setAdapter(monthAdapter);

        ArrayAdapter<String> yearAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, years);
        yearAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerHistoryYear.setAdapter(yearAdapter);

        spinnerHistoryDay.setSelection(curDay);
        spinnerHistoryMonth.setSelection(curMonth + 1);
        int yearIndex = years.indexOf(String.valueOf(curYear));
        if (yearIndex >= 0) spinnerHistoryYear.setSelection(yearIndex);

        selHistoryDay = String.format(Locale.US, "%02d", curDay);
        selHistoryMonth = String.format(Locale.US, "%02d", curMonth + 1);
        selHistoryYear = String.valueOf(curYear);
        defaultHistoryTodayKey = selHistoryYear + "-" + selHistoryMonth + "-" + selHistoryDay;

        AdapterView.OnItemSelectedListener listener = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (isInitializingHistoryDateSpinners) return;
                updateSelectedHistoryDateValues();
                loadSupervisorHistoryData();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        };

        spinnerHistoryDay.setOnItemSelectedListener(listener);
        spinnerHistoryMonth.setOnItemSelectedListener(listener);
        spinnerHistoryYear.setOnItemSelectedListener(listener);

        isInitializingHistoryDateSpinners = false;
    }

    private void updateSelectedHistoryDateValues() {
        if (spinnerHistoryDay != null && spinnerHistoryDay.getSelectedItemPosition() > 0) {
            selHistoryDay = (String) spinnerHistoryDay.getSelectedItem();
        } else {
            selHistoryDay = "";
        }

        if (spinnerHistoryMonth != null && spinnerHistoryMonth.getSelectedItemPosition() > 0) {
            selHistoryMonth = String.format(Locale.US, "%02d", spinnerHistoryMonth.getSelectedItemPosition());
        } else {
            selHistoryMonth = "";
        }

        if (spinnerHistoryYear != null && spinnerHistoryYear.getSelectedItemPosition() > 0) {
            selHistoryYear = (String) spinnerHistoryYear.getSelectedItem();
        } else {
            selHistoryYear = "";
        }
    }

    public void refreshData() {
        if (!isAdded()) return;
        String latestTodayKey = SiteAccessGuard.getTodayDateKey();
        if (!TextUtils.isEmpty(defaultHistoryTodayKey) && !defaultHistoryTodayKey.equals(latestTodayKey)) {
            String currentSelectedKey = selHistoryYear + "-" + selHistoryMonth + "-" + selHistoryDay;
            if (currentSelectedKey.equals(defaultHistoryTodayKey)) {
                setupHistoryDateSpinners();
            } else {
                defaultHistoryTodayKey = latestTodayKey;
            }
        }
        bindHeaderData();
        loadSupervisorAttendanceData();
        loadSupervisorHistoryData();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getActivity() instanceof DashboardActivity) {
            ((DashboardActivity) getActivity()).updateToolbarTitle("Self Attendance");
        }
        refreshData();
    }

    @Override
    public void onDestroyView() {
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.stopPulse(skeletonSelfCardOverlay);
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.stopPulse(skeletonSupervisorHistoryOverlay);
        super.onDestroyView();
    }

    private AttendanceRecordModel currentSelfRecord = null;
    private MoveRecordModel currentActiveMoveRecord = null;

    private void loadSupervisorAttendanceData() {
        Context context = getContext();
        if (context == null || TextUtils.isEmpty(supervisorUid)) return;

        if (progress != null) progress.setVisibility(View.GONE);
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.showSkeleton(
                skeletonSelfCardOverlay, llSupervisorSelfContent);

        // Clear previous state on refresh to avoid duplicate or stale items
        if (moveHistoryAdapter != null) {
            moveHistoryAdapter.setItems(new ArrayList<>());
        }

        Calendar cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Dubai"));
        String selDay = String.format(Locale.US, "%02d", cal.get(Calendar.DAY_OF_MONTH));
        String selMonth = String.format(Locale.US, "%02d", cal.get(Calendar.MONTH) + 1);
        String selYear = String.valueOf(cal.get(Calendar.YEAR));

        SessionManager sm = new SessionManager(context);
        int uidVal = sm.getUid();
        if (uidVal <= 0) {
            try { uidVal = Integer.parseInt(supervisorUid); } catch (Exception ignored) {}
        }
        int empIdVal = sm.getEmpId();
        int deptIdVal = sm.getDeptId();
        int locIdVal = sm.getLocationId();

        Integer queryEmpId = (empIdVal > 0 && empIdVal != uidVal) ? empIdVal : null;

        ApiClient.getService().getSelfAttendance(uidVal, queryEmpId, deptIdVal > 0 ? deptIdVal : null, locIdVal > 0 ? locIdVal : null, selDay, selMonth, selYear, 0)
                .enqueue(new Callback<ManageAttendanceResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ManageAttendanceResponse> call, @NonNull Response<ManageAttendanceResponse> response) {
                        if (!isAdded()) return;
                        if (progress != null) progress.setVisibility(View.GONE);
                        ManageAttendanceResponse body = response.body();
                        if (body != null && body.isSuccess()) {
                            if (body.empid > 0) {
                                supervisorEmpId = String.valueOf(body.empid);
                                new SessionManager(context).setEmpId(body.empid);
                            }
                            applySelfAttendanceResponse(body);
                        } else {
                            fetchSupervisorAttendanceFallback(context, "");
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ManageAttendanceResponse> call, @NonNull Throwable t) {
                        if (!isAdded()) return;
                        fetchSupervisorAttendanceFallback(context, "");
                    }
                });
    }

    private void applySelfAttendanceResponse(ManageAttendanceResponse res) {
        if (!isAdded() || res == null) return;
        if (progress != null) progress.setVisibility(View.GONE);
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                skeletonSelfCardOverlay, llSupervisorSelfContent);

        // 1. Move/Shift records history & active move detection
        List<MoveRecordModel> moveList = new ArrayList<>();
        MoveRecordModel activeMove = null;
        String parentAttendanceDate = "";
        if (res.own_attendance != null) {
            parentAttendanceDate = !TextUtils.isEmpty(res.own_attendance.date) ? res.own_attendance.date
                    : !TextUtils.isEmpty(res.own_attendance.attendance_date) ? res.own_attendance.attendance_date
                    : !TextUtils.isEmpty(res.own_attendance.punch_date) ? res.own_attendance.punch_date
                    : !TextUtils.isEmpty(res.own_attendance.created_date) ? res.own_attendance.created_date : "";
        }
        if (TextUtils.isEmpty(parentAttendanceDate)) parentAttendanceDate = res.date;
        if (res.own_move_records != null) {
            String parentAttId = (res.own_attendance != null && res.own_attendance.attend_id > 0)
                    ? String.valueOf(res.own_attendance.attend_id)
                    : "";
            for (ManageAttendanceResponse.OwnMoveRecord mr : res.own_move_records) {
                String mAttId = (mr.attendance_id > 0) ? String.valueOf(mr.attendance_id) : parentAttId;
                int sNo = mr.shift_no > 0 ? mr.shift_no : (moveList.size() + 2);
                String moveDate = !TextUtils.isEmpty(mr.date) ? mr.date
                        : !TextUtils.isEmpty(mr.attendance_date) ? mr.attendance_date
                        : !TextUtils.isEmpty(mr.punch_date) ? mr.punch_date
                        : !TextUtils.isEmpty(mr.created_date) ? mr.created_date : parentAttendanceDate;
                MoveRecordModel m = new MoveRecordModel(
                        String.valueOf(mr.move_id),
                        mAttId,
                        String.valueOf(res.empid),
                        supervisorName,
                        mr.location_name != null ? mr.location_name : mr.projname,
                        mr.in_time,
                        mr.out_time,
                        mr.has_in,
                        mr.has_out,
                        mr.in_photo_url,
                        mr.out_photo_url,
                        sNo,
                        moveDate
                );
                m.setBreakMinutes(mr.break_hours);
                m.setLocationBreakHours(mr.location_break_hours);
                moveList.add(m);
                if (m.isActive() && (TextUtils.isEmpty(m.getDate())
                        || AttendanceRecordModel.isDateToday(m.getDate())) && activeMove == null) {
                    activeMove = m;
                }
            }
        }
        currentActiveMoveRecord = activeMove;

        // 2. Parse Shift 1 attendance
        String inTimeStr = "";
        String outTimeStr = "";
        boolean hasIn = false;
        boolean hasOut = false;
        String pStr = "";

        if (res.own_attendance != null) {
            inTimeStr = !TextUtils.isEmpty(res.own_attendance.timein) ? res.own_attendance.timein : res.own_attendance.in_time;
            outTimeStr = !TextUtils.isEmpty(res.own_attendance.timeout) ? res.own_attendance.timeout : res.own_attendance.out_time;
            hasIn = res.own_attendance.has_in || (!TextUtils.isEmpty(inTimeStr) && !"--".equals(inTimeStr) && !"--:--".equals(inTimeStr));
            hasOut = res.own_attendance.has_out || (!TextUtils.isEmpty(outTimeStr) && !"--".equals(outTimeStr) && !"--:--".equals(outTimeStr));
            pStr = !TextUtils.isEmpty(res.own_attendance.location_name) ? res.own_attendance.location_name : res.own_attendance.projname;
            if (TextUtils.isEmpty(pStr)) pStr = projName;

            String aId = (res.own_attendance.attend_id > 0) ? String.valueOf(res.own_attendance.attend_id) : "";
            String uId = String.valueOf(res.uid);
            String eId = String.valueOf(res.empid);
            String inPhoto = !TextUtils.isEmpty(res.own_attendance.in_photo_url) ? res.own_attendance.in_photo_url : "";
            String outPhoto = !TextUtils.isEmpty(res.own_attendance.out_photo_url) ? res.own_attendance.out_photo_url : "";

            if (hasIn || !TextUtils.isEmpty(inTimeStr)) {
                String recordDate = parentAttendanceDate;
                AttendanceRecordModel shift1Record = new AttendanceRecordModel(
                        aId,
                        uId,
                        eId,
                        !TextUtils.isEmpty(supervisorName) ? supervisorName : "Supervisor #" + supervisorUid,
                        pStr,
                        inTimeStr,
                        outTimeStr,
                        res.own_attendance.break_hours,
                        hasIn,
                        hasOut,
                        inPhoto,
                        outPhoto,
                        1,
                        recordDate
                );
                shift1Record.setLocationBreakHours(res.own_attendance.location_break_hours);
                currentSelfRecord = shift1Record;

                if (isHistoryDateToday()) {
                    List<AttendanceRecordModel> selfShift1List = new ArrayList<>();
                    selfShift1List.add(shift1Record);
                    if (historyAdapter != null) {
                        historyAdapter.setItems(selfShift1List);
                    }
                    updateHistoryUiStats(selfShift1List);
                }
            }
        } else {
            currentSelfRecord = null;
        }

        String attendanceDate = currentSelfRecord != null ? currentSelfRecord.getDate() : "";
        boolean isResponseToday = TextUtils.isEmpty(attendanceDate) || AttendanceRecordModel.isDateToday(attendanceDate);
        boolean isShift1Completed = hasIn && hasOut && isResponseToday;
        boolean isShift1Active = hasIn && !hasOut && isResponseToday;

        boolean hasCheckedInToday = (hasIn && isResponseToday) || (activeMove != null && activeMove.isActive());
        if (sessionPrefs != null) {
            sessionPrefs.saveSelfAttendanceStatus(hasCheckedInToday, isShift1Completed);
        }
        if (getActivity() instanceof DashboardActivity) {
            ((DashboardActivity) getActivity()).updateSelfBadge(!hasCheckedInToday);
        }

        // 3. UI and Button logic: Move to Another site shows ONLY after Shift 1 is completed and no active move
        if (activeMove != null && activeMove.isActive()) {
            // Shift 2 (or later) move is ACTIVE
            if (tvSelfTimeIn != null) tvSelfTimeIn.setText(formatTime(activeMove.getInTime()));
            if (tvSelfTimeOut != null) tvSelfTimeOut.setText(formatTime(activeMove.getOutTime()));
            String siteName = activeMove.getProjName();
            if (TextUtils.isEmpty(siteName)) siteName = "Moved Site";
            if (tvSelfProject != null) {
                tvSelfProject.setText("Project: " + siteName + " (Moved Site)");
            }

            if (tvSelfStatusBadge != null) {
                tvSelfStatusBadge.setText("ACTIVE (MOVED SITE)");
                tvSelfStatusBadge.setTextColor(Color.parseColor("#0077B6"));
            }

            if (btnSelfTimeIn != null) btnSelfTimeIn.setVisibility(View.GONE);
            if (btnSelfTimeOut != null) {
                btnSelfTimeOut.setVisibility(View.VISIBLE);
                btnSelfTimeOut.setEnabled(true);
                btnSelfTimeOut.setText("SELF MOVE OUT");
            }
            if (btnSelfMoveSite != null) btnSelfMoveSite.setVisibility(View.GONE);

        } else if (isShift1Active) {
            // Shift 1 is ACTIVE on main duty
            if (tvSelfTimeIn != null) tvSelfTimeIn.setText(formatTime(inTimeStr));
            if (tvSelfTimeOut != null) tvSelfTimeOut.setText("--:--");
            if (tvSelfProject != null) tvSelfProject.setText(!TextUtils.isEmpty(pStr) ? pStr : "--");

            if (tvSelfStatusBadge != null) {
                tvSelfStatusBadge.setText("ACTIVE ON DUTY");
                tvSelfStatusBadge.setTextColor(Color.parseColor("#0077B6"));
            }

            if (btnSelfTimeIn != null) btnSelfTimeIn.setVisibility(View.GONE);
            if (btnSelfTimeOut != null) {
                btnSelfTimeOut.setVisibility(View.VISIBLE);
                btnSelfTimeOut.setEnabled(true);
                btnSelfTimeOut.setText("SELF CHECK OUT");
            }
            // Move site button MUST BE GONE until shift 1 completed
            if (btnSelfMoveSite != null) btnSelfMoveSite.setVisibility(View.GONE);

        } else if (isShift1Completed) {
            // Shift 1 is COMPLETED! Now supervisor can move to another site for Shift 2
            if (tvSelfTimeIn != null) tvSelfTimeIn.setText(formatTime(inTimeStr));
            if (tvSelfTimeOut != null) tvSelfTimeOut.setText(formatTime(outTimeStr));
            if (tvSelfProject != null) tvSelfProject.setText(!TextUtils.isEmpty(pStr) ? pStr : "--");

            int completedShiftNo = moveList.isEmpty() ? 1 : (moveList.size() + 1);
            if (tvSelfStatusBadge != null) {
                tvSelfStatusBadge.setText("SHIFT " + completedShiftNo + " COMPLETED");
                tvSelfStatusBadge.setTextColor(Color.parseColor("#059669"));
            }

            if (btnSelfTimeIn != null) btnSelfTimeIn.setVisibility(View.GONE);
            if (btnSelfTimeOut != null) btnSelfTimeOut.setVisibility(View.GONE);
            // ONLY after Shift 1 is completed does the Move to Another Site button show!
            if (btnSelfMoveSite != null) {
                btnSelfMoveSite.setVisibility(View.VISIBLE);
                btnSelfMoveSite.setEnabled(true);
            }

        } else {
            // Shift 1 NOT CLOCKED IN yet
            if (tvSelfTimeIn != null) tvSelfTimeIn.setText("--:--");
            if (tvSelfTimeOut != null) tvSelfTimeOut.setText("--:--");
            String currentSite = !TextUtils.isEmpty(projName) ? projName : "--";
            if (tvSelfProject != null) tvSelfProject.setText(currentSite);

            if (tvSelfStatusBadge != null) {
                tvSelfStatusBadge.setText("NOT CLOCKED IN");
                tvSelfStatusBadge.setTextColor(Color.parseColor("#64748B"));
            }

            if (btnSelfTimeIn != null) {
                btnSelfTimeIn.setVisibility(View.VISIBLE);
                btnSelfTimeIn.setEnabled(true);
                btnSelfTimeIn.setText("SELF CHECK IN");
            }
            if (btnSelfTimeOut != null) btnSelfTimeOut.setVisibility(View.GONE);
            // Move site button MUST BE GONE by default!
            if (btnSelfMoveSite != null) btnSelfMoveSite.setVisibility(View.GONE);
        }

        // 4. Update Move History list
        if (isHistoryDateToday()) {
            if (moveHistoryAdapter != null) {
                moveHistoryAdapter.setItems(moveList);
            }
            updateMoveHistoryUiStats(moveList);
        }
    }

    private void fetchSupervisorAttendanceFallback(Context context, String currentUserName) {
        api.fetchFeed(context, supervisorUid, "all", "", "", "", new ManageAttendanceApi.FeedCallback() {
            @Override
            public void onSuccess(String userName, List<AllocatedProjectModel> projects, List<AttendanceRecordModel> attendanceRecords, List<MoveRecordModel> moveRecords) {
                if (!isAdded()) return;
                if (progress != null) progress.setVisibility(View.GONE);
                com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                        skeletonSelfCardOverlay, llSupervisorSelfContent);
                processSupervisorAttendanceFeed(!TextUtils.isEmpty(userName) ? userName : currentUserName, attendanceRecords, moveRecords);
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                if (progress != null) progress.setVisibility(View.GONE);
                com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                        skeletonSelfCardOverlay, llSupervisorSelfContent);
                updateSelfUiWithMovement(null, null);
            }
        });
    }

    private boolean isHistoryDateToday() {
        Calendar cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Dubai"));
        int curDay = cal.get(Calendar.DAY_OF_MONTH);
        int curMonth = cal.get(Calendar.MONTH) + 1;
        int curYear = cal.get(Calendar.YEAR);

        try {
            int selD = Integer.parseInt(selHistoryDay.trim());
            int selM = Integer.parseInt(selHistoryMonth.trim());
            int selY = Integer.parseInt(selHistoryYear.trim());
            return curDay == selD && curMonth == selM && curYear == selY;
        } catch (Exception e) {
            String curDayStr = String.format(Locale.US, "%02d", curDay);
            String curMonthStr = String.format(Locale.US, "%02d", curMonth);
            String curYearStr = String.valueOf(curYear);
            return (TextUtils.isEmpty(selHistoryDay) || curDayStr.equals(selHistoryDay))
                    && (TextUtils.isEmpty(selHistoryMonth) || curMonthStr.equals(selHistoryMonth))
                    && (TextUtils.isEmpty(selHistoryYear) || curYearStr.equals(selHistoryYear));
        }
    }

    private boolean isSupervisorSelfRecord(AttendanceRecordModel r) {
        if (r == null) return false;

        String sUid = supervisorUid != null ? supervisorUid.trim() : "";
        String sEmpId = supervisorEmpId != null ? supervisorEmpId.trim() : "";
        if (TextUtils.isEmpty(sEmpId) && getContext() != null) {
            sEmpId = String.valueOf(new SessionManager(getContext()).getEmpId());
        }

        String eId = r.getEmpId() != null ? r.getEmpId().trim() : "";
        String fName = r.getFirstName() != null ? r.getFirstName().trim().toLowerCase(java.util.Locale.US) : "";
        String sName = supervisorName != null ? supervisorName.trim().toLowerCase(java.util.Locale.US) : "";

        // Reject records belonging to other named workers (e.g. "Ajaz Ahmed", "Worker #38")
        if (!fName.isEmpty() && !fName.equals("worker") && !fName.equals("user") && !fName.equals("supervisor") && !fName.startsWith("worker #")) {
            boolean nameMatchesSupervisor = (!sName.isEmpty() && (fName.contains(sName) || sName.contains(fName)))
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

        // 2. Supervisor name match
        if (!fName.isEmpty()) {
            if (!sName.isEmpty() && (fName.contains(sName) || sName.contains(fName))) return true;
            if (fName.contains("gurdeep") || fName.contains("piara")) return true;
        }

        // 3. Fallback: eId match against supervisor uid (e.g. 141)
        if (!eId.isEmpty() && !"--".equals(eId) && !"null".equalsIgnoreCase(eId)) {
            if (!sUid.isEmpty() && !"0".equals(sUid) && eId.equalsIgnoreCase(sUid)) return true;
            try {
                if (!sUid.isEmpty() && !"0".equals(sUid) && Integer.parseInt(eId) == Integer.parseInt(sUid)) return true;
            } catch (Exception ignored) {}
        }

        return false;
    }

    private boolean isSupervisorSelfMoveRecord(MoveRecordModel r) {
        if (r == null || supervisorUid == null || supervisorUid.trim().isEmpty()) return false;
        String sUid = supervisorUid.trim();
        String sEmpId = supervisorEmpId != null ? supervisorEmpId.trim() : "";
        if (TextUtils.isEmpty(sEmpId) && getContext() != null) {
            sEmpId = String.valueOf(new SessionManager(getContext()).getEmpId());
        }

        String eId = r.getEmpId() != null ? r.getEmpId().trim() : "";
        String fName = r.getFirstName() != null ? r.getFirstName().trim().toLowerCase(java.util.Locale.US) : "";
        String sName = supervisorName != null ? supervisorName.trim().toLowerCase(java.util.Locale.US) : "";

        // Reject records belonging to other named workers
        if (!fName.isEmpty() && !fName.equals("worker") && !fName.equals("user") && !fName.equals("supervisor") && !fName.startsWith("worker #")) {
            boolean nameMatchesSupervisor = (!sName.isEmpty() && (fName.contains(sName) || sName.contains(fName)))
                    || fName.contains("gurdeep") || fName.contains("piara");
            if (!nameMatchesSupervisor) {
                return false;
            }
        }

        // 1. Check eId match against supervisorEmpId
        if (!eId.isEmpty() && !"--".equals(eId) && !"null".equalsIgnoreCase(eId)) {
            if (!sEmpId.isEmpty() && !"0".equals(sEmpId) && eId.equalsIgnoreCase(sEmpId)) return true;
            try {
                if (!sEmpId.isEmpty() && !"0".equals(sEmpId) && Integer.parseInt(eId) == Integer.parseInt(sEmpId)) return true;
            } catch (Exception ignored) {}
        }

        // 2. Check fName match against supervisorName
        if (!fName.isEmpty() && !sName.isEmpty() && (fName.contains(sName) || sName.contains(fName))) {
            return true;
        }
        if (!fName.isEmpty() && (fName.contains("gurdeep") || fName.contains("piara"))) {
            return true;
        }

        // 3. Fallback: Check eId match against supervisorUid
        if (!eId.isEmpty() && !"--".equals(eId) && !"null".equalsIgnoreCase(eId)) {
            if (!sUid.isEmpty() && !"0".equals(sUid) && eId.equalsIgnoreCase(sUid)) return true;
            try {
                if (!sUid.isEmpty() && !"0".equals(sUid) && Integer.parseInt(eId) == Integer.parseInt(sUid)) return true;
            } catch (Exception ignored) {}
        }

        return false;
    }


    private void processSupervisorAttendanceFeed(String userName, 
                                              List<AttendanceRecordModel> attendanceRecords, 
                                              List<MoveRecordModel> moveRecords) {
        if (progress != null) progress.setVisibility(View.GONE);
        // 1. Process main site attendance record
        AttendanceRecordModel selfRecord = null;
        if (attendanceRecords != null && !attendanceRecords.isEmpty()) {
            List<AttendanceRecordModel> supervisorRecords = new ArrayList<>();
            for (AttendanceRecordModel r : attendanceRecords) {
                if (isSupervisorSelfRecord(r)) {
                    supervisorRecords.add(r);
                }
            }
            if (!supervisorRecords.isEmpty()) {
                selfRecord = supervisorRecords.get(0);
                for (int i = 1; i < supervisorRecords.size(); i++) {
                    AttendanceRecordModel cand = supervisorRecords.get(i);
                    if (shouldPreferRecord(cand, selfRecord)) {
                        selfRecord = cand;
                    }
                }
            }
        }
        // 2. Process active supervisor move site record from feed
        MoveRecordModel feedActiveMove = null;
        if (moveRecords != null && !moveRecords.isEmpty()) {
            for (MoveRecordModel m : moveRecords) {
                if (m != null && isSupervisorSelfMoveRecord(m) && m.isActive()) {
                    feedActiveMove = m;
                    break;
                }
            }
        }
        currentSelfRecord = selfRecord;

        // Verify move status directly with api_get_move_employees.php
        verifyMoveStatusWithApi(selfRecord, feedActiveMove);
    }

    private void verifyMoveStatusWithApi(AttendanceRecordModel selfRecord, MoveRecordModel feedActiveMove) {
        Context context = getContext();
        if (context == null || TextUtils.isEmpty(supervisorUid)) {
            currentActiveMoveRecord = feedActiveMove;
            updateSelfUiWithMovement(selfRecord, feedActiveMove);
            return;
        }

        String locId = sessionPrefs != null ? sessionPrefs.getLocationId() : "";
        moveSiteApi.fetchMoveEmployees(context, "", locId, new MoveSiteApi.EmployeesCallback() {
            @Override
            public void onSuccess(List<MoveEmployeeModel> employees, String locationName, int readyCount, int movingCount) {
                if (!isAdded()) return;
                MoveRecordModel verifiedActiveMove = null;
                if (employees != null) {
                    for (MoveEmployeeModel emp : employees) {
                        if (emp != null && isSupervisorEmployeeMatch(emp.id) && emp.onMove) {
                            String mSiteName = !TextUtils.isEmpty(locationName) ? locationName : (feedActiveMove != null ? feedActiveMove.getProjName() : "Moved Site");
                            verifiedActiveMove = new MoveRecordModel(
                                    !TextUtils.isEmpty(emp.moveId) ? emp.moveId : (feedActiveMove != null ? feedActiveMove.getMoveId() : "1"),
                                    emp.id,
                                    !TextUtils.isEmpty(emp.firstName) ? emp.firstName : supervisorName,
                                    mSiteName,
                                    emp.timeInDisplay,
                                    emp.timeOutDisplay,
                                    true,
                                    false,
                                    emp.photoUrl,
                                    ""
                            );
                            break;
                        }
                    }
                }

                if (verifiedActiveMove != null) {
                    currentActiveMoveRecord = verifiedActiveMove;
                    updateSelfUiWithMovement(selfRecord, verifiedActiveMove);
                } else if (employees != null) {
                    currentActiveMoveRecord = null;
                    updateSelfUiWithMovement(selfRecord, null);
                } else {
                    currentActiveMoveRecord = feedActiveMove;
                    updateSelfUiWithMovement(selfRecord, feedActiveMove);
                }
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                currentActiveMoveRecord = feedActiveMove;
                updateSelfUiWithMovement(selfRecord, feedActiveMove);
            }
        });
    }

    private boolean isSupervisorEmployeeMatch(String empId) {
        if (empId == null || supervisorUid == null) return false;
        String eId = empId.trim();
        String sUid = supervisorUid.trim();
        if (!eId.isEmpty() && !sUid.isEmpty()) {
            if (eId.equalsIgnoreCase(sUid)) return true;
            try {
                if (Integer.parseInt(eId) == Integer.parseInt(sUid)) return true;
            } catch (Exception ignored) {}
        }
        if (!eId.isEmpty() && !supervisorName.isEmpty() && !"Worker".equalsIgnoreCase(eId)) {
            if (eId.equalsIgnoreCase(supervisorName.trim())) return true;
        }
        return false;
    }


    private boolean shouldPreferRecord(AttendanceRecordModel cand, AttendanceRecordModel current) {
        if (current == null) return true;
        if (cand == null) return false;

        boolean candActive = cand.isActive();
        boolean currActive = current.isActive();

        // If current is completed (has both IN and OUT), check if cand is an orphaned active record created at checkout time
        if (!currActive && candActive) {
            String currOut = current.getTimeOut() != null ? current.getTimeOut().trim() : "";
            String candIn = cand.getTimeIn() != null ? cand.getTimeIn().trim() : "";
            if (!currOut.isEmpty() && !candIn.isEmpty() && isTimeEqualOrClose(candIn, currOut)) {
                // cand is an orphaned active record created by checkout; prefer the true completed record
                return false;
            }
            return true;
        }

        if (!candActive && currActive) {
            String candOut = cand.getTimeOut() != null ? cand.getTimeOut().trim() : "";
            String currIn = current.getTimeIn() != null ? current.getTimeIn().trim() : "";
            if (!candOut.isEmpty() && !currIn.isEmpty() && isTimeEqualOrClose(currIn, candOut)) {
                return true;
            }
            return false;
        }

        // Both active or both completed: prefer higher attendId (latest record)
        try {
            long candId = Long.parseLong(cand.getAttendId());
            long currId = Long.parseLong(current.getAttendId());
            if (candId > currId) return true;
            if (candId < currId) return false;
        } catch (Exception ignored) {}

        // Fallback: prefer completed record over active record if cand is completed
        if (!candActive && currActive) return true;

        return false;
    }

    private boolean isTimeEqualOrClose(String time1, String time2) {
        if (time1 == null || time2 == null) return false;
        String t1 = time1.trim();
        String t2 = time2.trim();
        if (t1.isEmpty() || t2.isEmpty()) return false;
        if (t1.equalsIgnoreCase(t2)) return true;

        try {
            String formatted1 = formatTime(t1);
            String formatted2 = formatTime(t2);
            return formatted1.equalsIgnoreCase(formatted2);
        } catch (Exception ignored) {}

        return false;
    }

   private void updateSelfUiWithMovement(AttendanceRecordModel attendanceRecord, MoveRecordModel activeMove) {
    if (activeMove != null && activeMove.isActive()) {
        currentActiveMoveRecord = activeMove;
        if (tvSelfTimeIn != null) tvSelfTimeIn.setText(formatTime(activeMove.getInTime()));
        if (tvSelfTimeOut != null) tvSelfTimeOut.setText(formatTime(activeMove.getOutTime()));

        String siteName = activeMove.getProjName();
        if (TextUtils.isEmpty(siteName)) siteName = "Moved Site";
        if (tvSelfProject != null) {
            tvSelfProject.setText("Project: " + siteName + " (Moved Site)");
        }

        if (tvSelfStatusBadge != null) {
            tvSelfStatusBadge.setText("ACTIVE (MOVED SITE)");
            tvSelfStatusBadge.setBackgroundResource(R.drawable.bg_luxury_status_active);
            tvSelfStatusBadge.setTextColor(0xFFFFFFFF);
        }

        if (btnSelfTimeIn != null) btnSelfTimeIn.setVisibility(View.GONE);
        if (btnSelfTimeOut != null) {
            btnSelfTimeOut.setVisibility(View.VISIBLE);
            btnSelfTimeOut.setText("SELF MOVE OUT");
        }
        if (btnSelfMoveSite != null) btnSelfMoveSite.setVisibility(View.GONE);
        return;
    }

    currentActiveMoveRecord = null;
    if (btnSelfTimeOut != null) {
        btnSelfTimeOut.setText("SELF CHECK OUT");
    }
    updateSelfUi(attendanceRecord);
}

    private void performSupervisorMoveOut(MoveRecordModel record) {
        Context context = getContext();
        if (context == null || record == null || !isAdded()) return;

        if (record.isPastDate() || AttendanceRecordModel.isDateBeforeToday(selHistoryDay, selHistoryMonth, selHistoryYear)) {
            String d = (record.getDate() != null && !record.getDate().isEmpty()) ? record.getDate() : (selHistoryDay + "/" + selHistoryMonth + "/" + selHistoryYear);
            Toast.makeText(context, "Check-out restricted: Cannot check out a past site move from " + d, Toast.LENGTH_LONG).show();
            return;
        }

        SessionManager sm = new SessionManager(context);
        String sUid = String.valueOf(sm.getUid());
        if (sUid.equals("0")) sUid = getSupervisorUid();
        String sEmpId = String.valueOf(sm.getEmpId());
        if (sEmpId.equals("0")) sEmpId = sUid;

        String targetEmpId = !TextUtils.isEmpty(record.getEmpId()) ? record.getEmpId() : sEmpId;

        SessionPrefs session = new SessionPrefs(context);
        if (!session.isLocationSessionValid()) {
            Toast.makeText(context, "Location verification is required before marking move out.", Toast.LENGTH_LONG).show();
            Intent intent = new Intent(context, LocationVerifyActivity.class);
            intent.putExtra("IS_INITIAL_VERIFY", false);
            intent.putExtra("IS_CHANGE_SITE", false);
            intent.putExtra("AUTO_START_VERIFY", true);
            intent.putExtra("uid", sUid);
            intent.putExtra("empid", targetEmpId);
            intent.putExtra("pending_eid", targetEmpId);
            intent.putExtra("move_id", record.getMoveId());
            intent.putExtra("moveid", record.getMoveId());
            if (!TextUtils.isEmpty(record.getAttendanceId())) {
                intent.putExtra("attend_id", record.getAttendanceId());
                intent.putExtra("attendance_id", record.getAttendanceId());
            }
            intent.putExtra("type", "OUT");
            intent.putExtra("pending_action", "OUT");
            intent.putExtra("is_movement", true);
            startActivityForResult(intent, REQUEST_CODE_SELF_PUNCH);
            return;
        }

        String freshToken = session.issueFreshVerificationToken();
        String targetLocId = session.getLocationId();
        String pName = session.getProjectName();
        if (pName == null || pName.trim().isEmpty()) pName = record.getProjName();

        Intent intent = new Intent(context, LocationActivity.class);
        intent.putExtra("empid", targetEmpId);
        intent.putExtra("pending_eid", targetEmpId);
        intent.putExtra("move_id", record.getMoveId());
        intent.putExtra("moveid", record.getMoveId());
        if (!TextUtils.isEmpty(record.getAttendanceId())) {
            intent.putExtra("attend_id", record.getAttendanceId());
            intent.putExtra("attendance_id", record.getAttendanceId());
        }
        intent.putExtra("emp_name", !TextUtils.isEmpty(supervisorName) ? supervisorName : record.getFirstName());
        intent.putExtra("photo_url", record.getInPhotoUrl());
        intent.putExtra("type", "OUT");
        intent.putExtra("is_movement", true);
        intent.putExtra("uid", sUid);

        String projectCode = pName;
        if (projectCode != null && projectCode.contains(" - ")) {
            projectCode = projectCode.split(" - ")[0].trim();
        }
        if ("Verified Site".equalsIgnoreCase(projectCode)
                || com.app.fourscontracting.model.domain.AttendancePayload.isNumeric(projectCode)) projectCode = "";
        intent.putExtra("project_id", projectCode);
        intent.putExtra("project_code", projectCode);
        intent.putExtra("departmentid", projectCode);
        intent.putExtra("projname", projectCode);
        intent.putExtra("project_name", projectCode);
        intent.putExtra("locationid", targetLocId);
        intent.putExtra("location_id", targetLocId);
        intent.putExtra("loc_id", targetLocId);
        intent.putExtra("MATCHED_LOC_ID", targetLocId);
        intent.putExtra("dept_id", sm.getDeptId());
        intent.putExtra("VERIFIED", "true");
        intent.putExtra("VERIFICATION_TOKEN", freshToken);
        startActivityForResult(intent, REQUEST_CODE_SELF_PUNCH);
    }

    private void loadSupervisorHistoryData() {
        Context context = getContext();
        if (context == null || TextUtils.isEmpty(supervisorUid)) return;

        if (progressHistory != null) progressHistory.setVisibility(View.GONE);
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.showSkeleton(
                skeletonSupervisorHistoryOverlay, rvPastHistory, llHistoryEmpty);

        SessionManager sm = new SessionManager(context);
        int uidVal = sm.getUid();
        if (uidVal <= 0) {
            try { uidVal = Integer.parseInt(supervisorUid); } catch (Exception ignored) {}
        }
        int empIdVal = sm.getEmpId();
        int deptIdVal = sm.getDeptId();
        int locIdVal = sm.getLocationId();

        String day = !TextUtils.isEmpty(selHistoryDay) ? selHistoryDay : "";
        String month = !TextUtils.isEmpty(selHistoryMonth) ? selHistoryMonth : "";
        String year = !TextUtils.isEmpty(selHistoryYear) ? selHistoryYear : "";

        Integer queryEmpId = (empIdVal > 0 && empIdVal != uidVal) ? empIdVal : null;

        ApiClient.getService().getSelfAttendance(uidVal, queryEmpId, deptIdVal > 0 ? deptIdVal : null, locIdVal > 0 ? locIdVal : null, day, month, year, 0)
                .enqueue(new Callback<ManageAttendanceResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ManageAttendanceResponse> call, @NonNull Response<ManageAttendanceResponse> response) {
                        if (!isAdded()) return;
                        if (progressHistory != null) progressHistory.setVisibility(View.GONE);

                        ManageAttendanceResponse res = response.body();
                        if (res != null && res.isSuccess()) {
                            if (res.empid > 0) {
                                supervisorEmpId = String.valueOf(res.empid);
                                new SessionManager(context).setEmpId(res.empid);
                            }
                            populateSelfHistoryFromResponse(res);
                        } else {
                            loadSupervisorHistoryFallback();
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ManageAttendanceResponse> call, @NonNull Throwable t) {
                        if (!isAdded()) return;
                        loadSupervisorHistoryFallback();
                    }
                });
    }

    private void populateSelfHistoryFromResponse(ManageAttendanceResponse res) {
        if (!isAdded() || res == null) return;
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                skeletonSupervisorHistoryOverlay, rvPastHistory);

        String historyDate = (res != null && !TextUtils.isEmpty(res.date)) ? res.date : "";
        if (historyDate.isEmpty() && !TextUtils.isEmpty(selHistoryYear) && !TextUtils.isEmpty(selHistoryMonth) && !TextUtils.isEmpty(selHistoryDay)) {
            historyDate = String.format(Locale.US, "%s-%s-%s", selHistoryYear, selHistoryMonth, selHistoryDay);
        }

        List<AttendanceRecordModel> historyList = new ArrayList<>();
        if (res.own_attendance != null) {
            String inTimeStr = !TextUtils.isEmpty(res.own_attendance.timein) ? res.own_attendance.timein : res.own_attendance.in_time;
            String outTimeStr = !TextUtils.isEmpty(res.own_attendance.timeout) ? res.own_attendance.timeout : res.own_attendance.out_time;
            boolean hasIn = res.own_attendance.has_in || (!TextUtils.isEmpty(inTimeStr) && !"--".equals(inTimeStr));
            boolean hasOut = res.own_attendance.has_out || (!TextUtils.isEmpty(outTimeStr) && !"--".equals(outTimeStr));

            if (hasIn || !TextUtils.isEmpty(inTimeStr)) {
                String aId = (res.own_attendance.attend_id > 0) ? String.valueOf(res.own_attendance.attend_id) : "";
                String uId = String.valueOf(res.uid);
                String eId = String.valueOf(res.empid);
                String pStr = !TextUtils.isEmpty(res.own_attendance.location_name) ? res.own_attendance.location_name : res.own_attendance.projname;
                if (TextUtils.isEmpty(pStr)) pStr = projName;
                String inPhoto = !TextUtils.isEmpty(res.own_attendance.in_photo_url) ? res.own_attendance.in_photo_url : "";
                String outPhoto = !TextUtils.isEmpty(res.own_attendance.out_photo_url) ? res.own_attendance.out_photo_url : "";

                AttendanceRecordModel shift1Record = new AttendanceRecordModel(
                        aId,
                        uId,
                        eId,
                        !TextUtils.isEmpty(supervisorName) ? supervisorName : "Supervisor #" + supervisorUid,
                        pStr,
                        inTimeStr,
                        outTimeStr,
                        res.own_attendance.break_hours,
                        hasIn,
                        hasOut,
                        inPhoto,
                        outPhoto,
                        1,
                        historyDate
                );
                shift1Record.setLocationBreakHours(res.own_attendance.location_break_hours);
                historyList.add(shift1Record);
            }
        }

        List<MoveRecordModel> moveHistoryList = new ArrayList<>();
        if (res.own_move_records != null) {
            String parentAttId = (res.own_attendance != null && res.own_attendance.attend_id > 0)
                    ? String.valueOf(res.own_attendance.attend_id)
                    : "";
            for (ManageAttendanceResponse.OwnMoveRecord mr : res.own_move_records) {
                String mAttId = (mr.attendance_id > 0) ? String.valueOf(mr.attendance_id) : parentAttId;
                int sNo = mr.shift_no > 0 ? mr.shift_no : (moveHistoryList.size() + 2);
                MoveRecordModel moveRecord = new MoveRecordModel(
                        String.valueOf(mr.move_id),
                        mAttId,
                        String.valueOf(res.empid),
                        supervisorName,
                        mr.location_name != null ? mr.location_name : mr.projname,
                        mr.in_time,
                        mr.out_time,
                        mr.has_in,
                        mr.has_out,
                        mr.in_photo_url,
                        mr.out_photo_url,
                        sNo,
                        historyDate
                );
                moveRecord.setBreakMinutes(mr.break_hours);
                moveRecord.setLocationBreakHours(mr.location_break_hours);
                moveHistoryList.add(moveRecord);
            }
        }

        if (historyAdapter != null) {
            historyAdapter.setItems(historyList);
        }
        if (moveHistoryAdapter != null) {
            moveHistoryAdapter.setItems(moveHistoryList);
        }

        updateHistoryUiStats(historyList);
        updateMoveHistoryUiStats(moveHistoryList);
    }

    private void loadSupervisorHistoryFallback() {
        Context context = getContext();
        if (context == null || !isAdded()) return;
        if (progressHistory != null) progressHistory.setVisibility(View.GONE);
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.showSkeleton(
                skeletonSupervisorHistoryOverlay, rvPastHistory, llHistoryEmpty);

        String fallbackHistoryDate = (!TextUtils.isEmpty(selHistoryYear) && !TextUtils.isEmpty(selHistoryMonth) && !TextUtils.isEmpty(selHistoryDay))
                ? String.format(Locale.US, "%s-%s-%s", selHistoryYear, selHistoryMonth, selHistoryDay) : "";

        api.fetchFeed(context, supervisorUid, "all", selHistoryDay, selHistoryMonth, selHistoryYear, new ManageAttendanceApi.FeedCallback() {
            @Override
            public void onSuccess(String userName, List<AllocatedProjectModel> projects, List<AttendanceRecordModel> attendanceRecords, List<MoveRecordModel> moveRecords) {
                if (!isAdded()) return;
                if (progressHistory != null) progressHistory.setVisibility(View.GONE);
                com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                        skeletonSupervisorHistoryOverlay, rvPastHistory);

                List<AttendanceRecordModel> historyList = new ArrayList<>();
                if (attendanceRecords != null) {
                    for (AttendanceRecordModel r : attendanceRecords) {
                        if (isSupervisorSelfRecord(r)) {
                            // Skip envelope summary objects that lack actual punch times
                            if (TextUtils.isEmpty(r.getTimeIn()) && TextUtils.isEmpty(r.getTimeOut()) && !r.isHasIn() && !r.isHasOut()) {
                                continue;
                            }
                            String displayName = r.getFirstName();
                            if (TextUtils.isEmpty(displayName) || "User".equalsIgnoreCase(displayName.trim()) || "Worker".equalsIgnoreCase(displayName.trim())) {
                                displayName = !TextUtils.isEmpty(supervisorName) ? supervisorName : "Supervisor #" + supervisorUid;
                            }
                            String rDate = !TextUtils.isEmpty(r.getDate()) ? r.getDate() : fallbackHistoryDate;
                            AttendanceRecordModel historyRecord = new AttendanceRecordModel(
                                    r.getAttendId(),
                                    r.getUserId(),
                                    r.getEmpId(),
                                    displayName,
                                    r.getProjName(),
                                    r.getTimeIn(),
                                    r.getTimeOut(),
                                    r.getBreakMinutes(),
                                    r.isHasIn(),
                                    r.isHasOut(),
                                    r.getInPhotoUrl(),
                                    r.getOutPhotoUrl(),
                                    1,
                                    rDate
                            );
                            historyRecord.setLocationBreakHours(r.getLocationBreakHours());
                            historyList.add(historyRecord);
                        }
                    }
                }

                if (historyList.isEmpty() && isHistoryDateToday() && currentSelfRecord != null && (!TextUtils.isEmpty(currentSelfRecord.getTimeIn()) || currentSelfRecord.isHasIn())) {
                    historyList.add(currentSelfRecord);
                }

                List<MoveRecordModel> moveHistoryList = new ArrayList<>();
                if (moveRecords != null) {
                    for (MoveRecordModel m : moveRecords) {
                        if (m != null && isSupervisorSelfMoveRecord(m)) {
                            String displayName = m.getFirstName();
                            if (TextUtils.isEmpty(displayName) || "Worker".equalsIgnoreCase(displayName.trim()) || "User".equalsIgnoreCase(displayName.trim()) || "Supervisor".equalsIgnoreCase(displayName.trim())) {
                                displayName = !TextUtils.isEmpty(supervisorName) ? supervisorName : "Supervisor #" + supervisorUid;
                            }
                            String mDate = !TextUtils.isEmpty(m.getDate()) ? m.getDate() : fallbackHistoryDate;
                            moveHistoryList.add(new MoveRecordModel(
                                    m.getMoveId(),
                                    m.getAttendanceId(),
                                    m.getEmpId(),
                                    displayName,
                                    m.getProjName(),
                                    m.getInTime(),
                                    m.getOutTime(),
                                    m.isHasIn(),
                                    m.isHasOut(),
                                    m.getInPhotoUrl(),
                                    m.getOutPhotoUrl(),
                                    m.getShiftNo() > 0 ? m.getShiftNo() : (moveHistoryList.size() + 2),
                                    mDate
                            ));
                        }
                    }
                }

                if (historyAdapter != null) {
                    historyAdapter.setItems(historyList);
                }
                if (moveHistoryAdapter != null) {
                    moveHistoryAdapter.setItems(moveHistoryList);
                }

                updateHistoryUiStats(historyList);
                updateMoveHistoryUiStats(moveHistoryList);
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                if (progressHistory != null) progressHistory.setVisibility(View.GONE);
                com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                        skeletonSupervisorHistoryOverlay, rvPastHistory);
                if (historyAdapter != null) historyAdapter.setItems(new ArrayList<>());
                if (moveHistoryAdapter != null) moveHistoryAdapter.setItems(new ArrayList<>());
                updateHistoryUiStats(new ArrayList<>());
                updateMoveHistoryUiStats(new ArrayList<>());
            }
        });
    }

    private void updateHistoryUiStats(List<AttendanceRecordModel> records) {
        int total = records != null ? records.size() : 0;
        int activeCount = 0;
        int completedCount = 0;

        if (records != null) {
            for (AttendanceRecordModel r : records) {
                if (r.isActive()) {
                    activeCount++;
                } else {
                    completedCount++;
                }
            }
        }

        if (tvHistoryStatTotal != null) tvHistoryStatTotal.setText(String.valueOf(total));
        if (tvHistoryStatActive != null) tvHistoryStatActive.setText(String.valueOf(activeCount));
        if (tvHistoryStatCompleted != null) tvHistoryStatCompleted.setText(String.valueOf(completedCount));

        if (llHistoryEmpty != null) {
            if (total == 0) {
                llHistoryEmpty.setVisibility(View.VISIBLE);
                if (tvHistoryEmptyMsg != null) {
                    tvHistoryEmptyMsg.setText("No past attendance history found for the selected date.");
                }
            } else {
                llHistoryEmpty.setVisibility(View.GONE);
            }
        }
    }

    private void updateMoveHistoryUiStats(List<MoveRecordModel> moveRecords) {
        int total = moveRecords != null ? moveRecords.size() : 0;
        if (tvMoveHistoryStatCount != null) {
            tvMoveHistoryStatCount.setText(total + (total == 1 ? " MOVE" : " MOVES"));
        }

        if (llMoveHistoryEmpty != null) {
            if (total == 0) {
                llMoveHistoryEmpty.setVisibility(View.VISIBLE);
                if (tvMoveHistoryEmptyMsg != null) {
                    tvMoveHistoryEmptyMsg.setText("No move site records found for the selected date.");
                }
            } else {
                llMoveHistoryEmpty.setVisibility(View.GONE);
            }
        }
    }

    private void updateSelfUi(AttendanceRecordModel record) {
        if (record != null && (record.isHasIn() || (!TextUtils.isEmpty(record.getTimeIn()) && !"--".equals(record.getTimeIn())))) {
            String formattedIn = formatTime(record.getTimeIn());
            String formattedOut = formatTime(record.getTimeOut());

            if (tvSelfTimeIn != null) tvSelfTimeIn.setText(formattedIn);
            if (tvSelfTimeOut != null) tvSelfTimeOut.setText(formattedOut);

            String currentSite = record.getProjName();
            if (TextUtils.isEmpty(currentSite)) {
                currentSite = projName;
            }
            if (TextUtils.isEmpty(currentSite) && sessionPrefs != null) {
                currentSite = sessionPrefs.getProjectName();
            }
            if (tvSelfProject != null) {
                tvSelfProject.setText("Project: " + (TextUtils.isEmpty(currentSite) ? "Main Location" : currentSite));
            }

            boolean isCompleted = !record.isActive();
            if (tvSelfStatusBadge != null) {
                if (record.isActive()) {
                    tvSelfStatusBadge.setText("ACTIVE ON DUTY");
                    tvSelfStatusBadge.setBackgroundResource(R.drawable.bg_luxury_status_active);
                    tvSelfStatusBadge.setTextColor(0xFFFFFFFF);
                } else {
                    tvSelfStatusBadge.setText("SHIFT 1 COMPLETED");
                    tvSelfStatusBadge.setBackgroundResource(R.drawable.bg_luxury_status_completed);
                    tvSelfStatusBadge.setTextColor(0xFFFFFFFF);
                }
            }

            if (btnSelfTimeIn != null) btnSelfTimeIn.setVisibility(View.GONE);
            if (btnSelfTimeOut != null) btnSelfTimeOut.setVisibility(record.isActive() ? View.VISIBLE : View.GONE);
            if (btnSelfMoveSite != null) btnSelfMoveSite.setVisibility(isCompleted ? View.VISIBLE : View.GONE);
        } else {
            if (tvSelfTimeIn != null) tvSelfTimeIn.setText("--:--");
            if (tvSelfTimeOut != null) tvSelfTimeOut.setText("--:--");
            String currentSite = projName;
            if (TextUtils.isEmpty(currentSite) && sessionPrefs != null) {
                currentSite = sessionPrefs.getProjectName();
            }
            if (tvSelfProject != null) {
                tvSelfProject.setText("Project: " + (TextUtils.isEmpty(currentSite) ? "Main Location" : currentSite));
            }
            if (tvSelfStatusBadge != null) {
                tvSelfStatusBadge.setText("NOT CLOCKED IN");
                tvSelfStatusBadge.setBackgroundResource(R.drawable.bg_top_header_pill);
                tvSelfStatusBadge.setTextColor(0xFF0284C7);
            }

            if (btnSelfTimeIn != null) btnSelfTimeIn.setVisibility(View.VISIBLE);
            if (btnSelfTimeOut != null) btnSelfTimeOut.setVisibility(View.GONE);
            if (btnSelfMoveSite != null) btnSelfMoveSite.setVisibility(View.GONE);
        }
    }

    private String formatTime(String rawTime) {
        if (rawTime == null || rawTime.trim().isEmpty() || "--".equals(rawTime.trim()) || "--:--".equals(rawTime.trim())
                || "00:00:00".equals(rawTime.trim()) || "00.00.00".equals(rawTime.trim()) || "00:00".equals(rawTime.trim()) || "null".equalsIgnoreCase(rawTime.trim())) {
            return "--:--";
        }
        if (rawTime.toLowerCase().contains("am") || rawTime.toLowerCase().contains("pm")) {
            return rawTime;
        }
        try {
            java.text.SimpleDateFormat inFormat = new java.text.SimpleDateFormat("HH:mm:ss", Locale.US);
            java.util.Date date = inFormat.parse(rawTime);
            if (date != null) {
                java.text.SimpleDateFormat outFormat = new java.text.SimpleDateFormat("hh:mm a", Locale.US);
                return outFormat.format(date);
            }
        } catch (Exception ignored) {
            try {
                java.text.SimpleDateFormat inFormat = new java.text.SimpleDateFormat("HH:mm", Locale.US);
                java.util.Date date = inFormat.parse(rawTime);
                if (date != null) {
                    java.text.SimpleDateFormat outFormat = new java.text.SimpleDateFormat("hh:mm a", Locale.US);
                    return outFormat.format(date);
                }
            } catch (Exception ignored2) {}
        }
        return rawTime;
    }

    private String getSupervisorUid() {
        if (!TextUtils.isEmpty(supervisorUid) && !"--".equals(supervisorUid.trim())) {
            return supervisorUid;
        }
        if (userLocalStore != null) {
            User user = userLocalStore.getLoggedInUser();
            String val = user != null ? user.username : "";
            String[] val_list = UserLocalStore.parseUserInfo(val);
            if (val_list.length > 0 && !TextUtils.isEmpty(val_list[0])) {
                supervisorUid = val_list[0];
                return supervisorUid;
            }
        }
        return supervisorUid != null ? supervisorUid : "";
    }

    private void performSelfPunch(String punchType) {
        Context context = getContext();
        if (context == null) return;

        if ("OUT".equalsIgnoreCase(punchType)) {
            if (currentSelfRecord != null && currentSelfRecord.isPastDate()) {
                String d = !TextUtils.isEmpty(currentSelfRecord.getDate()) ? currentSelfRecord.getDate() : "previous date";
                Toast.makeText(context, "Check-out restricted: Cannot check out an attendance from a previous date (" + d + "). Check-out must be completed on the same date as check-in.", Toast.LENGTH_LONG).show();
                return;
            }
        }

        SessionManager sm = new SessionManager(context);
        String sUid = String.valueOf(sm.getUid());
        if (sUid.equals("0")) sUid = getSupervisorUid();
        String sEmpId = String.valueOf(sm.getEmpId());
        if (sEmpId.equals("0")) sEmpId = sUid;

        boolean isCheckout = "OUT".equalsIgnoreCase(punchType);
        String selfAttendId = (isCheckout && currentSelfRecord != null
                && !TextUtils.isEmpty(currentSelfRecord.getAttendId()))
                ? currentSelfRecord.getAttendId() : "";

        if (!sessionPrefs.isLocationSessionValid()) {
            Toast.makeText(context, AppMessages.SUPERVISOR_LOCATION_REQUIRED, Toast.LENGTH_LONG).show();
            launchLocationVerifyForSessionWithAction(punchType, sEmpId, selfAttendId);
            return;
        }

        // Location session is verified — issue a fresh token & open LocationActivity (camera & photo capture submit screen)
        String freshToken = sessionPrefs.issueFreshVerificationToken();

        Intent intent = new Intent(context, com.app.fourscontracting.controller.location.LocationActivity.class);
        intent.putExtra("empid", sEmpId);
        intent.putExtra("uid", sUid);
        intent.putExtra("emp_name", !TextUtils.isEmpty(supervisorName) ? supervisorName : "Supervisor");
        intent.putExtra("type", punchType);
        if (isCheckout && currentSelfRecord != null && !TextUtils.isEmpty(currentSelfRecord.getDate())) {
            intent.putExtra("attend_date", currentSelfRecord.getDate());
        }
        if (!TextUtils.isEmpty(selfAttendId)) {
            intent.putExtra("attend_id", selfAttendId);
            intent.putExtra("attendance_id", selfAttendId);
            intent.putExtra("id", selfAttendId);
        }
        String boq = sessionPrefs != null ? sessionPrefs.getBoqName() : "";
        String pName = !TextUtils.isEmpty(boq) ? boq : (!TextUtils.isEmpty(projName) ? projName : (sessionPrefs != null ? sessionPrefs.getProjectName() : ""));
        if (pName != null && pName.contains(" - ")) {
            pName = pName.split(" - ")[0].trim();
        }
        if ("Verified Site".equalsIgnoreCase(pName)
                || com.app.fourscontracting.model.domain.AttendancePayload.isNumeric(pName)) pName = "";
        String targetLocId = !TextUtils.isEmpty(locationId) ? locationId : sessionPrefs.getLocationId();
        if ("0".equals(targetLocId)) targetLocId = "";
        intent.putExtra("project_id", pName);
        intent.putExtra("project_code", pName);
        intent.putExtra("departmentid", pName);
        intent.putExtra("projname", pName);
        intent.putExtra("project_name", pName);
        intent.putExtra("locationid", targetLocId);
        intent.putExtra("location_id", targetLocId);
        intent.putExtra("loc_id", targetLocId);
        intent.putExtra("MATCHED_LOC_ID", targetLocId);
        intent.putExtra("dept_id", sm.getDeptId());
        intent.putExtra("VERIFIED", "true");
        intent.putExtra("VERIFICATION_TOKEN", freshToken);
        startActivityForResult(intent, REQUEST_CODE_SELF_PUNCH);
    }

    private void launchLocationVerifyForSessionWithAction(String punchType, String targetEmpId) {
        launchLocationVerifyForSessionWithAction(punchType, targetEmpId, "");
    }

    private void launchLocationVerifyForSessionWithAction(String punchType, String targetEmpId, String attendId) {
        Context ctx = getContext();
        if (!isAdded() || ctx == null || LocationVerifyActivity.isVerificationActive()) return;
        SessionManager sm = new SessionManager(ctx);
        String sUid = String.valueOf(sm.getUid());
        if (sUid.equals("0")) sUid = getSupervisorUid();
        String sEmpId = !TextUtils.isEmpty(targetEmpId) ? targetEmpId : String.valueOf(sm.getEmpId());

        Intent intent = new Intent(ctx, LocationVerifyActivity.class);
        intent.putExtra("IS_INITIAL_VERIFY", false);
        intent.putExtra("IS_CHANGE_SITE", false);
        intent.putExtra("AUTO_START_VERIFY", true);
        intent.putExtra("uid", sUid);
        intent.putExtra("empid", sEmpId);
        intent.putExtra("pending_eid", sEmpId);
        intent.putExtra("type", punchType);
        intent.putExtra("pending_action", punchType);
        if (attendId != null && !attendId.isEmpty()) {
            intent.putExtra("attend_id", attendId);
            intent.putExtra("attendance_id", attendId);
        }
        startActivityForResult(intent, REQUEST_CODE_SELF_PUNCH);
    }

    private void performSelfMove() {
        if (LocationVerifyActivity.isVerificationActive()) return;
        Context context = getContext();
        if (context == null) return;

        SessionManager sm = new SessionManager(context);
        String sUid = String.valueOf(sm.getUid());
        if (sUid.equals("0")) sUid = getSupervisorUid();
        String sEmpId = String.valueOf(sm.getEmpId());
        if (sEmpId.equals("0")) sEmpId = sUid;

        String selfAttendId = (currentSelfRecord != null && !TextUtils.isEmpty(currentSelfRecord.getAttendId()))
                ? currentSelfRecord.getAttendId() : "";

        Intent intent = new Intent(context, LocationVerifyActivity.class);
        intent.putExtra("uid", sUid);
        intent.putExtra("empid", sEmpId);
        intent.putExtra("pending_eid", sEmpId);
        intent.putExtra("emp_name", !TextUtils.isEmpty(supervisorName) ? supervisorName : "Supervisor");
        intent.putExtra("type", "MOVE");
        intent.putExtra("pending_action", "MOVE");
        intent.putExtra("is_movement", true);
        if (!TextUtils.isEmpty(selfAttendId)) {
            intent.putExtra("attend_id", selfAttendId);
            intent.putExtra("attendance_id", selfAttendId);
            intent.putExtra("id", selfAttendId);
        }
        intent.putExtra("selected_project_id", projId);
        intent.putExtra("projname", projName);
        intent.putExtra("AUTO_START_VERIFY", false);
        intent.putExtra("IS_INITIAL_VERIFY", false);
        startActivityForResult(intent, REQUEST_CODE_SELF_PUNCH);
    }

    private void launchLocationVerifyForSession() {
        Context ctx = getContext();
        if (!isAdded() || ctx == null || LocationVerifyActivity.isVerificationActive()) return;
        Intent intent = new Intent(ctx, LocationVerifyActivity.class);
        intent.putExtra("IS_INITIAL_VERIFY", true);
        intent.putExtra("IS_CHANGE_SITE", true);
        intent.putExtra("AUTO_START_VERIFY", false);
        intent.putExtra("uid", getSupervisorUid());
        startActivityForResult(intent, REQUEST_CODE_SELF_PUNCH);
    }

    @Override
    public void onBreakClicked(AttendanceRecordModel record) {
        showBreakStatusDialog(record);
    }

    @Override
    public void onPhotoClicked(String photoUrl) {
        showLightboxDialog(photoUrl);
    }

    @Override
    public void onMoveOutClicked(MoveRecordModel record) {
        if (record != null && record.isActive()) {
            if (record.isPastDate() || AttendanceRecordModel.isDateBeforeToday(selHistoryDay, selHistoryMonth, selHistoryYear)) {
                String d = (record.getDate() != null && !record.getDate().isEmpty()) ? record.getDate() : (selHistoryDay + "/" + selHistoryMonth + "/" + selHistoryYear);
                Toast.makeText(getContext(), "Check-out restricted: Cannot check out a past site move from " + d, Toast.LENGTH_LONG).show();
                return;
            }
            performSupervisorMoveOut(record);
        }
    }

    /**
     * Resolves the supervisor's employee ID for self attendance actions, preferring
     * the explicit employee ID over the account UID when they differ.
     */
    public static String resolveSelfEmployeeId(AttendanceRecordModel record, String supervisorEmpId,
                                               int sessionEmpId, String supervisorUid) {
        String uidClean = supervisorUid != null ? supervisorUid.trim() : "";
        String knownEmpId = isValidNonZeroId(supervisorEmpId) ? supervisorEmpId.trim()
                : (sessionEmpId > 0 ? String.valueOf(sessionEmpId) : "");
        String recEmpId = record != null && record.getEmpId() != null ? record.getEmpId().trim() : "";

        if (isValidNonZeroId(recEmpId)) {
            if (!recEmpId.equalsIgnoreCase(uidClean) || knownEmpId.isEmpty()) {
                return recEmpId;
            }
        }
        if (!knownEmpId.isEmpty()) {
            return knownEmpId;
        }
        return uidClean;
    }

    private static boolean isValidNonZeroId(String val) {
        if (val == null) return false;
        String t = val.trim();
        return !t.isEmpty() && !"0".equals(t) && !"--".equals(t) && !"null".equalsIgnoreCase(t);
    }

    @Override
    public void onTimeOutClicked(AttendanceRecordModel record) {
        Context context = getContext();
        if (context == null || record == null || !isAdded()) return;

        if (record.isPastDate() || AttendanceRecordModel.isDateBeforeToday(selHistoryDay, selHistoryMonth, selHistoryYear)) {
            String d = (record.getDate() != null && !record.getDate().isEmpty()) ? record.getDate() : (selHistoryDay + "/" + selHistoryMonth + "/" + selHistoryYear);
            Toast.makeText(context, "Check-out restricted: Cannot check out an attendance from a previous date (" + d + "). Check-out must be completed on the same date as check-in.", Toast.LENGTH_LONG).show();
            return;
        }

        String sUid = getSupervisorUid();
        String targetWorkerId = "";
        if (isSupervisorSelfRecord(record)) {
            int sessionEmpId = new SessionManager(context).getEmpId();
            targetWorkerId = resolveSelfEmployeeId(record, supervisorEmpId, sessionEmpId, sUid);
        } else {
            targetWorkerId = com.app.fourscontracting.controller.labour.ManageAttendanceFragment.resolveTargetWorkerId(record, sUid);
        }

        if (TextUtils.isEmpty(targetWorkerId) || "--".equals(targetWorkerId.trim())) {
            Toast.makeText(context, "Employee ID is missing for this attendance record.", Toast.LENGTH_LONG).show();
            return;
        }

        if (sessionPrefs == null) sessionPrefs = new SessionPrefs(context);
        if (!sessionPrefs.isLocationSessionValid()) {
            Toast.makeText(context, AppMessages.SUPERVISOR_LOCATION_REQUIRED, Toast.LENGTH_LONG).show();
            launchLocationVerifyForSessionWithAction("OUT", targetWorkerId, record.getAttendId());
            return;
        }

        String freshToken = sessionPrefs.issueFreshVerificationToken();
        String targetLocId = sessionPrefs.getLocationId();
        String targetProjName = sessionPrefs.getBoqName();
        if (TextUtils.isEmpty(targetProjName)) targetProjName = sessionPrefs.getProjectName();
        if (TextUtils.isEmpty(targetProjName)) targetProjName = record.getProjName();
        String projectCode = targetProjName;
        if (projectCode != null && projectCode.contains(" - ")) {
            projectCode = projectCode.split(" - ")[0].trim();
        }
        if ("Verified Site".equalsIgnoreCase(projectCode)
                || com.app.fourscontracting.model.domain.AttendancePayload.isNumeric(projectCode)) projectCode = "";

        Intent intent = new Intent(context, com.app.fourscontracting.controller.location.LocationActivity.class);
        intent.putExtra("empid", targetWorkerId);
        intent.putExtra("pending_eid", targetWorkerId);
        if (record.getAttendId() != null && !record.getAttendId().isEmpty()) {
            intent.putExtra("attend_id", record.getAttendId());
            intent.putExtra("attendance_id", record.getAttendId());
            intent.putExtra("id", record.getAttendId());
        }
        intent.putExtra("attend_date", (record.getDate() != null && !record.getDate().isEmpty()) ? record.getDate() : (selHistoryYear + "-" + selHistoryMonth + "-" + selHistoryDay));
        intent.putExtra("emp_name", record.getFirstName());
        intent.putExtra("photo_url", record.getInPhotoUrl());
        intent.putExtra("type", "OUT");
        intent.putExtra("uid", getSupervisorUid());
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
        startActivityForResult(intent, REQUEST_CODE_SELF_PUNCH);
    }

    private void showBreakStatusDialog(AttendanceRecordModel record) {
        Context context = getContext();
        android.app.Activity act = getActivity();
        if (!isAdded() || context == null || act == null || act.isFinishing() || act.isDestroyed() || record == null) return;

        Dialog dialog = new Dialog(context);
        dialog.setContentView(R.layout.dialog_break_status);

        CheckBox cbBreak = dialog.findViewById(R.id.cb_took_break);
        View btnCancel = dialog.findViewById(R.id.btn_cancel_break);
        View btnSave = dialog.findViewById(R.id.btn_save_break);

        boolean currentBreak = record.getBreakMinutes() > 0;
        if (cbBreak != null) {
            cbBreak.setChecked(currentBreak);
        }

        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> dialog.dismiss());
        }

        if (btnSave != null && cbBreak != null) {
            btnSave.setOnClickListener(v -> {
                if (!isAdded() || getContext() == null) {
                    dialog.dismiss();
                    return;
                }
                boolean isChecked = cbBreak.isChecked();
                btnSave.setEnabled(false);
                api.updateBreakStatus(getContext(), record.getAttendId(), isChecked, getSupervisorUid(),
                        new ManageAttendanceApi.BreakUpdateCallback() {
                    @Override
                    public void onSuccess(int updatedBreakMinutes) {
                        if (!isAdded() || getContext() == null) return;
                        btnSave.setEnabled(true);
                        dialog.dismiss();
                        record.setBreakMinutes(updatedBreakMinutes);
                        if (historyAdapter != null) {
                            historyAdapter.notifyDataSetChanged();
                        }
                        Toast.makeText(getContext(), "Break status updated successfully", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(String message) {
                        if (!isAdded() || getContext() == null) return;
                        btnSave.setEnabled(true);
                        if (message != null) {
                            Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            });
        }

        if (!isAdded() || getActivity() == null || getActivity().isFinishing() || getActivity().isDestroyed()) return;
        dialog.show();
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

        if (!isAdded() || getActivity() == null || getActivity().isFinishing() || getActivity().isDestroyed()) return;
        dialog.show();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_SELF_PUNCH || requestCode == 1005) {
            if (resultCode == android.app.Activity.RESULT_OK) {
                SiteAccessGuard.clearTodayAttendanceRecords();
            }
            bindHeaderData();
            loadSupervisorAttendanceData();
            loadSupervisorHistoryData();
        }
    }
}
