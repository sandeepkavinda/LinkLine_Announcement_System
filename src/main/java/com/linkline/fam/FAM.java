package com.linkline.fam;

import com.linkline.fam.platform.LogSetup;
import com.linkline.fam.platform.SingleInstance;
import com.linkline.fam.service.SettingsService;
import com.linkline.fam.ui.Dialogs;
import com.linkline.fam.ui.MainFrame;
import com.linkline.fam.ui.SplashScreen;
import com.linkline.fam.ui.Theme;
import com.linkline.fam.ui.Tray;
import com.linkline.fam.util.AppPaths;
import java.awt.Frame;
import java.io.IOException;
import java.util.Arrays;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;

/** Factory Announcement Manager: entry point. */
public final class FAM {

    private static final Logger LOG = Logger.getLogger(FAM.class.getName());

    private static AppContext context;
    private static MainFrame frame;
    private static final Tray TRAY = new Tray();
    private static final SingleInstance INSTANCE = new SingleInstance();
    private static boolean exiting;

    private FAM() {
    }

    public static void main(String[] args) {
        boolean minimized = Arrays.asList(args).contains("--minimized");
        try {
            AppPaths.ensureDirectories();
        } catch (IOException e) {
            SwingUtilities.invokeLater(() -> {
                Theme.install();
                Dialogs.error(null, "FAM cannot start",
                        "FAM could not create its data folder:\n" + AppPaths.dataDir() + "\n\n" + e.getMessage());
                System.exit(1);
            });
            return;
        }
        LogSetup.init();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> LOG.log(Level.SEVERE, "Uncaught error in " + t.getName(), e));

        if (!INSTANCE.acquire(AppPaths.lockFile())) {
            SwingUtilities.invokeLater(() -> {
                Theme.install();
                Dialogs.info(null, AppInfo.NAME, "FAM is already running on this computer.\n"
                        + "Look for its icon in the system tray, next to the clock.");
                System.exit(0);
            });
            return;
        }
        SwingUtilities.invokeLater(() -> start(minimized));
    }

    private static void start(boolean minimized) {
        Theme.install();
        // The loading screen is skipped when FAM starts minimized (for example at Windows sign-in).
        SplashScreen splash = minimized ? null : new SplashScreen();
        if (splash != null) {
            splash.show();
            splash.progress(0.10, "Starting…");
        }
        // The database is opened off the event thread so the loading screen keeps moving.
        Thread loader = new Thread(() -> {
            AppContext created;
            try {
                if (splash != null) {
                    splash.progress(0.25, "Opening database…");
                }
                created = new AppContext();
            } catch (RuntimeException e) {
                SwingUtilities.invokeLater(() -> startupFailed(splash, e));
                return;
            }
            if (splash != null) {
                splash.progress(0.55, "Preparing the interface…");
            }
            AppContext ready = created;
            SwingUtilities.invokeLater(() -> launch(ready, minimized, splash));
        }, "fam-startup");
        loader.start();
    }

    private static void startupFailed(SplashScreen splash, RuntimeException e) {
        LOG.log(Level.SEVERE, "Startup failed", e);
        if (splash != null) {
            splash.dispose();
        }
        Dialogs.error(null, "FAM cannot start",
                "FAM could not open its database.\n\n" + e.getMessage()
                        + "\n\nDetails are in the log folder:\n" + AppPaths.logsDir());
        INSTANCE.release();
        System.exit(1);
    }

    /** Builds the window on the event thread, starts the services, then reveals the window. */
    private static void launch(AppContext created, boolean minimized, SplashScreen splash) {
        context = created;
        boolean trayOk;
        try {
            frame = new MainFrame(context, FAM::requestExit, FAM::closeWindow);
            trayOk = TRAY.install(FAM::showWindow, FAM::requestExit);
        } catch (RuntimeException e) {
            context.close();
            startupFailed(splash, e);
            return;
        }
        if (splash != null) {
            splash.progress(0.85, "Starting the scheduler…");
        }

        // Make sure volumes are restored and the database is closed even if Windows is shutting down.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (context != null) {
                context.close();
            }
        }, "fam-shutdown"));

        context.start();

        Runnable reveal = () -> {
            if (minimized) {
                if (trayOk) {
                    frame.setVisible(false);
                } else {
                    frame.setExtendedState(Frame.ICONIFIED);
                    frame.setVisible(true);
                }
            } else {
                frame.setVisible(true);
                frame.toFront();
            }
            LOG.info(AppInfo.NAME + " " + AppInfo.VERSION + " started");
        };
        if (splash == null) {
            reveal.run();
        } else {
            splash.finish(reveal);
        }
    }

    private static void showWindow() {
        SwingUtilities.invokeLater(() -> {
            frame.setVisible(true);
            frame.setExtendedState(Frame.NORMAL);
            frame.toFront();
            frame.requestFocus();
        });
    }

    /** The window's close button: hide to the tray (announcements keep running) or exit. */
    private static void closeWindow() {
        SettingsService settings = context.settings;
        if (settings.minimizeToTray() && Tray.isSupported()) {
            frame.setVisible(false);
            if (!settings.getBool(SettingsService.TRAY_HINT_SHOWN, false)) {
                settings.setQuietly(SettingsService.TRAY_HINT_SHOWN, "true");
                TRAY.message(AppInfo.NAME, "FAM is still running and will play announcements on schedule. "
                        + "Right-click this icon to open or exit.");
            }
        } else {
            requestExit();
        }
    }

    /** Asks for confirmation when needed, then shuts everything down in order. */
    private static void requestExit() {
        SwingUtilities.invokeLater(() -> {
            if (exiting) {
                return;
            }
            boolean playing = context.announcements.isPlaying();
            String message = playing
                    ? "An announcement is playing right now. Exit anyway?\nOther applications' volumes will be restored."
                    : "Exit FAM?\nScheduled announcements will not play while FAM is closed.";
            frame.setVisible(true);
            if (!Dialogs.confirm(frame, "Exit FAM", message, "Exit", true)) {
                return;
            }
            exiting = true;
            frame.setVisible(false);
            TRAY.remove();
            frame.shutdown();
            Thread closer = new Thread(() -> {
                try {
                    context.close(); // stops the scheduler, restores volumes, closes the database
                } finally {
                    INSTANCE.release();
                    System.exit(0);
                }
            }, "fam-exit");
            closer.start();
        });
    }
}