package com.cjd.ziijhaydupe;

import android.app.Application;

/**
 * App entry: crash capture for every component (activity,
 * scan/removal services, scheduled job, QS tile), and
 * re-arming the scheduled scan if the user turned it on.
 * No network, no account, nothing leaves the phone.
 */
public class DupeApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        CrashReporter.install(this);
        ScheduleManager.restore(this);
    }
}
