package com.linkline.fam.ui;

import com.linkline.fam.AppContext;
import com.linkline.fam.AppInfo;
import com.linkline.fam.DeveloperSettings;
import com.linkline.fam.service.DeviceService;
import com.linkline.fam.service.EventBus;
import com.linkline.fam.ui.components.Icons;
import com.linkline.fam.ui.components.Icons.Glyph;
import com.linkline.fam.ui.components.NavItem;
import com.linkline.fam.ui.components.Page;
import com.linkline.fam.ui.pages.AudioLibraryPage;
import com.linkline.fam.ui.pages.DashboardPage;
import com.linkline.fam.ui.pages.DeveloperPage;
import com.linkline.fam.ui.pages.DevicesPage;
import com.linkline.fam.ui.pages.HistoryPage;
import com.linkline.fam.ui.pages.PausePage;
import com.linkline.fam.ui.pages.SchedulesPage;
import com.linkline.fam.ui.pages.SettingsPage;
import com.linkline.fam.util.Fmt;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.Timer;

/** The application window: sidebar, header and the page area. */
public final class MainFrame extends JFrame {

    private record Health(Color color, String text, String detail) {
    }

    private final AppContext ctx;
    private final List<Page> pages = new ArrayList<>();
    private final List<NavItem> navItems = new ArrayList<>();
    private final CardLayout cards = new CardLayout();
    private final JPanel pageArea = new JPanel(cards);
    private final JLabel pageTitle = Ui.label("", 20f, Theme.TEXT, Font.BOLD);
    private final JLabel pageSubtitle = Ui.muted("");
    private final JLabel clock = Ui.label("", 13f, Theme.TEXT, Font.BOLD);
    private final JLabel date = Ui.muted("");
    private final JButton stopButton = Ui.button("Stop announcement", Glyph.STOP, Ui.Kind.DANGER);
    private final JLabel headerStatus = Ui.label("", 12.5f, Theme.TEXT_MUTED, Font.PLAIN);
    private final JLabel sidebarStatus = Ui.label("", 12f, Theme.TEXT_MUTED, Font.PLAIN);
    private final Timer ticker = new Timer(1000, e -> tick());
    /** Index of the hidden Developer page; the visible pages come before it. */
    private static final int DEVELOPER_PAGE = 7;
    private int current = -1;
    private boolean developerUnlocked;
    private JPanel developerEntry;
    private int logoClicks;
    private long firstLogoClick;
    private boolean pulse;

    public MainFrame(AppContext ctx, Runnable onExit, Runnable onClose) {
        super(AppInfo.NAME);
        this.ctx = ctx;
        setIconImages(AppIcon.images());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                onClose.run();
            }
        });

        pages.add(new DashboardPage(ctx));
        pages.add(new SchedulesPage(ctx));
        pages.add(new AudioLibraryPage(ctx));
        pages.add(new DevicesPage(ctx));
        pages.add(new HistoryPage(ctx));
        pages.add(new PausePage(ctx));
        pages.add(new SettingsPage(ctx));
        pages.add(new DeveloperPage(ctx, this::lockDeveloper)); // DEVELOPER_PAGE: hidden until unlocked
        for (int i = 0; i < pages.size(); i++) {
            pageArea.add(pages.get(i), "p" + i);
        }
        pageArea.setOpaque(false);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.add(buildSidebar(), BorderLayout.WEST);
        JPanel main = new JPanel(new BorderLayout());
        main.setOpaque(false);
        main.add(buildHeader(), BorderLayout.NORTH);
        main.add(pageArea, BorderLayout.CENTER);
        root.add(main, BorderLayout.CENTER);
        setContentPane(root);
        installShortcuts(root);

        setMinimumSize(new Dimension(1120, 700));
        setSize(1320, 820);
        setLocationRelativeTo(null);

        // status and clock follow what happens in the background
        ctx.bus.subscribe(EventBus.Topic.PLAYBACK, this::tick);
        ctx.bus.subscribe(EventBus.Topic.DEVICES, this::tick);
        ctx.bus.subscribe(EventBus.Topic.SETTINGS, this::tick);
        ticker.start();
        navigate(0);
        tick();
    }

    // ---- structure ------------------------------------------------------------------------------

    private JComponent buildSidebar() {
        JPanel side = new JPanel();
        side.setBackground(Theme.SIDEBAR);
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(javax.swing.BorderFactory.createCompoundBorder(
                javax.swing.BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.BORDER_SOFT), Ui.pad(18, 14, 14, 14)));
        side.setPreferredSize(new Dimension(276, 100));

        // The company and system name sit on a softly lit plate: noticeable, not loud.
        JPanel brand = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                java.awt.geom.RoundRectangle2D plate =
                        new java.awt.geom.RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, 16, 16);
                g2.setPaint(new java.awt.GradientPaint(0, 0, Theme.alpha(Theme.ACCENT, 34),
                        getWidth(), 0, Theme.alpha(Theme.ACCENT, 6)));
                g2.fill(plate);
                g2.setColor(Theme.alpha(Theme.ACCENT, 70));
                g2.draw(plate);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        brand.setOpaque(false);
        brand.setBorder(Ui.pad(10, 12, 10, 10));
        JLabel logo = new JLabel(new ImageIcon(AppIcon.image(38)));
        JPanel top = Ui.transparent(new BorderLayout(12, 0));
        top.add(logo, BorderLayout.WEST);
        top.add(Ui.label(AppInfo.COMPANY, 15f, Theme.TEXT, Font.BOLD), BorderLayout.CENTER);
        JLabel system = Ui.label(AppInfo.SYSTEM, 11f, Theme.ACCENT_HOVER, Font.PLAIN);
        system.setBorder(Ui.pad(8, 0, 0, 0));
        brand.add(top, BorderLayout.NORTH);
        brand.add(system, BorderLayout.SOUTH);
        brand.setAlignmentX(0f);
        brand.setMaximumSize(new Dimension(Integer.MAX_VALUE, 84));
        brand.setToolTipText(AppInfo.SHORT_NAME + " · " + AppInfo.PRODUCT + " — " + AppInfo.SUBTITLE);
        brand.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                countLogoClick();
            }
        });
        side.add(brand);
        side.add(Ui.vgap(22));

        String[] labels = {"Dashboard", "Announcement Schedules", "Audio Library", "Audio Devices",
            "Announcement History", "Pause & Holidays", "Settings"};
        Glyph[] glyphs = {Glyph.DASHBOARD, Glyph.CALENDAR, Glyph.MUSIC, Glyph.SPEAKER, Glyph.HISTORY, Glyph.PAUSE, Glyph.SLIDERS};
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            NavItem item = new NavItem(glyphs[i], labels[i], () -> navigate(index));
            item.setAlignmentX(0f);
            navItems.add(item);
            side.add(item);
            side.add(Ui.vgap(4));
        }

        // the Developer entry stays hidden until the page is unlocked
        NavItem dev = new NavItem(Glyph.SLIDERS, "Developer", () -> navigate(DEVELOPER_PAGE));
        dev.setAlignmentX(0f);
        navItems.add(dev);
        developerEntry = Ui.transparent(null);
        developerEntry.setLayout(new BoxLayout(developerEntry, BoxLayout.Y_AXIS));
        developerEntry.setAlignmentX(0f);
        developerEntry.add(dev);
        developerEntry.add(Ui.vgap(4));
        developerEntry.setVisible(false);
        side.add(developerEntry);
        side.add(javax.swing.Box.createVerticalGlue());

        JPanel foot = Ui.transparent(new BorderLayout(0, 6));
        foot.setAlignmentX(0f);
        foot.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
        foot.add(sidebarStatus, BorderLayout.NORTH);
        foot.add(Ui.label(AppInfo.SHORT_NAME + " · Version " + AppInfo.VERSION, 11.5f, Theme.TEXT_FAINT, Font.PLAIN),
                BorderLayout.SOUTH);
        foot.setBorder(Ui.pad(0, 6, 0, 0));
        side.add(foot);
        return side;
    }

    private JComponent buildHeader() {
        JPanel header = new JPanel(new BorderLayout(20, 0));
        header.setBackground(Theme.BG);
        header.setBorder(javax.swing.BorderFactory.createCompoundBorder(
                javax.swing.BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER_SOFT), Ui.pad(14, 24, 14, 24)));

        JPanel titles = Ui.transparent(new java.awt.GridLayout(2, 1, 0, 1));
        titles.add(pageTitle);
        titles.add(pageSubtitle);
        header.add(titles, BorderLayout.WEST);

        JPanel right = Ui.transparent(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 18, 4));

        JPanel when = Ui.transparent(new java.awt.GridLayout(2, 1, 0, 0));
        clock.setHorizontalAlignment(javax.swing.SwingConstants.RIGHT);
        date.setHorizontalAlignment(javax.swing.SwingConstants.RIGHT);
        when.add(clock);
        when.add(date);

        stopButton.setToolTipText("Stop the announcement that is playing now");
        stopButton.setVisible(false);
        stopButton.addActionListener(e -> {
            Async.run(ctx.announcements::stopCurrent);
            Toast.notice(this, "Stopping the announcement…");
        });

        JButton test = Ui.button("Test", Glyph.PLAY, Ui.Kind.GHOST);
        test.setToolTipText("Play a test announcement through the announcement output");
        test.addActionListener(e -> {
            String out = ctx.devices.announcementOutputName();
            if (Dialogs.confirm(this, "Test announcement",
                    "FAM will play a short test chime through\n" + out + "\n\nOther applications are lowered while it plays.",
                    "Play test", false)) {
                Async.run(() -> ctx.announcements.enqueueTest(null), () -> Toast.notice(this, "Test announcement sent"),
                        err -> Dialogs.error(this, "Test failed", String.valueOf(err.getMessage())));
            }
        });

        JLabel admin = Ui.label("Administrator", 12.5f, Theme.TEXT_MUTED, Font.PLAIN);
        admin.setIcon(Icons.of(Glyph.USER, 18, Theme.TEXT_MUTED));
        admin.setIconTextGap(8);

        right.add(headerStatus);
        right.add(stopButton);
        right.add(test);
        right.add(when);
        right.add(admin);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private void installShortcuts(JComponent root) {
        for (int i = 0; i < DEVELOPER_PAGE; i++) {
            final int index = i;
            String key = "nav" + i;
            root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .put(KeyStroke.getKeyStroke(KeyEvent.VK_1 + i, KeyEvent.CTRL_DOWN_MASK), key);
            root.getActionMap().put(key, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    navigate(index);
                }
            });
        }
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
                KeyStroke.getKeyStroke(KeyEvent.VK_F12, KeyEvent.CTRL_DOWN_MASK | KeyEvent.SHIFT_DOWN_MASK), "developer");
        root.getActionMap().put("developer", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openDeveloper();
            }
        });
    }

    // ---- the hidden Developer page ---------------------------------------------------------------

    private void countLogoClick() {
        long now = System.currentTimeMillis();
        if (logoClicks == 0 || now - firstLogoClick > 4000) {
            logoClicks = 0;
            firstLogoClick = now;
        }
        if (++logoClicks >= 7) {
            logoClicks = 0;
            openDeveloper();
        }
    }

    /** Asks for the developer passcode (if one is set), then shows and opens the Developer page. */
    public void openDeveloper() {
        if (developerUnlocked) {
            navigate(DEVELOPER_PAGE);
            return;
        }
        String passcode = DeveloperSettings.DEVELOPER_PASSCODE;
        if (passcode != null && !passcode.isEmpty()) {
            javax.swing.JPasswordField field = new javax.swing.JPasswordField(18);
            Object[] message = {"Enter the developer passcode:", field};
            javax.swing.JOptionPane pane = new javax.swing.JOptionPane(message, javax.swing.JOptionPane.PLAIN_MESSAGE,
                    javax.swing.JOptionPane.OK_CANCEL_OPTION);
            javax.swing.JDialog dialog = pane.createDialog(this, "Developer");
            dialog.addWindowFocusListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowGainedFocus(WindowEvent e) {
                    field.requestFocusInWindow();
                }
            });
            dialog.setVisible(true);
            Object choice = pane.getValue();
            boolean ok = choice instanceof Integer i && i == javax.swing.JOptionPane.OK_OPTION;
            String typed = new String(field.getPassword());
            java.util.Arrays.fill(field.getPassword(), '\0');
            if (!ok) {
                return;
            }
            if (!typed.equals(passcode)) {
                Toast.error(this, "Incorrect passcode");
                return;
            }
        }
        developerUnlocked = true;
        developerEntry.setVisible(true);
        navigate(DEVELOPER_PAGE);
    }

    private void lockDeveloper() {
        developerUnlocked = false;
        developerEntry.setVisible(false);
        navigate(0);
    }

    // ---- navigation -----------------------------------------------------------------------------

    public void navigate(int index) {
        if (index == current) {
            return;
        }
        if (current >= 0) {
            pages.get(current).pageHidden();
            navItems.get(current).setSelected(false);
        }
        current = index;
        Page page = pages.get(index);
        navItems.get(index).setSelected(true);
        pageTitle.setText(page.title());
        pageSubtitle.setText(page.subtitle());
        cards.show(pageArea, "p" + index);
        page.pageShown();
    }

    /** Releases listeners; called when the application exits. */
    public void shutdown() {
        ticker.stop();
        pages.forEach(Page::dispose);
    }

    // ---- once a second ------------------------------------------------------------------------------

    private void tick() {
        LocalDateTime now = LocalDateTime.now();
        clock.setText(Fmt.timeSeconds(now.toLocalTime()));
        date.setText(Fmt.date(now.toLocalDate()));

        Health h = health();
        pulse = !pulse;
        boolean playing = ctx.announcements.isPlaying();
        stopButton.setVisible(playing);
        Color dot = playing && pulse ? Theme.alpha(h.color(), 120) : h.color();
        headerStatus.setIcon(playing ? Icons.of(Glyph.WAVE, 18, dot) : Ui.dot(dot, 18));
        headerStatus.setIconTextGap(8);
        headerStatus.setText(h.text());
        headerStatus.setToolTipText(h.detail());
        sidebarStatus.setIcon(Ui.dot(h.color(), 16));
        sidebarStatus.setIconTextGap(8);
        sidebarStatus.setText(h.text());
        sidebarStatus.setToolTipText(h.detail());
    }

    private Health health() {
        var playing = ctx.announcements.currentJob();
        if (playing.isPresent()) {
            return new Health(Theme.ACCENT, "Playing: " + playing.get().scheduleName(),
                    "An announcement is playing now.");
        }
        if (!ctx.scheduler.isRunning()) {
            return new Health(Theme.DANGER, "Scheduler not running",
                    ctx.scheduler.lastError() == null ? "Announcements will not play on time." : ctx.scheduler.lastError());
        }
        LocalDateTime pausedUntil = ctx.settings.pausedUntil();
        if (pausedUntil != null) {
            return new Health(Theme.WARNING, "Announcements paused",
                    "No announcements will play until " + Fmt.dateTime(pausedUntil) + ". Change this on the Pause & Holidays page.");
        }
        DeviceService.SelectionStatus st = ctx.devices.selectionStatus();
        if (st.health() == DeviceService.Health.ERROR) {
            return new Health(Theme.DANGER, "Output unavailable", st.text());
        }
        if (st.health() == DeviceService.Health.WARNING) {
            return new Health(Theme.WARNING, "Check audio output", st.text());
        }
        return new Health(Theme.SUCCESS, "Audio ready", "Announcements play on: " + st.text());
    }
}