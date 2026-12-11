package com.schaccs.util;

import javafx.print.PageLayout;
import javafx.print.PageOrientation;
import javafx.print.Paper;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.transform.Scale;
import javafx.stage.Window;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Prints fixed-width text documents (receipts, statements) as clean pages.
 *
 * <p>Earlier versions printed an off-screen {@link javafx.scene.control.TextArea}
 * node, which captured the control's border and scrollbars into the printout and
 * soft-wrapped long lines. This implementation builds plain {@link Text} nodes
 * instead, so no UI chrome is printed and each formatted line stays intact.
 *
 * <p>Receipts use an 80&nbsp;mm-wide thermal page whose height follows the
 * content, so a till roll is not padded out to an A4 sheet. Other documents
 * (student statements) still use A4 portrait. Long documents are split across
 * pages using the printable height of the chosen layout.
 */
public final class PrintUtil {

    /** Point size for the monospaced A4 print font. */
    static final double PRINT_FONT_SIZE = 9;
    /** Starting point size for thermal receipts; shrunk to fit the roll width. */
    static final double THERMAL_FONT_SIZE = 9;
    /** Never shrink receipt text below this size, even for unusually wide lines. */
    static final double MIN_THERMAL_FONT_SIZE = 6;
    static final double THERMAL_WIDTH_MM = 80;
    static final double THERMAL_MIN_HEIGHT_MM = 50;
    static final double THERMAL_MAX_HEIGHT_MM = 297;
    static final double THERMAL_MARGIN_PT = 2;

    private static final String PRINT_FONT_FAMILY = "Monospaced";
    private static final double MM_PER_INCH = 25.4;
    private static final double POINTS_PER_INCH = 72;

    private PrintUtil() {
    }

    /** Prints a document on A4 portrait (statements, lists, reports). */
    public static boolean printText(String title, String content, Window ownerWindow) {
        return print(title, content, ownerWindow, false);
    }

    /**
     * Prints a receipt on an 80&nbsp;mm-wide thermal page. The page height is
     * sized to the receipt so the printer does not feed a full A4 sheet, and the
     * font is scaled down only as far as needed to keep all 48–52 columns on the
     * roll.
     */
    public static boolean printReceipt(String title, String content, Window ownerWindow) {
        return print(title, content, ownerWindow, true);
    }

    private static boolean print(String title, String content, Window ownerWindow, boolean thermal) {
        if (content == null || content.isBlank()) {
            return false;
        }
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            return false;
        }
        Printer printer = job.getPrinter();
        if (printer == null) {
            job.endJob();
            return false;
        }

        boolean proceed = ownerWindow != null ? job.showPrintDialog(ownerWindow) : job.showPrintDialog(null);
        if (!proceed) {
            job.cancelJob();
            return false;
        }

        List<String> lines = splitLines(content);
        PageLayout layout;
        Font font;
        if (thermal) {
            layout = thermalLayout(printer, lines.size());
            font = thermalFont(lines, layout.getPrintableWidth());
        } else {
            layout = printer.createPageLayout(
                    Paper.A4, PageOrientation.PORTRAIT, Printer.MarginType.DEFAULT);
            font = Font.font(PRINT_FONT_FAMILY, PRINT_FONT_SIZE);
        }

        int linesPerPage = linesPerPage(layout, font);
        List<String> pages = paginate(lines, linesPerPage);

        try {
            for (String page : pages) {
                Text text = pageNode(page, font, layout.getPrintableWidth());
                if (!job.printPage(layout, text)) {
                    job.cancelJob();
                    return false;
                }
            }
            return job.endJob();
        } catch (RuntimeException e) {
            job.cancelJob();
            return false;
        }
    }

    /**
     * Builds an 80&nbsp;mm-wide page tall enough for the supplied line count,
     * capped at a single A4-length sheet. Falls back to a roll paper exposed by
     * the driver, then to the printer's default page.
     */
    private static PageLayout thermalLayout(Printer printer, int lineCount) {
        Font probeFont = Font.font(PRINT_FONT_FAMILY, THERMAL_FONT_SIZE);
        double height = thermalPaperHeight(lineCount, lineHeight(probeFont));

        Paper custom = thermalPaper(height);
        if (custom != null) {
            try {
                return printer.createPageLayout(custom, PageOrientation.PORTRAIT,
                        THERMAL_MARGIN_PT, THERMAL_MARGIN_PT, THERMAL_MARGIN_PT, THERMAL_MARGIN_PT);
            } catch (RuntimeException | LinkageError ignored) {
                // Driver rejected the custom size; try one of its own papers.
            }
        }

        Paper roll = findRollPaper(printer);
        if (roll != null) {
            try {
                return printer.createPageLayout(roll, PageOrientation.PORTRAIT,
                        THERMAL_MARGIN_PT, THERMAL_MARGIN_PT, THERMAL_MARGIN_PT, THERMAL_MARGIN_PT);
            } catch (RuntimeException | LinkageError ignored) {
                // Fall through to A4.
            }
        }
        return printer.createPageLayout(
                Paper.A4, PageOrientation.PORTRAIT, Printer.MarginType.DEFAULT);
    }

    /**
     * Creates a custom receipt-width {@link Paper}. JavaFX does not expose a
     * public {@code Paper} constructor, so this uses the constructor the API
     * itself uses, and returns {@code null} when that is unavailable.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Paper thermalPaper(double heightPt) {
        try {
            Class<?> unitsClass = Class.forName("com.sun.javafx.print.Units");
            Object millimetres = Enum.valueOf((Class<Enum>) unitsClass, "MM");
            Constructor<Paper> ctor = Paper.class.getDeclaredConstructor(
                    String.class, double.class, double.class, unitsClass);
            ctor.setAccessible(true);
            return ctor.newInstance("80mm Thermal Receipt",
                    THERMAL_WIDTH_MM, heightPt / pointsPerMillimetre(), millimetres);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Finds a driver-provided paper close to the 80&nbsp;mm roll width. */
    private static Paper findRollPaper(Printer printer) {
        try {
            Set<Paper> papers = printer.getPrinterAttributes().getSupportedPapers();
            double target = mmToPoints(THERMAL_WIDTH_MM);
            double tolerance = mmToPoints(6);
            Paper best = null;
            double bestDiff = Double.MAX_VALUE;
            for (Paper paper : papers) {
                double diff = Math.abs(paper.getWidth() - target);
                if (diff <= tolerance && diff < bestDiff) {
                    best = paper;
                    bestDiff = diff;
                }
            }
            return best;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Height in points needed to print {@code lineCount} receipt lines. */
    static double thermalPaperHeight(int lineCount, double lineHeight) {
        double content = Math.max(1, lineCount) * lineHeight;
        double wanted = Math.ceil(content + (THERMAL_MARGIN_PT * 2) + lineHeight);
        return Math.min(mmToPoints(THERMAL_MAX_HEIGHT_MM),
                Math.max(mmToPoints(THERMAL_MIN_HEIGHT_MM), wanted));
    }

    /**
     * Picks the largest font size (up to {@link #THERMAL_FONT_SIZE}) that keeps
     * the widest line within the printable roll width.
     */
    private static Font thermalFont(List<String> lines, double printableWidth) {
        Font base = Font.font(PRINT_FONT_FAMILY, THERMAL_FONT_SIZE);
        if (printableWidth <= 0 || lines.isEmpty()) {
            return base;
        }
        String widest = lines.stream()
                .max(Comparator.comparingInt(String::length))
                .orElse("");
        if (widest.isEmpty()) {
            return base;
        }
        Text probe = new Text(widest);
        probe.setFont(base);
        double widthAtBase = probe.getLayoutBounds().getWidth();
        if (widthAtBase <= printableWidth) {
            return base;
        }
        double size = THERMAL_FONT_SIZE * printableWidth / widthAtBase;
        size = Math.floor(size * 4) / 4.0;
        size = Math.max(MIN_THERMAL_FONT_SIZE, size);
        return Font.font(PRINT_FONT_FAMILY, size);
    }

    private static double lineHeight(Font font) {
        Text probe = new Text("Xg");
        probe.setFont(font);
        return Math.max(1, probe.getLayoutBounds().getHeight());
    }

    static double mmToPoints(double mm) {
        return mm / MM_PER_INCH * POINTS_PER_INCH;
    }

    static double pointsPerMillimetre() {
        return POINTS_PER_INCH / MM_PER_INCH;
    }

    private static int linesPerPage(PageLayout layout, Font font) {
        // Leave one line of headroom so a slightly taller descender cannot be
        // clipped at the bottom of a page.
        return Math.max(1, (int) Math.floor(layout.getPrintableHeight() / lineHeight(font)) - 1);
    }

    /** Splits text into logical lines without re-wrapping any of them. */
    static List<String> splitLines(String content) {
        return content.replace("\r\n", "\n")
                .replace('\r', '\n')
                .lines()
                .toList();
    }

    /** Groups lines into page-sized chunks; the last chunk may be shorter. */
    static List<String> paginate(List<String> lines, int linesPerPage) {
        List<String> pages = new ArrayList<>();
        if (linesPerPage <= 0) {
            return pages;
        }
        for (int start = 0; start < lines.size(); start += linesPerPage) {
            int end = Math.min(lines.size(), start + linesPerPage);
            pages.add(String.join("\n", lines.subList(start, end)));
        }
        return pages;
    }

    private static Text pageNode(String page, Font font, double printableWidth) {
        Text text = new Text(page);
        text.setFont(font);
        text.setFill(Color.BLACK);
        double width = text.getLayoutBounds().getWidth();
        if (width > printableWidth && printableWidth > 0) {
            double scale = printableWidth / width;
            text.getTransforms().add(new Scale(scale, scale));
        }
        return text;
    }
}
