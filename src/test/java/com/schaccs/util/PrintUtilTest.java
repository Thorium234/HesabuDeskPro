package com.schaccs.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrintUtilTest {

    @Test
    void splitLinesNormalisesLineEndingsWithoutRewrapping() {
        assertEquals(List.of("line one", "line two", "line three"),
                PrintUtil.splitLines("line one\r\nline two\rline three\n"));
    }

    @Test
    void splitLinesKeepsIntentionalBlankLines() {
        assertEquals(List.of("header", "", "detail"), PrintUtil.splitLines("header\n\ndetail"));
    }

    @Test
    void paginateSplitsLinesIntoWholePages() {
        List<String> pages = PrintUtil.paginate(
                List.of("1", "2", "3", "4", "5"), 2);

        assertEquals(List.of("1\n2", "3\n4", "5"), pages);
    }

    @Test
    void paginateReturnsNoPagesForEmptyInput() {
        assertTrue(PrintUtil.paginate(List.of(), 10).isEmpty());
    }

    @Test
    void thermalPaperHeightClampsToTheRollMinimum() {
        assertEquals(PrintUtil.mmToPoints(50), PrintUtil.thermalPaperHeight(1, 12), 0.001);
    }

    @Test
    void thermalPaperHeightClampsToASingleA4Length() {
        assertEquals(PrintUtil.mmToPoints(297), PrintUtil.thermalPaperHeight(500, 12), 0.001);
    }

    @Test
    void thermalPaperHeightGrowsWithTheLineCount() {
        double few = PrintUtil.thermalPaperHeight(10, 12);
        double many = PrintUtil.thermalPaperHeight(40, 12);
        assertTrue(many > few);
    }
}
