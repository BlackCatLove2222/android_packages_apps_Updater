/*
 * Copyright (C) 2017-2023 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.lineageos.updater;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.UiModeManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.icu.text.DateFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.text.SpannableString;
import android.text.format.Formatter;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.util.Log;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.LinearInterpolator;
import android.view.animation.RotateAnimation;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.RelativeLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.WindowInsetsCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.CollapsingToolbarLayout;
import com.google.android.material.snackbar.Snackbar;

import org.json.JSONException;
import org.lineageos.updater.controller.UpdaterController;
import org.lineageos.updater.controller.UpdaterService;
import org.lineageos.updater.download.DownloadClient;
import org.lineageos.updater.misc.BuildInfoUtils;
import org.lineageos.updater.misc.Constants;
import org.lineageos.updater.misc.StringGenerator;
import org.lineageos.updater.misc.Utils;
import org.lineageos.updater.model.Update;
import org.lineageos.updater.model.UpdateInfo;
import org.lineageos.updater.model.UpdateStatus;
import org.lineageos.updater.ui.NekoCookieView;
import org.lineageos.updater.ui.WavyProgressBar;

import java.io.File;
import java.io.IOException;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class UpdatesActivity extends UpdatesListActivity implements UpdateImporter.Callbacks {

    private static final String TAG = "UpdatesActivity";
    private UpdaterService mUpdaterService;
    private BroadcastReceiver mBroadcastReceiver;

    private UpdatesListAdapter mAdapter;

    // nekoOS 1.0 (design D): stage state + views
    private boolean mChecking = true;
    private NekoCookieView mHero;
    private TextView mHeroPercent;
    private TextView mHeadline;
    private TextView mSubtitle;
    private View mProgressBlock;
    private WavyProgressBar mWave;
    private TextView mChip1;
    private TextView mChip2;
    private TextView mChip3;
    private View mInfoCard;
    private View mChangelogCard;
    private TextView mChangelogBody;
    private View mAutoCard;
    private SwitchCompat mAutoSwitch;
    private View mTrustBlock;
    private TextView mFallbackText;
    private Button mPrimaryButton;
    private Button mSecondaryButton;

    private View mRefreshIconView;
    private RotateAnimation mRefreshAnimation;

    private boolean mIsTV;

    private UpdateInfo mToBeExported = null;
    private final ActivityResultLauncher<Intent> mExportUpdate = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    Intent intent = result.getData();
                    if (intent != null) {
                        Uri uri = intent.getData();
                        exportUpdate(uri);
                    }
                }
            });

    private UpdateImporter mUpdateImporter;
    private AlertDialog importDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_updates);

        mUpdateImporter = new UpdateImporter(this, this);

        UiModeManager uiModeManager = getSystemService(UiModeManager.class);
        mIsTV = uiModeManager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;

        RecyclerView recyclerView = findViewById(R.id.recycler_view);
        mAdapter = new UpdatesListAdapter(this);
        recyclerView.setAdapter(mAdapter);
        RecyclerView.LayoutManager layoutManager = new LinearLayoutManager(this);
        recyclerView.setLayoutManager(layoutManager);
        RecyclerView.ItemAnimator animator = recyclerView.getItemAnimator();
        if (animator instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) animator).setSupportsChangeAnimations(false);
        }

        mBroadcastReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (UpdaterController.ACTION_UPDATE_STATUS.equals(intent.getAction())) {
                    String downloadId = intent.getStringExtra(UpdaterController.EXTRA_DOWNLOAD_ID);
                    handleDownloadStatusChange(downloadId);
                    mAdapter.notifyItemChanged(downloadId);
                    updateStage();
                } else if (UpdaterController.ACTION_DOWNLOAD_PROGRESS.equals(intent.getAction()) ||
                        UpdaterController.ACTION_INSTALL_PROGRESS.equals(intent.getAction())) {
                    String downloadId = intent.getStringExtra(UpdaterController.EXTRA_DOWNLOAD_ID);
                    mAdapter.notifyItemChanged(downloadId);
                    updateStage();
                } else if (UpdaterController.ACTION_UPDATE_REMOVED.equals(intent.getAction())) {
                    String downloadId = intent.getStringExtra(UpdaterController.EXTRA_DOWNLOAD_ID);
                    mAdapter.removeItem(downloadId);
                    updateStage();
                }
            }
        };

        if (!mIsTV) {
            Toolbar toolbar = findViewById(R.id.toolbar);
            setSupportActionBar(toolbar);
            ActionBar actionBar = getSupportActionBar();
            if (actionBar != null) {
                actionBar.setDisplayShowTitleEnabled(true);
                actionBar.setTitle(R.string.neko_title_system_update);
                actionBar.setDisplayHomeAsUpEnabled(true);
            }
            TextView versionPill = findViewById(R.id.neko_version_pill);
            versionPill.setText(getString(R.string.neko_info_version_value,
                    BuildInfoUtils.getBuildVersion()));
        }
        bindStageViews();

        TextView headerTitle = findViewById(R.id.header_title);
        headerTitle.setText(getString(R.string.neko_info_version_value,
                BuildInfoUtils.getBuildVersion()));

        updateLastCheckedString();

        TextView headerBuildVersion = findViewById(R.id.header_build_version);
        headerBuildVersion.setText(
                getString(R.string.header_android_version, Build.VERSION.RELEASE));

        TextView headerBuildDate = findViewById(R.id.header_build_date);
        headerBuildDate.setText(StringGenerator.getDateLocalizedUTC(this,
                DateFormat.LONG, BuildInfoUtils.getBuildDateTimestamp()));

        if (!mIsTV) {
            mRefreshAnimation = new RotateAnimation(0, 360, Animation.RELATIVE_TO_SELF, 0.5f,
                    Animation.RELATIVE_TO_SELF, 0.5f);
            mRefreshAnimation.setInterpolator(new LinearInterpolator());
            mRefreshAnimation.setDuration(1000);
        } else {
            findViewById(R.id.refresh).setOnClickListener(v -> downloadUpdatesList(true));
            findViewById(R.id.preferences).setOnClickListener(v -> showPreferencesDialog());
        }

        updateStage();
        maybeShowWelcomeMessage();
    }

    @Override
    public void onStart() {
        super.onStart();
        Intent intent = new Intent(this, UpdaterService.class);
        startService(intent);
        bindService(intent, mConnection, Context.BIND_AUTO_CREATE);

        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(UpdaterController.ACTION_UPDATE_STATUS);
        intentFilter.addAction(UpdaterController.ACTION_DOWNLOAD_PROGRESS);
        intentFilter.addAction(UpdaterController.ACTION_INSTALL_PROGRESS);
        intentFilter.addAction(UpdaterController.ACTION_UPDATE_REMOVED);
        LocalBroadcastManager.getInstance(this).registerReceiver(mBroadcastReceiver, intentFilter);
    }

    @Override
    protected void onPause() {
        if (importDialog != null) {
            importDialog.dismiss();
            importDialog = null;
            mUpdateImporter.stopImport();
        }

        super.onPause();
    }

    @Override
    public void onStop() {
        LocalBroadcastManager.getInstance(this).unregisterReceiver(mBroadcastReceiver);
        if (mUpdaterService != null) {
            unbindService(mConnection);
        }
        super.onStop();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_toolbar, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.menu_refresh) {
            downloadUpdatesList(true);
            return true;
        } else if (itemId == R.id.menu_preferences) {
            showPreferencesDialog();
            return true;
        } else if (itemId == R.id.menu_show_changelog) {
            Intent openUrl = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(Utils.getChangelogURL(this)));
            startActivity(openUrl);
            return true;
        } else if (itemId == R.id.menu_local_update) {
            mUpdateImporter.openImportPicker();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (!mUpdateImporter.onResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override
    public void onImportStarted() {
        if (importDialog != null && importDialog.isShowing()) {
            importDialog.dismiss();
        }

        importDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.local_update_import)
                .setView(R.layout.progress_dialog)
                .setCancelable(false)
                .create();

        importDialog.show();
    }

    @Override
    public void onImportCompleted(Update update) {
        if (importDialog != null) {
            importDialog.dismiss();
            importDialog = null;
        }

        if (update == null) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.local_update_import)
                    .setMessage(R.string.local_update_import_failure)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }

        mAdapter.notifyDataSetChanged();
        updateStage();

        final Runnable deleteUpdate = () -> UpdaterController.getInstance(this)
                .deleteUpdate(update.getDownloadId());

        new AlertDialog.Builder(this)
                .setTitle(R.string.local_update_import)
                .setMessage(getString(R.string.local_update_import_success, update.getVersion()))
                .setPositiveButton(R.string.local_update_import_install, (dialog, which) -> {
                    mAdapter.addItem(update.getDownloadId());
                    // Update UI
                    getUpdatesList();
                    Utils.triggerUpdate(this, update.getDownloadId());
                })
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> deleteUpdate.run())
                .setOnCancelListener((dialog) -> deleteUpdate.run())
                .show();
    }

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName className,
                IBinder service) {
            UpdaterService.LocalBinder binder = (UpdaterService.LocalBinder) service;
            mUpdaterService = binder.getService();
            mAdapter.setUpdaterController(mUpdaterService.getUpdaterController());
            getUpdatesList();
            updateStage();
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            mAdapter.setUpdaterController(null);
            mUpdaterService = null;
            mAdapter.notifyDataSetChanged();
        }
    };

    private void loadUpdatesList(File jsonFile, boolean manualRefresh)
            throws IOException, JSONException {
        Log.d(TAG, "Adding remote updates");
        UpdaterController controller = mUpdaterService.getUpdaterController();
        boolean newUpdates = false;

        List<UpdateInfo> updates = Utils.parseJson(jsonFile, true);
        List<String> updatesOnline = new ArrayList<>();
        for (UpdateInfo update : updates) {
            newUpdates |= controller.addUpdate(update);
            updatesOnline.add(update.getDownloadId());
        }
        controller.setUpdatesAvailableOnline(updatesOnline, true);

        if (manualRefresh) {
            showSnackbar(
                    newUpdates ? R.string.snack_updates_found : R.string.snack_no_updates_found,
                    Snackbar.LENGTH_SHORT);
        }

        List<String> updateIds = new ArrayList<>();
        List<UpdateInfo> sortedUpdates = controller.getUpdates();
        sortedUpdates.sort((u1, u2) -> Long.compare(u2.getTimestamp(), u1.getTimestamp()));
        for (UpdateInfo update : sortedUpdates) {
            updateIds.add(update.getDownloadId());
        }
        mAdapter.setData(updateIds);
        mAdapter.notifyDataSetChanged();
        updateStage();
    }

    private void getUpdatesList() {
        File jsonFile = Utils.getCachedUpdateList(this);
        if (jsonFile.exists()) {
            try {
                loadUpdatesList(jsonFile, false);
                Log.d(TAG, "Cached list parsed");
            } catch (IOException | JSONException e) {
                Log.e(TAG, "Error while parsing json list", e);
            }
        }
        // nekoOS 0.6.1 (design D): refresh from the server every time the
        // activity opens, not only when no cached list exists. The cached
        // list above still gives an instant first paint.
        downloadUpdatesList(false);
    }

    private void processNewJson(File json, File jsonNew, boolean manualRefresh) {
        try {
            loadUpdatesList(jsonNew, manualRefresh);
            SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
            long millis = System.currentTimeMillis();
            preferences.edit().putLong(Constants.PREF_LAST_UPDATE_CHECK, millis).apply();
            updateLastCheckedString();
            if (json.exists() && Utils.isUpdateCheckEnabled(this) &&
                    Utils.checkForNewUpdates(json, jsonNew)) {
                UpdatesCheckReceiver.updateRepeatingUpdatesCheck(this);
            }
            // In case we set a one-shot check because of a previous failure
            UpdatesCheckReceiver.cancelUpdatesCheck(this);
            //noinspection ResultOfMethodCallIgnored
            jsonNew.renameTo(json);
        } catch (IOException | JSONException e) {
            Log.e(TAG, "Could not read json", e);
            showSnackbar(R.string.snack_updates_check_failed, Snackbar.LENGTH_LONG);
        }
    }

    private void downloadUpdatesList(final boolean manualRefresh) {
        final File jsonFile = Utils.getCachedUpdateList(this);
        final File jsonFileTmp = new File(jsonFile.getAbsolutePath() + UUID.randomUUID());
        String url = Utils.getServerURL(this);
        Log.d(TAG, "Checking " + url);

        DownloadClient.DownloadCallback callback = new DownloadClient.DownloadCallback() {
            @Override
            public void onFailure(final boolean cancelled) {
                Log.e(TAG, "Could not download updates list");
                runOnUiThread(() -> {
                    if (!cancelled && manualRefresh) {
                        // nekoOS 0.6.1: automatic checks fail silently;
                        // only manual refreshes surface the error snackbar.
                        showSnackbar(R.string.snack_updates_check_failed, Snackbar.LENGTH_LONG);
                    }
                    refreshAnimationStop();
                });
            }

            @Override
            public void onResponse(DownloadClient.Headers headers) {
            }

            @Override
            public void onSuccess() {
                runOnUiThread(() -> {
                    Log.d(TAG, "List downloaded");
                    processNewJson(jsonFile, jsonFileTmp, manualRefresh);
                    refreshAnimationStop();
                });
            }
        };

        final DownloadClient downloadClient;
        try {
            downloadClient = new DownloadClient.Builder()
                    .setUrl(url)
                    .setDestination(jsonFileTmp)
                    .setDownloadCallback(callback)
                    .build();
        } catch (IOException exception) {
            Log.e(TAG, "Could not build download client");
            showSnackbar(R.string.snack_updates_check_failed, Snackbar.LENGTH_LONG);
            return;
        }

        refreshAnimationStart();
        downloadClient.start();
    }

    private void updateLastCheckedString() {
        final SharedPreferences preferences =
                PreferenceManager.getDefaultSharedPreferences(this);
        long lastCheck = preferences.getLong(Constants.PREF_LAST_UPDATE_CHECK, -1) / 1000;
        String lastCheckString = getString(R.string.neko_info_last_check_value,
                StringGenerator.getDateLocalized(this, DateFormat.LONG, lastCheck),
                StringGenerator.getTimeLocalized(this, lastCheck));
        TextView headerLastCheck = findViewById(R.id.header_last_check);
        headerLastCheck.setText(lastCheckString);
    }

    private void handleDownloadStatusChange(String downloadId) {
        if (Update.LOCAL_ID.equals(downloadId)) {
            return;
        }

        UpdateInfo update = mUpdaterService.getUpdaterController().getUpdate(downloadId);
        switch (update.getStatus()) {
            case PAUSED_ERROR:
                showSnackbar(R.string.snack_download_failed, Snackbar.LENGTH_LONG);
                break;
            case VERIFICATION_FAILED:
                showSnackbar(R.string.snack_download_verification_failed, Snackbar.LENGTH_LONG);
                break;
            case VERIFIED:
                showSnackbar(R.string.snack_download_verified, Snackbar.LENGTH_LONG);
                break;
        }
    }

    @Override
    public void exportUpdate(UpdateInfo update) {
        mToBeExported = update;

        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, update.getName());

        mExportUpdate.launch(intent);
    }

    private void exportUpdate(Uri uri) {
        Intent intent = new Intent(this, ExportUpdateService.class);
        intent.setAction(ExportUpdateService.ACTION_START_EXPORTING);
        intent.putExtra(ExportUpdateService.EXTRA_SOURCE_FILE, mToBeExported.getFile());
        intent.putExtra(ExportUpdateService.EXTRA_DEST_URI, uri);
        startService(intent);
    }

    @Override
    public void showSnackbar(int stringId, int duration) {
        Snackbar.make(findViewById(R.id.main_container), stringId, duration).show();
    }

    private void refreshAnimationStart() {
        mChecking = true;
        updateStage();
        if (!mIsTV) {
            if (mRefreshIconView == null) {
                mRefreshIconView = findViewById(R.id.menu_refresh);
            }
            if (mRefreshIconView != null) {
                mRefreshAnimation.setRepeatCount(Animation.INFINITE);
                mRefreshIconView.startAnimation(mRefreshAnimation);
                mRefreshIconView.setEnabled(false);
            }
        } else {
            findViewById(R.id.recycler_view).setVisibility(View.GONE);
            findViewById(R.id.no_new_updates_view).setVisibility(View.GONE);
            findViewById(R.id.refresh_progress).setVisibility(View.VISIBLE);
        }
    }

    private void refreshAnimationStop() {
        mChecking = false;
        updateStage();
        if (!mIsTV) {
            if (mRefreshIconView != null) {
                mRefreshAnimation.setRepeatCount(0);
                mRefreshIconView.setEnabled(true);
            }
        } else {
            findViewById(R.id.refresh_progress).setVisibility(View.GONE);
            if (mAdapter.getItemCount() > 0) {
                findViewById(R.id.recycler_view).setVisibility(View.VISIBLE);
            } else {
                findViewById(R.id.no_new_updates_view).setVisibility(View.VISIBLE);
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void showPreferencesDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.preferences_dialog, null);
        Spinner autoCheckInterval = view.findViewById(R.id.preferences_auto_updates_check_interval);
        SwitchCompat autoDelete = view.findViewById(R.id.preferences_auto_delete_updates);
        SwitchCompat meteredNetworkWarning = view.findViewById(
                R.id.preferences_metered_network_warning);
        SwitchCompat abPerfMode = view.findViewById(R.id.preferences_ab_perf_mode);
        SwitchCompat updateRecovery = view.findViewById(R.id.preferences_update_recovery);
        applyNekoSwitch(autoDelete);
        applyNekoSwitch(meteredNetworkWarning);
        applyNekoSwitch(abPerfMode);
        applyNekoSwitch(updateRecovery);

        if (!Utils.isABDevice()) {
            abPerfMode.setVisibility(View.GONE);
        }

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        autoCheckInterval.setSelection(Utils.getUpdateCheckSetting(this));
        autoDelete.setChecked(prefs.getBoolean(Constants.PREF_AUTO_DELETE_UPDATES, false));
        meteredNetworkWarning.setChecked(prefs.getBoolean(Constants.PREF_METERED_NETWORK_WARNING,
                prefs.getBoolean(Constants.PREF_MOBILE_DATA_WARNING, true)));
        abPerfMode.setChecked(prefs.getBoolean(Constants.PREF_AB_PERF_MODE, false));

        if (getResources().getBoolean(R.bool.config_hideRecoveryUpdate)) {
            // Hide the update feature if explicitly requested.
            // Might be the case of A-only devices using prebuilt vendor images.
            updateRecovery.setVisibility(View.GONE);
        } else if (Utils.isRecoveryUpdateExecPresent()) {
            updateRecovery.setChecked(
                    SystemProperties.getBoolean(Constants.UPDATE_RECOVERY_PROPERTY, false));
        } else {
            // There is no recovery updater script in the device, so the feature is considered
            // forcefully enabled, just to avoid users to be confused and complain that
            // recovery gets overwritten. That's the case of A/B and recovery-in-boot devices.
            updateRecovery.setChecked(true);
            updateRecovery.setOnTouchListener(new View.OnTouchListener() {
                private Toast forcedUpdateToast = null;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    if (forcedUpdateToast != null) {
                        forcedUpdateToast.cancel();
                    }
                    forcedUpdateToast = Toast.makeText(getApplicationContext(),
                            getString(R.string.toast_forced_update_recovery), Toast.LENGTH_SHORT);
                    forcedUpdateToast.show();
                    return true;
                }
            });
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_preferences)
                .setView(view)
                .setOnDismissListener(dialogInterface -> {
                    prefs.edit()
                            .putInt(Constants.PREF_AUTO_UPDATES_CHECK_INTERVAL,
                                    autoCheckInterval.getSelectedItemPosition())
                            .putBoolean(Constants.PREF_AUTO_DELETE_UPDATES, autoDelete.isChecked())
                            .putBoolean(Constants.PREF_METERED_NETWORK_WARNING,
                                    meteredNetworkWarning.isChecked())
                            .putBoolean(Constants.PREF_AB_PERF_MODE, abPerfMode.isChecked())
                            .apply();

                    if (Utils.isUpdateCheckEnabled(this)) {
                        UpdatesCheckReceiver.scheduleRepeatingUpdatesCheck(this);
                    } else {
                        UpdatesCheckReceiver.cancelRepeatingUpdatesCheck(this);
                        UpdatesCheckReceiver.cancelUpdatesCheck(this);
                    }

                    if (Utils.isABDevice()) {
                        boolean enableABPerfMode = abPerfMode.isChecked();
                        mUpdaterService.getUpdaterController().setPerformanceMode(enableABPerfMode);
                    }
                    if (Utils.isRecoveryUpdateExecPresent()) {
                        boolean enableRecoveryUpdate = updateRecovery.isChecked();
                        SystemProperties.set(Constants.UPDATE_RECOVERY_PROPERTY,
                                String.valueOf(enableRecoveryUpdate));
                    }
                })
                .show();
    }

    private void maybeShowWelcomeMessage() {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
        boolean alreadySeen = preferences.getBoolean(Constants.HAS_SEEN_WELCOME_MESSAGE, false);
        if (alreadySeen) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.welcome_title)
                .setMessage(R.string.welcome_message)
                .setPositiveButton(R.string.info_dialog_ok, (dialog, which) -> preferences.edit()
                        .putBoolean(Constants.HAS_SEEN_WELCOME_MESSAGE, true)
                        .apply())
                .show();
    }

    // ===== nekoOS 1.0 design D: full-screen stage =====
    // The stage is a presentation layer over the stock UpdaterController:
    // it renders the newest update (or the idle state) as a single
    // state-driven screen. The RecyclerView adapter machinery stays in
    // place underneath for the import flow and callbacks.

    private static void applyNekoSwitch(SwitchCompat s) {
        if (s == null) {
            return;
        }
        s.setThumbDrawable(androidx.core.content.ContextCompat.getDrawable(
                s.getContext(), R.drawable.neko_switch_thumb));
        s.setTrackDrawable(androidx.core.content.ContextCompat.getDrawable(
                s.getContext(), R.drawable.neko_switch_track));
        s.setSwitchMinWidth((int) (52
                * s.getResources().getDisplayMetrics().density + 0.5f));
    }

    private void bindStageViews() {
        mHero = findViewById(R.id.neko_cookie);
        mHeroPercent = findViewById(R.id.neko_hero_percent);
        mHeadline = findViewById(R.id.neko_headline);
        mSubtitle = findViewById(R.id.neko_subtitle);
        mProgressBlock = findViewById(R.id.neko_progress_block);
        mWave = findViewById(R.id.neko_wave);
        mChip1 = findViewById(R.id.neko_chip_1);
        mChip2 = findViewById(R.id.neko_chip_2);
        mChip3 = findViewById(R.id.neko_chip_3);
        mInfoCard = findViewById(R.id.neko_info_card);
        mChangelogCard = findViewById(R.id.neko_changelog_card);
        mChangelogBody = findViewById(R.id.neko_changelog_body);
        mAutoCard = findViewById(R.id.neko_auto_card);
        mAutoSwitch = findViewById(R.id.neko_auto_switch);
        applyNekoSwitch(mAutoSwitch);
        mTrustBlock = findViewById(R.id.neko_trust_block);
        mFallbackText = findViewById(R.id.neko_fallback_text);
        mPrimaryButton = findViewById(R.id.neko_primary_button);
        mSecondaryButton = findViewById(R.id.neko_secondary_button);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        mAutoSwitch.setChecked(prefs.getBoolean(Constants.PREF_NIGHT_AUTO_INSTALL, false));
        mAutoSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.edit().putBoolean(Constants.PREF_NIGHT_AUTO_INSTALL, isChecked).apply();
            updateStage();
        });
    }

    private void updateStage() {
        if (mHero == null) {
            return;
        }
        UpdateInfo update = null;
        UpdaterController controller = null;
        if (mUpdaterService != null) {
            controller = mUpdaterService.getUpdaterController();
            List<UpdateInfo> updates = new ArrayList<>(controller.getUpdates());
            updates.sort((u1, u2) -> Long.compare(u2.getTimestamp(), u1.getTimestamp()));
            if (!updates.isEmpty()) {
                update = updates.get(0);
            }
        }
        if (update != null && controller.isWaitingForReboot(update.getDownloadId())) {
            renderRebootStage(update);
        } else if (update != null && controller.isDownloading(update.getDownloadId())) {
            renderDownloadStage(update);
        } else if (update != null && controller.isVerifyingUpdate(update.getDownloadId())) {
            renderVerifyStage(update);
        } else if (update != null && controller.isInstallingUpdate(update.getDownloadId())) {
            renderInstallStage(update);
        } else if (update != null
                && update.getPersistentStatus() == UpdateStatus.Persistent.VERIFIED) {
            renderInstallReadyStage(update);
        } else if (update != null
                && update.getPersistentStatus() == UpdateStatus.Persistent.INCOMPLETE) {
            renderPausedStage(update);
        } else if (update != null && !Utils.canInstall(update)) {
            renderBlockedStage(update);
        } else if (update != null) {
            renderAvailableStage(update);
        } else if (mChecking) {
            renderCheckingStage();
        } else {
            renderUpToDateStage();
        }
    }

    private void setHero(int mode, boolean dark, Integer percent) {
        mHero.setMode(mode);
        mHero.setDark(dark);
        if (percent != null) {
            mHeroPercent.setText(NumberFormat.getPercentInstance().format(percent / 100.f));
            mHeroPercent.setVisibility(View.VISIBLE);
        } else {
            mHeroPercent.setVisibility(View.GONE);
        }
    }

    private void setChip(TextView chip, boolean active) {
        chip.setBackgroundResource(active ? R.drawable.neko_chip_active
                : R.drawable.neko_chip_inactive);
        chip.setTextColor(getColor(active ? R.color.neko_chip_active_text
                : R.color.neko_chip_inactive_text));
    }

    private void setBlocks(boolean progress, int activeStep, boolean info,
            boolean changelog, boolean auto, boolean trust) {
        mProgressBlock.setVisibility(progress ? View.VISIBLE : View.GONE);
        if (progress) {
            setChip(mChip1, activeStep == 1);
            setChip(mChip2, activeStep == 2);
            setChip(mChip3, activeStep == 3);
        }
        mInfoCard.setVisibility(info ? View.VISIBLE : View.GONE);
        mChangelogCard.setVisibility(changelog ? View.VISIBLE : View.GONE);
        mAutoCard.setVisibility(auto ? View.VISIBLE : View.GONE);
        mTrustBlock.setVisibility(trust ? View.VISIBLE : View.GONE);
    }

    private void setButtons(String primaryText, boolean primaryEnabled,
            View.OnClickListener primaryListener, String secondaryText,
            View.OnClickListener secondaryListener) {
        mPrimaryButton.setText(primaryText);
        mPrimaryButton.setEnabled(primaryEnabled);
        mPrimaryButton.setOnClickListener(primaryListener);
        if (secondaryText != null) {
            mSecondaryButton.setText(secondaryText);
            mSecondaryButton.setOnClickListener(secondaryListener);
            mSecondaryButton.setVisibility(View.VISIBLE);
        } else {
            mSecondaryButton.setVisibility(View.GONE);
        }
    }

    private void renderCheckingStage() {
        setHero(NekoCookieView.MODE_SEARCH, false, null);
        mHeadline.setText(R.string.neko_checking_title);
        mSubtitle.setText(R.string.neko_checking_sub);
        setBlocks(false, 0, true, false, false, false);
        setButtons(getString(R.string.neko_btn_checking), false, null, null, null);
    }

    private void renderUpToDateStage() {
        setHero(NekoCookieView.MODE_PAW, false, null);
        mHeadline.setText(R.string.neko_uptodate_title);
        mSubtitle.setText(getString(R.string.neko_uptodate_sub,
                BuildInfoUtils.getBuildVersion()));
        setBlocks(false, 0, true, false, false, false);
        setButtons(getString(R.string.neko_btn_recheck), true,
                v -> downloadUpdatesList(true), null, null);
    }

    private void renderAvailableStage(UpdateInfo update) {
        final String id = update.getDownloadId();
        setHero(NekoCookieView.MODE_DOWNLOAD, false, null);
        mHeadline.setText(getString(R.string.neko_available_title, update.getVersion()));
        String size = Formatter.formatShortFileSize(this, update.getFileSize());
        mSubtitle.setText(getString(R.string.neko_available_sub, size));
        String date = StringGenerator.getDateLocalizedUTC(this, DateFormat.LONG,
                update.getTimestamp());
        mChangelogBody.setText(getString(R.string.neko_changelog_body,
                update.getVersion(), date, size));
        setBlocks(false, 0, false, true, true, false);
        setButtons(getString(R.string.neko_btn_download), true,
                v -> startDownloadWithWarning(id),
                getString(R.string.neko_btn_later), v -> finish());
    }

    private void renderDownloadStage(UpdateInfo update) {
        final String id = update.getDownloadId();
        boolean starting = update.getStatus() == UpdateStatus.STARTING;
        setHero(NekoCookieView.MODE_NONE, false, update.getProgress());
        mHeadline.setText(R.string.neko_downloading_title);
        String downloaded = Formatter.formatShortFileSize(this, update.getFile().length());
        String total = Formatter.formatShortFileSize(this, update.getFileSize());
        long eta = update.getEta();
        if (eta > 0) {
            CharSequence etaString = StringGenerator.formatETA(this, eta * 1000);
            mSubtitle.setText(getString(R.string.list_download_progress_eta_newer,
                    downloaded, total, etaString));
        } else {
            mSubtitle.setText(getString(R.string.list_download_progress_newer,
                    downloaded, total));
        }
        mWave.setIndeterminate(starting);
        if (!starting) {
            mWave.setMax(100);
            mWave.setProgress(update.getProgress());
        }
        setBlocks(true, 1, false, false, false, false);
        setButtons(getString(R.string.neko_btn_pause), true,
                v -> {
                    mUpdaterService.getUpdaterController().pauseDownload(id);
                    updateStage();
                }, null, null);
    }

    private void renderVerifyStage(UpdateInfo update) {
        setHero(NekoCookieView.MODE_NONE, false, null);
        mHeadline.setText(R.string.neko_verifying_title);
        mSubtitle.setText(R.string.list_verifying_update);
        mWave.setIndeterminate(true);
        setBlocks(true, 2, false, false, false, false);
        setButtons(getString(R.string.neko_btn_verifying), false, null, null, null);
    }

    private void renderInstallStage(UpdateInfo update) {
        setHero(NekoCookieView.MODE_NONE, false, update.getInstallProgress());
        mHeadline.setText(R.string.neko_installing_title);
        boolean notAB = !mUpdaterService.getUpdaterController().isInstallingABUpdate();
        mSubtitle.setText(notAB ? R.string.dialog_prepare_zip_message
                : update.getFinalizing() ? R.string.finalizing_package
                : R.string.preparing_ota_first_boot);
        mWave.setIndeterminate(false);
        mWave.setMax(100);
        mWave.setProgress(update.getInstallProgress());
        setBlocks(true, 3, false, false, false, false);
        setButtons(getString(R.string.neko_btn_cancel), true,
                v -> showCancelInstallDialog(), null, null);
    }

    private void renderInstallReadyStage(UpdateInfo update) {
        final String id = update.getDownloadId();
        setHero(NekoCookieView.MODE_DOWNLOAD, false, null);
        mHeadline.setText(getString(R.string.neko_install_ready_title, update.getVersion()));
        String size = Formatter.formatShortFileSize(this, update.getFileSize());
        mSubtitle.setText(getString(R.string.neko_available_sub, size));
        setBlocks(false, 0, false, false, true, false);
        setButtons(getString(R.string.neko_btn_install), true,
                v -> showInstallConfirm(id), null, null);
        maybeScheduleNightInstall(update);
    }

    private void renderPausedStage(UpdateInfo update) {
        final String id = update.getDownloadId();
        setHero(NekoCookieView.MODE_NONE, false, update.getProgress());
        mHeadline.setText(R.string.neko_paused_title);
        String downloaded = Formatter.formatShortFileSize(this, update.getFile().length());
        String total = Formatter.formatShortFileSize(this, update.getFileSize());
        mSubtitle.setText(getString(R.string.list_download_progress_newer, downloaded, total));
        mWave.setIndeterminate(false);
        mWave.setMax(100);
        mWave.setProgress(update.getProgress());
        setBlocks(true, 1, false, false, false, false);
        setButtons(getString(R.string.neko_btn_resume), true,
                v -> {
                    UpdateInfo u = mUpdaterService.getUpdaterController().getUpdate(id);
                    if (u != null && (Utils.canInstall(u)
                            || u.getFile().length() == u.getFileSize())) {
                        mUpdaterService.getUpdaterController().resumeDownload(id);
                    } else {
                        showSnackbar(R.string.snack_update_not_installable,
                                Snackbar.LENGTH_LONG);
                    }
                    updateStage();
                },
                getString(R.string.neko_btn_delete), v -> showDeleteConfirm(id));
    }

    private void renderBlockedStage(UpdateInfo update) {
        setHero(NekoCookieView.MODE_SEARCH, false, null);
        mHeadline.setText(getString(R.string.neko_available_title, update.getVersion()));
        mSubtitle.setText(R.string.neko_blocked_sub);
        setBlocks(false, 0, false, false, false, false);
        setButtons(getString(R.string.neko_btn_info), true,
                v -> showBlockedInfo(update), null, null);
    }

    private void renderRebootStage(UpdateInfo update) {
        setHero(NekoCookieView.MODE_RESTART, true, null);
        mHeadline.setText(R.string.neko_reboot_ready_title);
        mSubtitle.setText(R.string.neko_reboot_ready_sub);
        mFallbackText.setText(getString(R.string.neko_fallback_note,
                "nekoOS " + BuildInfoUtils.getBuildVersion()));
        setBlocks(false, 0, false, false, false, true);
        setButtons(getString(R.string.neko_btn_reboot_now), true,
                v -> {
                    PowerManager pm = getSystemService(PowerManager.class);
                    if (pm != null) {
                        pm.reboot(null);
                    }
                },
                getString(R.string.neko_btn_reboot_tonight), v -> {
                    NekoNightReceiver.scheduleReboot(this);
                    showSnackbar(R.string.neko_night_reboot_scheduled, Snackbar.LENGTH_LONG);
                });
    }

    private void maybeScheduleNightInstall(UpdateInfo update) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (prefs.getBoolean(Constants.PREF_NIGHT_AUTO_INSTALL, false)) {
            NekoNightReceiver.scheduleInstall(this, update.getDownloadId());
        }
    }

    private void startDownloadWithWarning(final String downloadId) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
        boolean warn = preferences.getBoolean(Constants.PREF_METERED_NETWORK_WARNING, true);
        if (!(Utils.isNetworkMetered(this) && warn)) {
            mUpdaterService.getUpdaterController().startDownload(downloadId);
            updateStage();
            return;
        }
        View checkboxView = LayoutInflater.from(this).inflate(R.layout.checkbox_view, null);
        CheckBox checkbox = checkboxView.findViewById(R.id.checkbox);
        checkbox.setText(R.string.checkbox_metered_network_warning);
        new AlertDialog.Builder(this)
                .setTitle(R.string.update_over_metered_network_title)
                .setMessage(R.string.update_over_metered_network_message)
                .setView(checkboxView)
                .setPositiveButton(R.string.action_download, (dialog, which) -> {
                    if (checkbox.isChecked()) {
                        preferences.edit()
                                .putBoolean(Constants.PREF_METERED_NETWORK_WARNING, false)
                                .apply();
                    }
                    mUpdaterService.getUpdaterController().startDownload(downloadId);
                    updateStage();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private boolean isBatteryLevelOk() {
        Intent intent = registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null || !intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false)) {
            return true;
        }
        int percent = Math.round(100.f * intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
                / intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        int anyPlugged = BatteryManager.BATTERY_PLUGGED_AC | BatteryManager.BATTERY_PLUGGED_USB
                | BatteryManager.BATTERY_PLUGGED_WIRELESS;
        int required = (plugged & anyPlugged) != 0
                ? getResources().getInteger(R.integer.battery_ok_percentage_charging)
                : getResources().getInteger(R.integer.battery_ok_percentage_discharging);
        return percent >= required;
    }

    private void showInstallConfirm(final String downloadId) {
        if (!isBatteryLevelOk()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.dialog_battery_low_title)
                    .setMessage(getString(R.string.dialog_battery_low_message_pct,
                            getResources().getInteger(
                                    R.integer.battery_ok_percentage_discharging),
                            getResources().getInteger(
                                    R.integer.battery_ok_percentage_charging)))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        UpdateInfo update = mUpdaterService.getUpdaterController().getUpdate(downloadId);
        if (update == null) {
            return;
        }
        int resId;
        try {
            resId = Utils.isABUpdate(update.getFile())
                    ? R.string.apply_update_dialog_message_ab
                    : R.string.apply_update_dialog_message;
        } catch (IOException e) {
            return;
        }
        String buildDate = StringGenerator.getDateLocalizedUTC(this,
                DateFormat.MEDIUM, update.getTimestamp());
        String buildInfoText = getString(R.string.list_build_version_date,
                update.getVersion(), buildDate);
        new AlertDialog.Builder(this)
                .setTitle(R.string.apply_update_dialog_title)
                .setMessage(getString(resId, buildInfoText, getString(android.R.string.ok)))
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    Utils.triggerUpdate(this, downloadId);
                    updateStage();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showDeleteConfirm(final String downloadId) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.confirm_delete_dialog_title)
                .setMessage(R.string.confirm_delete_dialog_message)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    UpdaterController controller = mUpdaterService.getUpdaterController();
                    controller.pauseDownload(downloadId);
                    controller.deleteUpdate(downloadId);
                    updateStage();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showCancelInstallDialog() {
        new AlertDialog.Builder(this)
                .setMessage(R.string.cancel_installation_dialog_message)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    Intent intent = new Intent(this, UpdaterService.class);
                    intent.setAction(UpdaterService.ACTION_INSTALL_STOP);
                    startService(intent);
                    updateStage();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showBlockedInfo(UpdateInfo update) {
        String messageString = String.format(StringGenerator.getCurrentLocale(this),
                getString(R.string.blocked_update_dialog_message),
                Utils.getUpgradeBlockedURL(this));
        SpannableString message = new SpannableString(messageString);
        Linkify.addLinks(message, Linkify.WEB_URLS);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.blocked_update_dialog_title)
                .setPositiveButton(android.R.string.ok, null)
                .setMessage(message)
                .show();
        TextView textView = dialog.findViewById(android.R.id.message);
        if (textView != null) {
            textView.setMovementMethod(LinkMovementMethod.getInstance());
        }
    }
}
