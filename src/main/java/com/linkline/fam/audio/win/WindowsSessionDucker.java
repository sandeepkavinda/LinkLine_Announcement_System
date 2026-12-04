package com.linkline.fam.audio.win;

import com.linkline.fam.audio.DuckJournal;
import com.linkline.fam.audio.SessionDucker;
import com.sun.jna.WString;
import com.sun.jna.ptr.FloatByReference;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Lowers the volume of every other application's audio session while an announcement plays, using
 * IAudioSessionManager2 / IAudioSessionEnumerator / IAudioSessionControl2 / ISimpleAudioVolume.
 * Only per-application session volumes are changed. The Windows master volume is never touched and
 * nothing is muted.
 */
public final class WindowsSessionDucker implements SessionDucker {

    private static final Logger LOG = Logger.getLogger(WindowsSessionDucker.class.getName());

    /** Volume read back after ducking may differ by a hair; a bigger difference means the user moved it. */
    private static final float USER_CHANGE_TOLERANCE = 0.015f;
    private static final long RESCAN_INTERVAL_MS = 400;
    /** Time between two steps of a fade. */
    private static final int STEP_MS = 25;

    private final DuckJournal journal;
    private final long ownPid = ProcessHandle.current().pid();

    public WindowsSessionDucker(DuckJournal journal) {
        this.journal = journal;
    }

    @Override
    public boolean isSupported() {
        return true;
    }

    @Override
    public String description() {
        return "Windows Core Audio session volumes (per application)";
    }

    @Override
    public Handle begin(double factor, int fadeMs) throws Exception {
        float f = (float) Math.max(0.0, Math.min(1.0, factor));
        Ducking ducking = new Ducking(f, Math.max(0, Math.min(5000, fadeMs)));
        ducking.start();
        return ducking;
    }

    // ---- one ducking operation --------------------------------------------------------

    /** One application's audio session and where its volume stands. Only touched on the COM thread. */
    private static final class Captured {
        final DuckJournal.Entry entry;
        final ComPtr volume;
        /** The volume FAM last set (or the original, before anything was changed). */
        float level;
        /** Where the fade back up starts from. */
        float rampStart;
        /** The user changed this session's volume during the announcement: leave it alone. */
        boolean leaveAlone;

        Captured(DuckJournal.Entry entry, ComPtr volume) {
            this.entry = entry;
            this.volume = volume;
            this.level = entry.original();
        }
    }

    private final class Ducking implements Handle {

        private final float factor;
        private final int fadeMs;
        /** Only touched on the COM thread. */
        private final Map<String, Captured> captured = new LinkedHashMap<>();
        private boolean closed;
        private volatile boolean closing;
        private volatile int count;
        private ScheduledExecutorService watcher;
        private boolean wasInterrupted;

        Ducking(float factor, int fadeMs) {
            this.factor = factor;
            this.fadeMs = fadeMs;
        }

        /** Lowers the other applications, fading if a fade time is set, then keeps watching for new ones. */
        void start() throws Exception {
            try {
                if (fadeMs <= 0) {
                    rescan(true);
                } else {
                    rescan(false); // remember every session and its original volume, change nothing yet
                    fade(false);
                }
                startWatching();
            } catch (Exception e) {
                restore(); // never leave applications part-way lowered
                throw e;
            }
            keepInterrupt();
        }

        void rescan(boolean applyNow) throws Exception {
            ComThread.call(() -> {
                if (!closed && !closing) {
                    scanAllDevices(applyNow);
                }
                return null;
            });
        }

        /** Applications can open (or start playing) during an announcement; duck those as well. */
        void startWatching() {
            watcher = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "fam-duck-watch");
                t.setDaemon(true);
                return t;
            });
            watcher.scheduleWithFixedDelay(() -> {
                try {
                    rescan(true); // a session that appears now is lowered at once
                } catch (Exception e) {
                    LOG.log(Level.FINE, "Re-scan of audio sessions failed", e);
                }
            }, RESCAN_INTERVAL_MS, RESCAN_INTERVAL_MS, TimeUnit.MILLISECONDS);
        }

        @Override
        public int sessionCount() {
            return count;
        }

        @Override
        public void restore() {
            closing = true;
            if (watcher != null) {
                watcher.shutdownNow();
            }
            try {
                ComThread.call(() -> {
                    prepareRamp();
                    return null;
                });
                if (fadeMs > 0) {
                    fade(true);
                }
            } catch (Exception e) {
                LOG.log(Level.FINE, "Fading the volumes back up failed; restoring them directly", e);
            }
            try {
                ComThread.call(() -> {
                    if (!closed) {
                        closed = true;
                        finishRestore();
                    }
                    return null;
                });
            } catch (Exception e) {
                // The journal still holds the original volumes, so the next start can finish the job.
                LOG.log(Level.SEVERE, "Restoring application volumes failed", e);
            }
            keepInterrupt();
        }

        // ---- fading -------------------------------------------------------------------------

        /** Moves every captured session in small steps: down to the ducked level, or back up to the original. */
        private void fade(boolean up) throws Exception {
            int steps = Math.max(1, fadeMs / STEP_MS);
            for (int i = 1; i <= steps; i++) {
                float t = ease((float) i / steps);
                ComThread.call(() -> {
                    setLevels(t, up);
                    return null;
                });
                if (i < steps) {
                    pause(STEP_MS);
                }
            }
        }

        private void setLevels(float t, boolean up) {
            for (Captured c : captured.values()) {
                if (c.leaveAlone) {
                    continue;
                }
                float target = up
                        ? c.rampStart + (c.entry.original() - c.rampStart) * t
                        : c.entry.original() + (c.entry.ducked() - c.entry.original()) * t;
                try {
                    c.volume.invoke(CoreAudio.VOL_SET_MASTER, Float.valueOf(target), null);
                    c.level = target;
                } catch (RuntimeException e) {
                    LOG.log(Level.FINE, "Could not set one session while fading (it probably closed)", e);
                }
            }
        }

        /** Before fading up: note where each session is, and skip any the user changed themselves. */
        private void prepareRamp() {
            for (Captured c : captured.values()) {
                try {
                    FloatByReference current = new FloatByReference();
                    if (c.volume.invoke(CoreAudio.VOL_GET_MASTER, current) < 0) {
                        c.leaveAlone = true;
                    } else if (Math.abs(current.getValue() - c.level) > USER_CHANGE_TOLERANCE) {
                        c.leaveAlone = true;
                        LOG.info("Volume of a session was changed during the announcement; leaving the user's value");
                    } else {
                        c.rampStart = current.getValue();
                    }
                } catch (RuntimeException e) {
                    c.leaveAlone = true;
                }
            }
        }

        /** Puts every session at its original volume (unless the user changed it) and lets go of it. */
        private void finishRestore() {
            for (Captured c : captured.values()) {
                try {
                    if (!c.leaveAlone) {
                        c.volume.invoke(CoreAudio.VOL_SET_MASTER, Float.valueOf(c.entry.original()), null);
                    }
                } catch (RuntimeException e) {
                    LOG.log(Level.FINE, "Could not restore one session (it probably closed)", e);
                } finally {
                    c.volume.close();
                }
            }
            captured.clear();
            journal.clear();
        }

        /** A gentle start and finish, so the change in volume does not sound like a ramp. */
        private float ease(float x) {
            return x * x * (3f - 2f * x);
        }

        private void pause(long ms) {
            if (wasInterrupted) {
                return; // shutting down: finish quickly
            }
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                // Not re-asserted yet: that would make the remaining Core Audio calls fail. Done in keepInterrupt().
                wasInterrupted = true;
            }
        }

        private void keepInterrupt() {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }

        // ---- finding sessions ---------------------------------------------------------------

        private void scanAllDevices(boolean applyNow) {
            try (ComPtr enumerator = CoreAudio.createEnumerator();
                 ComPtr devices = enumerator.getInterface("EnumAudioEndpoints",
                         CoreAudio.ENUM_ENUM_AUDIO_ENDPOINTS, CoreAudio.E_RENDER, CoreAudio.DEVICE_STATE_ACTIVE)) {
                int n = CoreAudio.count(devices, CoreAudio.COLL_GET_COUNT);
                for (int i = 0; i < n; i++) {
                    try (ComPtr device = devices.getInterface("IMMDeviceCollection::Item", CoreAudio.COLL_ITEM, i)) {
                        scanDevice(device, applyNow);
                    } catch (ComException e) {
                        LOG.log(Level.FINE, "Skipping an output device while ducking", e);
                    }
                }
            }
        }

        private void scanDevice(ComPtr device, boolean applyNow) {
            String deviceId = CoreAudio.deviceId(device);
            try (ComPtr manager = CoreAudio.activate(device, CoreAudio.IID_IAUDIO_SESSION_MANAGER2);
                 ComPtr sessions = manager.getInterface("GetSessionEnumerator", CoreAudio.MGR_GET_SESSION_ENUMERATOR)) {
                int n = CoreAudio.count(sessions, CoreAudio.SENUM_GET_COUNT);
                for (int i = 0; i < n; i++) {
                    // A session can disappear between enumeration and use; that is not an error.
                    try (ComPtr control = sessions.getInterface("GetSession", CoreAudio.SENUM_GET_SESSION, i)) {
                        duckSession(deviceId, control, applyNow);
                    } catch (ComException e) {
                        LOG.log(Level.FINE, "Skipping an audio session while ducking", e);
                    }
                }
            }
        }

        private void duckSession(String deviceId, ComPtr control, boolean applyNow) {
            IntByReference state = new IntByReference();
            control.check("IAudioSessionControl::GetState", CoreAudio.CTL_GET_STATE, state);
            if (state.getValue() == CoreAudio.AUDIO_SESSION_STATE_EXPIRED) {
                return;
            }
            try (ComPtr control2 = control.queryInterface(CoreAudio.IID_IAUDIO_SESSION_CONTROL2)) {
                IntByReference pid = new IntByReference();
                control2.check("GetProcessId", CoreAudio.CTL2_GET_PROCESS_ID, pid);
                if (pid.getValue() == ownPid) {
                    return; // FAM's own audio session is never lowered
                }
                PointerByReference idRef = new PointerByReference();
                control2.check("GetSessionInstanceIdentifier", CoreAudio.CTL2_GET_SESSION_INSTANCE_ID, idRef);
                String instanceId = CoreAudio.takeString(idRef);
                if (instanceId == null) {
                    return;
                }
                String key = deviceId + "|" + instanceId;
                if (captured.containsKey(key)) {
                    return; // already captured; never take an already-lowered volume as "original"
                }

                ComPtr volume = control.queryInterface(CoreAudio.IID_ISIMPLE_AUDIO_VOLUME);
                boolean keep = false;
                try {
                    FloatByReference current = new FloatByReference();
                    volume.check("ISimpleAudioVolume::GetMasterVolume", CoreAudio.VOL_GET_MASTER, current);
                    float original = current.getValue();
                    float ducked = original * factor;
                    DuckJournal.Entry entry = new DuckJournal.Entry(key, deviceId, instanceId, original, ducked);
                    journal.save(entry); // written first, so a crash can still be repaired
                    Captured c = new Captured(entry, volume);
                    if (applyNow) {
                        volume.check("ISimpleAudioVolume::SetMasterVolume", CoreAudio.VOL_SET_MASTER,
                                Float.valueOf(ducked), null);
                        c.level = ducked;
                    }
                    captured.put(key, c);
                    count = captured.size();
                    keep = true;
                } finally {
                    if (!keep) {
                        volume.close();
                    }
                }
            }
        }
    }

    /**
     * Crash recovery: a volume anywhere between the ducked and the original value was left there by FAM
     * (possibly part-way through a fade), so it goes back to the original. Anything else was set by the user.
     */
    private static void restoreIfOurs(ComPtr volume, float currentVolume, DuckJournal.Entry entry) {
        boolean ours = currentVolume >= entry.ducked() - USER_CHANGE_TOLERANCE
                && currentVolume <= entry.original() + USER_CHANGE_TOLERANCE;
        if (ours) {
            volume.invoke(CoreAudio.VOL_SET_MASTER, Float.valueOf(entry.original()), null);
        } else {
            LOG.info("Volume of a session was changed during the announcement; leaving the user's value");
        }
    }

    // ---- crash recovery ---------------------------------------------------------------

    @Override
    public void recoverFromJournal() {
        List<DuckJournal.Entry> entries = journal.load();
        if (entries.isEmpty()) {
            return;
        }
        LOG.warning("Found " + entries.size() + " ducked sessions from a previous run; restoring volumes");
        try {
            ComThread.call(() -> {
                restoreEntries(entries);
                return null;
            });
            journal.clear();
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Recovery of application volumes failed; will retry at next start", e);
        }
    }

    private void restoreEntries(List<DuckJournal.Entry> entries) {
        Map<String, DuckJournal.Entry> byKey = new HashMap<>();
        Map<String, Boolean> devices = new LinkedHashMap<>();
        for (DuckJournal.Entry e : entries) {
            byKey.put(e.key(), e);
            devices.put(e.deviceId(), Boolean.TRUE);
        }
        try (ComPtr enumerator = CoreAudio.createEnumerator()) {
            for (String deviceId : devices.keySet()) {
                try (ComPtr device = enumerator.getInterface("IMMDeviceEnumerator::GetDevice",
                        CoreAudio.ENUM_GET_DEVICE, new WString(deviceId));
                     ComPtr manager = CoreAudio.activate(device, CoreAudio.IID_IAUDIO_SESSION_MANAGER2);
                     ComPtr sessions = manager.getInterface("GetSessionEnumerator", CoreAudio.MGR_GET_SESSION_ENUMERATOR)) {
                    int n = CoreAudio.count(sessions, CoreAudio.SENUM_GET_COUNT);
                    for (int i = 0; i < n; i++) {
                        try (ComPtr control = sessions.getInterface("GetSession", CoreAudio.SENUM_GET_SESSION, i);
                             ComPtr control2 = control.queryInterface(CoreAudio.IID_IAUDIO_SESSION_CONTROL2)) {
                            PointerByReference idRef = new PointerByReference();
                            control2.check("GetSessionInstanceIdentifier", CoreAudio.CTL2_GET_SESSION_INSTANCE_ID, idRef);
                            String instanceId = CoreAudio.takeString(idRef);
                            DuckJournal.Entry entry = byKey.get(deviceId + "|" + instanceId);
                            if (entry == null) {
                                continue;
                            }
                            try (ComPtr volume = control.queryInterface(CoreAudio.IID_ISIMPLE_AUDIO_VOLUME)) {
                                FloatByReference current = new FloatByReference();
                                volume.check("GetMasterVolume", CoreAudio.VOL_GET_MASTER, current);
                                restoreIfOurs(volume, current.getValue(), entry);
                            }
                        } catch (ComException e) {
                            LOG.log(Level.FINE, "Skipping a session during recovery", e);
                        }
                    }
                } catch (ComException e) {
                    LOG.log(Level.FINE, "Device unavailable during recovery: " + deviceId, e);
                }
            }
        }
    }
}