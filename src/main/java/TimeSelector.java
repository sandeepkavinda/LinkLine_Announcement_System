package com.linkline.fam.ui.components;

import com.linkline.fam.ui.Ui;
import com.linkline.fam.util.Fmt;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.time.LocalTime;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Picks a time of day from lists: hour, minute and (in 12-hour mode) AM or PM. Scrolling the mouse wheel over a
 * list steps it. Follows the clock format chosen in Settings.
 */
public final class TimeSelector extends JPanel {

    private final boolean clock24 = Fmt.isClock24();
    private final JComboBox<String> hour;
    private final JComboBox<String> minute;
    private final JComboBox<String> period = Ui.combo(new String[] {"AM", "PM"});
    private Runnable onChange = () -> { };
    private boolean updating;

    public TimeSelector() {
        super(new FlowLayout(FlowLayout.LEFT, 6, 0));
        setOpaque(false);

        String[] hours = new String[clock24 ? 24 : 12];
        for (int i = 0; i < hours.length; i++) {
            hours[i] = String.format("%02d", clock24 ? i : i + 1);
        }
        String[] minutes = new String[60];
        for (int i = 0; i < 60; i++) {
            minutes[i] = String.format("%02d", i);
        }
        hour = Ui.combo(hours);
        minute = Ui.combo(minutes);
        for (JComboBox<String> box : java.util.List.of(hour, minute)) {
            box.setMaximumRowCount(10);
            box.setPreferredSize(new Dimension(68, 34));
        }
        period.setPreferredSize(new Dimension(68, 34));
        hour.setToolTipText("Hour");
        minute.setToolTipText("Minute");
        period.setToolTipText("AM or PM");

        add(hour);
        JLabel colon = Ui.label(":", 15f, com.linkline.fam.ui.Theme.TEXT, java.awt.Font.BOLD);
        add(colon);
        add(minute);
        if (!clock24) {
            add(period);
        }

        wheel(hour, true);
        wheel(minute, true);
        wheel(period, false);
        java.awt.event.ActionListener changed = e -> {
            if (!updating) {
                onChange.run();
            }
        };
        hour.addActionListener(changed);
        minute.addActionListener(changed);
        period.addActionListener(changed);
        setTime(LocalTime.of(8, 0));
    }

    /** Called whenever the user picks a different time. */
    public void onChange(Runnable listener) {
        onChange = listener;
    }

    public LocalTime getTime() {
        int h = hour.getSelectedIndex();
        int m = minute.getSelectedIndex();
        if (!clock24) {
            h = (h + 1) % 12; // list shows 01..12; 12 counts as 0
            if (period.getSelectedIndex() == 1) {
                h += 12;
            }
        }
        return LocalTime.of(h, m);
    }

    public void setTime(LocalTime t) {
        updating = true;
        if (clock24) {
            hour.setSelectedIndex(t.getHour());
        } else {
            int h12 = t.getHour() % 12 == 0 ? 12 : t.getHour() % 12;
            hour.setSelectedIndex(h12 - 1);
            period.setSelectedIndex(t.getHour() >= 12 ? 1 : 0);
        }
        minute.setSelectedIndex(t.getMinute());
        updating = false;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        hour.setEnabled(enabled);
        minute.setEnabled(enabled);
        period.setEnabled(enabled);
    }

    /** Mouse wheel over a list moves its selection (wrapping around when {@code wrap} is set). */
    private static void wheel(JComboBox<String> box, boolean wrap) {
        box.addMouseWheelListener(e -> {
            int n = box.getItemCount();
            int next = box.getSelectedIndex() + e.getWheelRotation();
            if (wrap) {
                next = ((next % n) + n) % n;
            } else {
                next = Math.max(0, Math.min(n - 1, next));
            }
            box.setSelectedIndex(next);
        });
    }
}