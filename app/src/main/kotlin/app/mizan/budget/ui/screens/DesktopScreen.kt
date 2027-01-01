package app.mizan.budget.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.family.QrCode
import app.mizan.budget.platform.DesktopServer
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.domain.TxType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** What the browser is shown. Texts are ready to read, so the page itself works nothing out. */
internal fun desktopFigures(s: FinanceState, f: Formatter): ByteArray {
    val p = s.context.period; val a = s.analytics
    fun list(l: List<Any>) = JSONArray(l)
    val income = a.income(p); val spent = a.expenses(p)
    return JSONObject().put("rtl", f.strings.rtl).put("lang", f.strings.language).put("period", f.date(p.start) + " – " + f.date(p.end))
        .put("words", JSONObject().put("readonly", f.t("Only for looking. Nothing can be changed here.")).put("months", f.t("Month by month")).put("categories", f.t("Where the money goes")).put("accounts", f.t("Accounts")).put("entries", f.t("Entries")).put("search", f.t("Search"))
            .put("head", list(listOf(f.t("Date"), f.t("Description"), f.t("Category"), f.t("Account"), f.t("Amount")))))
        .put("figures", list(listOf(f.t("Income") to f.money(income, reveal = true), f.t("Expenses") to f.money(spent, reveal = true), f.t("Safe to spend") to f.money(s.context.safe.total, reveal = true), f.t("Net worth") to f.money(s.context.netWorth, reveal = true)).map { list(listOf(it.first, it.second)) }))
        .put("months", list(a.months(s.today, 12).map { m -> JSONObject().put("name", f.monthShort(m.month.start.month)).put("in", m.income).put("out", m.spend).put("inText", f.money(m.income, reveal = true)).put("outText", f.money(m.spend, reveal = true)) }))
        .put("categories", list(a.byCategory(p).take(12).map { c -> JSONObject().put("name", f.t(c.name)).put("text", f.money(c.total, reveal = true)).put("part", c.total) }))
        .put("accounts", list(s.balances.filter { !it.account.archived }.map { list(listOf(it.account.name, f.money(it.current, it.account.currency, reveal = true))) }))
        .put("entries", list(s.transactions.take(1_000).map { x -> list(listOf(f.date(x.date), x.payee.ifBlank { x.note }.ifBlank { f.t(f.typeName(x.type)) }, s.category(x.categoryId)?.name?.let(f::t).orEmpty(), s.account(x.accountId)?.name.orEmpty(), f.money(x.amount, x.currency, reveal = true), x.type == TxType.INCOME)) }))
        .toString().toByteArray()
}

/** Reports on a big screen, over the Wi-Fi at home and through no server at all. */
@Composable
fun DesktopScreen(s: FinanceState, onBack: () -> Unit) {
    val f = fmt; val context = LocalContext.current; val view = LocalView.current
    val state by rememberUpdatedState(s to f)
    var server by remember { mutableStateOf<DesktopServer?>(null) }
    var looked by remember { mutableStateOf(false) }
    var asked by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false; server?.stop() }
    }
    LaunchedEffect(Unit) {
        while (server == null) {
            server = withContext(Dispatchers.IO) { DesktopServer.home()?.let { a -> runCatching { DesktopServer(context.assets.open("desktop/index.html").use { it.readBytes() }, a) { state.let { (x, y) -> desktopFigures(x, y) } }.also { it.start() } }.getOrNull() } }
            looked = true
            if (server == null) delay(2_000)
        }
        while (true) { asked = server?.asked ?: 0; delay(1_000) }
    }
    Screen(t("On your computer"), onBack, help = HelpPage.DESKTOP) { inner ->
        ScreenList(inner) {
            val x = server
            if (x == null) { if (looked) item(key = "none") { EmptyState(Icons.Rounded.Wifi, t("Connect to a Wi-Fi first"), t("The phone and the computer have to be in the same Wi-Fi. No internet is needed.")) }; return@ScreenList }
            item(key = "how") {
                SectionCard {
                    CardTitle(t("1. Open this in the browser of the computer"))
                    SelectionContainer { Text(x.url, Modifier.padding(vertical = 10.dp).testTag("desktop_url"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary) }
                    CardTitle(t("2. Type this code there"))
                    Text(x.code.chunked(5).joinToString("-"), Modifier.padding(vertical = 10.dp).testTag("desktop_code"), style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace, letterSpacing = 3.sp))
                    if (asked > 0) Hint(t("Opened %1 times", f.digits("$asked")))
                }
            }
            item(key = "qr") {
                SectionCard {
                    CardTitle(t("On a tablet, scan this instead"))
                    VSpace(10.dp)
                    val picture = remember(x) { QrCode.draw(x.url + "/#" + x.code, 720).asImageBitmap() }
                    Image(picture, t("Code with the address and the key"), Modifier.size(200.dp).align(Alignment.CenterHorizontally))
                }
            }
            item(key = "note") { Hint(t("The figures travel encrypted and only inside your Wi-Fi. Nothing can be changed there. It ends when you leave this page."), Modifier.fillMaxWidth()) }
        }
    }
}
