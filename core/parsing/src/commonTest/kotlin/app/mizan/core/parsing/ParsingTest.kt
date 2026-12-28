package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Fx
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val today = CalendarDate.parse("2026-12-26")

class NumbersTest {
    @Test fun normalizesEasternDigits() {
        assertEquals("0123456789", Numerals.normalize("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("0123456789", Numerals.normalize("۰۱۲۳۴۵۶۷۸۹"))
        assertEquals("1,234.5", Numerals.normalize("١٬٢٣٤٫٥"))
        assertEquals("١٢٣", Numerals.toEastern("123"))
    }

    @Test fun parsesAmountsInAnyStyle() {
        assertEquals(18_000L, AmountParser.parse("18,000", 0))
        assertEquals(18_000L, AmountParser.parse("١٨٬٠٠٠", 0))
        assertEquals(123_456L, AmountParser.parse("1.234,56", 2))
        assertEquals(123_456L, AmountParser.parse("1,234.56", 2))
        assertEquals(123_450L, AmountParser.parse("1 234.5", 2))
        assertEquals(-4_500L, AmountParser.parse("(45.00)", 2))
        assertEquals(-1_200L, AmountParser.parse("-12", 2))
        assertEquals(125_000L, AmountParser.parse("1.250", 2))
        assertEquals(1_250L, AmountParser.parse("1.250", 3))
        assertEquals(1_234_567_00L, AmountParser.parse("1,234,567", 2))
        assertEquals(50L, AmountParser.parse(".5", 2))
        assertEquals(1_500L, AmountParser.parse("1,500.00", 0))
        assertNull(AmountParser.parse("abc", 2))
        assertNull(AmountParser.parse("12abc", 2))
        assertNull(AmountParser.parse("", 2))
    }

    @Test fun plainTextRoundTrips() {
        for (v in listOf(0L, 5L, -5L, 123_456L, -100L)) assertEquals(v, AmountParser.parse(AmountParser.toPlain(v, 2), 2))
        assertEquals("-0.05", AmountParser.toPlain(-5, 2))
    }

    @Test fun calculator() {
        assertEquals(15_500L, Calculator.evaluate("12000 + 3500", 0))
        assertEquals(15_500L, Calculator.evaluate("١٢٠٠٠+٣٥٠٠", 0))
        assertEquals(1_100L, Calculator.evaluate("2+3×3", 2))
        assertEquals(22_000L, Calculator.evaluate("200+10%", 2))
        assertEquals(333L, Calculator.evaluate("10÷3", 2))
        assertEquals(30L, Calculator.evaluate("0.1+0.2", 2))
        assertEquals(1_800L, Calculator.evaluate("(4+2)*3", 2))
        assertNull(Calculator.evaluate("12+", 2))
        assertNull(Calculator.evaluate("5/0", 2))
        assertNull(Calculator.evaluate("", 2))
        assertTrue(Calculator.isExpression("1+2"))
        assertTrue(!Calculator.isExpression("-12"))
    }
}

class DateParserTest {
    @Test fun formats() {
        assertEquals(today, DateParser.parse("26/12/2026"))
        assertEquals(today, DateParser.parse("12/26/2026", DateOrder.MDY))
        assertEquals(today, DateParser.parse("2026-12-26"))
        assertEquals(today, DateParser.parse("26 Dec 2026"))
        assertEquals(today, DateParser.parse("Dec 26, 2026"))
        assertEquals(today, DateParser.parse("20261226"))
        assertEquals(today, DateParser.parse("٢٦/١٢/٢٠٢٦"))
        assertEquals(today, DateParser.parse("26.12.26"))
        assertNull(DateParser.parse("31/02/2026"))
        assertNull(DateParser.parse("hello"))
    }

    @Test fun ordersAreDetectedFromTheColumn() {
        assertEquals(DateOrder.MDY, DateParser.detectOrder(listOf("01/02/2026", "01/25/2026")))
        assertEquals(DateOrder.DMY, DateParser.detectOrder(listOf("01/02/2026", "25/01/2026")))
        assertEquals(DateOrder.YMD, DateParser.detectOrder(listOf("2026-01-25")))
    }
}

class StatementTest {
    @Test fun csvQuotingAndDelimiters() {
        assertEquals(listOf(listOf("a", "b,c", "d\"e"), listOf("1", "2\n3", "")), Csv.parse("a,\"b,c\",\"d\"\"e\"\r\n1,\"2\n3\",\n"))
        assertEquals(';', Csv.detectDelimiter("Date;Text;Amount\n1;\"x,y,z\";2,50"))
    }

    @Test fun csvWriterBlocksFormulas() {
        val out = Csv.write(listOf(listOf("=HYPERLINK(1)", "-500", "ok")))
        assertEquals("'=HYPERLINK(1),-500,ok\r\n", out)
    }

    @Test fun sampleTemplateImportsCleanly() {
        val rows = Csv.parse(Csv.sampleTemplate)
        val r = StatementCsv.read(rows, assertNotNull(StatementCsv.guessMapping(rows)), 0)
        assertEquals(3, r.rows.size)
        assertEquals(0, r.skipped.size)
        assertEquals(1_500_000L, r.rows[0].amount)
        assertEquals("Groceries", r.rows[1].category)
    }

    @Test fun badRowsAreSkippedWithReasons() {
        val rows = Csv.parse("Date,Description,Amount\n26/12/2026,Shop,-5000\nnot a date,X,1\n25/12/2026,Y,abc\n24/12/2026\n")
        val r = StatementCsv.read(rows, assertNotNull(StatementCsv.guessMapping(rows)), 0)
        assertEquals(1, r.rows.size)
        assertEquals(
            listOf(SkippedRow.Reason.BAD_DATE, SkippedRow.Reason.BAD_AMOUNT, SkippedRow.Reason.MISSING_COLUMNS),
            r.skipped.map { it.reason },
        )
        assertEquals(3, r.skipped[0].line)
    }

    @Test fun debitCreditColumnsAndArabicHeaders() {
        val a = Csv.parse("Date,Details,Debit,Credit\n01/12/2026,Rent,\"500,000\",\n02/12/2026,Salary,,\"1,500,000\"\n")
        assertEquals(listOf(-500_000L, 1_500_000L), StatementCsv.read(a, StatementCsv.guessMapping(a)!!, 0).rows.map { it.amount })
        val b = Csv.parse("التاريخ,الوصف,المبلغ\n٢٦/١٢/٢٠٢٦,سوق,-١٢٬٥٠٠ د.ع\n")
        val r = StatementCsv.read(b, StatementCsv.guessMapping(b)!!, 0)
        assertEquals(-12_500L, r.rows.single().amount)
        assertEquals(today, r.rows.single().date)
    }

    @Test fun headerlessFilesAreUnderstood() {
        val rows = Csv.parse("26/12/2026,Coffee shop,-3000\n25/12/2026,Taxi,-5000\n")
        val m = assertNotNull(StatementCsv.guessMapping(rows))
        assertTrue(!m.hasHeader)
        assertEquals(listOf(-3_000L, -5_000L), StatementCsv.read(rows, m, 0).rows.map { it.amount })
    }

    @Test fun mappingRoundTrips() {
        val m = CsvMapping(true, 0, 2, null, 3, 4, null, 5, DateOrder.MDY, true)
        assertEquals(m, CsvMapping.decode(m.encode()))
        assertNull(CsvMapping.decode("junk"))
    }

    @Test fun ofxSgmlAndXml() {
        val sgml = "<OFX><BANKTRANLIST><STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261226120000[+3]<TRNAMT>-12.50<FITID>A1<NAME>SHOP &amp; CO\n</STMTTRN>" +
            "<STMTTRN><DTPOSTED>bad<TRNAMT>5</STMTTRN></BANKTRANLIST></OFX>"
        val r = Ofx.parse(sgml, 2)
        assertEquals(StatementRow(today, -1_250, "SHOP & CO", bankId = "A1", sourceLine = 1), r.rows.single())
        assertEquals(1, r.skipped.size)
        val xml = "<STMTTRN><DTPOSTED>20261226</DTPOSTED><TRNAMT>99.00</TRNAMT><NAME>Pay</NAME></STMTTRN>"
        assertEquals(9_900L, Ofx.parse(xml, 2).rows.single().amount)
    }

    @Test fun qif() {
        val r = Qif.parse("!Type:Bank\nD12/26'26\nT-1,250.00\nPLandlord\nLRent\n^\nD12/25/2026\nT10\nMGift\n^\n", 2)
        assertEquals(listOf(-125_000L, 1_000L), r.rows.map { it.amount })
        assertEquals(today, r.rows[0].date)
        assertEquals("Rent", r.rows[0].category)
    }

    @Test fun fingerprintsDedupeOverlapsButKeepRealRepeats() {
        fun row(desc: String) = StatementRow(today, -1_000, desc)
        val first = Fingerprint.forStatement(listOf(row("Bus  Ticket"), row("bus ticket"), row("Lunch")))
        val overlap = Fingerprint.forStatement(listOf(row("BUS TICKET"), row("Bus-Ticket")))
        assertEquals(3, first.toSet().size)
        assertEquals(first.take(2), overlap)
    }

    @Test fun sha256MatchesPublishedVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc"))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
        )
    }
}

class QuickAddTest {
    private fun p(s: String, accounts: List<String> = emptyList()) = QuickAddParser.parse(s, "IQD", today, accounts)

    @Test fun briefExample() {
        val e = assertNotNull(p("Paid 18,000 for dinner with friends, split 3 ways"))
        assertEquals(18_000L, e.amount)
        assertEquals(3, e.splitWays)
        assertEquals("Dining", e.categoryHint)
        assertEquals("Dinner", e.merchant)
        assertEquals(EntryKind.EXPENSE, e.kind)
        assertEquals(today, e.date)
    }

    @Test fun narrowCategoriesAreRecognised() {
        val cases = mapOf("paid 5,000 parking" to "Parking", "oil change 40,000" to "Oil change", "car wash 10,000" to "Car wash", "دفعت 60,000 مولدة" to "Generator", "taxi 5,000" to "Taxi", "netflix 12,000" to "Video streaming", "بنزين 30,000" to "Fuel", "dinner 25,000" to "Dining", "حلاق 10,000" to "Haircut and barber")
        assertEquals(cases.values.toList(), cases.keys.map { Lexicon.categoryFor(it) })
    }

    @Test fun moreEnglish() {
        val coffee = assertNotNull(p("coffee 3k yesterday"))
        assertEquals(3_000L, coffee.amount)
        assertEquals(today.plusDays(-1), coffee.date)
        assertEquals("Coffee", coffee.categoryHint)
        val usd = assertNotNull(p("spent $12.50 at Netflix using Visa", listOf("Cash", "Visa")))
        assertEquals(1_250L, usd.amount)
        assertEquals("USD", usd.currency)
        assertEquals("Netflix", usd.merchant)
        assertEquals("Visa", usd.accountHint)
        assertEquals(EntryKind.INCOME, p("received salary 1.5 million")!!.kind)
        assertEquals(1_500_000L, p("received salary 1.5 million")!!.amount)
        assertEquals(today.plusDays(-2), p("fuel 25000 2 days ago")!!.date)
        assertEquals(EntryKind.TRANSFER, p("transferred 100000 to savings")!!.kind)
    }

    @Test fun arabicAndKurdish() {
        val ar = assertNotNull(p("دفعت ١٨ ألف دينار على العشاء أمس"))
        assertEquals(18_000L, ar.amount)
        assertEquals(today.plusDays(-1), ar.date)
        val ku = assertNotNull(p("٢٥ هەزار دینار بۆ بەنزین دوێنێ"))
        assertEquals(25_000L, ku.amount)
        assertEquals("Fuel", ku.categoryHint)
        assertEquals(today.plusDays(-1), ku.date)
    }

    @Test fun nothingToParse() {
        assertNull(p("hello there"))
        assertNull(p(""))
    }
}

class BankAlertTest {
    private fun p(s: String) = BankAlertParser.parse(s, "IQD", today)

    @Test fun purchase() {
        val e = assertNotNull(p("Purchase of IQD 45,500 at Carrefour Sulaimaniyah using card ending 4417 on 25/12/2026. Available balance IQD 1,250,000"))
        assertEquals(45_500L, e.amount)
        assertEquals("Carrefour Sulaimaniyah", e.merchant)
        assertEquals("4417", e.accountHint)
        assertEquals(1_250_000L, e.balanceAfter)
        assertEquals(CalendarDate.parse("2026-12-25"), e.date)
    }

    @Test fun arabicPurchaseAndSalary() {
        val e = assertNotNull(p("تم شراء بمبلغ ٤٥٬٠٠٠ د.ع لدى سوق المدينة. الرصيد ٥٠٠٬٠٠٠ د.ع"))
        assertEquals(45_000L, e.amount)
        assertEquals(EntryKind.EXPENSE, e.kind)
        assertEquals(500_000L, e.balanceAfter)
        assertEquals(EntryKind.INCOME, p("تم إيداع راتب 1,500,000 دينار في حسابك")!!.kind)
    }

    @Test fun foreignCurrency() {
        val e = assertNotNull(p("You spent USD 12.99 at SPOTIFY."))
        assertEquals(1_299L, e.amount)
        assertEquals("USD", e.currency)
    }

    @Test fun nonFinancialAlertsAreDropped() {
        assertNull(p("Your OTP is 483920 for a payment of IQD 45,000. Do not share it."))
        assertNull(p("رمز التحقق 483920 لعملية شراء بمبلغ 45,000 د.ع"))
        assertNull(p("Payment of IQD 45,000 at Shop was declined: insufficient funds"))
        assertNull(p("Dinner at 8? I paid the taxi"))
        assertNull(p("Get 50% off! Deposit now and get $10"))
        assertNull(p("Ali sent you a photo"))
    }
}

class ReceiptTest {
    @Test fun supermarketReceiptSplitsByCategory() {
        val r = ReceiptParser.parse(
            listOf("CITY MARKET", "Tel 0770 123 4567", "26/12/2026 18:22", "Milk 1L      2,500", "Bread        1,000", "Dish soap    3,500", "Subtotal 7,000", "TOTAL IQD    7,000", "CASH 10,000", "Change 3,000"),
            "IQD", today,
        )
        assertEquals("CITY MARKET", r.merchant)
        assertEquals(7_000L, r.total)
        assertEquals(today, r.date)
        assertEquals(listOf("Groceries", "Groceries", "Household"), r.lines.map { it.categoryHint })
        assertEquals(0L, r.unallocated)
    }

    @Test fun totalOnTheNextLine() {
        val r = ReceiptParser.parse(listOf("Cafe Nali", "Latte 4,000", "Total", "4,000"), "IQD", today)
        assertEquals(4_000L, r.total)
        assertEquals("Cafe Nali", r.merchant)
    }

    @Test fun arabicReceiptWithEasternDigits() {
        val r = ReceiptParser.parse(listOf("أسواق السليمانية", "٢٦/١٢/٢٠٢٦", "حليب   ٢,٧٥٠", "دجاج   ١٣,٥٠٠", "المجموع   ١٦,٢٥٠", "نقد   ٢٠,٠٠٠", "الباقي   ٣,٧٥٠"), "IQD", today)
        assertEquals(16_250L, r.total); assertEquals("أسواق السليمانية", r.merchant); assertEquals(CalendarDate.of(2026, 12, 26), r.date)
        assertEquals(listOf(2_750L, 13_500L), r.lines.map { it.amount })
    }

    @Test fun wordsWithAWrongLetterStillMeanTheTotal() {
        for (word in listOf("المحموع", "البجموع", "ابجموع", "T0TAL", "TOTAI", "المجموع")) {
            val r = ReceiptParser.parse(listOf("Shop", "Milk 2,500", "Bread 1,500", "$word 4,000"), "IQD", today)
            assertEquals(4_000L, r.total, word); assertEquals(2, r.lines.size, word)
        }
        // Things that only look a little like such a word stay things.
        assertEquals(listOf("Cable", "Orange"), ReceiptParser.parse(listOf("Cable 5,000", "Orange 1,000", "Total 6,000"), "IQD", today).lines.map { it.name })
    }

    @Test fun aSumWithoutItsWordIsRecognised() {
        val r = ReceiptParser.parse(listOf("Corner Shop", "Baghdad Street 14", "Milk 2,500", "Bread 1,500", "Rice 6,000", "xx 10,000"), "IQD", today)
        assertEquals(10_000L, r.total); assertEquals(3, r.lines.size)
    }

    @Test fun aFigureThatLostItsEndIsNoPrice() {
        val r = ReceiptParser.parse(listOf("Milk 2,5", "Bread 1,500", "Total 4,000"), "IQD", today)
        assertEquals(listOf(1_500L), r.lines.map { it.amount }); assertEquals(4_000L, r.total)
        assertEquals(listOf(450L), ReceiptParser.parse(listOf("Milk 4.50", "Total 4.50"), "USD", today).lines.map { it.amount })
    }
}

class XlsxTest {
    @Test fun buildsEscapedSheets() {
        val parts = Xlsx.parts(
            listOf(
                XlsxSheet("Tx/2026", listOf(listOf(XlsxCell.Text("A & <B>")), listOf(XlsxCell.Number("-12.50")))),
                XlsxSheet("Tx2026", emptyList()),
            ),
        ).toMap()
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue("A &amp; &lt;B&gt;" in sheet)
        assertTrue("<v>-12.50</v>" in sheet)
        assertTrue("name=\"Tx2026 2\"" in parts.getValue("xl/workbook.xml"))
        assertEquals("AA", Xlsx.column(26))
        assertEquals("Z", Xlsx.column(25))
    }
}

class SentenceEdgeCasesTest {
    private val today = CalendarDate.of(2026, 12, 26)
    private fun parse(s: String, currency: String = "IQD") = QuickAddParser.parse(s, currency, today, listOf("Cash", "Savings"))!!

    @Test fun theSplitCountIsNeverTakenFromTheAmount() {
        for (s in listOf("split 18,000 dinner 3 ways", "split 18000 for dinner between 3", "paid 18,000 for dinner, split 3 ways")) {
            assertEquals(18_000L to 3, parse(s).let { it.amount to it.splitWays }, s)
        }
    }

    @Test fun transfersKnowBothAccounts() {
        val t = parse("transfer 50,000 from cash to savings")
        assertEquals(listOf(EntryKind.TRANSFER, "Cash", "Savings"), listOf(t.kind, t.accountHint, t.toAccountHint))
    }

    @Test fun pluralCurrenciesAndPaidSalaries() {
        assertEquals("EUR" to 2_000L, parse("paid 20 euros").let { it.currency to it.amount })
        assertEquals("IQD" to 5_000L, parse("5000 dinars", "USD").let { it.currency to it.amount })
        assertEquals(EntryKind.EXPENSE, parse("paid 300,000 salary to the driver").kind)
        assertEquals(EntryKind.INCOME, parse("salary 1,500,000").kind)
    }

    @Test fun receiptCurrencyMustStandBesideAnAmount() {
        val r = ReceiptParser.parse(listOf("Zain Bakery", "Try our new bakery", "Bread 3,000", "Total 3,000"), "IQD", today)
        assertEquals("IQD" to 3_000L, r.currency to r.total)
    }

    @Test fun formulasAreNeutralisedAfterSemicolonsToo() {
        val csv = Csv.write(listOf(listOf("shop;=1+1", "=SUM(A1)", "-1500")))
        assertTrue("shop;'=1+1" in csv && "'=SUM(A1)" in csv && "'-1500" !in csv, csv)
    }
}

class StreetRateTest {
    private fun post(id: Int, time: String, text: String) = """<div class="tgme_widget_message text_not_supported_wrap js-widget_message" data-post="PMCgroup/$id"><div class="tgme_widget_message_text js-message_text" dir="auto">$text</div><a class="tgme_widget_message_date" href="https://t.me/PMCgroup/$id"><time datetime="$time" class="time">12:13</time></a></div>"""
    private val official = 1_310 * Fx.SCALE
    private val page = listOf(
        post(1, "2026-12-26T13:05:00+00:00", "<b>100&#036;=168,400</b><br/>\uD83D\uDD12\uD83D\uDD12\uD83D\uDD12"),
        post(2, "2026-12-27T06:53:00+00:00", "Good morning<br/>بەیانیت باش"),
        post(3, "2026-12-27T09:38:00+00:00", "100$=168,500<br/>100€=106$/107$<br/>100£=125.5$/126.5$<br/>1000 k swede =87$<br/>1000 k narwej =87$<br/>Gold lira dubai =785$<br/>07701234567"),
        post(4, "2026-12-27T12:13:00+00:00", "100$=168,600"),
    ).joinToString("")

    @Test fun theNewestPriceOfTheChannelIsRead() {
        val r = StreetChannel.read(page, official)!!
        assertEquals(1_686 * Fx.SCALE, r.perDollar)
        assertEquals(1_684 * Fx.SCALE, r.dayBefore)
        assertEquals(CalendarDate.of(2026, 12, 27).epochDay * 86_400_000L + (12 * 60 + 13) * 60_000L, r.postedAt)
        assertFalse(r.closed)
        assertEquals(mapOf("EUR" to 1_065_000_000L, "GBP" to 1_260_000_000L, "SEK" to 87_000_000L, "NOK" to 87_000_000L), r.others)
        assertTrue(StreetChannel.read(page + post(5, "2026-12-27T12:50:00+00:00", "100$=168,600 \uD83D\uDD12\uD83D\uDD12"), official)!!.closed)
    }

    @Test fun otherWaysToWriteItMeanTheSame() {
        for (text in listOf("100$ = 168.600", "١٠٠ دولار = ١٦٨٬٦٠٠", "100 USD: 168600", "100$=168.6", "1$ = 1,686", "100$=168,500/168,700", "سعر 100 دولار = 168.600 دينار"))
            assertEquals(1_686 * Fx.SCALE, StreetChannel.read(post(1, "2026-12-27T12:00:00Z", text), official)?.perDollar, text)
    }

    @Test fun nonsenseIsNotTakenOver() {
        for (text in listOf("100$=1,686,000,000", "100$=5", "Gold =168,600", "Call 0770 168 600", "100€=168$", "100$ = soon", ""))
            assertNull(StreetChannel.read(post(1, "2026-12-27T12:00:00Z", text), official), text)
        // One wrong digit between right prices.
        assertNull(StreetChannel.read(page + post(5, "2026-12-27T12:20:00+00:00", "100$=198,600"), official))
        assertNull(StreetChannel.read("<html><body>Log in</body></html>", official))
        assertNull(StreetChannel.read("", null))
    }

    @Test fun aChannelIsKnownByAnyOfItsLinks() {
        for (x in listOf("t.me/PMCgroup", "https://t.me/s/PMCgroup", "https://t.me/PMCgroup/43976", "@PMCgroup", " PMCgroup ", "http://www.t.me/PMCgroup?before=1")) assertEquals("PMCgroup", StreetChannel.name(x), x)
        for (x in listOf("", "https://example.com/PMCgroup", "t.me/+AbCdEf", "a b", "https://t.me.evil.com/x")) assertNull(StreetChannel.name(x), x)
        assertEquals("https://t.me/s/PMCgroup", StreetChannel.url("PMCgroup"))
    }

    @Test
    fun severalExpensesInOneSentence() {
        val today = CalendarDate.parse("2026-12-28")
        fun read(s: String, vararg accounts: String) = QuickAddParser.parseMany(s, "IQD", today, accounts.toList()).map { Triple(it.amount, it.merchant, it.categoryHint) }
        assertEquals(listOf(Triple(50L, "Coffee", "Coffee"), Triple(120L, "Gas", "Fuel")), read("50 coffee and 120 gas"))
        assertEquals(listOf(5_000L, 12_500L, 30_000L), read("paid 5,000 for coffee, 12,500 lunch and 30k fuel").map { it.first })
        assertEquals(listOf(5_000L, 10_000L), read("5000 taxi\n10000 groceries").map { it.first })
        assertEquals(listOf(5_000L, 7_000L), read("قهوة 5000 و 7000 باص").map { it.first })
        // What is said once counts for both.
        val both = QuickAddParser.parseMany("yesterday 5,000 coffee and 8,000 taxi from Cash", "IQD", today, listOf("Cash"))
        assertEquals(listOf("2026-12-27", "2026-12-27"), both.map { it.date.toString() }); assertEquals(listOf("Cash", "Cash"), both.map { it.accountHint })
        // One amount, or amounts that belong together, stay one entry.
        for (x in listOf("paid 18,000 for dinner with Ali and Omar", "paid 18,000 for dinner, split 3 ways", "1,250,000 rent", "salt and pepper 2,000", "bread and milk and 3,000 for the shop")) assertEquals(1, read(x).size, x)
        assertEquals(emptyList(), read("coffee and gas"))
    }
}
