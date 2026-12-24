import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * BrandIcons — white-label launcher icon generator (part of docs/WHITE_LABEL.md).
 *
 * Renders the brand mark from docs/BRAND.md (shield + primary gradient + power symbol)
 * into legacy launcher PNGs for API 24-25 (mipmap-*dpi). Adaptive icons (API 26+)
 * come from the XML templates in android/brand-templates/drawable/.
 *
 * Called by the generateBrandIcons Gradle task; runs on the same JVM, no external dependencies.
 *
 * Usage: java BrandIcons.java <outResDir> <bgHex> <gradientTopHex> <gradientBottomHex> <onPrimaryHex>
 * Writes: <outResDir>/mipmap-{m,h,xh,xxh,xxxh}dpi/ic_launcher.png and ic_launcher_round.png
 */
public class BrandIcons {

    // Shield geometry in the 108x108 design space (same mark as the vector drawable templates).
    private static final double[][] SHIELD = {
            {54, 24}, {80, 34}, {80, 57},
            {80, 71}, {68, 81.5}, {54, 86.5},   // right side down to the tip
            {40, 81.5}, {28, 71}, {28, 57},     // tip up the left side
            {28, 34}
    };
    private static final double STROKE = 7.0;          // power symbol stroke width
    private static final double SYMBOL_LINE_Y0 = 40;   // vertical stem of the power symbol
    private static final double SYMBOL_LINE_Y1 = 53.5;
    private static final double ARC_CX = 54;           // power arc
    private static final double ARC_CY = 55.4;
    private static final double ARC_R = 13.5;

    private static final String[] DIRS = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
    private static final int[] PX = {48, 72, 96, 144, 192};

    public static void main(String[] args) throws Exception {
        if (args.length != 5) {
            System.err.println("usage: BrandIcons <outResDir> <bg> <gradientTop> <gradientBottom> <onPrimary>");
            System.exit(2);
        }
        File out = new File(args[0]);
        Color bg = Color.decode(args[1]);
        Color top = Color.decode(args[2]);
        Color bottom = Color.decode(args[3]);
        Color onPrimary = Color.decode(args[4]);

        for (int i = 0; i < PX.length; i++) {
            File dir = new File(out, "mipmap-" + DIRS[i]);
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IllegalStateException("cannot create " + dir);
            }
            ImageIO.write(render(PX[i], false, bg, top, bottom, onPrimary), "png", new File(dir, "ic_launcher.png"));
            ImageIO.write(render(PX[i], true, bg, top, bottom, onPrimary), "png", new File(dir, "ic_launcher_round.png"));
        }
        System.out.println("BrandIcons: wrote launcher PNGs to " + out);
    }

    /** @param round true = circular legacy icon, false = rounded-square legacy icon. */
    static BufferedImage render(int px, boolean round, Color bg, Color top, Color bottom, Color onPrimary) {
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        // 1) backdrop: rounded square (radius 18%) or circle
        g.setColor(bg);
        if (round) {
            g.fillOval(0, 0, px - 1, px - 1);
        } else {
            int r = (int) Math.round(px * 0.18);
            g.fillRoundRect(0, 0, px - 1, px - 1, r * 2, r * 2);
        }

        // 2) shield with a vertical primary gradient, slightly inset inside the backdrop
        double inset = 12.0 * px / 108.0;
        double scale = (px - 2 * inset) / 108.0;
        g.translate(inset, inset);
        g.scale(scale, scale);
        Path2D shield = shieldPath();
        Rectangle2D b = shield.getBounds2D();
        Paint gradient = new java.awt.GradientPaint(
                (float) b.getCenterX(), (float) b.getMinY(), top,
                (float) b.getCenterX(), (float) b.getMaxY(), bottom);
        g.setPaint(gradient);
        g.fill(shield);

        // 3) power symbol: 270-degree arc (gap centered at the top, like the vector mark) + stem, round caps
        g.setPaint(onPrimary);
        g.setStroke(new BasicStroke((float) STROKE, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(ARC_CX - ARC_R, ARC_CY - ARC_R, ARC_R * 2, ARC_R * 2, 135, 270, Arc2D.OPEN));
        g.draw(new Line2D.Double(ARC_CX, SYMBOL_LINE_Y0, ARC_CX, SYMBOL_LINE_Y1));

        g.dispose();
        return img;
    }

    private static Path2D shieldPath() {
        double[][] p = SHIELD;
        Path2D path = new Path2D.Double();
        path.moveTo(p[0][0], p[0][1]);
        path.lineTo(p[1][0], p[1][1]);
        path.lineTo(p[2][0], p[2][1]);
        path.curveTo(p[3][0], p[3][1], p[4][0], p[4][1], p[5][0], p[5][1]); // (80,57) -> (54,86.5)
        path.curveTo(p[6][0], p[6][1], p[7][0], p[7][1], p[8][0], p[8][1]); // (54,86.5) -> (28,57)
        path.lineTo(p[9][0], p[9][1]);
        path.closePath();
        return path;
    }
}
