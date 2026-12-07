package com.app.fourscontracting.controller.dashboard;


import com.app.fourscontracting.AppActivity;
import com.app.fourscontracting.R;
import com.app.fourscontracting.controller.labour.SettingFragment;
import com.app.fourscontracting.model.api.MySingleton;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.entity.UserProject;
import com.app.fourscontracting.model.session.SessionPrefs;
import com.app.fourscontracting.model.session.UserLocalStore;
import com.app.fourscontracting.view.helper.BlueprintGridDrawable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;

import android.content.res.Configuration;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.NetworkInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import android.graphics.Color;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationView;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.widget.ViewFlipper;
import com.google.android.material.card.MaterialCardView;

import com.android.volley.AuthFailureError;
import com.android.volley.Request;
import com.android.volley.toolbox.JsonObjectRequest;
import com.android.volley.toolbox.StringRequest;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * 100% Native Java Main Application Dashboard Activity.
 * Replaces legacy WebviewActivity with native fragment container & Volley REST API integration.
 */
public class DashboardActivity extends AppActivity {
    private AppBarConfiguration mAppBarConfiguration;
    private ValueAnimator glowAnimator;
    UserLocalStore userLocalStore;
    private LinearLayout noInternetBar;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private android.content.BroadcastReceiver connectivityReceiver;
    private MaterialCardView networkAlertCard;
    private MaterialCardView offlineSyncCard;
    private TextView tvOfflineSyncMessage;
    private TextView btnOfflineSyncNow;
    private ImageView ivNetworkAlertIcon;
    private TextView tvNetworkAlertMessage;
    private TextView tvNetworkAlertClose;
    private android.os.Handler networkAlertHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable hideNetworkAlertRunnable;
    private Runnable networkLostRunnable;
    private boolean wasOffline = false;

    private boolean isActivityDestroyedOrFinishing() {
        return isFinishing() || isDestroyed();
    }

    private void updateConnectivityUI() {
        if (isActivityDestroyedOrFinishing()) return;
        boolean available = isNetworkAvailable();
        if (!available) {
            wasOffline = true;
            showNetworkAlert(false);
        } else {
            if (wasOffline) {
                wasOffline = false;
                showNetworkAlert(true);
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dashboard);

        userLocalStore = new UserLocalStore(this);

        // Flush offline attendance punches when shell opens
        try {
            new com.app.fourscontracting.model.api.AttendanceRepository(this).flushQueue(result ->
                    runOnUiThread(() -> {
                        if (!isActivityDestroyedOrFinishing()) {
                            refreshPendingSyncBanner();
                        }
                    }));
        } catch (Exception ignored) {
        }

        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);

        // Define the callback that listens for network changes
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                super.onAvailable(network);
                // Back online - Hide the pulse alert
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isActivityDestroyedOrFinishing()) return;
                        updateConnectivityUI();
                        try {
                            new com.app.fourscontracting.model.api.AttendanceRepository(DashboardActivity.this).flushQueue(result ->
                                    runOnUiThread(() -> {
                                        if (!isActivityDestroyedOrFinishing()) {
                                            refreshPendingSyncBanner();
                                        }
                                    }));
                        } catch (Exception ignored) {
                        }
                    }
                });
            }

            @Override
            public void onLost(@NonNull Network network) {
                super.onLost(network);
                // Connection lost - Trigger pulsing alert
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isActivityDestroyedOrFinishing()) return;
                        if (networkLostRunnable != null) {
                            networkAlertHandler.removeCallbacks(networkLostRunnable);
                        }
                        networkLostRunnable = new Runnable() {
                            @Override
                            public void run() {
                                if (!isActivityDestroyedOrFinishing()) {
                                    updateConnectivityUI();
                                }
                            }
                        };
                        networkAlertHandler.postDelayed(networkLostRunnable, 100);
                    }
                });
            }

            @Override
            public void onUnavailable() {
                super.onUnavailable();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!isActivityDestroyedOrFinishing()) {
                            updateConnectivityUI();
                        }
                    }
                });
            }
        };

        setupNetworkAlertView();
        checkInitialNetworkState();
        setupProjectSpinner();
        fetchAssignedProjectsFromServer();

        User user = userLocalStore.getLoggedInUser();
        final String val = (user != null && user.username != null) ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayShowTitleEnabled(false);
        }
        DrawerLayout drawer = findViewById(R.id.drawer_layout);
        NavigationView navigationView = findViewById(R.id.nav_view);

        mAppBarConfiguration = new AppBarConfiguration.Builder(
                R.id.nav_profile, R.id.nav_supervisor_attendance, R.id.nav_manage_attendance, R.id.nav_move_site, R.id.nav_manage_move_site)
                .setOpenableLayout(drawer)
                .build();
        androidx.navigation.fragment.NavHostFragment navHostFragment = (androidx.navigation.fragment.NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        NavController navController = navHostFragment != null ? navHostFragment.getNavController() : Navigation.findNavController(this, R.id.nav_host_fragment);
        NavigationUI.setupActionBarWithNavController(this, navController, mAppBarConfiguration);
        NavigationUI.setupWithNavController(navigationView, navController);

        final ViewFlipper titleFlipper = findViewById(R.id.title_flipper);
        final TextView toolbarTitle = findViewById(R.id.toolbar_title);
        final TextView headerGreeting = findViewById(R.id.headerGreeting);
        final TextView headerUserName = findViewById(R.id.headerUserName);

        final String rawName = (val_list.length > 2 && !val_list[2].isEmpty()) ? val_list[2] : "User";
        String capitalized = rawName;
        if (capitalized != null && !capitalized.isEmpty()) {
            capitalized = capitalized.substring(0, 1).toUpperCase() + capitalized.substring(1);
        }
        final String displayName = capitalized;
        final String displayUid = val_list.length > 0 ? val_list[0] : "";
        final String displayIdText = "Emp ID: #" + displayUid;

        final BottomNavigationView bottom_nav_view = findViewById(R.id.bottom_nav_view);
        NavigationUI.setupWithNavController(bottom_nav_view, navController);

        navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
            if (bottom_nav_view != null) {
                bottom_nav_view.getMenu().setGroupCheckable(0, true, true);
            }

            if (destination.getId() == R.id.nav_profile) {
                if (titleFlipper != null) {
                    titleFlipper.setDisplayedChild(0); // Show greeting
                }
                if (headerGreeting != null) {
                    headerGreeting.setText(getGreetingWish() + ",");
                }
                if (headerUserName != null) {
                    headerUserName.setText(displayName + " 👋");
                }
            } else {
                if (titleFlipper != null) {
                    titleFlipper.setDisplayedChild(1); // Show title
                }
                if (toolbarTitle != null) {
                    if (destination.getId() == R.id.nav_move_site) {
                        toolbarTitle.setText("Move Site");
                    } else if (destination.getId() == R.id.nav_manage_move_site) {
                        toolbarTitle.setText("Manage Move Site");
                    } else if (destination.getId() == R.id.nav_manage_attendance) {
                        toolbarTitle.setText("Manage Attendance");
                    } else if (destination.getId() == R.id.nav_supervisor_attendance) {
                        toolbarTitle.setText("Self Attendance");
                    } else {
                        toolbarTitle.setText(destination.getLabel());
                    }
                }
            }
        });

        handleIntent(getIntent());

        // Apply faint 3% engineering blueprint grid pattern globally
        View contentMainRoot = findViewById(R.id.content_main_root);
        if (contentMainRoot != null) {
            contentMainRoot.setBackground(new BlueprintGridDrawable(8));
        }

        // Update Sidebar
        View headerView = navigationView.getHeaderView(0);
        if (headerView != null) {
            TextView navName = headerView.findViewById(R.id.sidebar_user_name);
            TextView navId = headerView.findViewById(R.id.sidebar_user_id);
            if (navName != null) navName.setText(displayName);
            if (navId != null) navId.setText(displayIdText);
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
    }

    @Override
    public boolean onSupportNavigateUp() {
        androidx.navigation.fragment.NavHostFragment navHostFragment = (androidx.navigation.fragment.NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        NavController navController = navHostFragment != null ? navHostFragment.getNavController() : Navigation.findNavController(this, R.id.nav_host_fragment);
        return NavigationUI.navigateUp(navController, mAppBarConfiguration)
                || super.onSupportNavigateUp();
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
    }

    private void handleIntent(Intent intent) {
        if (intent != null) {
            if (intent.hasExtra("destination_id")) {
                int destId = intent.getIntExtra("destination_id", R.id.nav_profile);
                BottomNavigationView bottom_nav_view = findViewById(R.id.bottom_nav_view);
                if (bottom_nav_view != null) {
                    bottom_nav_view.setSelectedItemId(destId);
                }
            }
            if (intent.getBooleanExtra("attendance_submitted", false)) {
                intent.putExtra("attendance_submitted", false);
                com.app.fourscontracting.model.domain.SiteAccessGuard.clearTodayAttendanceRecords();
                refreshActiveFragment();
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (connectivityManager != null && networkCallback != null) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    connectivityManager.registerDefaultNetworkCallback(networkCallback);
                } else {
                    NetworkRequest networkRequest = new NetworkRequest.Builder()
                            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                            .build();
                    connectivityManager.registerNetworkCallback(networkRequest, networkCallback);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        if (connectivityReceiver == null) {
            connectivityReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isActivityDestroyedOrFinishing()) {
                                updateConnectivityUI();
                            }
                        }
                    });
                }
            };
            try {
                registerReceiver(connectivityReceiver, new android.content.IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
            } catch (Exception ignored) {}
        }

        updateConnectivityUI();
        refreshPendingSyncBanner();
        SessionPrefs sp = new SessionPrefs(this);
        updateManageBadge(sp.getActiveManageCount());
        if (sp.hasSelfStatusCheckedToday()) {
            updateSelfBadge(!sp.isSelfClockedInToday());
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {}
        }
        if (connectivityReceiver != null) {
            try {
                unregisterReceiver(connectivityReceiver);
            } catch (Exception ignored) {}
            connectivityReceiver = null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        networkAlertHandler.removeCallbacksAndMessages(null);
    }

    private void checkInitialNetworkState() {
        boolean isOnline = isNetworkAvailable();
        if (!isOnline) {
            wasOffline = true;
            showNetworkAlert(false);
        } else {
            wasOffline = false;
        }
    }

    private void setupNetworkAlertView() {
        networkAlertCard = findViewById(R.id.networkAlertCard);
        offlineSyncCard = findViewById(R.id.offlineSyncCard);
        tvOfflineSyncMessage = findViewById(R.id.tvOfflineSyncMessage);
        btnOfflineSyncNow = findViewById(R.id.btnOfflineSyncNow);
        ivNetworkAlertIcon = findViewById(R.id.ivNetworkAlertIcon);
        tvNetworkAlertMessage = findViewById(R.id.tvNetworkAlertMessage);
        tvNetworkAlertClose = findViewById(R.id.tvNetworkAlertClose);

        if (btnOfflineSyncNow != null) {
            btnOfflineSyncNow.setOnClickListener(v -> triggerOfflineQueueSync());
        }

        if (tvNetworkAlertClose != null) {
            tvNetworkAlertClose.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (isNetworkAvailable()) {
                        wasOffline = false;
                        showNetworkAlert(true);
                        triggerOfflineQueueSync();
                    } else {
                        retriggerNetworkAlertIn();
                    }
                }
            });
        }
    }

    private void refreshPendingSyncBanner() {
        if (offlineSyncCard == null) {
            offlineSyncCard = findViewById(R.id.offlineSyncCard);
            tvOfflineSyncMessage = findViewById(R.id.tvOfflineSyncMessage);
            btnOfflineSyncNow = findViewById(R.id.btnOfflineSyncNow);
            if (btnOfflineSyncNow != null) {
                btnOfflineSyncNow.setOnClickListener(v -> triggerOfflineQueueSync());
            }
        }
        if (offlineSyncCard == null) return;

        int pending = new com.app.fourscontracting.model.api.AttendanceRepository(this).pendingCount();
        if (pending > 0) {
            offlineSyncCard.setVisibility(View.VISIBLE);
            if (tvOfflineSyncMessage != null) {
                tvOfflineSyncMessage.setText(pending == 1
                        ? "1 offline punch waiting to sync"
                        : pending + " offline punches waiting to sync");
            }
            if (btnOfflineSyncNow != null) {
                btnOfflineSyncNow.setEnabled(true);
                btnOfflineSyncNow.setText("SYNC NOW");
            }
        } else {
            offlineSyncCard.setVisibility(View.GONE);
        }
    }

    private void triggerOfflineQueueSync() {
        if (!isNetworkAvailable()) {
            Toast.makeText(this, "No internet connection to sync offline punches", Toast.LENGTH_SHORT).show();
            return;
        }
        if (btnOfflineSyncNow != null) {
            btnOfflineSyncNow.setEnabled(false);
            btnOfflineSyncNow.setText("SYNCING...");
        }
        new com.app.fourscontracting.model.api.AttendanceRepository(this).flushQueue(result ->
                runOnUiThread(() -> {
                    if (isActivityDestroyedOrFinishing()) return;
                    int remaining = new com.app.fourscontracting.model.api.AttendanceRepository(DashboardActivity.this).pendingCount();
                    refreshPendingSyncBanner();
                    if (remaining == 0 && result != null && result.success && !result.queuedOffline) {
                        Toast.makeText(DashboardActivity.this, "All offline punches synced", Toast.LENGTH_SHORT).show();
                        refreshActiveFragment();
                    }
                }));
    }

    private void retriggerNetworkAlertIn() {
        if (networkAlertCard == null) return;
        final float screenWidth = getResources().getDisplayMetrics().widthPixels;
        networkAlertCard.animate()
                .translationX(-screenWidth)
                .setDuration(150)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!isActivityDestroyedOrFinishing() && networkAlertCard != null) {
                            networkAlertCard.setTranslationX(-screenWidth);
                            networkAlertCard.animate()
                                    .translationX(0f)
                                    .alpha(1f)
                                    .setDuration(320)
                                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f))
                                    .start();
                        }
                    }
                })
                .start();
    }

    private void showNetworkAlert(boolean isOnline) {
        if (networkAlertCard == null) {
            setupNetworkAlertView();
        }
        if (networkAlertCard == null) return;

        if (hideNetworkAlertRunnable != null) {
            networkAlertHandler.removeCallbacks(hideNetworkAlertRunnable);
        }

        if (isOnline) {
            // --- ONLINE STATE: "We are back..." (Dark Emerald Green #0B381D) ---
            networkAlertCard.setCardBackgroundColor(Color.parseColor("#0B381D"));
            if (ivNetworkAlertIcon != null) {
                ivNetworkAlertIcon.setImageResource(R.drawable.ic_bhim_online_check);
            }
            if (tvNetworkAlertMessage != null) {
                tvNetworkAlertMessage.setText("We are back...");
            }

            animateNetworkAlertIn();

            hideNetworkAlertRunnable = new Runnable() {
                @Override
                public void run() {
                    if (!isActivityDestroyedOrFinishing()) {
                        animateNetworkAlertOut();
                    }
                }
            };
            networkAlertHandler.postDelayed(hideNetworkAlertRunnable, 3000);
        } else {
            // --- OFFLINE STATE: "You're offline right now" (Dark Crimson Red #450A0A) ---
            networkAlertCard.setCardBackgroundColor(Color.parseColor("#450A0A"));
            if (ivNetworkAlertIcon != null) {
                ivNetworkAlertIcon.setImageResource(R.drawable.ic_bhim_offline_alert);
            }
            if (tvNetworkAlertMessage != null) {
                tvNetworkAlertMessage.setText("You're offline right now");
            }

            animateNetworkAlertIn();
        }
    }

    private void animateNetworkAlertIn() {
        if (networkAlertCard == null) return;
        if (networkAlertCard.getVisibility() != View.VISIBLE) {
            networkAlertCard.setVisibility(View.VISIBLE);
            networkAlertCard.setAlpha(0f);

            // Sudden Left-to-Right entrance animation with Overshoot
            float screenWidth = getResources().getDisplayMetrics().widthPixels;
            networkAlertCard.setTranslationX(-screenWidth);
            networkAlertCard.setTranslationY(0f);

            networkAlertCard.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(320)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f))
                    .start();
        }
    }

    private void animateNetworkAlertOut() {
        if (networkAlertCard == null) return;
        if (networkAlertCard.getVisibility() == View.VISIBLE) {
            float screenWidth = getResources().getDisplayMetrics().widthPixels;

            networkAlertCard.animate()
                    .alpha(0f)
                    .translationX(screenWidth)
                    .setDuration(280)
                    .setInterpolator(new android.view.animation.AccelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (!isActivityDestroyedOrFinishing() && networkAlertCard != null) {
                                networkAlertCard.setVisibility(View.GONE);
                                networkAlertCard.setTranslationX(0f);
                            }
                        }
                    })
                    .start();
        }
    }

    private boolean isNetworkAvailable() {
        if (connectivityManager == null) return false;
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                Network activeNet = connectivityManager.getActiveNetwork();
                if (activeNet == null) return false;
                NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(activeNet);
                return capabilities != null &&
                        (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                         capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
            } else {
                NetworkInfo activeNetworkInfo = connectivityManager.getActiveNetworkInfo();
                return activeNetworkInfo != null && activeNetworkInfo.isConnected();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private String getGreetingWish() {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if (hour < 12) {
            return "Good Morning";
        } else if (hour < 16) {
            return "Good Afternoon";
        } else {
            return "Good Evening";
        }
    }



    public void navigateToTab(int destId) {
        BottomNavigationView bottomNav = findViewById(R.id.bottom_nav_view);
        if (bottomNav != null) {
            bottomNav.setSelectedItemId(destId);
        }
    }

    public void updateManageBadge(int activeCount) {
        if (isActivityDestroyedOrFinishing()) return;
        new SessionPrefs(this).saveActiveManageCount(activeCount);
        BottomNavigationView bottomNav = findViewById(R.id.bottom_nav_view);
        if (bottomNav == null) return;
        if (activeCount > 0) {
            com.google.android.material.badge.BadgeDrawable badge =
                    bottomNav.getOrCreateBadge(R.id.nav_manage_attendance);
            badge.setVisible(true);
            badge.setNumber(activeCount);
            badge.setBackgroundColor(Color.parseColor("#D97706"));
            badge.setBadgeTextColor(Color.WHITE);
        } else {
            bottomNav.removeBadge(R.id.nav_manage_attendance);
        }
    }

    public void updateSelfBadge(boolean needsSelfCheckIn) {
        if (isActivityDestroyedOrFinishing()) return;
        BottomNavigationView bottomNav = findViewById(R.id.bottom_nav_view);
        if (bottomNav == null) return;
        if (needsSelfCheckIn) {
            com.google.android.material.badge.BadgeDrawable badge =
                    bottomNav.getOrCreateBadge(R.id.nav_supervisor_attendance);
            badge.clearNumber();
            badge.setVisible(true);
            badge.setBackgroundColor(Color.parseColor("#EF4444"));
        } else {
            bottomNav.removeBadge(R.id.nav_supervisor_attendance);
        }
    }

    private void refreshActiveFragment() {
        androidx.navigation.fragment.NavHostFragment navHostFragment = (androidx.navigation.fragment.NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        if (navHostFragment != null) {
            java.util.List<androidx.fragment.app.Fragment> fragments = navHostFragment.getChildFragmentManager().getFragments();
            for (androidx.fragment.app.Fragment fragment : fragments) {
                if (fragment != null && fragment.isVisible()) {
                    if (fragment instanceof SettingFragment) {
                        ((SettingFragment) fragment).refreshList();
                    } else if (fragment instanceof com.app.fourscontracting.controller.move.MoveSiteFragment) {
                        ((com.app.fourscontracting.controller.move.MoveSiteFragment) fragment).refreshList();
                    } else if (fragment instanceof com.app.fourscontracting.controller.move.ManageMoveSiteFragment) {
                        ((com.app.fourscontracting.controller.move.ManageMoveSiteFragment) fragment).refreshList();
                    } else if (fragment instanceof com.app.fourscontracting.controller.labour.ManageAttendanceFragment) {
                        ((com.app.fourscontracting.controller.labour.ManageAttendanceFragment) fragment).refreshList();
                    } else if (fragment instanceof com.app.fourscontracting.controller.dashboard.HomeFragment) {
                        ((com.app.fourscontracting.controller.dashboard.HomeFragment) fragment).refreshData();
                    } else if (fragment instanceof com.app.fourscontracting.controller.dashboard.SlideshowFragment) {
                        ((com.app.fourscontracting.controller.dashboard.SlideshowFragment) fragment).refreshData();
                    } else if (fragment instanceof com.app.fourscontracting.controller.labour.SupervisorAttendanceFragment) {
                        ((com.app.fourscontracting.controller.labour.SupervisorAttendanceFragment) fragment).refreshData();
                    }
                }
            }
        }
    }

    public void updateToolbarTitle(String newTitle) {
        final TextView toolbarTitle = findViewById(R.id.toolbar_title);
        if (toolbarTitle != null) {
            toolbarTitle.setText(newTitle);
            toolbarTitle.setAlpha(0f);
            toolbarTitle.animate().alpha(1f).setDuration(300).start();
        }
    }

    private void setupProjectSpinner() {
        User user = userLocalStore.getLoggedInUser();
        final String val = (user != null && user.username != null) ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);

        if (val_list.length >= 4 && val_list[3] != null && !val_list[3].isEmpty()) {
            List<String> cleanList = new ArrayList<>();
            for (String p : val_list[3].split(",")) {
                String trimmed = p.trim();
                if (!trimmed.isEmpty() && !SessionPrefs.isStaleLegacyProject(trimmed)) {
                    cleanList.add(trimmed);
                }
            }
            if (cleanList.isEmpty()) return;
            String[] project_list = cleanList.toArray(new String[0]);
            int spinnerResId = getResources().getIdentifier("spinner", "id", getPackageName());
            if (spinnerResId == 0) return;
            Spinner projectSpinner = findViewById(spinnerResId);
            if (projectSpinner != null) {
                ArrayAdapter<String> adapter = new ArrayAdapter<String>(DashboardActivity.this, android.R.layout.simple_spinner_item, project_list);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                projectSpinner.setAdapter(adapter);

                projectSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                        if (view != null && view instanceof TextView) {
                            ((TextView) view).setTextColor(Color.WHITE);
                        }
                        if (parent != null && parent.getItemAtPosition(position) != null) {
                            String value = parent.getItemAtPosition(position).toString();
                            UserProject user = new UserProject(value);
                            SharedPreferences settings = PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
                            SharedPreferences.Editor editor = settings.edit();
                            editor.putString("projectname", value);
                            userLocalStore.storeUserProjectData(user);

                            String code = value;
                            if (code.contains(" - ")) {
                                code = code.split(" - ")[0].trim();
                            }
                            new SessionPrefs(DashboardActivity.this).saveProject(code, value, "");
                        }
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                });
            }
        }
    }

    private void fetchAssignedProjectsFromServer() {
        User user = userLocalStore.getLoggedInUser();
        final String val = (user != null && user.username != null) ? user.username : "";
        String[] val_list = UserLocalStore.parseUserInfo(val);
        String uid = val_list.length > 0 ? val_list[0] : "";

        if (uid.isEmpty()) {
            return;
        }

        String url = com.app.fourscontracting.model.api.ApiConfig.GET_PROJECTS + "?uid=" + uid;

        JsonObjectRequest request = new JsonObjectRequest(Request.Method.GET, url, null,
            response -> {
                if (isActivityDestroyedOrFinishing() || response == null) return;
                try {
                    String status = response.optString("status", "");
                    if ("success".equalsIgnoreCase(status)) {
                        JSONArray array = response.optJSONArray("projects");
                        if (array == null) return;
                        List<String> newProjectsList = new ArrayList<>();
                        java.util.Set<String> seen = new java.util.HashSet<>();
                        for (int i = 0; i < array.length(); i++) {
                            JSONObject projObj = array.optJSONObject(i);
                            if (projObj == null) continue;
                            String code = projObj.optString("project_code", projObj.optString("projname", ""));
                            if (code.isEmpty() || SessionPrefs.isStaleLegacyProject(code)) continue;
                            if (seen.contains(code.toLowerCase())) continue;
                            seen.add(code.toLowerCase());
                            String desc = projObj.optString("project_description", "");

                            JSONArray boqsArray = projObj.optJSONArray("boq");
                            if (boqsArray == null) {
                                boqsArray = projObj.optJSONArray("boqs");
                            }
                            String boqDetail = "";
                            if (boqsArray != null && boqsArray.length() > 0) {
                                JSONObject firstBoq = boqsArray.optJSONObject(0);
                                if (firstBoq != null) {
                                    String bName = firstBoq.optString("boq_name", "").trim();
                                    if (!bName.isEmpty()) {
                                        boqDetail = bName;
                                    }
                                }
                            }

                            // display the "boq_name" only in the dropdown name
                            String displayName = !boqDetail.isEmpty() ? boqDetail : code;
                            newProjectsList.add(displayName);
                        }
                        
                        userLocalStore.updateAssignedProjects(newProjectsList, DashboardActivity.this);
                        setupProjectSpinner();
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            },
            error -> error.printStackTrace()
        );

        request.setRetryPolicy(new com.android.volley.DefaultRetryPolicy(
                12000, 1, com.android.volley.DefaultRetryPolicy.DEFAULT_BACKOFF_MULT
        ));
        MySingleton.getmInstance(this).addToRequestque(request);
    }
}
