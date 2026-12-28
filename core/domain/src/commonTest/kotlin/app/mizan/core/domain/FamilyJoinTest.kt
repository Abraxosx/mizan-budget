package app.mizan.core.domain

import app.mizan.core.math.FamilyRole
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FamilyLinkTest {
    private val now = 1_800_000_000_000
    private val link = FamilyLink("f" + "a".repeat(22), "b".repeat(22), "c".repeat(43), now + 3_600_000)
    private fun parse(text: String, at: Long = now) = FamilyLink.parse(text, at)

    @Test fun readsWhatItWrote() {
        assertTrue(link.text.startsWith("mizan://family/join?v=1&"))
        // Small enough for a code that a cheap camera reads from another screen.
        assertTrue(link.text.length < 180, "${link.text.length}")
        for (text in listOf(link.text, "Join us:\n${link.text}\nthanks", "\"${link.text}\"", "<${link.text}>", "  ${link.text}  ")) assertEquals(link, (parse(text) as FamilyLink.Result.Found).link)
    }

    @Test fun saysWhatIsWrong() {
        assertEquals(FamilyLink.Result.Expired, parse(link.text, link.expires + 1))
        for (none in listOf("", "hello", "https://example.com/join?v=1", "WIFI:S:home;T:WPA;P:secret;;", "mizan://login#access_token=x")) assertEquals(FamilyLink.Result.None, parse(none), none)
        assertEquals(FamilyLink.Result.OtherVersion, parse(link.text.replace("v=1", "v=2"))); assertEquals(FamilyLink.Result.OtherVersion, parse("MIZAN1.eyJh"))
    }

    @Test fun everyMissingOrWrongLetterIsNoticed() {
        val text = link.text; val start = text.indexOf("&id=")
        for (cut in start until text.length) assertEquals(FamilyLink.Result.Damaged, parse(text.take(cut)), text.take(cut))
        val random = Random(4)
        repeat(500) {
            val at = random.nextInt(start, text.length); val wrong = text.replaceRange(at, at + 1, "${('d'..'z').random(random)}")
            if (wrong != text) assertTrue(parse(wrong) !is FamilyLink.Result.Found, wrong)
        }
    }
}

/** The owner invites, others answer. The list of events decides who is in, the same on every phone. */
class FamilyJoinTest {
    private var clock = 0L
    private fun e(author: String, seq: Long, op: FamilyOp, target: String, vararg f: Pair<String, String>, audience: String = Audience.ALL) = FamilyEvent("$author-$seq", author, seq, ++clock, clock * 1_000, op, target, audience, f.toMap())
    private val owner = "mOwner"
    private val start = listOf(
        e(owner, 1, FamilyOp.FAMILY, "family", "name" to "Home", "currency" to "IQD"),
        e(owner, 2, FamilyOp.MEMBER, owner, "name" to "Mum", "role" to "OWNER", "sign" to "s", "box" to "b", "from" to "0"),
        e(owner, 3, FamilyOp.INVITE, "i1", "role" to "ADULT", "key" to "k", "expires" to "9", "adults" to "1", audience = FamilyPrivacy.audience(FamilyOp.INVITE, "i1", emptyMap(), owner, FamilyState("Home", "IQD", owner))),
        e(owner, 4, FamilyOp.INVITE, "i2", "role" to "CHILD", "key" to "k", "expires" to "9", "adults" to "1"),
    )
    private fun hello(who: String, invite: String, seq: Long = 1) = e(who, seq, FamilyOp.HELLO, invite, "name" to who, "sign" to "s$who", "box" to "b$who", "proof" to "p")
    private fun reduce(l: List<FamilyEvent>) = FamilyReducer.reduce(l, owner)
    private fun expense(who: String, seq: Long, amount: Long, id: String = "x$who$seq") = e(who, seq, FamilyOp.ENTRY, id, "kind" to "EXPENSE", "amount" to "$amount", "date" to "2026-12-01", "category" to "Food", "paidBy" to who, audience = Audience.ADULTS)

    @Test fun theInvitationDecidesTheRole() {
        val s = reduce(start + hello("mDad", "i1") + hello("mKid", "i2"))
        assertEquals(FamilyRole.ADULT, s.members["mDad"]?.role); assertEquals(FamilyRole.CHILD, s.members["mKid"]?.role); assertEquals("smDad", s.members["mDad"]?.signKey)
        assertEquals(3, s.active.size)
    }

    @Test fun oneInvitationLetsInOnePerson() {
        val s = reduce(start + hello("mDad", "i1") + hello("mThief", "i1") + hello("mStranger", "i9") + hello("mLate", "i2", seq = 2))
        assertEquals(setOf(owner, "mDad"), s.active.map { it.id }.toSet())
        assertTrue(s.refused >= 3)
    }

    @Test fun onlyTheOwnerInvites() {
        val l = start + hello("mDad", "i1") + e("mDad", 2, FamilyOp.INVITE, "i3", "role" to "ADULT", "key" to "k", "expires" to "9", "adults" to "1") + hello("mFriend", "i3")
        assertNull(reduce(l).members["mFriend"]?.takeIf { it.active })
    }

    @Test fun whoLeavesIsOutAndHistoryStays() {
        val l = start + hello("mDad", "i1") + expense("mDad", 2, 5_000) + e("mDad", 3, FamilyOp.LEAVE, "mDad") + expense("mDad", 4, 900)
        val s = reduce(l)
        assertEquals(listOf(owner), s.active.map { it.id }); assertEquals(listOf(5_000L), s.entries.map { it.amount })
        // Nobody can leave in the name of another member.
        assertTrue(reduce(start + hello("mDad", "i1") + e("mDad", 2, FamilyOp.LEAVE, owner)).active.any { it.id == owner })
    }

    @Test fun twoPhonesThatChangedTheSameThingAgree() {
        val base = start + hello("mDad", "i1") + expense(owner, 5, 1_000, "x")
        val a = expense(owner, 6, 1_500, "x"); val b = expense("mDad", 2, 2_000, "x"); val gone = e(owner, 7, FamilyOp.ENTRY_DELETE, "x", audience = Audience.ADULTS); val late = expense("mDad", 3, 3_000, "x")
        val random = Random(9)
        val all = base + a + b
        val expected = reduce(all).entries
        assertEquals(1, expected.size)
        repeat(30) { assertEquals(expected, reduce(all.shuffled(random)).entries) }
        // A deletion is remembered, in whatever order the changes arrive.
        val after = reduce(all + gone + late).entries
        repeat(30) { assertEquals(after, reduce((all + gone + late).shuffled(random)).entries) }
        assertTrue(reduce(all + gone).entries.isEmpty())
    }
}
