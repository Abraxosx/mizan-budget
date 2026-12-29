package app.mizan.core.data

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LedgerSyncTest {
    private val shape = SyncShape(
        listOf("accounts", "categories", "transactions"),
        mapOf("accounts" to listOf("id"), "categories" to listOf("id"), "transactions" to listOf("id"), "splits" to listOf("id"), "marks" to listOf("transactionId", "tagId"), "rates" to listOf("pair")),
        mapOf("transactions" to mapOf("accountId" to "accounts", "categoryId" to "categories"), "splits" to mapOf("transactionId" to "transactions")),
        mapOf("splits" to ("transactionId" to "transactions")), own = setOf("rates"),
    )
    private val sync = LedgerSync(shape)
    private fun tx(id: Long, amount: Long, at: Long = 1, account: Long = 1, bill: Long? = null) = mapOf("id" to id, "amount" to amount, "updatedAt" to at, "accountId" to account, "categoryId" to null, "recurringId" to bill, "date" to 5L, "type" to "EXPENSE")
    private fun account(id: Long, name: String) = mapOf("id" to id, "name" to name, "type" to "CASH", "currency" to "IQD", "deletedAt" to null)
    private fun ledger(vararg tx: SyncRow, accounts: List<SyncRow> = listOf(account(1, "Cash")), splits: List<SyncRow> = emptyList()): SyncLedger = mapOf("accounts" to accounts, "transactions" to tx.toList(), "splits" to splits)
    private fun SyncLedger.amounts() = getValue("transactions").map { it["amount"] as Long }.sorted()

    @Test fun bothPhonesKeepWhatTheyWrote() {
        val r = sync.merge(ledger(tx(1, 10)), ledger(tx(1, 10), tx(2, 20)), ledger(tx(1, 10), tx(2, 30)))
        assertEquals(listOf(10L, 20L, 30L), r.amounts()); assertEquals(3, r.getValue("transactions").map { it["id"] }.toSet().size)
    }

    @Test fun whatPointsToAMovedRowFollows() {
        val split = mapOf("id" to 1L, "transactionId" to 2L, "amount" to 20L)
        val r = sync.merge(ledger(), ledger(tx(2, 20, account = 2), accounts = listOf(account(1, "Cash"), account(2, "Mine")), splits = listOf(split)), ledger(tx(2, 30, account = 2), accounts = listOf(account(1, "Cash"), account(2, "Theirs"))))
        val names = r.getValue("accounts").associate { it["id"] to it["name"] }
        val mine = r.getValue("transactions").single { it["amount"] == 20L }
        assertEquals("Mine", names[mine["accountId"]]); assertEquals(mine["id"], r.getValue("splits").single()["transactionId"])
        assertEquals("Theirs", names[r.getValue("transactions").single { it["amount"] == 30L }["accountId"]])
    }

    @Test fun deletedStaysDeletedUnlessTheOtherChangedIt() {
        assertEquals(emptyList(), sync.merge(ledger(tx(1, 10)), ledger(), ledger(tx(1, 10))).amounts())
        assertEquals(emptyList(), sync.merge(ledger(tx(1, 10)), ledger(tx(1, 10)), ledger()).amounts())
        assertEquals(listOf(15L), sync.merge(ledger(tx(1, 10)), ledger(), ledger(tx(1, 15, 2))).amounts())
    }

    @Test fun theLaterChangeWinsWithItsParts() {
        fun part(id: Long, amount: Long) = mapOf("id" to id, "transactionId" to 1L, "amount" to amount)
        val r = sync.merge(ledger(tx(1, 10), splits = listOf(part(1, 10))), ledger(tx(1, 20, 5), splits = listOf(part(2, 20))), ledger(tx(1, 30, 9), splits = listOf(part(3, 12), part(4, 18))))
        assertEquals(listOf(30L), r.amounts()); assertEquals(30L, r.getValue("splits").sumOf { it["amount"] as Long })
    }

    @Test fun aBillWrittenByBothCountsOnce() {
        val r = sync.merge(ledger(), ledger(tx(1, 400, bill = 7), tx(2, 5)), ledger(tx(1, 9), tx(2, 400, bill = 7)))
        assertEquals(listOf(5L, 9L, 400L), r.amounts())
    }

    @Test fun ownTablesAndSettings() {
        val m = mapOf("rates" to listOf(mapOf("pair" to "A", "v" to 1L))); val o = mapOf("rates" to listOf(mapOf("pair" to "A", "v" to 2L)))
        assertEquals(1L, sync.merge(emptyMap(), m, o).getValue("rates").single()["v"])
        assertEquals(mapOf("a" to 2, "b" to 3, "c" to 9), LedgerSync.settings(mapOf("a" to 1, "b" to 1, "c" to 1, "d" to 1), mapOf("a" to 2, "b" to 1, "c" to 9, "d" to 1), mapOf("a" to 1, "b" to 3, "c" to 8)))
        assertEquals("3", LedgerSync.ancestor(listOf("5", "4", "3"), listOf("9", "3", "2")))
    }

    /** Two phones write, change and delete at random and meet now and then. In the end both hold the same, and nothing written is lost. */
    @Test fun phonesAlwaysMeet() {
        repeat(300) { seed ->
            val r = Random(seed); var clock = 1L; var amount = 100L
            var base = ledger(); var a = base; var b = base; val used = longArrayOf(0, 0); val alive = HashSet<Long>()
            fun work(x: SyncLedger, phone: Int): SyncLedger {
                val l = x.getValue("transactions").toMutableList()
                // SQLite never gives a number twice.
                used[phone] = maxOf(used[phone], l.maxOfOrNull { it["id"] as Long } ?: 0)
                repeat(r.nextInt(4)) { when (r.nextInt(3)) {
                    0, 1 -> { amount++; alive += amount; l += tx(++used[phone], amount, ++clock) }
                    else -> if (l.isNotEmpty()) { val gone = l.removeAt(r.nextInt(l.size)); alive -= gone["amount"] as Long }
                } }
                return x + ("transactions" to l)
            }
            repeat(8) {
                a = work(a, 0); b = work(b, 1)
                val one = sync.merge(base, a, b); a = one
                b = sync.merge(base, b, one).also { assertEquals(one.amounts(), it.amounts(), "seed $seed") }
                b = one; base = one
                assertEquals(alive.sorted(), one.amounts(), "seed $seed")
                assertTrue(one.getValue("transactions").map { it["id"] }.let { it.size == it.toSet().size })
            }
        }
    }
}
