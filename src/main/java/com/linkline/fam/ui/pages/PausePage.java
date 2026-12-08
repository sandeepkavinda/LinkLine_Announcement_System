package com.linkline.fam.ui.pages;

import com.linkline.fam.AppContext;
import com.linkline.fam.service.EventBus;
import com.linkline.fam.service.SettingsService;
import com.linkline.fam.ui.Dialogs;
import com.linkline.fam.ui.Theme;
import com.linkline.fam.ui.Toast;
import com.linkline.fam.ui.Ui;
import com.linkline.fam.ui.components.Card;
import com.linkline.fam.ui.components.Icons.Glyph;
import com.linkline.fam.ui.components.Page;
import com.linkline.fam.util.Fmt;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.ParseException;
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
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerDateModel;
import javax.swing.text.DefaultFormatter;

/**
 * Pausing announcements and the public holidays list. Changes are held on this page until
 * "Save changes" is pressed, like the Settings page.
 */
public final class PausePage extends Page {

    private final JButton pauseButton = Ui.button("Pause announcements", Glyph.PAUSE, Ui.Kind.SECONDARY);
    private final JButton resumeButton = Ui.button("Resume announcements", Glyph.PLAY, Ui.Kind.PRIMARY);
    private final JLabel pauseStatus = Ui.label("", 12f, Theme.TEXT_MUTED, java.awt.Font.PLAIN);
    private JPanel pauseTimes;
    private PauseCard pauseCard;
    private final javax.swing.Timer clock = new javax.swing.Timer(30_000, e -> refreshPauseState());
    private final JSpinner pauseUntil = new JSpinner(new SpinnerDateModel(new Date(), null, null, Calendar.MINUTE));
    private final JButton pauseTomorrow = Ui.button("Pause until tomorrow 8:00", null, Ui.Kind.GHOST);
    private final DefaultListModel<SettingsService.Holiday> holidayModel = new DefaultListModel<>();
    private final JList<SettingsService.Holiday> holidayList = new JList<>(holidayModel);
    private final JSpinner holidayDate = new JSpinner(new SpinnerDateModel(new Date(), null, null, Calendar.DAY_OF_MONTH));
    private final JTextField holidayName = new JTextField(14);
    private final JButton holidayAdd = Ui.button("Add date", Glyph.PLUS, Ui.Kind.SECONDARY);
    private final JButton holidayRemove = Ui.button("Remove", Glyph.MINUS, Ui.Kind.SECONDARY);

    private final JLabel pending = Ui.label("", 12.5f, Theme.TEXT_MUTED, java.awt.Font.PLAIN);
    private final JButton save = Ui.button("Save changes", Glyph.CHECK, Ui.Kind.PRIMARY);
    private final JButton discard = Ui.button("Discard changes", Glyph.CLOSE, Ui.Kind.SECONDARY);

    /** What is stored right now, in the same shape as {@link #formValues()}; null before the first load. */
    private Map<String, String> saved;
    private boolean loading;

    public PausePage(AppContext ctx) {
        super(ctx);
        setBorder(Ui.pad(Theme.PAD, Theme.PAD, 12, Theme.PAD));

        JPanel column = Ui.transparent(null);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));

        pauseCard = new PauseCard();
        column.add(pauseCard);
        column.add(Ui.vgap(16));

        Card holidayCard = SettingsPage.section("Public holidays");
        SettingsPage.row(holidayCard, "Public holidays (saved with Save changes)",
                "No scheduled announcements play on these dates. Skipped announcements appear in History.",
                Ui.transparent(new BorderLayout()));
        fullWidth(holidayCard, holidayPanel());
        column.add(holidayCard);
        column.add(Ui.vgap(24)); // breathing room above the Save bar when scrolled to the bottom

        JPanel wrap = Ui.transparent(new BorderLayout());
        wrap.add(column, BorderLayout.NORTH);
        add(Ui.scroll(wrap), BorderLayout.CENTER);
        add(buildActionBar(), BorderLayout.SOUTH);

        pauseUntil.setEditor(new JSpinner.DateEditor(pauseUntil, "dd MMM yyyy  HH:mm"));
        holidayDate.setEditor(new JSpinner.DateEditor(holidayDate, "dd MMM yyyy"));
        liveCommit(pauseUntil);
        liveCommit(holidayDate);
        pauseUntil.setValue(toDate(tomorrowMorning()));
        setFocusable(true);
        releaseFocusOnClick(this);

        wire();
        refreshOn(EventBus.Topic.SETTINGS);
    }

    @Override
    public String title() {
        return "Pause & Holidays";
    }

    @Override
    public String subtitle() {
        return "Pausing takes effect at once. Public holidays need Save changes";
    }

    @Override
    protected void visibilityChanged(boolean visible) {
        if (visible) {
            clock.start();
        } else {
            clock.stop();
        }
    }

    @Override
    public void dispose() {
        clock.stop();
        super.dispose();
    }

    private static LocalDateTime tomorrowMorning() {
        return LocalDateTime.of(LocalDate.now().plusDays(1), LocalTime.of(8, 0));
    }

    /** The pause card: turns amber and shows the end time while announcements are paused. */
    private final class PauseCard extends Card {
        private boolean paused;

        PauseCard() {
            super(new java.awt.GridBagLayout());
            setBorder(Ui.pad(16, 22, 14, 22));
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = 0;
            c.gridy = 0;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(0, 0, 8, 0);
            add(Ui.caption("Pause all announcements"), c);

            JPanel text = Ui.transparent(new java.awt.GridLayout(0, 1, 0, 2));
            text.add(Ui.label("Pause all announcements", 13.5f, Theme.TEXT, java.awt.Font.BOLD));
            text.add(Ui.label("<html><body style='width:380px'>Skips every scheduled announcement until the time "
                    + "you choose, for example for a holiday or a power cut. Play now and Test still work."
                    + "</body></html>", 12f, Theme.TEXT_MUTED, java.awt.Font.PLAIN));
            text.add(pauseStatus);
            JPanel buttons = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0));
            buttons.add(pauseButton);
            buttons.add(resumeButton);
            JPanel top = Ui.transparent(new BorderLayout(24, 0));
            top.add(text, BorderLayout.CENTER);
            top.add(buttons, BorderLayout.EAST);
            c.gridy = 1;
            c.insets = new Insets(10, 0, 10, 0);
            add(top, c);

            pauseTimes = pauseTimeRow();
            c.gridy = 2;
            c.insets = new Insets(0, 0, 4, 0);
            add(pauseTimes, c);
        }

        void setPaused(boolean value) {
            paused = value;
            repaint();
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            super.paintComponent(g);
            if (paused) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                java.awt.geom.RoundRectangle2D shape = new java.awt.geom.RoundRectangle2D.Double(
                        0.5, 0.5, getWidth() - 1, getHeight() - 2.5, Theme.RADIUS * 2, Theme.RADIUS * 2);
                g2.setColor(Theme.alpha(Theme.WARNING, 26));
                g2.fill(shape);
                g2.setColor(Theme.alpha(Theme.WARNING, 150));
                g2.draw(shape);
                g2.dispose();
            }
        }
    }

    // ---- bottom bar -----------------------------------------------------------------------------

    private JComponent buildActionBar() {
        JPanel bar = new JPanel(new BorderLayout(16, 0));
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER_SOFT), Ui.pad(12, 2, 0, 2)));
        bar.add(pending, BorderLayout.WEST);
        JPanel buttons = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 10, 0));
        buttons.add(discard);
        buttons.add(save);
        bar.add(buttons, BorderLayout.EAST);
        discard.setToolTipText("Put back the saved values and drop the changes you have not saved");
        return bar;
    }

    /** Makes a box register each valid value while it is typed, not only on Enter or Tab. */
    private static void liveCommit(JSpinner spinner) {
        if (spinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
            JFormattedTextField field = editor.getTextField();
            if (field.getFormatter() instanceof DefaultFormatter f) {
                f.setCommitsOnValidEdit(true);
            }
            field.setFocusLostBehavior(JFormattedTextField.COMMIT_OR_REVERT);
        }
    }

    private void commitTyped() {
        for (JSpinner spinner : new JSpinner[] {pauseUntil, holidayDate}) {
            try {
                spinner.commitEdit();
            } catch (ParseException ignored) {
                // not a valid value: the box goes back to its last valid value when it loses focus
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
                    && !(child instanceof JScrollPane)) {
                releaseFocusOnClick(c);
            } else if (child instanceof JScrollPane sp) {
                releaseFocusOnClick(sp.getViewport());
            }
        }
    }

    // ---- layout helpers -------------------------------------------------------------------------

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
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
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

    // ---- values: what the form holds versus what is stored -------------------------------------------

    private Map<String, String> formValues() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.HOLIDAYS, SettingsService.encodeHolidays(holidaysInForm()));
        return m;
    }

    private Map<String, String> storedValues() {
        SettingsService s = ctx.settings;
        Map<String, String> m = new LinkedHashMap<>();
        m.put(SettingsService.HOLIDAYS, SettingsService.encodeHolidays(s.holidays()));
        return m;
    }

    private boolean isDirty() {
        return saved != null && !formValues().equals(saved);
    }

    /** Puts values into the controls without marking anything as changed. */
    private void apply(Map<String, String> v) {
        loading = true;
        holidayModel.clear();
        SettingsService.parseHolidays(v.get(SettingsService.HOLIDAYS)).forEach(holidayModel::addElement);
        loading = false;
        updateState();
    }

    // ---- state ------------------------------------------------------------------------------------

    @Override
    protected void refresh() {
        // Edits that were not saved yet survive a refresh.
        boolean keepEdits = isDirty();
        Map<String, String> shown = keepEdits ? formValues() : storedValues();
        saved = storedValues();
        apply(shown);
        refreshPauseState();
    }

    /** Shows whether announcements are paused right now (and when the pause ends). */
    private void refreshPauseState() {
        LocalDateTime until = ctx.settings.pausedUntil();
        boolean paused = until != null;
        pauseCard.setPaused(paused);
        pauseButton.setVisible(!paused);
        resumeButton.setVisible(paused);
        pauseTimes.setVisible(!paused);
        pauseStatus.setIcon(paused ? com.linkline.fam.ui.components.Icons.of(Glyph.PAUSE, 14, Theme.WARNING) : null);
        pauseStatus.setIconTextGap(6);
        pauseStatus.setForeground(paused ? Theme.WARNING : Theme.TEXT_MUTED);
        pauseStatus.setText(paused ? "Paused until " + Fmt.dateTime(until) : "Announcements are playing normally");
        if (!paused && !toLocal(pauseUntil).isAfter(LocalDateTime.now())) {
            pauseUntil.setValue(toDate(tomorrowMorning())); // an old time is no use as the next end time
        }
    }

    private void startPause(LocalDateTime until) {
        if (!until.isAfter(LocalDateTime.now())) {
            Dialogs.error(this, "Pause end time", "Choose a time in the future for the pause to end.");
            return;
        }
        ctx.settings.saveAll(Map.of(SettingsService.PAUSE_UNTIL, until.format(Fmt.DB_DT)));
        Toast.notice(this, "Announcements paused until " + Fmt.dateTime(until));
    }

    private void updateState() {
        holidayRemove.setEnabled(holidayList.getSelectedIndex() >= 0);
        boolean dirty = isDirty();
        save.setEnabled(dirty);
        discard.setEnabled(dirty);
        if (dirty) {
            pending.setIcon(Ui.dot(Theme.WARNING, 16));
            pending.setIconTextGap(8);
            pending.setText("Public holidays: unsaved changes");
        } else {
            pending.setIcon(null);
            pending.setText("No unsaved changes");
        }
    }

    private void changed() {
        if (!loading) {
            updateState();
        }
    }

    private void wire() {
        pauseButton.addActionListener(e -> {
            commitTyped();
            requestFocusInWindow();
            startPause(toLocal(pauseUntil));
        });
        pauseTomorrow.addActionListener(e -> startPause(tomorrowMorning()));
        resumeButton.addActionListener(e -> {
            ctx.settings.saveAll(Map.of(SettingsService.PAUSE_UNTIL, ""));
            Toast.info(this, "Announcements resumed");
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
        save.addActionListener(e -> save());
        discard.addActionListener(e -> discardChanges());
    }

    // ---- save and discard -----------------------------------------------------------------------------

    private void save() {
        commitTyped();
        requestFocusInWindow(); // leave the box so nothing typed is left behind
        ctx.settings.saveAll(formValues());
        saved = storedValues();
        updateState();
        Toast.info(this, "Public holidays saved");
    }

    private void discardChanges() {
        requestFocusInWindow();
        saved = storedValues();
        apply(saved);
        Toast.notice(this, "Changes discarded");
    }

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
}