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

import java.util.ArrayList;
import java.util.List;

/**
 * Prints fixed-width text documents (receipts, statements) as clean pages.
 *
 * <p>Earlier versions printed an off-screen {@link javafx.scene.control.TextArea}
 * node, which captured the control's border and scrollbars into the printout and
 * soft-wrapped long lines. This implementation builds plain {@link Text} nodes
 * instead, so no UI chrome is printed and each formatted line stays intact.
 * Long documents are split across pages using the printer's printable height.
 */
public final class PrintUtil {

    /** Point size for the monospaced print font. */
    static final double PRINT_FONT_SIZE = 9;
    private static final String PRINT_FONT_FAMILY = "Monospaced";

    private PrintUtil() {
    }

    public static boolean printText(String title, String content, Window ownerWindow) {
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

        PageLayout layout = printer.createPageLayout(
                Paper.A4, PageOrientation.PORTRAIT, Printer.MarginType.DEFAULT);
        Font font = Font.font(PRINT_FONT_FAMILY, PRINT_FONT_SIZE);
        int linesPerPage = linesPerPage(layout, font);
        List<String> pages = paginate(splitLines(content), linesPerPage);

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

    private static int linesPerPage(PageLayout layout, Font font) {
        Text probe = new Text("Xg");
        probe.setFont(font);
        double lineHeight = Math.max(1, probe.getLayoutBounds().getHeight());
        // Leave one line of headroom so a slightly taller descender cannot be
        // clipped at the bottom of a page.
        return Math.max(1, (int) Math.floor(layout.getPrintableHeight() / lineHeight) - 1);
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
