package com.linkline.fam.ui.pages;

import com.linkline.fam.AppContext;
import com.linkline.fam.AppInfo;
import com.linkline.fam.DeveloperSettings;
import com.linkline.fam.audio.AudioPlayer;
import com.linkline.fam.model.AudioItem;
import com.linkline.fam.platform.AutoStart;
import com.linkline.fam.platform.Os;
import com.linkline.fam.service.AudioLibraryService;
import com.linkline.fam.service.EventBus;
import com.linkline.fam.service.PreviewService;
import com.linkline.fam.service.SettingsService;
import com.linkline.fam.ui.Dialogs;
import com.linkline.fam.ui.Theme;
import com.linkline.fam.ui.Toast;
import com.linkline.fam.ui.Ui;
import com.linkline.fam.ui.components.Card;
import com.linkline.fam.ui.components.Icons;
import com.linkline.fam.ui.components.Icons.Glyph;
import com.linkline.fam.ui.components.Page;
import com.linkline.fam.util.AppPaths;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.ParseException;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JFormattedTextField;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultFormatter;

/**
 * Application preferences. Changes are held on this page until "Save changes" is pressed;
 * "Reset to defaults" restores the developer's default values (see {@link DeveloperSettings}).
 */
public final class SettingsPage extends Page {

    /** One entry in the opening/closing sound lists. */
    private record Cue(String key, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final JCheckBox duck = new JCheckBox("Lower other applications while an announcement plays");
    private final JSlider duckLevel = new JSlider(5, 95, 50);
    private final JLabel duckValue = Ui.label("50%", 13f, Theme.TEXT, Font.BOLD);
    private final JComboBox<Cue> startSound = Ui.combo(new Cue[0]);
    private final JComboBox<Cue> endSound = Ui.combo(new Cue[0]);
    private final JButton listenStart = Ui.iconButton(Glyph.PLAY, "Preview on this computer's default output");
    private final JButton listenEnd = Ui.iconButton(Glyph.PLAY, "Preview on this computer's default output");
    private final JSpinner duckFade = new JSpinner(new SpinnerNumberModel(0.8, 0.0, 5.0, 0.1));
    private final JSpinner startGap = new JSpinner(new SpinnerNumberModel(0.5, 0.0, 30.0, 0.5));
    private final JSpinner endGap = new JSpinner(new SpinnerNumberModel(0.5, 0.0, 30.0, 0.5));
    private final JComboBox<SettingsService.MissedPolicy> missed = Ui.combo(SettingsService.MissedPolicy.values());
    private final JSpinner grace = new JSpinner(new SpinnerNumberModel(10, 1, 720, 1));
    private final JCheckBox clock24 = new JCheckBox("Use 24-hour time");
    private final JCheckBox tray = new JCheckBox("Keep running in the system tray when the window is closed");
    private final JCheckBox autostart = new JCheckBox("Start FAM when I sign in to Windows");
    private final JSpinner retention = new JSpinner(new SpinnerNumberModel(365, 7, 3650, 7));

    private final JLabel pending = Ui.label("", 12.5f, Theme.TEXT_MUTED, Font.PLAIN);
    private final JButton save = Ui.button("Save changes", Glyph.CHECK, Ui.Kind.PRIMARY);
    private final JButton reset = Ui.button("Reset to defaults", Glyph.REFRESH, Ui.Kind.SECONDARY);
    private final JButton discard = Ui.button("Discard changes", Glyph.CLOSE, Ui.Kind.SECONDARY);

    /** What is stored right now, in the same shape as {@link #formValues()}; null before the first load. */
    private Map<String, String> saved;
    /** The preview button whose sound is playing (null when none). */
    private JButton previewing;
    private final Runnable unsubscribePreview;
    private boolean loading;

    public SettingsPage(AppContext ctx) {
        super(ctx);
        setBorder(Ui.pad(Theme.PAD, Theme.PAD, 12, Theme.PAD));

        JPanel column = Ui.transparent(null);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));

        // ---- volume priority
        Card volume = section("Volume priority");
        row(volume, "Announcement priority",
                "FAM lowers each other application's own volume, never the Windows master volume, and restores it afterwards.",
                duck);
        JPanel level = Ui.transparent(new BorderLayout(12, 0));
        duckLevel.setMajorTickSpacing(10);
        duckLevel.setPreferredSize(new Dimension(220, 28));
        level.add(duckLevel, BorderLayout.CENTER);
        level.add(duckValue, BorderLayout.EAST);
        row(volume, "Lowered volume",
                "Other applications play at this share of their normal volume during an announcement.", level);
        row(volume, "Fade time",
                "How long other applications take to fade down before an announcement, and back up after it. 0 is instant.",
                gapRow(duckFade));
        column.add(volume);

        // ---- opening and closing sounds
        column.add(Ui.vgap(16));
        Card sounds = section("Announcement sounds");
        row(sounds, "Opening sound",
                "Played once before each announcement, through the announcement output.",
                soundRow(startSound, listenStart));
        row(sounds, "Pause after the opening sound",
                "Silence between the opening sound and the start of the announcement.", gapRow(startGap));
        row(sounds, "Closing sound",
                "Played once after each announcement. Choose “None” to play no sound.",
                soundRow(endSound, listenEnd));
        row(sounds, "Pause before the closing sound",
                "Silence between the end of the announcement and the closing sound.", gapRow(endGap));
        column.add(sounds);

        // ---- missed announcements
        column.add(Ui.vgap(16));
        Card missedCard = section("Missed announcements");
        row(missedCard, "When FAM was not running",
                "Announcements that were due while FAM was closed, or the computer was asleep.", missed);
        JPanel graceRow = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0));
        grace.setPreferredSize(new Dimension(80, 34));
        graceRow.add(grace);
        graceRow.add(Ui.muted("minutes"));
        row(missedCard, "Grace period", "Used by “Play if the delay is within the grace period”.", graceRow);
        column.add(missedCard);

        // ---- general
        column.add(Ui.vgap(16));
        Card general = section("General");
        row(general, "Time format", "How times are shown throughout FAM.", clock24);
        if (DeveloperSettings.BACKGROUND_RUNNING_ALWAYS_ON) {
            JLabel always = Ui.label("Always on", 13f, Theme.TEXT_MUTED, Font.PLAIN);
            always.setIcon(Icons.of(Glyph.POWER, 16, Theme.TEXT_MUTED));
            always.setIconTextGap(8);
            row(general, "Background running",
                    "Announcements keep playing while FAM sits in the tray. This cannot be turned off.", always);
        } else {
            row(general, "Background running", "Announcements keep playing while FAM sits in the tray.", tray);
        }
        row(general, "Startup",
                AutoStart.isSupported() || !Os.isWindows()
                        ? "Opens FAM minimized to the tray when Windows starts."
                        : "Available in the installed version of FAM (FAM.exe).",
                autostart);
        row(general, "History retention", "Older history entries are removed automatically.", retentionRow());
        column.add(general);

        // ---- data
        column.add(Ui.vgap(16));
        Card data = section("Data");
        JButton open = Ui.button("Open folder", Glyph.FOLDER, Ui.Kind.SECONDARY);
        open.addActionListener(e -> openDataFolder());
        row(data, "Data folder", AppPaths.dataDir().toString()
                + "\nDatabase, imported audio and logs are stored here. Nothing is sent online.", open);
        column.add(data);

        column.add(Ui.vgap(16));
        JLabel about = Ui.muted(AppInfo.NAME + " " + AppInfo.VERSION + "  ·  " + AppInfo.SUBTITLE);
        about.setAlignmentX(Component.LEFT_ALIGNMENT);
        column.add(about);

        JPanel wrap = Ui.transparent(new BorderLayout());
        wrap.add(column, BorderLayout.NORTH);
        add(Ui.scroll(wrap), BorderLayout.CENTER);
        add(buildActionBar(), BorderLayout.SOUTH);

        // Number boxes take effect as soon as a valid number is typed, and clicking an empty part of the
        // page lets go of the box (Save and the other buttons never take keyboard focus themselves).
        duckFade.setEditor(new JSpinner.NumberEditor(duckFade, "0.0"));
        startGap.setEditor(new JSpinner.NumberEditor(startGap, "0.0"));
        endGap.setEditor(new JSpinner.NumberEditor(endGap, "0.0"));
        liveCommit(duckFade);
        liveCommit(startGap);
        liveCommit(endGap);
        liveCommit(grace);
        liveCommit(retention);
        setFocusable(true);
        releaseFocusOnClick(this);

        wire();
        refreshOn(EventBus.Topic.SETTINGS, EventBus.Topic.AUDIO);
        unsubscribePreview = ctx.bus.subscribe(EventBus.Topic.PREVIEW, this::syncPreviewButtons);
    }

    @Override
    public String title() {
        return "Settings";
    }

    @Override
    public String subtitle() {
        return "Press Save changes to apply your changes";
    }

    @Override
    protected void visibilityChanged(boolean visible) {
        if (!visible && previewing != null) {
            ctx.preview.stop(); // do not leave a sound playing on another page
        }
    }

    @Override
    public void dispose() {
        unsubscribePreview.run();
        super.dispose();
    }

    // ---- bottom bar -----------------------------------------------------------------------------

    private JComponent buildActionBar() {
        JPanel bar = new JPanel(new BorderLayout(16, 0));
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER_SOFT), Ui.pad(12, 2, 0, 2)));
        bar.add(pending, BorderLayout.WEST);
        JPanel buttons = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 10, 0));
        buttons.add(reset);
        buttons.add(discard);
        buttons.add(save);
        bar.add(buttons, BorderLayout.EAST);
        reset.setToolTipText("Restore every setting on this page to its default value");
        discard.setToolTipText("Put back the saved values and drop the changes you have not saved");
        return bar;
    }

    /** Makes a number box register each valid number while it is typed, not only on Enter or Tab. */
    private static void liveCommit(JSpinner spinner) {
        if (spinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
            JFormattedTextField field = editor.getTextField();
            if (field.getFormatter() instanceof DefaultFormatter f) {
                f.setCommitsOnValidEdit(true);
            }
            field.setFocusLostBehavior(JFormattedTextField.COMMIT_OR_REVERT);
        }
    }

    /** Applies whatever is typed in the number boxes (used right before saving). */
    private void commitTypedNumbers() {
        for (JSpinner spinner : new JSpinner[] {duckFade, startGap, endGap, grace, retention}) {
            try {
                spinner.commitEdit();
            } catch (ParseException ignored) {
                // not a valid number: the box goes back to its last valid value when it loses focus
            }
        }
    }

    /** A click on a label or empty area moves keyboard focus to the page, ending any text editing. */
    private void releaseFocusOnClick(Container container) {
        for (Component child : container.getComponents()) {
            if (child instanceof JPanel || child instanceof JLabel) {
                child.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mousePressed(MouseEvent e) {
                        requestFocusInWindow();
                    }
                });
            }
            if (child instanceof Container c && !(child instanceof JSpinner) && !(child instanceof JComboBox)
                    && !(child instanceof javax.swing.JScrollPane)) {
                releaseFocusOnClick(c);
            } else if (child instanceof javax.swing.JScrollPane sp) {
                releaseFocusOnClick(sp.getViewport());
            }
        }
    }

    private JPanel soundRow(JComboBox<Cue> box, JButton listen) {
        JPanel p = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0));
        box.setPreferredSize(new Dimension(250, 34));
        listen.addActionListener(e -> togglePreview(box, listen));
        p.add(box);
        p.add(listen);
        return p;
    }

    private JPanel gapRow(JSpinner spinner) {
        JPanel p = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0));
        spinner.setPreferredSize(new Dimension(80, 34));
        p.add(spinner);
        p.add(Ui.muted("seconds"));
        return p;
    }

    private static int millis(JSpinner spinner) {
        return (int) Math.round(((Number) spinner.getValue()).doubleValue() * 1000);
    }

    private JPanel retentionRow() {
        JPanel p = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0));
        retention.setPreferredSize(new Dimension(90, 34));
        p.add(retention);
        p.add(Ui.muted("days"));
        return p;
    }

    // ---- layout helpers -------------------------------------------------------------------------

    private static Card section(String title) {
        Card card = new Card(new GridBagLayout());
        card.setBorder(Ui.pad(16, 22, 8, 22));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(0, 0, 8, 0);
        card.add(Ui.caption(title), c);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return card;
    }

    private static void row(Card card, String title, String description, JComponent control) {
        int y = card.getComponentCount();
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = y;
        c.insets = new Insets(10, 0, 10, 0);
        c.anchor = GridBagConstraints.WEST;

        JPanel text = Ui.transparent(new java.awt.GridLayout(0, 1, 0, 2));
        text.add(Ui.label(title, 13.5f, Theme.TEXT, Font.BOLD));
        for (String line : description.split("\n")) {
            text.add(Ui.label("<html><body style='width:380px'>" + line.replace("&", "&amp;").replace("<", "&lt;")
                    + "</body></html>", 12f, Theme.TEXT_MUTED, Font.PLAIN));
        }
        c.gridx = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        card.add(text, c);
        c.gridx = 1;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        c.anchor = GridBagConstraints.EAST;
        c.insets = new Insets(10, 24, 10, 0);
        card.add(control, c);
    }

    // ---- values: what the form holds versus what is stored -------------------------------------------

    private boolean autostartAvailable() {
        return Os.isWindows() && AutoStart.isSupported();
    }

    private static String cueKey(JComboBox<Cue> box) {
        return box.getSelectedItem() instanceof Cue c ? c.key() : AudioLibraryService.CUE_NONE;
    }

    /** The values currently shown in the controls. */
    private Map<String, String> formValues() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.DUCK_ENABLED, Boolean.toString(duck.isSelected()));
        m.put(SettingsService.DUCK_PERCENT, Integer.toString(duckLevel.getValue()));
        m.put(SettingsService.DUCK_FADE_MS, Integer.toString(millis(duckFade)));
        m.put(SettingsService.SOUND_START, cueKey(startSound));
        m.put(SettingsService.SOUND_END, cueKey(endSound));
        m.put(SettingsService.SOUND_START_GAP_MS, Integer.toString(millis(startGap)));
        m.put(SettingsService.SOUND_END_GAP_MS, Integer.toString(millis(endGap)));
        m.put(SettingsService.MISSED_POLICY, missed.getSelectedItem() instanceof SettingsService.MissedPolicy p
                ? p.name() : DeveloperSettings.DEFAULT_MISSED_POLICY);
        m.put(SettingsService.MISSED_GRACE_MIN, grace.getValue().toString());
        m.put(SettingsService.CLOCK_24H, Boolean.toString(clock24.isSelected()));
        if (!DeveloperSettings.BACKGROUND_RUNNING_ALWAYS_ON) {
            m.put(SettingsService.MINIMIZE_TO_TRAY, Boolean.toString(tray.isSelected()));
        }
        m.put(SettingsService.RETENTION_DAYS, retention.getValue().toString());
        m.put(SettingsService.AUTOSTART, Boolean.toString(autostart.isSelected()));
        return m;
    }

    /** The stored values, in the same shape and normalized the same way as the form. */
    private Map<String, String> storedValues() {
        SettingsService s = ctx.settings;
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.DUCK_ENABLED, Boolean.toString(s.duckEnabled()));
        m.put(SettingsService.DUCK_PERCENT, Integer.toString(s.duckPercent()));
        m.put(SettingsService.DUCK_FADE_MS, Integer.toString(s.duckFadeMs()));
        m.put(SettingsService.SOUND_START, usableCue(s.startSound()));
        m.put(SettingsService.SOUND_END, usableCue(s.endSound()));
        m.put(SettingsService.SOUND_START_GAP_MS, Integer.toString(s.startGapMs()));
        m.put(SettingsService.SOUND_END_GAP_MS, Integer.toString(s.endGapMs()));
        m.put(SettingsService.MISSED_POLICY, s.missedPolicy().name());
        m.put(SettingsService.MISSED_GRACE_MIN, Integer.toString(s.graceMinutes()));
        m.put(SettingsService.CLOCK_24H, Boolean.toString(s.clock24()));
        if (!DeveloperSettings.BACKGROUND_RUNNING_ALWAYS_ON) {
            m.put(SettingsService.MINIMIZE_TO_TRAY, Boolean.toString(s.minimizeToTray()));
        }
        m.put(SettingsService.RETENTION_DAYS, Integer.toString(s.retentionDays()));
        m.put(SettingsService.AUTOSTART, Boolean.toString(autostartAvailable() && AutoStart.isEnabled()));
        return m;
    }

    /** A chosen library sound that has since been deleted counts as "None". */
    private String usableCue(String key) {
        return ctx.library.cueSource(key).isPresent() ? key : AudioLibraryService.CUE_NONE;
    }

    private boolean isDirty() {
        return saved != null && !formValues().equals(saved);
    }

    /** Puts values into the controls without marking anything as changed. */
    private void apply(Map<String, String> v) {
        loading = true;
        duck.setSelected(Boolean.parseBoolean(v.get(SettingsService.DUCK_ENABLED)));
        duckLevel.setValue(Integer.parseInt(v.get(SettingsService.DUCK_PERCENT)));
        duckValue.setText(duckLevel.getValue() + "%");
        duckFade.setValue(Integer.parseInt(v.get(SettingsService.DUCK_FADE_MS)) / 1000.0);
        fillCues(startSound, v.get(SettingsService.SOUND_START));
        fillCues(endSound, v.get(SettingsService.SOUND_END));
        startGap.setValue(Integer.parseInt(v.get(SettingsService.SOUND_START_GAP_MS)) / 1000.0);
        endGap.setValue(Integer.parseInt(v.get(SettingsService.SOUND_END_GAP_MS)) / 1000.0);
        missed.setSelectedItem(SettingsService.MissedPolicy.valueOf(v.get(SettingsService.MISSED_POLICY)));
        grace.setValue(Integer.parseInt(v.get(SettingsService.MISSED_GRACE_MIN)));
        clock24.setSelected(Boolean.parseBoolean(v.get(SettingsService.CLOCK_24H)));
        if (!DeveloperSettings.BACKGROUND_RUNNING_ALWAYS_ON) {
            tray.setSelected(Boolean.parseBoolean(v.get(SettingsService.MINIMIZE_TO_TRAY)));
        }
        retention.setValue(Integer.parseInt(v.get(SettingsService.RETENTION_DAYS)));
        boolean autoOk = autostartAvailable();
        autostart.setEnabled(autoOk);
        autostart.setSelected(autoOk && Boolean.parseBoolean(v.get(SettingsService.AUTOSTART)));
        loading = false;
        updateState();
    }

    /** Rebuilds a sound list from the built-in chimes and the audio library, and selects {@code key}. */
    private void fillCues(JComboBox<Cue> box, String key) {
        List<Cue> cues = new ArrayList<>();
        cues.add(new Cue(AudioLibraryService.CUE_NONE, "None"));
        cues.add(new Cue(AudioLibraryService.CUE_CHIME_RISING, "Rising chime (built-in)"));
        cues.add(new Cue(AudioLibraryService.CUE_CHIME_FALLING, "Falling chime (built-in)"));
        for (AudioItem item : ctx.library.list()) {
            cues.add(new Cue(AudioLibraryService.cueKeyOf(item), item.displayName()));
        }
        box.setModel(new DefaultComboBoxModel<>(cues.toArray(new Cue[0])));
        Cue selected = cues.get(0);
        for (Cue c : cues) {
            if (c.key().equals(key)) {
                selected = c;
                break;
            }
        }
        box.setSelectedItem(selected);
    }

    // ---- state ------------------------------------------------------------------------------------

    @Override
    protected void refresh() {
        // Edits that were not saved yet survive a refresh (for example when an audio file is imported).
        boolean keepEdits = isDirty();
        Map<String, String> shown = keepEdits ? formValues() : storedValues();
        saved = storedValues();
        apply(shown);
    }

    /** Enables and labels the controls that depend on the current form values. */
    private void updateState() {
        duckLevel.setEnabled(duck.isSelected());
        duckFade.setEnabled(duck.isSelected());
        grace.setEnabled(missed.getSelectedItem() == SettingsService.MissedPolicy.GRACE);
        startGap.setEnabled(!cueKey(startSound).isEmpty()); // no sound, nothing to wait for
        endGap.setEnabled(!cueKey(endSound).isEmpty());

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
        syncPreviewButtons();
    }

    private void wire() {
        duck.addActionListener(e -> changed());
        duckLevel.addChangeListener(e -> {
            duckValue.setText(duckLevel.getValue() + "%");
            changed();
        });
        startSound.addActionListener(e -> soundChanged(listenStart));
        endSound.addActionListener(e -> soundChanged(listenEnd));
        missed.addActionListener(e -> changed());
        duckFade.addChangeListener(e -> changed());
        startGap.addChangeListener(e -> changed());
        endGap.addChangeListener(e -> changed());
        grace.addChangeListener(e -> changed());
        clock24.addActionListener(e -> changed());
        tray.addActionListener(e -> changed());
        retention.addChangeListener(e -> changed());
        autostart.addActionListener(e -> changed());
        save.addActionListener(e -> save());
        reset.addActionListener(e -> resetToDefaults());
        discard.addActionListener(e -> discardChanges());
    }

    private void changed() {
        if (!loading) {
            updateState();
        }
    }

    private void soundChanged(JButton listen) {
        if (loading) {
            return;
        }
        if (previewing == listen) {
            ctx.preview.stop(); // a different sound was picked while this one was playing
        }
        updateState();
    }

    // ---- save and reset -----------------------------------------------------------------------------

    private void save() {
        commitTypedNumbers();
        requestFocusInWindow(); // leave the number box so nothing typed is left behind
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
        saved = storedValues();
        updateState();
        Toast.info(this, "Settings saved");
    }

    private void discardChanges() {
        requestFocusInWindow();
        if (previewing != null) {
            ctx.preview.stop();
        }
        saved = storedValues();
        apply(saved);
        Toast.notice(this, "Changes discarded");
    }

    private void resetToDefaults() {
        if (!Dialogs.confirm(this, "Reset to defaults",
                "Reset every setting on this page to its default value?\nYour current saved settings will be replaced.",
                "Reset", true)) {
            return;
        }
        if (previewing != null) {
            ctx.preview.stop();
        }
        if (autostartAvailable() && AutoStart.isEnabled() != DeveloperSettings.DEFAULT_AUTOSTART) {
            try {
                AutoStart.set(DeveloperSettings.DEFAULT_AUTOSTART);
            } catch (RuntimeException ex) {
                Dialogs.error(this, "Cannot change startup setting", String.valueOf(ex.getMessage()));
            }
        }
        ctx.settings.resetToDefaults();
        if (autostartAvailable()) {
            ctx.settings.setQuietly(SettingsService.AUTOSTART, Boolean.toString(AutoStart.isEnabled()));
        }
        saved = storedValues();
        apply(saved);
        Toast.notice(this, "Settings were reset to their defaults");
    }

    // ---- previewing the opening and closing sounds -------------------------------------------------

    /** Starts the chosen sound on this computer's default output, or stops it if it is already playing. */
    private void togglePreview(JComboBox<Cue> box, JButton listen) {
        if (previewing == listen && ctx.preview.state() != PreviewService.State.STOPPED) {
            ctx.preview.stop();
            return;
        }
        Optional<AudioPlayer.Source> source = box.getSelectedItem() instanceof Cue c
                ? ctx.library.cueSource(c.key()) : Optional.empty();
        if (source.isEmpty()) {
            Toast.notice(this, "Choose a sound to preview it");
            return;
        }
        previewing = listen;
        ctx.preview.playSource(source.get(), msg -> SwingUtilities.invokeLater(() -> Toast.error(this, msg)));
        syncPreviewButtons();
    }

    /** Each preview button shows Stop while its own sound plays, and is off when "None" is chosen. */
    private void syncPreviewButtons() {
        boolean playing = previewing != null && ctx.preview.state() != PreviewService.State.STOPPED
                && ctx.preview.currentId() == -1;
        if (!playing) {
            previewing = null;
        }
        syncPreviewButton(listenStart, startSound);
        syncPreviewButton(listenEnd, endSound);
    }

    private void syncPreviewButton(JButton listen, JComboBox<Cue> box) {
        boolean stopMode = previewing == listen;
        listen.setIcon(stopMode ? Icons.of(Glyph.STOP, 18, Theme.DANGER) : Icons.of(Glyph.PLAY, 18, Theme.TEXT_MUTED));
        listen.setToolTipText(stopMode ? "Stop the preview" : "Preview on this computer's default output");
        listen.setEnabled(stopMode || !cueKey(box).isEmpty());
    }

    private void openDataFolder() {
        try {
            java.awt.Desktop.getDesktop().open(AppPaths.dataDir().toFile());
        } catch (Exception e) {
            Dialogs.error(this, "Cannot open folder", AppPaths.dataDir() + "\n\n" + e.getMessage());
        }
    }
}