package com.linkline.fam.ui.pages;

import com.linkline.fam.AppContext;
import com.linkline.fam.AppInfo;
import com.linkline.fam.DeveloperSettings;
import com.linkline.fam.platform.AutoStart;
import com.linkline.fam.platform.LogSetup;
import com.linkline.fam.platform.Os;
import com.linkline.fam.service.SettingsService;
import com.linkline.fam.ui.Async;
import com.linkline.fam.ui.Dialogs;
import com.linkline.fam.ui.Theme;
import com.linkline.fam.ui.Toast;
import com.linkline.fam.ui.Ui;
import com.linkline.fam.ui.components.Card;
import com.linkline.fam.ui.components.Icons.Glyph;
import com.linkline.fam.ui.components.Page;
import com.linkline.fam.util.AppPaths;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.text.DefaultFormatter;

/**
 * The hidden Developer page for the person who installs and maintains FAM. It is not in the sidebar;
 * {@link com.linkline.fam.ui.MainFrame} opens it with a secret shortcut and a passcode.
 * Changes are held until "Save changes" is pressed, like the Settings page.
 */
public final class DeveloperPage extends Page {

    /** One entry in the log level list. */
    private record Level(String key, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final Level[] LEVELS = {
        new Level("WARNING", "Quiet: problems only"),
        new Level("INFO", "Normal"),
        new Level("FINE", "Detailed: for troubleshooting"),
    };

    private final JCheckBox tray = new JCheckBox("Keep running in the system tray when the window is closed");
    private final JCheckBox autostart = new JCheckBox("Start FAM when the user signs in to Windows");
    private final JSpinner retention = new JSpinner(new SpinnerNumberModel(365, 7, 3650, 7));
    private final JComboBox<Level> logLevel = Ui.combo(LEVELS);

    private final JLabel pending = Ui.label("", 12.5f, Theme.TEXT_MUTED, Font.PLAIN);
    private final JButton save = Ui.button("Save changes", Glyph.CHECK, Ui.Kind.PRIMARY);
    private final JButton reset = Ui.button("Reset to defaults", Glyph.REFRESH, Ui.Kind.SECONDARY);
    private final JButton discard = Ui.button("Discard changes", Glyph.CLOSE, Ui.Kind.SECONDARY);

    private Map<String, String> saved;
    private boolean loading;

    public DeveloperPage(AppContext ctx, Runnable onLock) {
        super(ctx);
        setBorder(Ui.pad(Theme.PAD, Theme.PAD, 12, Theme.PAD));

        JPanel column = Ui.transparent(null);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));

        // ---- behaviour
        Card behaviour = SettingsPage.section("Behaviour");
        SettingsPage.row(behaviour, "Background running",
                "When the window is closed FAM stays in the system tray and announcements keep playing. "
                        + "Turn off to make the close button exit FAM.", tray);
        SettingsPage.row(behaviour, "Startup",
                AutoStart.isSupported() || !Os.isWindows()
                        ? "Opens FAM minimized to the tray when the user signs in to Windows."
                        : "Available in the installed version of FAM (FAM.exe).", autostart);
        column.add(behaviour);

        // ---- data and history
        column.add(Ui.vgap(16));
        Card data = SettingsPage.section("Data and history");
        SettingsPage.row(data, "History retention", "Older history entries are removed when FAM starts.",
                retentionRow());
        JButton openData = Ui.button("Open folder", Glyph.FOLDER, Ui.Kind.SECONDARY);
        openData.addActionListener(e -> openFolder(AppPaths.dataDir()));
        SettingsPage.row(data, "Data folder", AppPaths.dataDir()
                + "\nDatabase, imported audio and logs are stored here. Nothing is sent online.", openData);
        JButton openLogs = Ui.button("Open logs", Glyph.FOLDER, Ui.Kind.SECONDARY);
        openLogs.addActionListener(e -> openFolder(AppPaths.logsDir()));
        SettingsPage.row(data, "Log files", AppPaths.logsDir()
                + "\nSend these files when something goes wrong on a factory PC.", openLogs);
        column.add(data);

        // ---- database tools
        column.add(Ui.vgap(16));
        Card database = SettingsPage.section("Database");
        JButton backup = Ui.button("Back up…", Glyph.EXPORT, Ui.Kind.SECONDARY);
        backup.addActionListener(e -> backupDatabase());
        SettingsPage.row(database, "Back up the database",
                "Saves a complete copy of schedules, settings and history while FAM keeps running.\n"
                        + "Imported audio files are not included; copy the audio folder as well.", backup);
        JButton compact = Ui.button("Compact", Glyph.REFRESH, Ui.Kind.SECONDARY);
        compact.addActionListener(e -> compactDatabase());
        SettingsPage.row(database, "Compact the database",
                "Gives back unused space after a lot of history was cleared. Takes a moment.", compact);
        column.add(database);

        // ---- diagnostics
        column.add(Ui.vgap(16));
        Card diagnostics = SettingsPage.section("Diagnostics");
        logLevel.setPreferredSize(new Dimension(250, 34));
        SettingsPage.row(diagnostics, "Log detail",
                "How much FAM writes to its log files. Detailed grows the files faster; use it only while "
                        + "looking for a problem.", logLevel);
        JButton copy = Ui.button("Copy", Glyph.COPY, Ui.Kind.SECONDARY);
        copy.addActionListener(e -> copyDiagnostics());
        SettingsPage.row(diagnostics, "System information",
                "Copies the version, Windows and Java details, folders and counts so you can paste them into a message.",
                copy);
        column.add(diagnostics);

        // ---- session
        column.add(Ui.vgap(16));
        Card session = SettingsPage.section("Developer access");
        JButton lock = Ui.button("Lock page", Glyph.POWER, Ui.Kind.SECONDARY);
        lock.addActionListener(e -> onLock.run());
        SettingsPage.row(session, "Lock the Developer page",
                "Hides this page again. Open it with Ctrl+Shift+F12, or click the company logo 7 times.", lock);
        column.add(session);

        JPanel wrap = Ui.transparent(new BorderLayout());
        wrap.add(column, BorderLayout.NORTH);
        add(Ui.scroll(wrap), BorderLayout.CENTER);
        add(buildActionBar(), BorderLayout.SOUTH);

        if (retention.getEditor() instanceof JSpinner.DefaultEditor editor) {
            JFormattedTextField field = editor.getTextField();
            if (field.getFormatter() instanceof DefaultFormatter f) {
                f.setCommitsOnValidEdit(true);
            }
            field.setFocusLostBehavior(JFormattedTextField.COMMIT_OR_REVERT);
        }

        tray.addActionListener(e -> changed());
        autostart.addActionListener(e -> changed());
        retention.addChangeListener(e -> changed());
        logLevel.addActionListener(e -> changed());
        save.addActionListener(e -> save());
        reset.addActionListener(e -> resetToDefaults());
        discard.addActionListener(e -> discardChanges());

        refreshOn(com.linkline.fam.service.EventBus.Topic.SETTINGS);
    }

    @Override
    public String title() {
        return "Developer settings";
    }

    @Override
    public String subtitle() {
        return "For the person who installs and maintains " + AppInfo.SHORT_NAME + " · not shown to users";
    }

    // ---- bottom bar -----------------------------------------------------------------------------

    private JComponent buildActionBar() {
        JPanel bar = new JPanel(new BorderLayout(16, 0));
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER_SOFT), Ui.pad(12, 2, 0, 2)));
        bar.add(pending, BorderLayout.WEST);
        JPanel buttons = Ui.transparent(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.add(reset);
        buttons.add(discard);
        buttons.add(save);
        bar.add(buttons, BorderLayout.EAST);
        reset.setToolTipText("Restore the settings on this page to their default values");
        discard.setToolTipText("Put back the saved values and drop the changes you have not saved");
        return bar;
    }

    private JPanel retentionRow() {
        JPanel p = Ui.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        retention.setPreferredSize(new Dimension(90, 34));
        p.add(retention);
        p.add(Ui.muted("days"));
        return p;
    }

    // ---- values -----------------------------------------------------------------------------------

    private boolean autostartAvailable() {
        return Os.isWindows() && AutoStart.isSupported();
    }

    private Map<String, String> formValues() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.MINIMIZE_TO_TRAY, Boolean.toString(tray.isSelected()));
        m.put(SettingsService.RETENTION_DAYS, retention.getValue().toString());
        m.put(SettingsService.LOG_LEVEL, logLevel.getSelectedItem() instanceof Level l ? l.key() : "INFO");
        m.put(SettingsService.AUTOSTART, Boolean.toString(autostart.isSelected()));
        return m;
    }

    private Map<String, String> storedValues() {
        SettingsService s = ctx.settings;
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.MINIMIZE_TO_TRAY, Boolean.toString(s.minimizeToTray()));
        m.put(SettingsService.RETENTION_DAYS, Integer.toString(s.retentionDays()));
        m.put(SettingsService.LOG_LEVEL, s.logLevel());
        m.put(SettingsService.AUTOSTART, Boolean.toString(autostartAvailable() && AutoStart.isEnabled()));
        return m;
    }

    private boolean isDirty() {
        return saved != null && !formValues().equals(saved);
    }

    private void apply(Map<String, String> v) {
        loading = true;
        tray.setSelected(Boolean.parseBoolean(v.get(SettingsService.MINIMIZE_TO_TRAY)));
        retention.setValue(Integer.parseInt(v.get(SettingsService.RETENTION_DAYS)));
        for (Level l : LEVELS) {
            if (l.key().equals(v.get(SettingsService.LOG_LEVEL))) {
                logLevel.setSelectedItem(l);
            }
        }
        boolean autoOk = autostartAvailable();
        autostart.setEnabled(autoOk);
        autostart.setSelected(autoOk && Boolean.parseBoolean(v.get(SettingsService.AUTOSTART)));
        loading = false;
        updateState();
    }

    @Override
    protected void refresh() {
        boolean keepEdits = isDirty();
        Map<String, String> shown = keepEdits ? formValues() : storedValues();
        saved = storedValues();
        apply(shown);
    }

    private void changed() {
        if (!loading) {
            updateState();
        }
    }

    private void updateState() {
        boolean dirty = isDirty();
        save.setEnabled(dirty);
        discard.setEnabled(dirty);
        if (dirty) {
            pending.setIcon(Ui.dot(Theme.WARNING, 16));
            pending.setIconTextGap(8);
            pending.setText("You have unsaved changes");
        } else {
            pending.setIcon(null);
            pending.setText("No unsaved changes");
        }
    }

    // ---- save, discard, reset ---------------------------------------------------------------------

    private void save() {
        try {
            retention.commitEdit();
        } catch (java.text.ParseException ignored) {
            // an invalid number goes back to the last valid one
        }
        requestFocusInWindow();
        Map<String, String> form = formValues();
        boolean autoOk = autostartAvailable();
        boolean wantAuto = Boolean.parseBoolean(form.get(SettingsService.AUTOSTART));
        boolean hadAuto = Boolean.parseBoolean(saved.get(SettingsService.AUTOSTART));
        if (autoOk && wantAuto != hadAuto) {
            try {
                AutoStart.set(wantAuto);
            } catch (RuntimeException ex) {
                autostart.setSelected(hadAuto);
                updateState();
                Dialogs.error(this, "Cannot change startup setting", String.valueOf(ex.getMessage()));
                return;
            }
        }
        if (!autoOk) {
            form.remove(SettingsService.AUTOSTART);
        }
        ctx.settings.saveAll(form);
        LogSetup.apply(ctx.settings.logLevel());
        saved = storedValues();
        updateState();
        Toast.info(this, "Developer settings saved");
    }

    private void discardChanges() {
        requestFocusInWindow();
        saved = storedValues();
        apply(saved);
        Toast.notice(this, "Changes discarded");
    }

    private void resetToDefaults() {
        if (!Dialogs.confirm(this, "Reset to defaults",
                "Reset every setting on the Developer page to its default value?", "Reset", true)) {
            return;
        }
        if (autostartAvailable() && AutoStart.isEnabled() != DeveloperSettings.DEFAULT_AUTOSTART) {
            try {
                AutoStart.set(DeveloperSettings.DEFAULT_AUTOSTART);
            } catch (RuntimeException ex) {
                Dialogs.error(this, "Cannot change startup setting", String.valueOf(ex.getMessage()));
            }
        }
        ctx.settings.resetDeveloperToDefaults();
        if (autostartAvailable()) {
            ctx.settings.setQuietly(SettingsService.AUTOSTART, Boolean.toString(AutoStart.isEnabled()));
        }
        LogSetup.apply(ctx.settings.logLevel());
        saved = storedValues();
        apply(saved);
        Toast.notice(this, "Developer settings were reset to their defaults");
    }

    // ---- tools ----------------------------------------------------------------------------------------

    private void openFolder(Path folder) {
        try {
            java.nio.file.Files.createDirectories(folder);
            java.awt.Desktop.getDesktop().open(folder.toFile());
        } catch (Exception e) {
            Dialogs.error(this, "Cannot open folder", folder + "\n\n" + e.getMessage());
        }
    }

    private void backupDatabase() {
        Path target = Dialogs.chooseSaveFile(this, "Back up the database", "fam-backup-" + LocalDate.now() + ".db");
        if (target == null) {
            return;
        }
        Async.run(() -> ctx.db.backupTo(target),
                () -> Toast.info(this, "Database backed up"),
                err -> Dialogs.error(this, "Backup failed", String.valueOf(err.getMessage())));
    }

    private void compactDatabase() {
        long before = ctx.db.fileSize();
        Async.run(ctx.db::compact,
                () -> Toast.info(this, "Database compacted: " + size(before) + " to " + size(ctx.db.fileSize())),
                err -> Dialogs.error(this, "Compact failed", String.valueOf(err.getMessage())));
    }

    private void copyDiagnostics() {
        Duration up = Duration.between(ctx.startedAt, Instant.now());
        StringBuilder sb = new StringBuilder();
        sb.append(AppInfo.NAME).append(' ').append(AppInfo.VERSION).append('\n');
        sb.append("Java: ").append(System.getProperty("java.version")).append(" (")
                .append(System.getProperty("java.vendor")).append(")\n");
        sb.append("OS: ").append(System.getProperty("os.name")).append(' ')
                .append(System.getProperty("os.version")).append(' ').append(System.getProperty("os.arch")).append('\n');
        sb.append("Data folder: ").append(AppPaths.dataDir()).append('\n');
        sb.append("Database: ").append(AppPaths.databaseFile()).append(" (").append(size(ctx.db.fileSize())).append(")\n");
        sb.append("Schedules: ").append(ctx.scheduleRepo.findAll().size()).append('\n');
        sb.append("Audio files: ").append(ctx.library.list().size()).append('\n');
        sb.append("Scheduler running: ").append(ctx.scheduler.isRunning()).append('\n');
        sb.append("Output: ").append(ctx.devices.announcementOutputName()).append('\n');
        sb.append("Background running: ").append(ctx.settings.minimizeToTray()).append('\n');
        sb.append("History retention: ").append(ctx.settings.retentionDays()).append(" days\n");
        sb.append("Log detail: ").append(ctx.settings.logLevel()).append('\n');
        sb.append(String.format(Locale.ROOT, "Running for: %dh %02dm%n", up.toHours(), up.toMinutesPart()));
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(sb.toString()), null);
            Toast.info(this, "System information copied");
        } catch (RuntimeException e) {
            Dialogs.error(this, "Cannot copy", String.valueOf(e.getMessage()));
        }
    }

    private static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}