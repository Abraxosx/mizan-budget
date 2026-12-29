package app.mizan.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceTest {
    @Test fun ordersAreWholeSentences() {
        assertEquals(SpokenOrder.APPLY, SpokenOrder.of("Yes, apply it.")); assertEquals(SpokenOrder.APPLY, SpokenOrder.of("نعم")); assertEquals(SpokenOrder.UNDO, SpokenOrder.of("Undo that!")); assertEquals(SpokenOrder.STOP, SpokenOrder.of("stop"))
        assertNull(SpokenOrder.of("yes and how much is left")); assertNull(SpokenOrder.of("stop Netflix"))
    }

    @Test fun answersSoundLikeSentences() {
        assertEquals("You spent 25,000 dinars on food.", Spoken.clean("You spent 25,000 IQD on food. 🍽", "en"))
        assertEquals("Your limit: 200 dollars to 300 dollars", Spoken.clean("Your limit: \$200 → \$300", "en"))
        assertEquals("صرفت 25,000 دينار", Spoken.clean("صرفت 25,000 د.ع", "ar"))
        val long = Spoken.clean((1..60).joinToString(" ") { "Sentence number $it is here." }, "en"); assertTrue(long.length <= 420 && long.endsWith("here."), long)
        assertEquals("One. Two", Spoken.clean("• One\n• Two", "en").replace(",", "").trim())
    }
}
