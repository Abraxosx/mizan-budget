package app.mizan.budget

import android.app.Application
import app.mizan.budget.platform.UpdateCheck
import app.mizan.budget.ui.Strings
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.KnowledgeBase
import java.io.StringReader
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HelpTest {
    private fun book(language: String) = KnowledgeBase.parse(testContext().assets.open("kb/$language.md").use { it.readBytes().decodeToString() })

    @Test
    fun everyLanguageHasTheSameHelp() {
        val english = book("en")
        for ((code, _) in Strings.LANGUAGES) {
            val other = book(code)
            assertEquals(english.articles.map { it.id }.toSet(), other.articles.map { it.id }.toSet(), code)
            for (a in other.articles) assertTrue(other.search(a.title).any { it.id == a.id }, "$code: ${a.title}")
        }
    }

    @Test
    fun arabicQuestionsFindTheirArticle() {
        val b = book("ar")
        // Typed the way people type: without hamzas, with the article, inside a sentence.
        val questions = mapOf(
            "نسيت الرمز" to "forgot-pin", "كيف اضيف فاتورة" to "bills", "سعر الدولار اليوم" to "dollar", "فاتورة المولدة" to "generator", "كيف احفظ نسخة احتياطية" to "backup",
            "المسح لا يعمل" to "capture-problems", "اريد استيراد كشف حساب" to "import", "رصيدي لا يطابق" to "reconcile", "تغيير اللغة" to "language", "عد النقود" to "cash-check", "دعوة زوجتي الى العائلة" to "family-join",
        )
        val wrong = questions.filter { (q, id) -> b.search(q).none { it.id == id } }.map { (q, id) -> "$q -> $id, got ${b.search(q).map { it.id }}" }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun theAppAndMoneyInGeneralAreKnown() {
        val b = book("en")
        val questions = mapOf(
            "what's the difference between budgets and categories" to "limits-or-categories", "accrual vs cash accounting" to "accrual", "what is depreciation" to "depreciation", "what are assets and liabilities" to "assets-liabilities",
            "what is cash flow" to "cash-flow", "which debt should i pay off first" to "debt-strategies", "how do i hide a tool" to "hide-tools", "my salary is late" to "salary-late", "why does my cash show zero" to "starting-balance", "what is net worth" to "networth",
            "how long would my money last" to "runway-explained", "what is vat" to "tax-basics", "zakat" to "zakat", "show me the full tour" to "tour", "what is murabaha" to "islamic-finance",
        )
        val wrong = questions.filter { (q, id) -> b.search(q).none { it.id == id } }.map { (q, id) -> "$q -> $id, got ${b.search(q).map { it.id }}" }
        assertEquals(emptyList(), wrong)
        assertEquals("limits-or-categories", book("ar").search("ما الفرق بين الميزانيات والفئات").first().id)
    }

    @Test
    fun everyLanguageCanTalk() {
        for ((code, _) in Strings.LANGUAGES) {
            val talk = app.mizan.core.domain.SmallTalk(testContext().assets.open("kb/chat_$code.md").use { it.readBytes().decodeToString() })
            assertEquals(emptyList(), talk.missing, code)
            assertEquals(2 to 6, talk.sizes["coin"] to talk.sizes["dice"], code)
        }
    }

    @Test
    fun theAssistantChangesItsBook() {
        val c = Copilot(book("en"))
        c.knowledge = book("ar")
        assertTrue(c.knowledge.articles.any { it.id == "generator" && it.title == "فاتورة المولّدة" })
    }

    @Test
    fun onlyAPlainVersionNumberIsTaken() {
        fun tag(json: String) = UpdateCheck.tag(android.util.JsonReader(StringReader(json)))
        assertEquals("1.2.0", tag("""{"url":"x","tag_name":"v1.2.0","assets":[{"name":"a"}]}"""))
        assertEquals("", tag("""{"tag_name":"<b>9.9.9</b>"}"""))
        assertEquals("", tag("""{"message":"Not Found"}"""))
    }
}
