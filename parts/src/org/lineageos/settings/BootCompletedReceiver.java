/*
 * Copyright (C) 2015 The CyanogenMod Project
 *               2017-2020 The LineageOS Project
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

package org.lineageos.settings;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import org.lineageos.settings.vpp.VppUtils;
import android.hardware.display.DisplayManager;
import android.os.IBinder;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.SystemProperties;
import android.util.Log;
import android.view.Display;
import android.view.Display.HdrCapabilities;
import androidx.preference.PreferenceManager;

import org.lineageos.settings.charge.ChargeController;
import org.lineageos.settings.dirac.DiracUtils;
import org.lineageos.settings.kprofiles.KProfilesManager;
import org.lineageos.settings.powertools.PowerToolsManager;
import org.lineageos.settings.kcal.KcalSettings;
import org.lineageos.settings.thermal.ThermalUtils;
import org.lineageos.settings.display.ColorService;
import org.lineageos.settings.pocket.PocketModePrefs;
import org.lineageos.settings.refreshrate.RefreshUtils;
import org.lineageos.settings.saturation.SaturationController;
import org.lineageos.settings.touch.TouchControlCoordinator;
import org.lineageos.settings.utils.FileUtils;

public class BootCompletedReceiver extends BroadcastReceiver {

    private static final boolean DEBUG = false;
    private static final String TAG = "XiaomiParts";
    private static final String DC_DIMMING_ENABLE_KEY = "dc_dimming_enable";
    private static final String DC_DIMMING_NODE = "/sys/devices/platform/soc/soc:qcom,dsi-display-primary/dimlayer_exposure";

    @Override
    public void onReceive(final Context context, Intent intent) {
        if (DEBUG)
            Log.d(TAG, "Received boot completed intent");
        try {
            DiracUtils.getInstance(context);
        } catch (Exception e) {
            Log.d(TAG, "Dirac is not present in system");
        }
        SharedPreferences sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context);
        ThermalUtils.startService(context);
        RefreshUtils.startService(context);
        VppUtils.startService(context);
        TouchControlCoordinator.syncService(context);
        ChargeController.syncService(context);
        PowerToolsManager.applyOnBoot(context);
        KProfilesManager.restoreOnBoot(context);
        ColorService.startService(context);
        PocketModePrefs.syncService(context);
        SaturationController.restoreOnBoot(context);
        FileUtils.enableService(context);
        overrideHdrTypes(context);

        boolean dcDimmingEnabled = sharedPrefs.getBoolean(DC_DIMMING_ENABLE_KEY, false);
        if (FileUtils.isFileWritable(DC_DIMMING_NODE)) {
            FileUtils.writeLine(DC_DIMMING_NODE, dcDimmingEnabled ? "1" : "0");
        }

        final PendingResult pending = goAsync();
        KcalSettings.restore(context, pending::finish);
    }
    
    private static void overrideHdrTypes(Context context) {
        // Override HDR types to enable Dolby Vision
        final DisplayManager dm = context.getSystemService(DisplayManager.class);
        dm.overrideHdrTypes(Display.DEFAULT_DISPLAY, new int[]{
                HdrCapabilities.HDR_TYPE_DOLBY_VISION, HdrCapabilities.HDR_TYPE_HDR10,
                HdrCapabilities.HDR_TYPE_HLG, HdrCapabilities.HDR_TYPE_HDR10_PLUS});
    }
}
