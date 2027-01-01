/*
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.kprofiles;

/**
 * Immutable snapshot of KProfiles kernel state and per-cluster max frequencies.
 * Frequency fields are in MHz, or -1 when unavailable.
 */
public final class KProfilesSnapshot {
    public final boolean supported;
    public final boolean autoSupported;
    public final int activeMode;
    public final boolean autoEnabled;
    public final boolean syncPowerTools;
    public final int littleMaxMhz;
    public final int bigMaxMhz;
    public final int primeMaxMhz;

    public KProfilesSnapshot(
            boolean supported,
            boolean autoSupported,
            int activeMode,
            boolean autoEnabled,
            boolean syncPowerTools,
            int littleMaxMhz,
            int bigMaxMhz,
            int primeMaxMhz) {
        this.supported = supported;
        this.autoSupported = autoSupported;
        this.activeMode = activeMode;
        this.autoEnabled = autoEnabled;
        this.syncPowerTools = syncPowerTools;
        this.littleMaxMhz = littleMaxMhz;
        this.bigMaxMhz = bigMaxMhz;
        this.primeMaxMhz = primeMaxMhz;
    }

    public KProfilesSnapshot withActiveMode(int mode) {
        return new KProfilesSnapshot(
                supported, autoSupported, mode, autoEnabled, syncPowerTools,
                littleMaxMhz, bigMaxMhz, primeMaxMhz);
    }

    public KProfilesSnapshot withAutoEnabled(boolean enabled) {
        return new KProfilesSnapshot(
                supported, autoSupported, activeMode, enabled, syncPowerTools,
                littleMaxMhz, bigMaxMhz, primeMaxMhz);
    }

    public KProfilesSnapshot withSyncPowerTools(boolean enabled) {
        return new KProfilesSnapshot(
                supported, autoSupported, activeMode, autoEnabled, enabled,
                littleMaxMhz, bigMaxMhz, primeMaxMhz);
    }
}
