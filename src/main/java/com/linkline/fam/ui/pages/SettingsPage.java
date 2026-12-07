package com.linkline.fam.ui.pages;

import com.linkline.fam.AppContext;
import com.linkline.fam.AppInfo;
import com.linkline.fam.DeveloperSettings;
import com.linkline.fam.audio.AudioPlayer;
import com.linkline.fam.audio.Chime;
import com.linkline.fam.model.AudioItem;
import com.linkline.fam.service.AudioLibraryService;
import com.linkline.fam.service.EventBus;
import com.linkline.fam.service.PreviewService;
import com.linkline.fam.service.ScheduleTransferService;
import com.linkline.fam.service.SettingsService;
import com.linkline.fam.ui.Async;
import com.linkline.fam.ui.Dialogs;
import com.linkline.fam.ui.Theme;
import com.linkline.fam.ui.Toast;
import com.linkline.fam.ui.Ui;
import com.linkline.fam.ui.components.Card;
import com.linkline.fam.ui.components.Icons;
import com.linkline.fam.ui.components.Icons.Glyph;
import com.linkline.fam.ui.components.Page;
import com.linkline.fam.util.Fmt;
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
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerDateModel;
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

    private final JSlider masterVolume = new JSlider(5, 100, 100);
    private final JLabel masterValue = Ui.label("100%", 13f, Theme.TEXT, Font.BOLD);
    private final JButton testVolume = Ui.button("Test sound", Glyph.PLAY, Ui.Kind.SECONDARY);
    private final JCheckBox pauseOn = new JCheckBox("Paused");
    private final JSpinner pauseUntil = new JSpinner(new SpinnerDateModel(new Date(), null, null, Calendar.MINUTE));
    private final JButton pauseTomorrow = Ui.button("Until tomorrow 8:00", null, Ui.Kind.GHOST);
    private final DefaultListModel<SettingsService.Holiday> holidayModel = new DefaultListModel<>();
    private final JList<SettingsService.Holiday> holidayList = new JList<>(holidayModel);
    private final JSpinner holidayDate = new JSpinner(new SpinnerDateModel(new Date(), null, null, Calendar.DAY_OF_MONTH));
    private final JTextField holidayName = new JTextField(14);
    private final JButton holidayAdd = Ui.button("Add date", Glyph.PLUS, Ui.Kind.SECONDARY);
    private final JButton holidayRemove = Ui.button("Remove", Glyph.MINUS, Ui.Kind.SECONDARY);
    private final JButton exportButton = Ui.button("Export…", Glyph.EXPORT, Ui.Kind.SECONDARY);
    private final JButton importButton = Ui.button("Import…", Glyph.IMPORT, Ui.Kind.SECONDARY);
    private final JCheckBox duck = new JCheckBox("Lower other applications while an announcement plays");
    private final JSlider duckLevel = new JSlider(0, 95, 50);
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

        // ---- announcement volume
        Card loudness = section("Announcement volume");
        row(loudness, "Announcement volume",
                "How loud FAM's own announcements and sounds play. This does not change the Windows volume.",
                volumeRow());
        column.add(loudness);
        column.add(Ui.vgap(16));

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

        // ---- pause and holidays
        column.add(Ui.vgap(16));
        Card pauseCard = section("Pause and holidays");
        row(pauseCard, "Pause all announcements",
                "Skips every scheduled announcement until the time below, for example for a holiday or a power cut. "
                        + "Play now and Test still work.", pauseOn);
        fullWidth(pauseCard, pauseTimeRow());
        row(pauseCard, "Public holidays",
                "No scheduled announcements play on these dates. Skipped announcements appear in History.",
                Ui.transparent(new BorderLayout()));
        fullWidth(pauseCard, holidayPanel());
        column.add(pauseCard);

        // ---- general
        column.add(Ui.vgap(16));
        Card general = section("General");
        row(general, "Time format", "How times are shown throughout FAM.", clock24);
        column.add(general);

        // ---- moving to another PC
        column.add(Ui.vgap(16));
        Card transfer = section("Move to another PC");
        JPanel transferButtons = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0));
        transferButtons.add(exportButton);
        transferButtons.add(importButton);
        row(transfer, "Schedules",
                "Export saves every announcement schedule and its audio files in one file. Import adds them to this "
                        + "PC and never changes or removes what is already here.", transferButtons);
        column.add(transfer);

        column.add(Ui.vgap(16));
        JLabel about = Ui.muted(AppInfo.NAME + " " + AppInfo.VERSION + "  ·  " + AppInfo.SUBTITLE);
        about.setAlignmentX(Component.LEFT_ALIGNMENT);
        column.add(about);
        column.add(Ui.vgap(24)); // breathing room above the Save bar when scrolled to the bottom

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
        liveCommit(pauseUntil);
        liveCommit(holidayDate);
        pauseUntil.setEditor(new JSpinner.DateEditor(pauseUntil, "dd MMM yyyy  HH:mm"));
        holidayDate.setEditor(new JSpinner.DateEditor(holidayDate, "dd MMM yyyy"));
        liveCommit(pauseUntil);
        liveCommit(holidayDate);
        masterVolume.setMajorTickSpacing(10);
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
        for (JSpinner spinner : new JSpinner[] {duckFade, startGap, endGap, grace, pauseUntil, holidayDate}) {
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

    private JPanel volumeRow() {
        JPanel p = Ui.transparent(new BorderLayout(0, 0));
        masterVolume.setPreferredSize(new Dimension(190, 28));
        // just wide enough for "100%", so the number sits right next to the slider
        int valueWidth = masterValue.getFontMetrics(masterValue.getFont()).stringWidth("100%");
        masterValue.setPreferredSize(new Dimension(valueWidth + 14, 24));
        masterValue.setBorder(Ui.pad(0, 2, 0, 0));
        masterValue.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
        JPanel right = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        right.add(masterValue);
        right.add(testVolume);
        p.add(masterVolume, BorderLayout.CENTER);
        p.add(right, BorderLayout.EAST);
        testVolume.setToolTipText("Play a short chime at this volume on this computer's default output");
        return p;
    }

    private JPanel pauseTimeRow() {
        JPanel p = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 10, 0));
        pauseUntil.setPreferredSize(new Dimension(200, 34));
        p.add(Ui.muted("Resume at"));
        p.add(pauseUntil);
        p.add(Ui.muted("(24-hour time)"));
        p.add(pauseTomorrow);
        return p;
    }

    private JPanel holidayPanel() {
        JPanel p = Ui.transparent(new BorderLayout(0, 8));
        JPanel input = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 8, 0));
        holidayDate.setPreferredSize(new Dimension(140, 34));
        holidayName.setPreferredSize(new Dimension(170, 34));
        holidayName.setToolTipText("Optional name, for example Poya Day");
        input.add(holidayDate);
        input.add(holidayName);
        input.add(holidayAdd);
        input.add(holidayRemove);
        holidayList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        holidayList.setVisibleRowCount(5);
        holidayList.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                                                          boolean selected, boolean focus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, selected, focus);
                if (value instanceof SettingsService.Holiday h) {
                    l.setText(Fmt.date(h.date()) + (h.name().isEmpty() ? "" : "  ·  " + h.name()));
                }
                l.setBorder(Ui.pad(5, 10, 5, 10));
                return l;
            }
        });
        JScrollPane sp = new JScrollPane(holidayList);
        sp.setPreferredSize(new Dimension(420, 120));
        sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER_SOFT));
        JPanel left = Ui.transparent(new BorderLayout());
        left.add(sp, BorderLayout.WEST);
        p.add(input, BorderLayout.NORTH);
        p.add(left, BorderLayout.CENTER);
        return p;
    }

    private static void fullWidth(Card card, JComponent component) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = card.getComponentCount();
        c.gridwidth = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(0, 0, 10, 0);
        card.add(component, c);
    }

    private static LocalDateTime toLocal(JSpinner spinner) {
        return LocalDateTime.ofInstant(((Date) spinner.getValue()).toInstant(), ZoneId.systemDefault())
                .withSecond(0).withNano(0);
    }

    private static Date toDate(LocalDateTime t) {
        return Date.from(t.atZone(ZoneId.systemDefault()).toInstant());
    }

    private List<SettingsService.Holiday> holidaysInForm() {
        List<SettingsService.Holiday> list = new ArrayList<>();
        for (int i = 0; i < holidayModel.size(); i++) {
            list.add(holidayModel.get(i));
        }
        return list;
    }

    // ---- layout helpers -------------------------------------------------------------------------

    static Card section(String title) {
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

    static void row(Card card, String title, String description, JComponent control) {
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

    private static String cueKey(JComboBox<Cue> box) {
        return box.getSelectedItem() instanceof Cue c ? c.key() : AudioLibraryService.CUE_NONE;
    }

    /** The values currently shown in the controls. */
    private Map<String, String> formValues() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.MASTER_VOLUME, Integer.toString(masterVolume.getValue()));
        m.put(SettingsService.PAUSE_UNTIL, pauseOn.isSelected() ? toLocal(pauseUntil).format(Fmt.DB_DT) : "");
        m.put(SettingsService.HOLIDAYS, SettingsService.encodeHolidays(holidaysInForm()));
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
        return m;
    }

    /** The stored values, in the same shape and normalized the same way as the form. */
    private Map<String, String> storedValues() {
        SettingsService s = ctx.settings;
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.MASTER_VOLUME, Integer.toString(s.masterVolume()));
        m.put(SettingsService.PAUSE_UNTIL, s.pausedUntil() == null ? ""
                : s.pausedUntil().withSecond(0).withNano(0).format(Fmt.DB_DT));
        m.put(SettingsService.HOLIDAYS, SettingsService.encodeHolidays(s.holidays()));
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
        masterVolume.setValue(Integer.parseInt(v.get(SettingsService.MASTER_VOLUME)));
        masterValue.setText(masterVolume.getValue() + "%");
        String until = v.get(SettingsService.PAUSE_UNTIL);
        pauseOn.setSelected(!until.isBlank());
        pauseUntil.setValue(toDate(until.isBlank()
                ? LocalDateTime.of(LocalDate.now().plusDays(1), LocalTime.of(8, 0))
                : LocalDateTime.parse(until, Fmt.DB_DT)));
        holidayModel.clear();
        SettingsService.parseHolidays(v.get(SettingsService.HOLIDAYS)).forEach(holidayModel::addElement);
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

        pauseUntil.setEnabled(pauseOn.isSelected());
        holidayRemove.setEnabled(holidayList.getSelectedIndex() >= 0);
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
        masterVolume.addChangeListener(e -> {
            masterValue.setText(masterVolume.getValue() + "%");
            if (previewing == testVolume) {
                ctx.preview.setGain(masterVolume.getValue() / 100.0); // hear the change while it plays
            }
            changed();
        });
        testVolume.addActionListener(e -> toggleVolumeTest());
        pauseOn.addActionListener(e -> changed());
        pauseUntil.addChangeListener(e -> changed());
        pauseTomorrow.addActionListener(e -> {
            pauseUntil.setValue(toDate(LocalDateTime.of(LocalDate.now().plusDays(1), LocalTime.of(8, 0))));
            pauseOn.setSelected(true);
            changed();
        });
        holidayList.addListSelectionListener(e -> updateState());
        holidayAdd.addActionListener(e -> addHoliday());
        holidayRemove.addActionListener(e -> {
            int i = holidayList.getSelectedIndex();
            if (i >= 0) {
                holidayModel.remove(i);
                changed();
            }
        });
        exportButton.addActionListener(e -> exportSchedules());
        importButton.addActionListener(e -> importSchedules());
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
        if (pauseOn.isSelected() && !toLocal(pauseUntil).isAfter(LocalDateTime.now())) {
            Dialogs.error(this, "Pause end time", "Choose a time in the future for the pause to end.");
            return;
        }
        Map<String, String> form = formValues();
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
        ctx.settings.resetToDefaults();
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
        boolean testing = previewing == testVolume;
        testVolume.setText(testing ? "Stop" : "Test sound");
        testVolume.setIcon(testing ? Icons.of(Glyph.STOP, 16, Theme.DANGER) : Icons.of(Glyph.PLAY, 16, Theme.TEXT_MUTED));
    }

    /** Plays a short chime at the volume set on the slider (unsaved too), or stops it. */
    private void toggleVolumeTest() {
        if (previewing == testVolume && ctx.preview.state() != PreviewService.State.STOPPED) {
            ctx.preview.stop();
            return;
        }
        previewing = testVolume;
        ctx.preview.playSource(Chime::openRising,
                msg -> SwingUtilities.invokeLater(() -> Toast.error(this, msg)), masterVolume.getValue() / 100.0);
        syncPreviewButtons();
    }

    // ---- holidays, export and import ----------------------------------------------------------------

    private void addHoliday() {
        try {
            holidayDate.commitEdit();
        } catch (ParseException ignored) {
            // keep the last valid date
        }
        LocalDate date = LocalDate.ofInstant(((Date) holidayDate.getValue()).toInstant(), ZoneId.systemDefault());
        String name = holidayName.getText().strip();
        List<SettingsService.Holiday> list = new ArrayList<>(holidaysInForm());
        list.removeIf(h -> h.date().equals(date)); // adding a date again just renames it
        list.add(new SettingsService.Holiday(date, name));
        list.sort(java.util.Comparator.comparing(SettingsService.Holiday::date));
        holidayModel.clear();
        list.forEach(holidayModel::addElement);
        holidayName.setText("");
        changed();
    }

    private ScheduleTransferService transfer() {
        return new ScheduleTransferService(ctx.schedules, ctx.library);
    }

    private void exportSchedules() {
        Path target = Dialogs.chooseSaveFile(this, "Export schedules", "FAM-schedules-" + LocalDate.now() + ".famx");
        if (target == null) {
            return;
        }
        Path file = target.getFileName().toString().contains(".")
                ? target : target.resolveSibling(target.getFileName() + ".famx");
        Async.run(() -> transfer().export(file),
                r -> Toast.info(this, "Exported " + r.schedules() + " schedule(s) and " + r.audioFiles() + " audio file(s)"),
                err -> Dialogs.error(this, "Export failed", String.valueOf(err.getMessage())));
    }

    private void importSchedules() {
        Path source = Dialogs.chooseOpenFile(this, "Import schedules", "*.famx");
        if (source == null) {
            return;
        }
        if (!Dialogs.confirm(this, "Import schedules",
                "Add the schedules and audio in\n" + source.getFileName()
                        + "\nto this PC?\n\nExisting schedules are not changed or removed.", "Import", false)) {
            return;
        }
        Async.run(() -> transfer().importFrom(source), this::showImportResult,
                err -> Dialogs.error(this, "Import failed", String.valueOf(err.getMessage())));
    }

    private void showImportResult(ScheduleTransferService.ImportResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("Added ").append(r.added()).append(" schedule(s).");
        if (r.duplicates() > 0) {
            sb.append("\n").append(r.duplicates()).append(" already existed and were skipped.");
        }
        if (r.audioAdded() + r.audioReused() > 0) {
            sb.append("\nAudio: ").append(r.audioAdded()).append(" added, ").append(r.audioReused())
                    .append(" already in the library.");
        }
        if (r.added() > 0) {
            sb.append("\nOutput devices are not carried over: imported schedules use FAM's announcement output.");
        }
        r.problems().stream().limit(8).forEach(p -> sb.append("\n• ").append(p));
        if (r.problems().size() > 8) {
            sb.append("\n• and ").append(r.problems().size() - 8).append(" more");
        }
        if (r.problems().isEmpty() && r.duplicates() == 0) {
            Toast.info(this, "Imported " + r.added() + " schedule(s)");
        } else {
            Dialogs.info(this, "Import finished", sb.toString());
        }
    }

    private void syncPreviewButton(JButton listen, JComboBox<Cue> box) {
        boolean stopMode = previewing == listen;
        listen.setIcon(stopMode ? Icons.of(Glyph.STOP, 18, Theme.DANGER) : Icons.of(Glyph.PLAY, 18, Theme.TEXT_MUTED));
        listen.setToolTipText(stopMode ? "Stop the preview" : "Preview on this computer's default output");
        listen.setEnabled(stopMode || !cueKey(box).isEmpty());
    }
}