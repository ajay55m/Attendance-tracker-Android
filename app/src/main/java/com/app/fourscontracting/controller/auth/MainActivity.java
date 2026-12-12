package com.app.fourscontracting.controller.auth;

import com.app.fourscontracting.model.session.SessionManager;
import com.app.fourscontracting.AppActivity;
import com.app.fourscontracting.R;
import com.app.fourscontracting.controller.dashboard.DashboardActivity;
import com.app.fourscontracting.controller.service.FcmMessagingService;
import com.app.fourscontracting.model.api.MySingleton;
import com.app.fourscontracting.model.entity.LoginResponse;
import com.app.fourscontracting.model.entity.User;
import com.app.fourscontracting.model.session.UserLocalStore;
import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.view.View;
import android.view.Menu;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.android.volley.AuthFailureError;
import com.android.volley.NetworkResponse;
import com.android.volley.Request;
import com.android.volley.Response;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.StringRequest;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.messaging.FirebaseMessaging;

import java.util.HashMap;
import java.util.Map;

public class MainActivity extends AppActivity {

    private AppBarConfiguration mAppBarConfiguration;

    private String someVariable;

    LocationManager locationManager;
    private LinearLayout lv;
    private LinearLayout noInternetBar;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    UserLocalStore userLocalStore;
    String value = "";
    boolean doubleBackToExitPressedOnce = false;
    String app_server_url = com.app.fourscontracting.model.api.ApiConfig.SUBADMIN_LOGIN;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        if (android.os.Build.VERSION.SDK_INT >= 33) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(this,
                    android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                androidx.core.app.ActivityCompat.requestPermissions(this,
                        new String[] { android.Manifest.permission.POST_NOTIFICATIONS }, 101);
            }
        }

        userLocalStore = new UserLocalStore(this);
        FcmMessagingService.fetchAndSaveToken(this);

        checkAppVersion();

        noInternetBar = findViewById(R.id.noInternetBar);
        Button btnRetry = findViewById(R.id.btnRetry);

        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);

        // Define the callback that listens for network changes
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                super.onAvailable(network);
                // Back online - Hide the bar
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (noInternetBar != null && isNetworkAvailable()) {
                            noInternetBar.setVisibility(View.GONE);
                        }
                    }
                });
            }

            @Override
            public void onLost(@NonNull Network network) {
                super.onLost(network);
                // Connection lost - Show the bar
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (noInternetBar != null && !isNetworkAvailable()) {
                            noInternetBar.setVisibility(View.VISIBLE);
                        }
                    }
                });
            }
        };

        // Retry Button Logic
        if (btnRetry != null) {
            btnRetry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (noInternetBar != null && isNetworkAvailable()) {
                        noInternetBar.setVisibility(View.GONE);
                    }
                }
            });
        }

        // Initial Check when app starts
        if (noInternetBar != null && !isNetworkAvailable()) {
            noInternetBar.setVisibility(View.VISIBLE);
        }

        final EditText mUsername = (EditText) findViewById(R.id.username);
        final EditText mPassword = (EditText) findViewById(R.id.password);

        Button mBtn = (Button) findViewById(R.id.loginbtn);
        mBtn.setOnClickListener(new View.OnClickListener() {

            @Override
            public void onClick(View v) {
                if (authenticate() == false) {
                    if (!mUsername.getText().toString().isEmpty() && !mPassword.getText().toString().isEmpty()) {
                        if (haveNetwork()) {
                            final String rollNo = mUsername.getText().toString().trim();
                            final String pwd = mPassword.getText().toString().trim();

                            // Disable button while fetching token to prevent double-submit
                            mBtn.setEnabled(false);

                            try {
                                FirebaseMessaging.getInstance().getToken()
                                        .addOnCompleteListener(task -> {
                                            mBtn.setEnabled(true);
                                            String freshToken = "";
                                            try {
                                                if (task.isSuccessful() && task.getResult() != null) {
                                                    freshToken = task.getResult();
                                                    SharedPreferences prefs = getApplicationContext()
                                                            .getSharedPreferences(getString(R.string.FCM_PREF),
                                                                    Context.MODE_PRIVATE);
                                                    prefs.edit().putString(getString(R.string.FCM_TOKEN), freshToken)
                                                            .apply();
                                                } else {
                                                    SharedPreferences prefs = getApplicationContext()
                                                            .getSharedPreferences(getString(R.string.FCM_PREF),
                                                                    Context.MODE_PRIVATE);
                                                    freshToken = prefs.getString(getString(R.string.FCM_TOKEN), "");
                                                }
                                            } catch (Exception ignored) {
                                                SharedPreferences prefs = getApplicationContext()
                                                        .getSharedPreferences(getString(R.string.FCM_PREF),
                                                                Context.MODE_PRIVATE);
                                                freshToken = prefs.getString(getString(R.string.FCM_TOKEN), "");
                                            }

                                            performLogin(rollNo, pwd, freshToken);
                                        });
                            } catch (Exception e) {
                                mBtn.setEnabled(true);
                                SharedPreferences prefs = getApplicationContext()
                                        .getSharedPreferences(getString(R.string.FCM_PREF), Context.MODE_PRIVATE);
                                String cachedToken = prefs.getString(getString(R.string.FCM_TOKEN), "");
                                performLogin(rollNo, pwd, cachedToken);
                            }
                        } else {
                            Toast.makeText(MainActivity.this, "Network connection is not available!",
                                    Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        Toast.makeText(MainActivity.this, "Please fill Username and Password", Toast.LENGTH_SHORT)
                                .show();
                    }
                }

            }
        });

        // getActionBar().setBackgroundDrawable(new
        // ColorDrawable(Color.parseColor("#000000")));
        // Toolbar toolbar = findViewById(R.id.toolbar);
        // setSupportActionBar(toolbar);
        // toolbar.setTitleTextColor(getResources().getColor(android.R.color.black));
        // FloatingActionButton fab = findViewById(R.id.fab);
        // fab.setOnClickListener(new View.OnClickListener() {
        // @Override
        // public void onClick(View view) {
        // Snackbar.make(view, "Replace with your own action", Snackbar.LENGTH_LONG)
        // .setAction("Action", null).show();
        // }
        // });
        // DrawerLayout drawer = findViewById(R.id.drawer_layout);
        // NavigationView navigationView = findViewById(R.id.nav_view);
        // // Passing each menu ID as a set of Ids because each
        // // menu should be considered as top level destinations.
        // mAppBarConfiguration = new AppBarConfiguration.Builder(
        // R.id.nav_home, R.id.nav_gallery, R.id.nav_slideshow, R.id.settingFragment,
        // R.id.imagesFragment)
        // .setDrawerLayout(drawer)
        // .build();
        // NavController navController = Navigation.findNavController(this,
        // R.id.nav_host_fragment);
        // NavigationUI.setupActionBarWithNavController(this, navController,
        // mAppBarConfiguration);
        // NavigationUI.setupWithNavController(navigationView, navController);
        //
        // BottomNavigationView bottom_nav_view = findViewById(R.id.bottom_nav_view);
        // NavigationUI.setupWithNavController(bottom_nav_view, navController);
    }

    private void performLogin(final String rollNo, final String pwd, final String token) {
        String loginUrl = com.app.fourscontracting.model.api.ApiConfig.SUBADMIN_LOGIN;
        if (loginUrl == null || loginUrl.isEmpty()) {
            loginUrl = app_server_url;
        }

        StringRequest stringRequest = new StringRequest(Request.Method.POST, loginUrl,
                new Response.Listener<String>() {
                    @Override
                    public void onResponse(String response) {
                        if (isFinishing() || isDestroyed())
                            return;
                        Button btn = findViewById(R.id.loginbtn);
                        if (btn != null)
                            btn.setEnabled(true);
                        if (!UserLocalStore.isLoginResponseSuccess(response)) {
                            String errMsg = UserLocalStore.getLoginErrorMessage(response);
                            Toast.makeText(MainActivity.this, errMsg, Toast.LENGTH_SHORT).show();
                        } else {
                            LoginResponse res = LoginResponse.fromJson(response);
                            new SessionManager(MainActivity.this).saveLogin(res);
                            int effDeptId = res.getDeptId();
                            int effEmpId = res.getEmpId();
                            String effEmpIdStr = effEmpId > 0 ? String.valueOf(effEmpId)
                                    : (res.staffid != null ? res.staffid : "");
                            String effLocId = res.work_location_id != null && !res.work_location_id.isEmpty()
                                    && !"0".equals(res.work_location_id) ? res.work_location_id : "";

                            android.util.Log.d("LOGIN_SUCCESS",
                                    "uid=" + res.uid + ", empid=" + effEmpIdStr + ", dept_id=" + effDeptId);
                            getSharedPreferences("app", MODE_PRIVATE).edit()
                                    .putString("uid", res.uid != null ? res.uid : "")
                                    .putString("staffid", effEmpIdStr)
                                    .putString("empid", effEmpIdStr)
                                    .putString("employee_id", effEmpIdStr)
                                    .putString("employee_name",
                                            res.employee_name != null ? res.employee_name : res.username)
                                    .putString("username", res.username != null ? res.username : "")
                                    .putString("has_project_allocation",
                                            res.has_project_allocation != null ? res.has_project_allocation : "1")
                                    .putInt("dept_id", effDeptId)
                                    .putString("dept_id_str", String.valueOf(effDeptId))
                                    .putString("location_id", effLocId)
                                    .apply();

                            User user = new User(response);
                            someVariable = response;
                            String welcomeName = !user.displayName.isEmpty() ? user.displayName
                                    : (!user.username.isEmpty() && !user.username.startsWith("{") ? user.username
                                            : rollNo);
                            Toast.makeText(MainActivity.this, "Welcome, " + welcomeName + "! Login successful.",
                                    Toast.LENGTH_SHORT).show();
                            SharedPreferences settings = PreferenceManager
                                    .getDefaultSharedPreferences(getApplicationContext());
                            SharedPreferences.Editor editor = settings.edit();
                            editor.putString("username", response);
                            editor.apply();
                            userLocalStore.storeUserData(user);
                            userLocalStore.setUserLoggedIn(true);
                            Intent homepage = new Intent(MainActivity.this, DashboardActivity.class);
                            homepage.putExtra("key", user.username);
                            startActivity(homepage);
                            finish();
                        }
                    }
                },
                new Response.ErrorListener() {
                    @Override
                    public void onErrorResponse(VolleyError error) {
                        if (isFinishing() || isDestroyed())
                            return;
                        Button btn = findViewById(R.id.loginbtn);
                        if (btn != null)
                            btn.setEnabled(true);
                        NetworkResponse response = error.networkResponse;
                        if (response != null && response.data != null) {
                            try {
                                String errorString = new String(response.data);
                                if (errorString.startsWith("<") || errorString.contains("<head")
                                        || errorString.contains("<html")) {
                                    Toast.makeText(MainActivity.this, "Server connection error (Status "
                                            + response.statusCode + "). Please retry.", Toast.LENGTH_LONG).show();
                                } else {
                                    String cleanMsg = UserLocalStore.getLoginErrorMessage(errorString);
                                    Toast.makeText(MainActivity.this, cleanMsg, Toast.LENGTH_LONG).show();
                                }
                            } catch (Exception e) {
                                Toast.makeText(MainActivity.this, "Login error: " + error.getMessage(),
                                        Toast.LENGTH_LONG).show();
                            }
                        } else {
                            Toast.makeText(MainActivity.this, "Network error during login. Please check connection.",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                }) {
            @Override
            public Map<String, String> getHeaders() throws AuthFailureError {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", com.app.fourscontracting.controller.util.Constants.USER_AGENT);
                headers.put("Accept", "*/*");
                headers.put("Cookie", "humans_21909=1");
                return headers;
            }

            @Override
            protected Map<String, String> getParams() throws AuthFailureError {
                Map<String, String> params = new HashMap<>();
                params.put("fcm_token", token != null ? token : "");
                params.put("id", rollNo != null ? rollNo : "");
                params.put("pwd", pwd != null ? pwd : "");
                return params;
            }
        };

        stringRequest.setRetryPolicy(new com.android.volley.DefaultRetryPolicy(
                20000,
                com.android.volley.DefaultRetryPolicy.DEFAULT_MAX_RETRIES,
                com.android.volley.DefaultRetryPolicy.DEFAULT_BACKOFF_MULT));

        MySingleton.getmInstance(MainActivity.this).addToRequestque(stringRequest);
    }

    @Override
    public boolean onSupportNavigateUp() {
        return super.onSupportNavigateUp();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (haveNetwork()) {
            if (userLocalStore.getUserLoggedIn()) {
                User user = userLocalStore.getLoggedInUser();
                String val = user.username;
                if (val != null && !val.isEmpty() && UserLocalStore.isLoginResponseSuccess(val)) {
                    String[] val_list = UserLocalStore.parseUserInfo(val);
                    if (authenticate() == true) {
                        lv = (LinearLayout) findViewById(R.id.loginView);
                        if (lv != null)
                            lv.setVisibility(View.GONE);
                        Intent homepage = new Intent(MainActivity.this, DashboardActivity.class);
                        homepage.putExtra("key", user.username);
                        startActivity(homepage);
                        finish();
                        return;
                    } else if (val_list.length > 1 && val_list[1].equals("3")) {
                        lv = (LinearLayout) findViewById(R.id.loginView);
                        if (lv != null)
                            lv.setVisibility(View.VISIBLE);
                    }
                } else {
                    userLocalStore.setUserLoggedIn(false);
                    userLocalStore.clearUserData();
                    lv = (LinearLayout) findViewById(R.id.loginView);
                    if (lv != null)
                        lv.setVisibility(View.VISIBLE);
                }
            } else {
                lv = (LinearLayout) findViewById(R.id.loginView);
                if (lv != null)
                    lv.setVisibility(View.VISIBLE);
            }
        } else if (!haveNetwork()) {
            User user = userLocalStore.getLoggedInUser();
            Toast.makeText(MainActivity.this, "Network connection is not available!", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean authenticate() {
        return userLocalStore.getUserLoggedIn();
    }

    private boolean haveNetwork() {
        ConnectivityManager connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (connectivityManager == null) {
            return false;
        }
        NetworkInfo activeNetworkInfo = connectivityManager.getActiveNetworkInfo();
        return activeNetworkInfo != null && activeNetworkInfo.isConnected();
    }

    public void onBackPressed() {
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (connectivityManager != null && networkCallback != null) {
            try {
                NetworkRequest networkRequest = new NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build();
                connectivityManager.registerNetworkCallback(networkRequest, networkCallback);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
            }
        }
    }

    private void checkAppVersion() {
        if (!haveNetwork())
            return;

        String versionUrl = com.app.fourscontracting.model.api.ApiConfig.VERSION_CHECK;
        StringRequest versionRequest = new StringRequest(Request.Method.GET, versionUrl,
                new Response.Listener<String>() {
                    @Override
                    public void onResponse(String response) {
                        if (isFinishing() || isDestroyed())
                            return;
                        if (response != null && !response.trim().isEmpty()) {
                            String serverVersion = response.trim();
                            if (!serverVersion.matches("^[vV]?\\d+(\\.\\d+)*$"))
                                return;
                            String currentVersion = "1.2";
                            try {
                                currentVersion = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                            } catch (Exception e) {
                                e.printStackTrace();
                            }

                            if (isNewerVersion(serverVersion, currentVersion)) {
                                showForceUpdateDialog(serverVersion);
                            }
                        }
                    }
                },
                new Response.ErrorListener() {
                    @Override
                    public void onErrorResponse(VolleyError error) {
                        // Fail silently to prevent lockout during backend maintenance
                    }
                });

        MySingleton.getmInstance(this).addToRequestque(versionRequest);
    }

    /**
     * Compares dotted version strings segment-by-segment so e.g. "1.10" is newer
     * than "1.3".
     */
    public static boolean isNewerVersion(String serverVersion, String currentVersion) {
        if (serverVersion == null || serverVersion.trim().isEmpty())
            return false;
        String serverClean = serverVersion.trim().replaceFirst("^[vV]", "");
        String currentClean = currentVersion == null ? "" : currentVersion.trim().replaceFirst("^[vV]", "");
        if (currentClean.isEmpty())
            return true;

        String[] sParts = serverClean.split("\\.");
        String[] cParts = currentClean.split("\\.");
        int maxLen = Math.max(sParts.length, cParts.length);
        boolean parsedAnyNumber = false;

        for (int i = 0; i < maxLen; i++) {
            String sSeg = i < sParts.length ? sParts[i].replaceAll("[^0-9]", "") : "0";
            String cSeg = i < cParts.length ? cParts[i].replaceAll("[^0-9]", "") : "0";
            if (!sSeg.isEmpty())
                parsedAnyNumber = true;
            else
                sSeg = "0";
            if (!cSeg.isEmpty())
                parsedAnyNumber = true;
            else
                cSeg = "0";

            int cmp = compareDigitStrings(sSeg, cSeg);
            if (cmp > 0)
                return true;
            if (cmp < 0)
                return false;
        }
        return !parsedAnyNumber && !serverClean.equalsIgnoreCase(currentClean);
    }

    private static int compareDigitStrings(String a, String b) {
        a = stripLeadingZeros(a);
        b = stripLeadingZeros(b);
        if (a.length() != b.length())
            return a.length() - b.length();
        return a.compareTo(b);
    }

    private static String stripLeadingZeros(String digits) {
        int i = 0;
        while (i < digits.length() - 1 && digits.charAt(i) == '0')
            i++;
        return digits.substring(i);
    }

    private void showForceUpdateDialog(String newVersion) {
        if (isFinishing() || isDestroyed())
            return;
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Update Required")
                .setMessage("A newer stable version (v" + newVersion
                        + ") of 4S Contracting is available. Please update to continue.")
                .setPositiveButton("Update Now", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        try {
                            Intent browserIntent = new Intent(Intent.ACTION_VIEW,
                                    android.net.Uri.parse(com.app.fourscontracting.model.api.ApiConfig.APK_DOWNLOAD));
                            startActivity(browserIntent);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "Browser Error: " + e.getMessage(), Toast.LENGTH_SHORT)
                                    .show();
                        }
                    }
                })
                .setCancelable(false)
                .show();
    }

    private boolean isNetworkAvailable() {
        if (connectivityManager == null)
            return false;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            NetworkCapabilities capabilities = connectivityManager
                    .getNetworkCapabilities(connectivityManager.getActiveNetwork());
            return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } else {
            NetworkInfo activeNetworkInfo = connectivityManager.getActiveNetworkInfo();
            return activeNetworkInfo != null && activeNetworkInfo.isConnected();
        }
    }

}