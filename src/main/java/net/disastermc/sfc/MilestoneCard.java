package net.disastermc.sfc;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;

/** Draws a milestone card (title plus up to 4 stats) in memory, so no picture file is needed. */
final class MilestoneCard {
    private static final int W = 1280, H = 720;

    private MilestoneCard() {
    }

    /** Each entry is "VALUE|LABEL", for example "2K|INSTAGRAM". */
    static BufferedImage render(String title, List<String> entries) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        for (int y = 0; y < H; y++) {
            double t = (double) y / H;
            int red = (int) (120 * Math.pow(1 - t, 2) + 14);
            g.setColor(new Color(red, 6, 8));
            g.fillRect(0, y, W, 1);
        }
        g.setStroke(new BasicStroke(6));
        g.setColor(new Color(200, 30, 30));
        g.drawRect(12, 12, W - 24, H - 24);

        drawCentred(g, title, 120, new Font(Font.SANS_SERIF, Font.BOLD, 70), Color.WHITE);

        List<String[]> stats = entries.stream().map(e -> e.split("\\|", 2)).filter(p -> p.length == 2).toList();
        int columns = Math.max(1, stats.size());
        int colW = W / columns;
        for (int i = 0; i < stats.size(); i++) {
            int cx = colW * i + colW / 2;
            drawAt(g, stats.get(i)[0], cx, 400, new Font(Font.SANS_SERIF, Font.BOLD, 150), new Color(255, 40, 40));
            drawAt(g, stats.get(i)[1], cx, 505, new Font(Font.SANS_SERIF, Font.PLAIN, 42), Color.WHITE);
            if (i > 0) {
                g.setStroke(new BasicStroke(4));
                g.setColor(new Color(120, 20, 20));
                g.drawLine(colW * i, 290, colW * i, 540);
            }
        }
        g.dispose();
        return img;
    }

    private static void drawCentred(Graphics2D g, String text, int y, Font font, Color colour) {
        drawAt(g, text, W / 2, y, font, colour);
    }

    /** Draws text with its baseline at y, centred horizontally on cx, and fits it to the card width. */
    private static void drawAt(Graphics2D g, String text, int cx, int y, Font font, Color colour) {
        Font f = font;
        int max = (W / 2) - 40;
        while (g.getFontMetrics(f).stringWidth(text) > max * 2 / 1 && f.getSize() > 20)
            f = f.deriveFont((float) f.getSize() - 4);
        g.setFont(f);
        g.setColor(colour);
        int w = g.getFontMetrics().stringWidth(text);
        g.drawString(text, cx - w / 2, y);
    }
}
