package app.mizan.core.theme

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThemeTest {
    @Test fun thereAreThirtyOneAndEveryOneIsReadable() {
        assertEquals(31, Themes.all.size); assertEquals(31, Themes.all.map { it.id }.toSet().size)
        assertEquals(listOf(6, 8, 5, 5, 7), listOf(ThemeGroup.CLASSIC, ThemeGroup.GRADIENT, ThemeGroup.LUXURY, ThemeGroup.VIBRANT, ThemeGroup.AMOLED).map { g -> Themes.all.count { it.group == g } })
        for (t in Themes.all) {
            assertTrue(t.hardToRead().isEmpty(), t.name + ": " + t.hardToRead().joinToString { "${it.ink} on ${it.on} ${it.ratio}" })
            assertEquals(8, t.chart.size, t.name); assertTrue(t.chart.all { Argb.contrast(it, t.card) >= 2.0 }, t.name)
            for (strength in listOf(0, 40, 70, 100)) { val (g, ink) = t.heroFor(strength); assertTrue(g.colors.all { Argb.contrast(ink, it) >= Contrast.AA }, "${t.name} at $strength") }
            for (f in ThemeField.entries) assertEquals(255, Argb.alpha(f.get(t)), "${t.name} ${f.key}")
        }
        for (id in listOf(Themes.DARK, Themes.LIGHT, Themes.OLED, Themes.DYNAMIC)) assertNotNull(Themes.of(id))
        assertEquals(0xFF0B1119.toInt(), Themes.of(Themes.DARK)!!.background); assertEquals(0xFFF8F9FA.toInt(), Themes.of(Themes.LIGHT)!!.background)
    }

    /** No dark theme is plain gray any more: where nothing else gives it a colour, it leans towards blue. */
    @Test fun darkSurfacesAreNoFlatGray() {
        for (t in Themes.all.filter { it.dark && !it.amoled }) for (x in listOf(t.background, t.card, t.sheet, t.raised)) {
            val c = listOf(Argb.red(x), Argb.green(x), Argb.blue(x)); assertTrue(c.max() - c.min() >= 7, "${t.name} ${Argb.hex(x)}")
        }
        for (id in listOf("emerald_obsidian", "slate_carbon", "monochrome_graphite", "material_you")) Themes.of(id)!!.let { t -> assertTrue(Argb.blue(t.background) > Argb.red(t.background) && Argb.blue(t.card) > Argb.red(t.card), id) }
        assertEquals("Pure AMOLED", Themes.of(Themes.OLED)!!.name)
    }

    @Test fun amoledThemesSwitchThePixelsOff() {
        val l = Themes.all.filter { it.group == ThemeGroup.AMOLED }; assertEquals(7, l.size)
        for (t in l + Themes.of(Themes.OLED)!!) {
            assertEquals(Argb.BLACK, t.background, t.name); assertEquals(Argb.BLACK, t.topBar); assertEquals(Argb.BLACK, t.navBar); assertTrue(t.amoled && !t.glow && t.canvas == null)
            assertTrue(listOf(t.card, t.sheet).all { Argb.red(it) <= 0x0F && Argb.green(it) <= 0x0F && Argb.blue(it) <= 0x0F }, t.name); assertEquals(CardLook.HAIRLINE, t.look)
        }
        assertEquals(0xFF00E676.toInt(), Themes.of("hyper_emerald_pulse")!!.primary); assertEquals(listOf(0xFFFF3B5C.toInt(), 0xFFFF9100.toInt()), Themes.of("infrared_horizon")!!.hero.colors)
        assertEquals(0xFFE6C17A.toInt(), Themes.of("liquid_titanium_gold")!!.button); assertEquals(0xFFFFB300.toInt(), Themes.of("stealth_amber_terminal")!!.primary)
    }

    /** Keypad, chips, tabs and sheets of the seven: black, or so close to it that no grey is seen. */
    @Test fun amoledThemesHaveNoGrayPanels() {
        for (t in Themes.all.filter { it.group == ThemeGroup.AMOLED }) {
            assertEquals(Argb.BLACK, t.background, t.name)
            for ((n, x) in listOf("card" to t.card, "sheet" to t.sheet, "raised" to t.raised)) assertTrue(maxOf(Argb.red(x), Argb.green(x), Argb.blue(x)) <= 0x14, "${t.name} $n ${Argb.hex(x)}")
        }
    }

    /** The four boxes of the month on Home, in every theme and at every strength of the gradients. */
    @Test fun theBoxesOfTheMonthAreReadableAndColorful() {
        for (t in Themes.all) for (b in MonthBox.entries) for (strength in listOf(0, 40, 70, 100)) {
            val (g, ink) = t.box(b, strength)
            assertTrue(g.colors.all { Argb.contrast(ink, it) >= Contrast.AA }, "${t.name} $b at $strength")
            if (strength == 100) { assertTrue(g.colors.distinct().size >= 2, "${t.name} $b is flat"); assertTrue(g.colors.all { Argb.hsl(it).second >= 0.25 }, "${t.name} $b is grey") }
        }
        for (t in Themes.all) assertEquals(4, MonthBox.entries.map { t.box(it, 100).first.colors }.distinct().size, t.name)
    }

    @Test fun aPoorChoiceIsNoticedAndRepaired() {
        val t = Themes.blank(dark = false).copy(text = 0xFFDDDDDD.toInt(), button = 0xFFFFE680.toInt(), onButton = Argb.WHITE, autoInk = false)
        assertTrue(t.hardToRead().map { it.ink }.containsAll(listOf("text", "onButton")))
        val fixed = t.readable(); assertTrue(fixed.hardToRead().isEmpty()); assertEquals(t.background, fixed.background); assertEquals(t.button, fixed.button)
        assertTrue(Argb.contrast(Argb.BLACK, Argb.WHITE) > 20.99); assertTrue(Argb.contrast(Argb.WHITE, Argb.WHITE) < 1.01)
        // A middle grey page has room on one side only.
        assertTrue(Argb.contrast(Contrast.fix(0xFF808080.toInt(), listOf(0xFF777777.toInt())), 0xFF777777.toInt()) >= 4.4)
    }

    @Test fun cardsFollowThePageIntoTheDark() {
        for (t in Themes.all) for (page in listOf(0xFF061818, 0xFFFDF6E3, 0xFF000000, 0xFFFFFFFF, 0xFF3A2A4A)) {
            val x = ThemeField.BACKGROUND.set(t, page.toInt()); assertEquals(page.toInt(), x.background); val y = x.readable(); assertTrue(y.hardToRead().isEmpty(), "${t.name} on ${Argb.hex(page.toInt())}: ${y.hardToRead()}"); assertEquals(page.toInt(), y.background)
        }
        // Whatever somebody mixes, one tap makes it readable.
        val r = kotlin.random.Random(7)
        repeat(3_000) { var t = Themes.all[r.nextInt(31)]; repeat(6) { t = ThemeField.entries[r.nextInt(ThemeField.entries.size)].set(t, r.nextInt() or Argb.BLACK) }; val y = t.readable(); assertTrue(y.hardToRead().isEmpty(), "$t -> ${y.hardToRead().joinToString { p -> p.ink + " on " + p.on + " " + p.ratio }}") }
    }

    @Test fun everyThemeSurvivesItsCode() {
        for (t in Themes.all) { val own = t.copy(id = "own", name = "Mine \"${t.name}\" \\ أنا", group = ThemeGroup.CUSTOM, dynamic = false, canvas = t.hero.copy(type = GradientType.SWEEP, strength = 40)); assertEquals(own, ThemeCode.read(ThemeCode.write(own), "own")) }
        assertEquals("own", ThemeCode.read("Look at my theme: " + ThemeCode.write(Themes.blank(true).copy(name = "x")), "own")!!.id)
    }

    @Test fun damagedCodesAreRefused() {
        val good = ThemeCode.write(Themes.blank(true).copy(name = "x")); assertNotNull(ThemeCode.read(good, "a"))
        val bad = listOf(
            "", "hello", "{}", "{\"mizan\":2}", good.dropLast(1), good.dropLast(40), good.replace("\"mizan\":1", "\"mizan\":9"), good.replace("#", "#Z"), good.replace("LINEAR;135", "LINEAR;999"), good.replace("LINEAR", "SPIRAL"),
            good.replace("\"name\":\"x\"", "\"name\":\"  \""), good.replace("\"look\":\"HAIRLINE\"", "\"look\":\"GLASS\""), good.replace("\"dark\":1", "\"dark\":{}"), good.replace("0,100", "100,0"), good + "x".repeat(9_000), "[" + good + "]".repeat(3) + "{",
        )
        for (b in bad.dropLast(1)) assertNull(ThemeCode.read(b, "a"), b.take(60))
        for (cut in good.indices step 7) assertNull(ThemeCode.read(good.take(cut), "a"))
    }

    @Test fun stepsBackAndForward() {
        val a = Themes.blank(true); val h = ThemeHistory(a); assertFalse(h.canUndo)
        for (x in 1..50) h.change(h.now.copy(radius = 8 + x % 20), "radius"); h.release()
        h.change(h.now.copy(glow = true)); val end = h.now
        h.undo(); assertFalse(h.now.glow); h.undo(); assertEquals(a, h.now); assertFalse(h.canUndo)
        h.redo(); h.redo(); assertEquals(end, h.now); assertFalse(h.canRedo)
        h.undo(); h.change(h.now.copy(padding = 12)); assertFalse(h.canRedo)
    }

    @Test fun theLookSurvivesBeingWritten() {
        val a = Appearance(light = "solar_horizon", dark = "c_12", from = 1200, until = 300, look = CardLook.ELEVATED, radius = 28, gradients = 40, font = "dm", figures = FigureSize.EXTRA, currency = CurrencyStyle.CODE, nav = NavStyle.PILL, icons = IconStyle.TWO_TONE, motion = false, rolling = false, haptics = HapticLevel.STRONG, density = RowDensity.ULTRA, glow = false, money = MoneyPreset.BLUE_RED, icon = AppIcon.ROSE)
        assertEquals(a, Appearance.read(a.write())); assertEquals(Appearance(), Appearance.read("")); assertEquals(Appearance(radius = 20), Appearance.read("radius=20;nav=ROCKET;from=99999;font=comic;;=;x"))
        assertTrue(a.timedAt(1300) && a.timedAt(10) && !a.timedAt(600)); assertFalse(Appearance(from = 60, until = 60).timedAt(60)); assertTrue(Appearance(from = 60, until = 120).timedAt(60))
        val s = ItemStyle(0xFF112233.toInt(), 0xFF445566.toInt(), 45, Finish.METAL, "bank", false, CardShape.PILL); assertEquals(s, ItemStyle.read(s.write())); assertEquals(ItemStyle(), ItemStyle.read("rubbish;angle=9000;finish=WOOD"))
    }

    @Test fun theRightThemeAtTheRightTime() {
        val mine = Themes.blank(true).copy(id = "c_1", name = "Mine"); val a = Appearance(dark = "c_1", timed = "phantom_void", from = 1200, until = 360)
        fun id(m: ThemeSchedule, dark: Boolean, at: Int = 720) = a.themeFor(m, dark, at) { if (it == "c_1") mine else null }.id
        assertEquals("c_1", id(ThemeSchedule.SYSTEM, true)); assertEquals(Themes.LIGHT, id(ThemeSchedule.SYSTEM, false)); assertEquals("phantom_void", id(ThemeSchedule.TIMED, false, 1300)); assertEquals(Themes.LIGHT, id(ThemeSchedule.TIMED, false, 720)); assertEquals(Themes.OLED, id(ThemeSchedule.OLED, false))
        assertEquals(Themes.DARK, a.themeFor(ThemeSchedule.DARK, false, 0) { null }.id, "a deleted theme falls back")
    }

    @Test fun moneyColoursStayReadableInEveryTheme() {
        for (t in Themes.all) for (m in MoneyPreset.entries) { val x = m.on(t); assertTrue(Argb.contrast(x.income, x.card) >= 4.5 && Argb.contrast(x.expense, x.card) >= 4.5, "${t.name} $m") }
        assertNotEquals(MoneyPreset.BLUE_RED.on(Themes.all[0]).income, Themes.all[0].income)
    }

    @Test fun coloursOfAPhoto() {
        val p = IntArray(1000) { when { it < 600 -> 0xFFBBBBBB.toInt(); it < 850 -> 0xFFD03020.toInt(); else -> 0xFF2040C0.toInt() } }
        val l = PhotoPalette.colors(p); assertTrue(l.size >= 3 && Argb.hsl(l[0]).first < 10, l.joinToString { Argb.hex(it) })
        for (base in listOf(Themes.blank(true), Themes.blank(false), Themes.blank(true, amoled = true))) { val t = PhotoPalette.theme(base, l); assertTrue(t.hardToRead().isEmpty()); assertEquals(base.amoled, t.amoled) }
        assertEquals(Themes.blank(true), PhotoPalette.theme(Themes.blank(true), emptyList()))
    }

    @Test fun hexAndHsl() {
        assertEquals(0xFF0F766E.toInt(), Argb.parse("#0f766e")); assertEquals(0xFFAABBCC.toInt(), Argb.parse("abc")); assertNull(Argb.parse("#12")); assertNull(Argb.parse("zzzzzz")); assertEquals("#0F766E", Argb.hex(0xFF0F766E.toInt())); assertEquals("#80000000", Argb.hex(0x80000000.toInt()))
        for (c in listOf(0xFF0F766E, 0xFFFFFFFF, 0xFF000000, 0xFFD03020, 0xFF7B5FC4, 0xFF808080)) { val x = c.toInt(); val (h, s, l) = Argb.hsl(x); val y = Argb.ofHsl(h, s, l); assertTrue(listOf(Argb.red(x) - Argb.red(y), Argb.green(x) - Argb.green(y), Argb.blue(x) - Argb.blue(y)).all { it in -1..1 }) }
        for (t in Themes.all) for (accent in listOf(0xFF0F766E, 0xFFA23E63, 0xFF7A6A1E)) assertTrue(t.withAccent(accent.toInt()).hardToRead().isEmpty(), t.name)
    }
}
