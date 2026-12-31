package app.mizan.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What reaches the developer, and what never does. */
class DeveloperReportsTest {
    private fun crash(id: String, at: Long, line: Int = 12) = TelemetryRecord(
        id, at, TelemetryRecord.Type.CRASH, "crash", "2.7.0", 22, "home", "oled", "Pixel 8a", 35, "en-US", true,
        listOf("java.lang.IllegalStateException", "java.io.IOException"), listOf("okio.Buffer.read(Buffer.kt:3)", "app.mizan.budget.ui.HomeScreenKt.Home(HomeScreen.kt:$line)"), listOf("screen:home"),
    )
    private val bug = BugReport("b", 9, BugCategory.MATH, "The \"total\" is wrong\nby 5", "2.7.0", 22, "home", "oled", "Pixel 8a", 35, "ar", false, "")

    @Test fun theVaultAndSecretsAreNeverInIt() {
        for (t in listOf("id_vault_items", "attachments", "family_groups", "people", "loyalty_cards", "bank_messages", "outbox")) { assertNull(BetaShare.clean(t, mapOf("id" to 1))) }
        val row = mapOf("id" to 1L, "type" to "CASH", "name" to "My wallet", "cardTail" to "4417", "payee" to "Noori", "note" to "lunch", "sealed" to "x", "front" to "x", "password" to "x", "token" to "x")
        assertEquals(mapOf<String, Any?>("id" to 1L, "type" to "CASH"), BetaShare.clean("accounts", row))
        for (l in BetaShare.COLUMNS.values) assertTrue(BetaShare.isClean(l.associateWith { 1 }) && "name" !in l && "note" !in l && "payee" !in l)
        for (k in listOf("id_vault_items", "document_number", "front", "back", "frontPhoto", "password", "auth_token", "accessToken", "recoveryKey", "pin", "sealed", "cardTail", "email", "phone"))
            for (x in listOf(mapOf(k to 1), mapOf("a" to listOf(mapOf(k to 1))))) assertFalse(BetaShare.isClean(x), k)
        assertTrue(BetaShare.isClean(crash("a", 1).fields())); assertTrue(BetaShare.isClean(bug.copy(screenshot = "/9j/").fields())); assertFalse("screenshot" in bug.fields())
    }

    @Test fun theSameFailureHasTheSameSignature() {
        assertEquals("crash:IOException@budget.ui.HomeScreenKt.Home", crash("a", 1).signature)
        assertEquals(crash("a", 1).signature, crash("b", 2, line = 90).signature)
        assertEquals(TelemetryRecord.Type.ANR, TelemetryRecord.typeOf("anr")); assertEquals(TelemetryRecord.Type.CRASH, TelemetryRecord.typeOf("native_crash")); assertEquals(TelemetryRecord.Type.NON_FATAL, TelemetryRecord.typeOf("ocr_failed"))
    }

    @Test fun jsonAndMarkdownCanBeReadAgain() {
        assertEquals("""{"a":"x\"y\\\n\u0007","b":[1,null,true],"c":{}}""", DeveloperExport.json(linkedMapOf("a" to "x\"y\\\n\u0007", "b" to listOf(1, null, true), "c" to emptyMap<String, Any>())))
        val m = DeveloperExport.markdown("Mizan", listOf(crash("a", 1), crash("b", 2)), listOf(bug))
        assertTrue("### Wrong math\n\n> The \"total\" is wrong\n> by 5\n" in m); assertTrue("- Online: no" in m)
        assertTrue("- Times: 2\n" in m); assertEquals(1, m.split("### crash:").size - 1); assertTrue("  at app.mizan.budget.ui.HomeScreenKt.Home(HomeScreen.kt:12)" in m)
        assertTrue("None." in DeveloperExport.markdown("Mizan", emptyList()))
    }
}
