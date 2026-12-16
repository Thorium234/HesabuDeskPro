package com.schaccs.service.finance;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Reads scanned (image-only) statement PDFs by rendering every page with PDFBox and
 * running the free, offline Tesseract OCR program on it. Tesseract is not part of this
 * app: it must be installed on the PC (or copied next to the app, see {@link #locate()}).
 */
final class TesseractOcr {

    private static final int DPI = 300;

    private TesseractOcr() {
    }

    /** OCR text of all pages, one line of text per statement line. */
    static String read(PDDocument doc) throws IOException {
        String exe = locate();
        if (exe == null) {
            throw new IOException("This PDF is a scanned image, so it must be read with OCR, but Tesseract "
                    + "is not installed.\nInstall it once (Windows: winget install UB-Mannheim.TesseractOCR; "
                    + "Linux: sudo apt install tesseract-ocr; macOS: brew install tesseract), or copy a portable "
                    + "Tesseract into the tools/tesseract folder next to the app / set TESSERACT_CMD to the "
                    + "tesseract executable, then import the PDF again. Alternatively download the text version "
                    + "of the statement from the bank.");
        }
        PDFRenderer renderer = new PDFRenderer(doc);
        StringBuilder all = new StringBuilder();
        for (int page = 0; page < doc.getNumberOfPages(); page++) {
            BufferedImage image = renderer.renderImageWithDPI(page, DPI, ImageType.GRAY);
            Path png = Files.createTempFile("statement-page-", ".png");
            try {
                ImageIO.write(image, "png", png.toFile());
                all.append(ocrImage(exe, png)).append('\n');
            } finally {
                Files.deleteIfExists(png);
            }
        }
        return all.toString();
    }

    /** Runs Tesseract on one image and returns the recognised text. */
    static String ocrImage(String exe, Path image) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(exe, image.toString(), "stdout", "--psm", "6", "-l", "eng");
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process process = pb.start();
        byte[] out = process.getInputStream().readAllBytes();
        try {
            if (!process.waitFor(180, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("OCR took too long on one page.");
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("OCR was interrupted.", e);
        }
        if (process.exitValue() != 0) {
            throw new IOException("Tesseract could not read the page (exit code " + process.exitValue()
                    + "). Check that the English language data (eng.traineddata) is installed.");
        }
        return new String(out, StandardCharsets.UTF_8);
    }

    /**
     * Finds tesseract: the TESSERACT_CMD environment variable, the tesseract.cmd system
     * property, a tools/tesseract folder next to the project, the default Windows install
     * folders, then the PATH.
     */
    static String locate() {
        List<String> candidates = new ArrayList<>();
        candidates.add(System.getenv("TESSERACT_CMD"));
        candidates.add(System.getProperty("tesseract.cmd"));
        candidates.add("tools/tesseract/tesseract.exe");
        candidates.add("../tools/tesseract/tesseract.exe");
        candidates.add("C:\\Program Files\\Tesseract-OCR\\tesseract.exe");
        candidates.add("C:\\Program Files (x86)\\Tesseract-OCR\\tesseract.exe");
        for (String c : candidates) {
            if (c != null && !c.isBlank() && Files.isRegularFile(Path.of(c))) {
                return c;
            }
        }
        try {
            Process p = new ProcessBuilder("tesseract", "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            if (p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0) {
                return "tesseract";
            }
        } catch (IOException e) {
            // not on the PATH
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }
}
