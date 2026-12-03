package com.linkline.fam.ui;

import com.linkline.fam.AppInfo;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * The loading screen: company name, system name and a slim progress line while FAM starts.
 * Every method may be called from any thread.
 */
public final class SplashScreen {

    private static final int W = 600;
    private static final int H = 360;
    private static final int ARC = 28;
    private static final long MIN_VISIBLE_MS = 2200;

    private final JWindow window = new JWindow();
    private final Panel panel = new Panel();
    private final Timer animation = new Timer(16, e -> step());
    private long shownAt;
    private double target;
    private double shown;
    private String status = "Starting…";
    private boolean closing;
    private float opacity;
    private Runnable afterClose;

    public SplashScreen() {
        window.setAlwaysOnTop(true);
        window.setFocusableWindowState(false);
        try {
            window.setBackground(new Color(0, 0, 0, 0));
        } catch (UnsupportedOperationException | java.awt.IllegalComponentStateException ignored) {
            // no per-pixel transparency here: the corners stay square, nothing else changes
        }
        window.setContentPane(panel);
        window.setSize(W, H);
        window.setLocationRelativeTo(null);
        window.setIconImages(AppIcon.images());
    }

    // ---- control --------------------------------------------------------------------------

    public void show() {
        SwingUtilities.invokeLater(() -> {
            shownAt = System.currentTimeMillis();
            setOpacitySafely(0f);
            window.setVisible(true);
            animation.start();
        });
    }

    /** Moves the progress line toward {@code progress} (0..1) and updates the status text. */
    public void progress(double progress, String text) {
        SwingUtilities.invokeLater(() -> {
            target = Math.max(target, Math.min(1.0, progress));
            if (text != null) {
                status = text;
            }
        });
    }

    /**
     * Fills the progress line, keeps the screen up long enough to be read, fades out and then runs
     * {@code then} on the event thread.
     */
    public void finish(Runnable then) {
        SwingUtilities.invokeLater(() -> {
            target = 1.0;
            status = "Ready";
            afterClose = then;
            closing = true;
        });
    }

    /** Closes immediately without waiting (used when startup fails). */
    public void dispose() {
        SwingUtilities.invokeLater(() -> {
            animation.stop();
            window.dispose();
        });
    }

    // ---- animation ------------------------------------------------------------------------

    private void step() {
        long up = System.currentTimeMillis() - shownAt;
        if (!closing && opacity < 1f) {
            opacity = Math.min(1f, opacity + 0.09f);
            setOpacitySafely(opacity);
        }
        shown += (target - shown) * 0.08 + 0.0004;
        if (shown > target) {
            shown = target;
        }
        if (closing && shown >= 0.999 && up >= MIN_VISIBLE_MS) {
            opacity -= 0.1f;
            if (opacity <= 0f) {
                animation.stop();
                window.dispose();
                if (afterClose != null) {
                    afterClose.run();
                }
                return;
            }
            setOpacitySafely(opacity);
        }
        panel.tick = up;
        panel.progress = shown;
        panel.status = status;
        panel.repaint();
    }

    private void setOpacitySafely(float value) {
        try {
            window.setOpacity(Math.max(0f, Math.min(1f, value)));
        } catch (UnsupportedOperationException | IllegalArgumentException ignored) {
            // translucent windows are not supported: it simply appears and disappears
        }
    }

    // ---- painting -------------------------------------------------------------------------

    private static final class Panel extends JPanel {
        volatile long tick;
        volatile double progress;
        volatile String status = "";

        Panel() {
            setOpaque(false);
            setPreferredSize(new Dimension(W, H));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            RoundRectangle2D body = new RoundRectangle2D.Double(0.5, 0.5, W - 1, H - 1, ARC, ARC);
            g2.setPaint(new GradientPaint(0, 0, Theme.SURFACE_2, 0, H, Theme.BG));
            g2.fill(body);

            // a quiet glow behind the logo
            float cx = W / 2f;
            float cy = 98f;
            g2.setClip(body);
            g2.setPaint(new RadialGradientPaint(cx, cy, 190f, new float[] {0f, 1f},
                    new Color[] {Theme.alpha(Theme.ACCENT, 46), Theme.alpha(Theme.ACCENT, 0)}));
            g2.fill(new Ellipse2D.Float(cx - 190, cy - 190, 380, 380));
            g2.setClip(null);

            g2.setColor(Theme.BORDER);
            g2.draw(body);

            // logo
            int logo = 72;
            g2.drawImage(AppIcon.image(logo * 2).getScaledInstance(logo, logo, java.awt.Image.SCALE_SMOOTH),
                    (int) cx - logo / 2, (int) cy - logo / 2, null);

            // company name
            int y = 196;
            Font company = Theme.font(27f, Font.BOLD).deriveFont(Map.of(TextAttribute.TRACKING, 0.06f));
            centered(g2, AppInfo.COMPANY, company, Theme.TEXT, cx, y);

            // short accent rule
            g2.setPaint(new GradientPaint(cx - 22, 0, Theme.ACCENT, cx + 22, 0, Theme.ACCENT_HOVER));
            g2.fill(new RoundRectangle2D.Double(cx - 22, y + 16, 44, 3, 3, 3));

            // system name
            Font system = Theme.font(14.5f, Font.PLAIN).deriveFont(Map.of(TextAttribute.TRACKING, 0.12f));
            centered(g2, AppInfo.SYSTEM.toUpperCase(), system, Theme.TEXT_MUTED, cx, y + 46);

            // progress line
            int trackW = 300;
            int trackX = (W - trackW) / 2;
            int trackY = 288;
            g2.setColor(Theme.BORDER);
            g2.fill(new RoundRectangle2D.Double(trackX, trackY, trackW, 3, 3, 3));
            double fill = trackW * Math.max(0.02, Math.min(1.0, progress));
            g2.setPaint(new GradientPaint(trackX, 0, Theme.ACCENT, trackX + (float) trackW, 0, Theme.ACCENT_HOVER));
            g2.fill(new RoundRectangle2D.Double(trackX, trackY, fill, 3, 3, 3));
            if (progress < 0.999) { // a soft shimmer travels along the filled part
                double sx = trackX + ((tick % 1100) / 1100.0) * fill;
                g2.setClip(new RoundRectangle2D.Double(trackX, trackY, fill, 3, 3, 3));
                g2.setPaint(new GradientPaint((float) sx - 30, 0, Theme.alpha(Color.WHITE, 0),
                        (float) sx, 0, Theme.alpha(Color.WHITE, 120)));
                g2.fill(new java.awt.geom.Rectangle2D.Double(sx - 30, trackY, 30, 3));
                g2.setClip(null);
            }

            centered(g2, status, Theme.font(11.5f), Theme.TEXT_FAINT, cx, trackY + 26);

            // version in the corner
            g2.setFont(Theme.font(11f));
            g2.setColor(Theme.TEXT_FAINT);
            String version = "Version " + AppInfo.VERSION;
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(version, W - 24 - fm.stringWidth(version), H - 18);
            g2.dispose();
        }

        private static void centered(Graphics2D g2, String text, Font font, Color color, float cx, int baseline) {
            g2.setFont(font);
            g2.setColor(color);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(text, cx - fm.stringWidth(text) / 2f, baseline);
        }
    }
}