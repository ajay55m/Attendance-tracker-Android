package com.app.fourscontracting.controller.dashboard;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.app.fourscontracting.R;
import com.app.fourscontracting.model.session.SessionPrefs;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.session.UserLocalStore;

import java.util.Calendar;
import java.util.Locale;

public class HomeFragment extends Fragment {

    private UserLocalStore userLocalStore;
    private SessionPrefs sessionPrefs;

    private TextView tvUserId;
    private TextView tvSiteName;
    private Spinner spinnerLeaveType;
    private TextView tvStartDate;
    private TextView tvEndDate;
    private EditText etLeaveReason;
    private Button btnSubmitRequest;
    private View skeletonHomeOverlay;
    private View llHomeContent;

    private String selectedStartDate = "";
    private String selectedEndDate = "";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        userLocalStore = new UserLocalStore(requireContext());
        sessionPrefs = new SessionPrefs(requireContext());

        tvUserId = view.findViewById(R.id.tv_home_user_id);
        tvSiteName = view.findViewById(R.id.tv_home_site_name);
        spinnerLeaveType = view.findViewById(R.id.spinner_leave_type);
        tvStartDate = view.findViewById(R.id.tv_start_date);
        tvEndDate = view.findViewById(R.id.tv_end_date);
        etLeaveReason = view.findViewById(R.id.et_leave_reason);
        btnSubmitRequest = view.findViewById(R.id.btn_submit_leave_request);
        skeletonHomeOverlay = view.findViewById(R.id.skeleton_home_overlay);
        llHomeContent = view.findViewById(R.id.ll_home_content);

        bindUserData();
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.hideSkeleton(
                skeletonHomeOverlay, llHomeContent);
        setupLeaveCategories();
        setupDatePickers(view);

        if (btnSubmitRequest != null) {
            btnSubmitRequest.setText("LEAVE SERVICE COMING SOON");
            btnSubmitRequest.setEnabled(false);
            btnSubmitRequest.setOnClickListener(null);
        }
    }

    @Override
    public void onDestroyView() {
        com.app.fourscontracting.view.helper.SkeletonPlaceholderHelper.stopPulse(skeletonHomeOverlay);
        super.onDestroyView();
    }

    private void bindUserData() {
        User user = userLocalStore.getLoggedInUser();
        String val = user != null ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        String uid = val_list.length > 0 ? val_list[0] : "--";

        if (tvUserId != null) {
            tvUserId.setText("ID: #" + uid);
        }

        String pName = sessionPrefs.getProjectName();
        if (TextUtils.isEmpty(pName)) {
            pName = userLocalStore.getLoggedInUserProject().projectname;
        }
        if (tvSiteName != null) {
            tvSiteName.setText(TextUtils.isEmpty(pName) ? "Verified Site" : pName);
        }
    }

    private void setupLeaveCategories() {
        if (spinnerLeaveType == null) return;
        String[] categories = {"-- Select Category --", "Casual Leave", "Sick Leave", "Annual Leave", "Emergency Leave"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, categories);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerLeaveType.setAdapter(adapter);
    }

    private void setupDatePickers(View root) {
        View btnStart = root.findViewById(R.id.btn_select_start_date);
        View btnEnd = root.findViewById(R.id.btn_select_end_date);

        if (btnStart != null) {
            btnStart.setOnClickListener(v -> pickDate(true));
        }
        if (btnEnd != null) {
            btnEnd.setOnClickListener(v -> pickDate(false));
        }
    }

    private void pickDate(boolean isStart) {
        android.content.Context ctx = getContext();
        android.app.Activity act = getActivity();
        if (!isAdded() || ctx == null || act == null || act.isFinishing() || act.isDestroyed()) return;
        Calendar cal = Calendar.getInstance();
        DatePickerDialog dialog = new DatePickerDialog(
                ctx,
                (view, year, month, dayOfMonth) -> {
                    String formatted = String.format(Locale.US, "%02d/%02d/%d", dayOfMonth, month + 1, year);
                    if (isStart) {
                        selectedStartDate = formatted;
                        if (tvStartDate != null) tvStartDate.setText(formatted);
                    } else {
                        selectedEndDate = formatted;
                        if (tvEndDate != null) tvEndDate.setText(formatted);
                    }
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
        );
        dialog.show();
    }

    private void submitLeaveRequest() {
        android.content.Context ctx = getContext();
        if (!isAdded() || ctx == null) return;
        Toast.makeText(ctx, "Leave requests are not available yet because the HRMS leave API is not connected.",
                Toast.LENGTH_LONG).show();
    }

    public void refreshData() {
        if (isAdded() && userLocalStore != null && sessionPrefs != null) {
            bindUserData();
        }
    }
}