package com.androidcommand.voice;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;

/**
 * Device Admin: a second way to lock the screen, and while it is active the
 * app cannot be uninstalled until it is turned off in Settings > Security.
 */
public class AdminReceiver extends DeviceAdminReceiver {

    static ComponentName component(Context c) {
        return new ComponentName(c, AdminReceiver.class);
    }

    static boolean isActive(Context c) {
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        return dpm != null && dpm.isAdminActive(component(c));
    }

    static boolean lockNow(Context c) {
        if (!isActive(c)) return false;
        c.getSystemService(DevicePolicyManager.class).lockNow();
        return true;
    }

    @Override
    public CharSequence onDisableRequested(Context context, android.content.Intent intent) {
        return "Kapag in-off ito, pwede nang i-uninstall ang Basher at hihina ang OFF command.";
    }
}
