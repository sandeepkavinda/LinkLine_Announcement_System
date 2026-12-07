package com.linkline.fam.ui.pages;

import com.linkline.fam.AppContext;
import com.linkline.fam.AppInfo;
import com.linkline.fam.DeveloperSettings;
import com.linkline.fam.platform.AutoStart;
import com.linkline.fam.platform.LogSetup;
import com.linkline.fam.platform.Os;
import com.linkline.fam.service.AudioLibraryService;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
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

    /** One entry in the opening / closing sound lists. */
    private record Cue(String key, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final String P = SettingsService.DEFAULT_PREFIX;

    private static final Level[] LEVELS = {
        new Level("WARNING", "Quiet: problems only"),
        new Level("INFO", "Normal"),
        new Level("FINE", "Detailed: for troubleshooting"),
    };

    private final JCheckBox tray = new JCheckBox("Keep running in the system tray when the window is closed");
    private final JCheckBox autostart = new JCheckBox("Start FAM when the user signs in to Windows");
    private final JSpinner retention = new JSpinner(new SpinnerNumberModel(365, 7, 3650, 7));
    private final JComboBox<Level> logLevel = Ui.combo(LEVELS);

    // defaults handed to users (shown on their Settings page, restored by their "Reset to defaults")
    private final JCheckBox udDuck = new JCheckBox("Lower other applications while an announcement plays");
    private final JSpinner udDuckPercent = new JSpinner(new SpinnerNumberModel(50, 0, 95, 5));
    private final JSpinner udFade = new JSpinner(new SpinnerNumberModel(0.8, 0.0, 5.0, 0.1));
    private final JSpinner udVolume = new JSpinner(new SpinnerNumberModel(100, 5, 100, 5));
    private final JComboBox<Cue> udStart = Ui.combo(new Cue[0]);
    private final JComboBox<Cue> udEnd = Ui.combo(new Cue[0]);
    private final JSpinner udStartGap = new JSpinner(new SpinnerNumberModel(0.5, 0.0, 30.0, 0.5));
    private final JSpinner udEndGap = new JSpinner(new SpinnerNumberModel(0.5, 0.0, 30.0, 0.5));
    private final JComboBox<SettingsService.MissedPolicy> udMissed = Ui.combo(SettingsService.MissedPolicy.values());
    private final JSpinner udGrace = new JSpinner(new SpinnerNumberModel(10, 1, 720, 1));
    private final JCheckBox ud24h = new JCheckBox("Show times in the 24-hour format");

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

        // ---- defaults for users
        column.add(Ui.vgap(16));
        column.add(userDefaultsCard());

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

        for (JSpinner sp : new JSpinner[] {udDuckPercent, udFade, udVolume, udStartGap, udEndGap, udGrace}) {
            sp.setPreferredSize(new Dimension(90, 34));
            if (sp.getEditor() instanceof JSpinner.DefaultEditor ed) {
                if (ed.getTextField().getFormatter() instanceof DefaultFormatter f) {
                    f.setCommitsOnValidEdit(true);
                }
                ed.getTextField().setFocusLostBehavior(JFormattedTextField.COMMIT_OR_REVERT);
            }
            sp.addChangeListener(e -> changed());
        }
        udFade.setEditor(new JSpinner.NumberEditor(udFade, "0.0"));
        udStartGap.setEditor(new JSpinner.NumberEditor(udStartGap, "0.0"));
        udEndGap.setEditor(new JSpinner.NumberEditor(udEndGap, "0.0"));
        udStart.setPreferredSize(new Dimension(250, 34));
        udEnd.setPreferredSize(new Dimension(250, 34));
        udMissed.setPreferredSize(new Dimension(290, 34));
        udDuck.addActionListener(e -> changed());
        ud24h.addActionListener(e -> changed());
        udStart.addActionListener(e -> changed());
        udEnd.addActionListener(e -> changed());
        udMissed.addActionListener(e -> changed());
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

    private Card userDefaultsCard() {
        Card card = SettingsPage.section("Defaults for users");
        SettingsPage.row(card, "How defaults work",
                "These are the values users start with, and the ones \"Reset to defaults\" in their Settings restores. "
                        + "Anything left at its built-in value follows DeveloperSettings.java.", Ui.transparent(new BorderLayout()));
        // same order and names as the user's Settings page
        SettingsPage.row(card, "Announcement volume",
                "How loud FAM's own announcements and sounds play, in percent (5 to 100).", unit(udVolume, "%"));
        SettingsPage.row(card, "Announcement priority",
                "Lower other applications' volume while an announcement plays.", udDuck);
        SettingsPage.row(card, "Lowered volume",
                "Other applications play at this share of their normal volume during an announcement (0 to 95).",
                unit(udDuckPercent, "%"));
        SettingsPage.row(card, "Fade time",
                "How long other applications take to fade down before an announcement, and back up after it. 0 is instant.",
                unit(udFade, "seconds"));
        SettingsPage.row(card, "Opening sound",
                "Played once before each announcement, through the announcement output.", udStart);
        SettingsPage.row(card, "Pause after the opening sound",
                "Silence between the opening sound and the start of the announcement.", unit(udStartGap, "seconds"));
        SettingsPage.row(card, "Closing sound",
                "Played once after each announcement. Choose \u201cNone\u201d to play no sound.", udEnd);
        SettingsPage.row(card, "Pause before the closing sound",
                "Silence between the end of the announcement and the closing sound.", unit(udEndGap, "seconds"));
        SettingsPage.row(card, "When FAM was not running",
                "Announcements that were due while FAM was closed, or the computer was asleep.", udMissed);
        SettingsPage.row(card, "Grace period",
                "Used by \u201cPlay if the delay is within the grace period\u201d.", unit(udGrace, "minutes"));
        SettingsPage.row(card, "Time format", "How times are shown throughout FAM.", ud24h);

        JButton builtIn = Ui.button("Use built-in values", Glyph.REFRESH, Ui.Kind.SECONDARY);
        builtIn.setToolTipText("Fill these fields with the values written in DeveloperSettings.java (press Save to keep them)");
        builtIn.addActionListener(e -> {
            Map<String, String> v = formValues();
            ctx.settings.builtInDefaults().forEach((k, val) -> v.put(P + k, val));
            apply(v);
            changed();
        });
        JButton applyNow = Ui.button("Apply to this PC now", Glyph.CHECK, Ui.Kind.SECONDARY);
        applyNow.setToolTipText("Set this PC's Settings to the saved defaults, as if the user pressed Reset to defaults");
        applyNow.addActionListener(e -> applyDefaultsNow());
        JPanel buttons = Ui.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(builtIn);
        buttons.add(applyNow);
        SettingsPage.row(card, "This computer",
                "\"Apply to this PC now\" sets the user Settings on this PC to the saved defaults. Use it when you "
                        + "prepare a PC before handing it over.", buttons);
        return card;
    }

    private static JPanel unit(JSpinner spinner, String text) {
        JPanel p = Ui.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        p.add(spinner);
        p.add(Ui.muted(text));
        return p;
    }

    private void applyDefaultsNow() {
        if (isDirty()) {
            Toast.notice(this, "Save your changes first, then apply the defaults");
            return;
        }
        if (!Dialogs.confirm(this, "Apply defaults",
                "Set this PC's Settings (volume, sounds, missed announcements, time format) to the defaults above?",
                "Apply", false)) {
            return;
        }
        ctx.settings.resetToDefaults();
        Toast.info(this, "This PC's settings now use the defaults");
    }

    private static String cueKey(JComboBox<Cue> box) {
        return box.getSelectedItem() instanceof Cue c ? c.key() : AudioLibraryService.CUE_NONE;
    }

    private void fillCues(JComboBox<Cue> box, String key) {
        List<Cue> cues = new ArrayList<>();
        cues.add(new Cue(AudioLibraryService.CUE_NONE, "None"));
        cues.add(new Cue(AudioLibraryService.CUE_CHIME_RISING, "Rising chime (built-in)"));
        cues.add(new Cue(AudioLibraryService.CUE_CHIME_FALLING, "Falling chime (built-in)"));
        for (var item : ctx.library.list()) {
            cues.add(new Cue(AudioLibraryService.cueKeyOf(item), item.displayName()));
        }
        box.setModel(new DefaultComboBoxModel<>(cues.toArray(new Cue[0])));
        Cue selected = cues.get(0);
        for (Cue c : cues) {
            if (c.key().equals(key)) {
                selected = c;
            }
        }
        box.setSelectedItem(selected);
    }

    private static int millis(JSpinner spinner) {
        return (int) Math.round(((Number) spinner.getValue()).doubleValue() * 1000);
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
        m.put(P + SettingsService.DUCK_ENABLED, Boolean.toString(udDuck.isSelected()));
        m.put(P + SettingsService.DUCK_PERCENT, udDuckPercent.getValue().toString());
        m.put(P + SettingsService.DUCK_FADE_MS, Integer.toString(millis(udFade)));
        m.put(P + SettingsService.MASTER_VOLUME, udVolume.getValue().toString());
        m.put(P + SettingsService.SOUND_START, cueKey(udStart));
        m.put(P + SettingsService.SOUND_START_GAP_MS, Integer.toString(millis(udStartGap)));
        m.put(P + SettingsService.SOUND_END, cueKey(udEnd));
        m.put(P + SettingsService.SOUND_END_GAP_MS, Integer.toString(millis(udEndGap)));
        m.put(P + SettingsService.MISSED_POLICY, udMissed.getSelectedItem() instanceof SettingsService.MissedPolicy mp
                ? mp.name() : DeveloperSettings.DEFAULT_MISSED_POLICY);
        m.put(P + SettingsService.MISSED_GRACE_MIN, udGrace.getValue().toString());
        m.put(P + SettingsService.CLOCK_24H, Boolean.toString(ud24h.isSelected()));
        return m;
    }

    private Map<String, String> storedValues() {
        SettingsService s = ctx.settings;
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.MINIMIZE_TO_TRAY, Boolean.toString(s.minimizeToTray()));
        m.put(SettingsService.RETENTION_DAYS, Integer.toString(s.retentionDays()));
        m.put(SettingsService.LOG_LEVEL, s.logLevel());
        m.put(SettingsService.AUTOSTART, Boolean.toString(autostartAvailable() && AutoStart.isEnabled()));
        s.defaults().forEach((key, value) -> m.put(P + key, value));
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
        udDuck.setSelected(Boolean.parseBoolean(v.get(P + SettingsService.DUCK_ENABLED)));
        udDuckPercent.setValue(Integer.parseInt(v.get(P + SettingsService.DUCK_PERCENT)));
        udFade.setValue(Integer.parseInt(v.get(P + SettingsService.DUCK_FADE_MS)) / 1000.0);
        udVolume.setValue(Integer.parseInt(v.get(P + SettingsService.MASTER_VOLUME)));
        fillCues(udStart, v.get(P + SettingsService.SOUND_START));
        udStartGap.setValue(Integer.parseInt(v.get(P + SettingsService.SOUND_START_GAP_MS)) / 1000.0);
        fillCues(udEnd, v.get(P + SettingsService.SOUND_END));
        udEndGap.setValue(Integer.parseInt(v.get(P + SettingsService.SOUND_END_GAP_MS)) / 1000.0);
        udMissed.setSelectedItem(SettingsService.MissedPolicy.valueOf(v.get(P + SettingsService.MISSED_POLICY)));
        udGrace.setValue(Integer.parseInt(v.get(P + SettingsService.MISSED_GRACE_MIN)));
        ud24h.setSelected(Boolean.parseBoolean(v.get(P + SettingsService.CLOCK_24H)));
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
        udDuckPercent.setEnabled(udDuck.isSelected());
        udFade.setEnabled(udDuck.isSelected());
        udStartGap.setEnabled(!cueKey(udStart).isEmpty());
        udEndGap.setEnabled(!cueKey(udEnd).isEmpty());
        udGrace.setEnabled(udMissed.getSelectedItem() == SettingsService.MissedPolicy.GRACE);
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
        for (JSpinner sp : new JSpinner[] {retention, udDuckPercent, udFade, udVolume, udStartGap, udEndGap, udGrace}) {
            try {
                sp.commitEdit();
            } catch (java.text.ParseException ignored) {
                // an invalid number goes back to the last valid one
            }
        }
        requestFocusInWindow();
        Map<String, String> form = formValues();
        // a default left at its built-in value is stored as "not set", so it keeps following DeveloperSettings.java
        ctx.settings.builtInDefaults().forEach((key, builtIn) -> {
            if (builtIn.equals(form.get(P + key))) {
                form.put(P + key, null);
            }
        });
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
                "Reset every setting on the Developer page, including the defaults for users, to the built-in values?",
                "Reset", true)) {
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