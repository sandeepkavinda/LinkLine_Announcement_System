package com.linkline.fam;

/**
 * Settings that only the developer changes (edit the values here and rebuild).
 *
 * <p>Nothing in this file appears as an editable option for the person using FAM. The default
 * values below are also what "Reset to defaults" in Settings restores.
 */
public final class DeveloperSettings {

    // ---- locked behaviour ----------------------------------------------------------------------

    /**
     * Background running. When {@code true}, closing the window always keeps FAM running in the system
     * tray so scheduled announcements keep playing, and the user cannot turn this off (Settings shows
     * it as "Always on"). Set to {@code false} to give the user a normal on/off checkbox again.
     */
    public static final boolean BACKGROUND_RUNNING_ALWAYS_ON = true;

    // ---- default values (used on first run and by "Reset to defaults") ------------------------

    /** Lower other applications while an announcement plays. */
    public static final boolean DEFAULT_DUCK_ENABLED = true;

    /** Percentage of its normal volume that other applications are lowered to (5 to 95). */
    public static final int DEFAULT_DUCK_PERCENT = 15;

    /** Milliseconds other applications take to fade down before an announcement and back up after it (0 = instant). */
    public static final int DEFAULT_DUCK_FADE_MS = 800;

    /** SKIP, GRACE or TODAY: what to do with announcements missed while FAM was not running. */
    public static final String DEFAULT_MISSED_POLICY = "GRACE";

    /** Grace period in minutes, used when the missed policy is GRACE. */
    public static final int DEFAULT_GRACE_MINUTES = 10;

    /** Show times in the 24-hour format. */
    public static final boolean DEFAULT_CLOCK_24H = false;

    /** Only used when {@link #BACKGROUND_RUNNING_ALWAYS_ON} is {@code false}. */
    public static final boolean DEFAULT_MINIMIZE_TO_TRAY = true;

    /** Start FAM when the user signs in to Windows (installed version only). */
    public static final boolean DEFAULT_AUTOSTART = false;

    /** Days of announcement history to keep (at least 7). */
    public static final int DEFAULT_RETENTION_DAYS = 365;

    /** Opening and closing sounds: empty for none, "chime:rising" or "chime:falling". */
    public static final String DEFAULT_START_SOUND = "chime:rising";
    public static final String DEFAULT_END_SOUND = "chime:falling";

    /** Pause (milliseconds) between the opening sound and the announcement, and between it and the closing sound. */
    public static final int DEFAULT_START_GAP_MS = 500;
    public static final int DEFAULT_END_GAP_MS = 500;

    private DeveloperSettings() {
    }
}