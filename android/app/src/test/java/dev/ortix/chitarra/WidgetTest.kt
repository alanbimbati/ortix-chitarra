package dev.ortix.chitarra

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTest {
    @Test fun meta() {
        assertEquals("Am · 96 BPM", WidgetText.meta("Am", 95.6))
        assertEquals("96 BPM", WidgetText.meta("", 96.0))
    }

    @Test fun righeSecondoAltezza() {
        assertEquals(2, WidgetText.rows(0))
        assertEquals(1, WidgetText.rows(60))
        assertEquals(2, WidgetText.rows(140))
        assertEquals(10, WidgetText.rows(2000))
    }

    @Test fun identificativiDaFuori() {
        assertTrue(WidgetText.validId("1798534728848"))
        for (bad in listOf(null, "", "..", "../x", "1/2", "12a", "1".repeat(20))) assertFalse("$bad", WidgetText.validId(bad))
    }

    @Test fun nessunAggiornamentoPeriodicoNeColoriFissi() {
        for (n in listOf("new_tab", "recent")) assertTrue("android:updatePeriodMillis=\"0\"" in File("src/main/res/xml/widget_${n}_info.xml").readText())
        val files = File("src/main/res").walk().filter { it.name.startsWith("widget_") || it.name == "bg_widget.xml" }.toList()
        assertTrue(files.size >= 9)
        for (f in files) assertFalse(f.name, Regex("\"#[0-9A-Fa-f]{3,8}\"").containsMatchIn(f.readText()))
    }
}
