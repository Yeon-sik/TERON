package com.yeonsik.fitnessapp.backup;

import org.junit.Test;
import static com.yeonsik.fitnessapp.backup.LocalDataBackupService.escapeCsv;
import static org.junit.Assert.assertEquals;

public final class BackupCsvTest {
    @Test public void neutralizesExpressionsEvenInsideQuotedFieldsAndAfterWhitespace() {
        assertEquals("'=1+1", escapeCsv("=1+1"));
        assertEquals("\"'=SUM(1,2)\"", escapeCsv("=SUM(1,2)"));
        assertEquals("'  +2", escapeCsv("  +2"));
        assertEquals("'-3", escapeCsv("-3"));
        assertEquals("'\t@value", escapeCsv("\t@value"));
        assertEquals("'\uFEFF＝1", escapeCsv("\uFEFF＝1"));
        assertEquals("\"'\r\n-10,20\"", escapeCsv("\r\n-10,20"));
    }

    @Test public void preservesNumbersAndOrdinaryText() {
        assertEquals("-2.75", escapeCsv(-2.75));
        assertEquals("-3", escapeCsv(-3L));
        assertEquals("", escapeCsv(null));
        assertEquals("2026-10-15", escapeCsv("2026-10-15"));
        assertEquals("\"한글, \"\"제목\"\"\r\n둘째 줄\"", escapeCsv("한글, \"제목\"\r\n둘째 줄"));
    }
}
