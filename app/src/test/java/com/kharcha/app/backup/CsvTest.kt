package com.kharcha.app.backup

import org.junit.Assert.assertEquals
import org.junit.Test

class CsvTest {
    @Test fun formulasBecomeText() {
        assertEquals("'=1+1", BackupManager.csv("=1+1")); assertEquals("\"'=HYPERLINK(\"\"x\"\",1)\"", BackupManager.csv("=HYPERLINK(\"x\",1)"))
        assertEquals("'@SUM", BackupManager.csv("@SUM")); assertEquals("-90", BackupManager.csv("-90")); assertEquals("Tea", BackupManager.csv("Tea"))
        assertEquals("\"a\rb\"", BackupManager.csv("a\rb"))
    }
}
