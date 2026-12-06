package org.lineageos.updater;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.util.Log;

import androidx.preference.PreferenceManager;

import org.lineageos.updater.controller.UpdaterController;
import org.lineageos.updater.misc.Constants;
import org.lineageos.updater.misc.Utils;
import org.lineageos.updater.model.UpdateInfo;
import org.lineageos.updater.model.UpdateStatus;

import java.util.Calendar;

/**
 * nekoOS 1.0 (design D): one-shot 2:00 AM actions for the Updater -
 * automatic installation of a verified update (night auto-install,
 * opt-in, default off, charging only) and a deferred reboot after an
 * install has completed. All entry points are guarded; any failure is
 * a silent no-op.
 */
public class NekoNightReceiver extends BroadcastReceiver {

    private static final String TAG = "NekoNightReceiver";
    public static final String ACTION_NIGHT_INSTALL =
            "org.lineageos.updater.action.NIGHT_INSTALL";
    public static final String ACTION_NIGHT_REBOOT =
            "org.lineageos.updater.action.NIGHT_REBOOT";
    public static final String EXTRA_DOWNLOAD_ID = "download_id";

    private static long nextTwoAmMillis() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 2);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return cal.getTimeInMillis();
    }

    private static void schedule(Context context, String action, String downloadId,
            int requestCode) {
        Intent intent = new Intent(context, NekoNightReceiver.class);
        intent.setAction(action);
        if (downloadId != null) {
            intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        }
        PendingIntent pendingIntent = PendingIntent.getBroadcast(context, requestCode,
                intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        if (alarmManager != null) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    nextTwoAmMillis(), pendingIntent);
        }
    }

    public static void scheduleInstall(Context context, String downloadId) {
        schedule(context, ACTION_NIGHT_INSTALL, downloadId, 1001);
    }

    public static void scheduleReboot(Context context) {
        schedule(context, ACTION_NIGHT_REBOOT, null, 1002);
    }

    private boolean isCharging(Context context) {
        Intent intent = context.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) {
            return false;
        }
        return intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (ACTION_NIGHT_INSTALL.equals(intent.getAction())) {
                SharedPreferences prefs =
                        PreferenceManager.getDefaultSharedPreferences(context);
                if (!prefs.getBoolean(Constants.PREF_NIGHT_AUTO_INSTALL, false)) {
                    return;
                }
                String downloadId = intent.getStringExtra(EXTRA_DOWNLOAD_ID);
                if (downloadId == null || !isCharging(context)) {
                    return;
                }
                UpdaterController controller = UpdaterController.getInstance(context);
                UpdateInfo update = controller.getUpdate(downloadId);
                if (update != null && update.getPersistentStatus()
                        == UpdateStatus.Persistent.VERIFIED) {
                    Log.d(TAG, "Night auto-install: " + downloadId);
                    Utils.triggerUpdate(context, downloadId);
                }
            } else if (ACTION_NIGHT_REBOOT.equals(intent.getAction())) {
                UpdaterController controller = UpdaterController.getInstance(context);
                boolean waiting = false;
                for (UpdateInfo update : controller.getUpdates()) {
                    if (controller.isWaitingForReboot(update.getDownloadId())) {
                        waiting = true;
                        break;
                    }
                }
                if (waiting) {
                    PowerManager pm = context.getSystemService(PowerManager.class);
                    if (pm != null) {
                        pm.reboot(null);
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Night action failed", e);
        }
    }
}
