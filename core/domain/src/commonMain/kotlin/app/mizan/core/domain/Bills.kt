package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import kotlin.math.abs

/** What a subscription has beyond its payment. During a trial the first payment is due on the day the trial ends. */
data class SubscriptionInfo(
    val recurringId: Long, val preset: String = "", val trialEnds: CalendarDate? = null, val pausedOn: CalendarDate? = null,
    /** The earliest reminder, in days before the payment. */
    val remindDays: Int = 3,
    /** The last day somebody said they still use it. */
    val lastUsed: CalendarDate? = null,
    /** The last day it is paid for. After it the subscription waits to be renewed instead of being paid again. */
    val endsOn: CalendarDate? = null,
    /** Days before the payment or the end on which to remind. 0 is the same morning. */
    val reminders: Set<Int> = RenewalReminders.usual(remindDays),
) {
    fun inTrial(today: CalendarDate): Boolean = trialEnds != null && trialEnds >= today
    fun ended(today: CalendarDate): Boolean = endsOn != null && endsOn < today
    /** The day the reminders look at: the payment, or the end when that comes first. */
    fun turning(next: CalendarDate): CalendarDate = endsOn?.takeIf { it <= next } ?: next
}

/** When to remind of a subscription, several times if somebody wants that. */
object RenewalReminders {
    val CHOICES: List<Int> = listOf(14, 7, 3, 1, 0)
    fun usual(days: Int): Set<Int> = if (days <= 0) emptySet() else setOf(days, 0)
    /** "-" is a choice too: no reminder. An empty text comes from before there were several. */
    fun encode(days: Set<Int>): String = if (days.isEmpty()) "-" else days.sortedDescending().joinToString(",")
    fun decode(text: String, days: Int): Set<Int> = when (text) { "" -> usual(days); "-" -> emptySet(); else -> text.split(',').mapNotNull { it.toIntOrNull()?.takeIf { d -> d in 0..60 } }.toSet() }
    /**
     * The reminder that is due on [today], in days before [day]. A phone that was off is reminded late rather than never,
     * so the latest one that has passed counts.
     */
    fun due(days: Set<Int>, day: CalendarDate, today: CalendarDate): Int? = today.daysUntil(day).takeIf { it >= 0 }?.let { left -> days.filter { it >= left }.minOrNull() }
}

/** Starting and ending a subscription. */
object Renewals {
    /**
     * With an end day it is not paid beyond that day, but it runs until that day comes: a payment after the end never switches it
     * off. Only an end that is reached does.
     */
    fun settle(r: RecurringItem, info: SubscriptionInfo, today: CalendarDate): RecurringItem {
        val ends = info.endsOn
        return r.copy(recurrence = r.recurrence.copy(until = ends?.plusDays(-1)), active = r.active && (ends == null || ends > today))
    }

    /** Whether something is still paid for it. One with an end before the next payment only runs out. */
    fun pays(r: RecurringItem): Boolean = r.active && r.recurrence.until.let { it == null || r.nextDate <= it }

    /** Paused by hand is not the same as over: only what is over asks to be renewed. */
    fun over(r: RecurringItem, info: SubscriptionInfo?, today: CalendarDate): Boolean = !r.active && info?.pausedOn == null && info?.endsOn != null && info.endsOn <= today

    /** The next payment when it only goes on: the day somebody chose. A day that is over moves on in the same rhythm. */
    fun nextOf(r: RecurringItem, today: CalendarDate): CalendarDate = if (r.nextDate >= today) r.nextDate else r.recurrence.copy(until = null).nextOnOrAfter(today) ?: today

    /** Switched on again without a payment. [next] stays exactly as it was chosen, and an end that is still ahead stays too. */
    fun resume(r: RecurringItem, info: SubscriptionInfo, today: CalendarDate, next: CalendarDate = nextOf(r, today)): Pair<RecurringItem, SubscriptionInfo> {
        val fresh = info.copy(pausedOn = null, trialEnds = info.trialEnds?.takeIf { it >= today }, endsOn = info.endsOn?.takeIf { it > today }, lastUsed = today)
        val beat = if (r.recurrence.copy(until = null).nextOnOrAfter(next) == next) r.recurrence else r.recurrence.copy(anchor = next)
        return settle(r.copy(active = true, nextDate = next, recurrence = beat), fresh, today) to fresh
    }

    /** Paid again on [today]. What is still paid for is not lost: the new time begins when the old one ends. */
    fun renew(r: RecurringItem, info: SubscriptionInfo, today: CalendarDate): Pair<RecurringItem, SubscriptionInfo> {
        val from = info.endsOn?.takeIf { it > today } ?: today
        val beat = r.recurrence.copy(anchor = from, until = null)
        val next = beat.occurrence(1)
        val fresh = info.copy(pausedOn = null, trialEnds = null, endsOn = info.endsOn?.let { next }, lastUsed = today)
        return settle(r.copy(active = true, recurrence = beat, nextDate = next), fresh, today) to fresh
    }
}

/** How long something is free, as people say it. */
enum class TrialUnit { DAYS, WEEKS, MONTHS;
    fun end(from: CalendarDate, n: Int): CalendarDate = when (this) { DAYS -> from.plusDays(n); WEEKS -> from.plusDays(7 * n); MONTHS -> from.plusMonths(n) }
    companion object { val READY: List<Pair<Int, TrialUnit>> = listOf(7 to DAYS, 14 to DAYS, 30 to DAYS, 3 to MONTHS) }
}

/** What a bill cost from [date] on. */
data class BillPrice(val recurringId: Long, val date: CalendarDate, val amount: Long)

/** Something to pick instead of typing. [category] and [sub] name the place in the starter categories where it belongs. */
data class BillPreset(val key: String, val name: String, val icon: String, val color: Int, val category: String, val sub: String, val frequency: Frequency = Frequency.MONTHLY, val every: Int = 1, val words: String = "")

object BillPresets {
    private fun p(key: String, name: String, icon: String, color: Long, sub: String, words: String = "", category: String = "Subscriptions", every: Pair<Frequency, Int> = Frequency.MONTHLY to 1) = BillPreset(key, name, icon, color.toInt(), category, sub, every.first, every.second, words)
    private const val VIDEO = "Video streaming"; private const val MUSIC = "Music streaming"; private const val APPS = "Apps and software"; private const val CLOUD = "Cloud storage"; private const val PLAY = "Games online"; private const val AI = "AI tools"

    /** The names are how people call them. No logo of a company is used. */
    val subscriptions: List<BillPreset> = listOf(
        p("netflix", "Netflix", "tv", 0xFFB3261E, VIDEO), p("spotify", "Spotify", "music", 0xFF2E7D4F, MUSIC), p("youtube", "YouTube Premium", "tv", 0xFFC0392B, VIDEO), p("applemusic", "Apple Music", "music", 0xFFAD5389, MUSIC),
        p("icloud", "iCloud", "cloud", 0xFF3F7CAC, CLOUD, "apple"), p("googleone", "Google One", "cloud", 0xFF4B6FA5, CLOUD, "drive"), p("prime", "Amazon Prime", "delivery", 0xFF3B8EA5, VIDEO), p("disney", "Disney+", "tv", 0xFF35507E, VIDEO),
        p("shahid", "Shahid", "tv", 0xFF2A9D8F, VIDEO, "شاهد mbc"), p("osn", "OSN+", "tv", 0xFF7A6BC4, VIDEO), p("tod", "TOD", "sport", 0xFF8C6A3F, VIDEO, "bein"), p("chatgpt", "ChatGPT", "laptop", 0xFF43708A, AI, "openai"), p("ai", "AI tools", "laptop", 0xFF6C5B9E, AI, "claude gemini copilot"),
        p("playstation", "PlayStation Plus", "game", 0xFF35507E, PLAY, "ps5 sony"), p("xbox", "Xbox Game Pass", "game", 0xFF4F9D69, PLAY), p("steam", "Games", "game", 0xFF577590, PLAY), p("gym", "Gym membership", "fitness", 0xFF4F9D69, "Gym", "fitness", "Fitness"),
        p("internet", "Internet / Wi-Fi", "wifi", 0xFFB0892F, "Internet", "fiber انترنت", "Utilities"), p("mobile", "Mobile postpaid", "phone", 0xFF3F7CAC, "Phone", "asiacell korek zain هاتف", "Utilities"), p("domain", "Domain and hosting", "cloud", 0xFF546E7A, "Software", "website", "Business", Frequency.YEARLY to 1),
        p("saas", "Software", "apps", 0xFF5C7CBF, APPS, "saas office adobe"), p("news", "News and magazines", "news", 0xFF7B5E57, "News and magazines"), p("antivirus", "Antivirus or VPN", "shield", 0xFF2E7D6B, APPS, "security", "Subscriptions", Frequency.YEARLY to 1),
    )
    val bills: List<BillPreset> = listOf(
        p("generator", "Private generator", "power", 0xFFC4683C, "Generator", "mowallada ampere مولدة امبير موليدە", "Utilities"), p("electricity", "National electricity", "bolt", 0xFFB0892F, "Electricity", "wataniya كهرباء وطنية کارەبا", "Utilities"),
        p("water", "Water", "water", 0xFF3B8EA5, "Water", "ماء", "Utilities"), p("municipality", "Municipality and building services", "building", 0xFF6C5B9E, "Building fees", "baladiya بلدية", "Housing"), p("fiber", "Home internet", "wifi", 0xFF4B6FA5, "Internet", "fiber انترنت", "Utilities"),
        p("rent", "Rent", "key", 0xFF6C5B9E, "Rent", "ايجار إيجار kira", "Housing"), p("gas", "Gas", "flame", 0xFFB5545C, "Cooking gas", "غاز", "Utilities"), p("phonebill", "Phone", "phone", 0xFF3F7CAC, "Phone", "هاتف", "Utilities"), p("school", "School or tuition fee", "school", 0xFF4B6FA5, "Tuition fees", "مدرسة", "Education"),
        p("insurance", "Insurance", "shield", 0xFF2E7D6B, "Home insurance", "تأمين", "Housing", Frequency.YEARLY to 1), p("cleaning", "Cleaning service", "cleaning", 0xFF5B8A72, "Domestic help", "تنظيف", "Household"), p("security", "Security fee", "security", 0xFF546E7A, "Guard and security", "حارس", "Housing"),
        p("satellite", "TV and satellite", "tv", 0xFF7A6BC4, "TV and satellite", "", "Utilities"), p("waste", "Waste collection", "delete", 0xFF7C8580, "Waste collection", "نفايات", "Utilities"),
    )
    /** Things bought in parts. */
    val installments: List<BillPreset> = listOf(
        p("i_phone", "Phone installment", "phone", 0xFF3F7CAC, "Phones and gadgets", "", "Shopping"), p("i_car", "Car installment", "car", 0xFF8C6A3F, "Car installments", "سيارة", "Vehicle"), p("i_appliance", "Appliance installment", "appliance", 0xFF6C5B9E, "Home appliances", "fridge washing machine", "Housing"),
        p("i_furniture", "Furniture installment", "sofa", 0xFF9A7B4F, "Furniture", "", "Housing"), p("i_house", "House or land", "house", 0xFF577590, "Mortgage", "", "Housing"), p("i_laptop", "Computer installment", "laptop", 0xFF4B6FA5, "Computers", "", "Shopping"), p("i_school", "Tuition in parts", "school", 0xFF5A8FB8, "Tuition fees", "", "Education"), p("i_loan", "Bank loan", "bank", 0xFF577590, "Bank loan", "سلفة قرض", "Debt payments"),
    )
    val all: List<BillPreset> = subscriptions + bills + installments
    fun of(key: String): BillPreset? = all.firstOrNull { it.key == key }
    /** A bill typed by hand still gets its picture. */
    fun guess(name: String): BillPreset? = name.trim().lowercase().takeIf { it.length >= 3 }?.let { n -> all.firstOrNull { it.name.lowercase() == n } ?: all.firstOrNull { x -> x.name.lowercase().split(' ', '/', '+').first().let { it.length > 3 && it in n } } }

    /** The category of the person where it belongs, if they have it. */
    fun categoryFor(x: BillPreset, there: List<Category>): Long? {
        fun named(n: String, parent: Long?) = there.firstOrNull { !it.archived && it.parentId == parent && it.name.equals(n, true) }
        val top = named(x.category, null) ?: return there.firstOrNull { !it.archived && it.name.equals(x.sub, true) }?.id
        return (named(x.sub, top.id) ?: top).id
    }
}

/** A price that went up, and since when. */
data class PriceHike(val before: Long, val now: Long, val since: CalendarDate) { val bps: Long get() = MoneyMath.ratioBps(MoneyMath.sub(now, before), before) ?: 0 }

/** One payment that is coming. [key] says what it is, [route] where to look at it. */
data class DueBill(val name: String, val amount: Long, val accountId: Long, val on: CalendarDate, val key: String, val route: String, val trial: Boolean = false)

object BillInsight {
    /** What it takes in a whole year. */
    fun yearly(amount: Long, r: Recurrence): Long = when (r.frequency) {
        Frequency.DAILY -> MoneyMath.mulDiv(amount, 365, r.interval.toLong()); Frequency.WEEKLY -> MoneyMath.mulDiv(amount, 52, r.interval.toLong())
        Frequency.MONTHLY -> MoneyMath.mulDiv(amount, 12, r.interval.toLong()); Frequency.YEARLY -> MoneyMath.mulDiv(amount, 1, r.interval.toLong())
    }

    /** The last change of the price, if it went up and is not older than [days]. */
    fun hike(prices: List<BillPrice>, today: CalendarDate, days: Int = 45): PriceHike? {
        val l = prices.sortedBy { it.date }
        val last = l.lastOrNull() ?: return null
        val before = l.dropLast(1).lastOrNull { it.amount != last.amount } ?: return null
        return if (last.amount > before.amount && before.amount > 0 && last.date.daysUntil(today) in 0..days) PriceHike(before.amount, last.amount, last.date) else null
    }

    /** Payments of a bill that were booked by hand can also show that it became dearer: the last one against the one before. */
    fun paidMore(item: RecurringItem, entries: List<Transaction>, today: CalendarDate): PriceHike? {
        val paid = entries.filter { it.recurringId == item.id && it.type == TxType.EXPENSE }.sortedBy { it.date }.takeLast(2)
        if (paid.size < 2) return null
        val (a, b) = paid.map { MoneyMath.abs(it.amount) }
        return if (b > a && a > 0 && paid[1].date.daysUntil(today) in 0..45) PriceHike(a, b, paid[1].date) else null
    }

    /** Bills whose day has come, but that nobody has confirmed as paid. */
    fun unpaid(entries: List<Transaction>, until: CalendarDate): List<Transaction> =
        entries.filter { it.status == TxStatus.PENDING && it.recurringId != null && it.type == TxType.EXPENSE && it.date <= until }.sortedBy { it.date }
    internal fun nameOf(x: Transaction, items: List<RecurringItem>): String = items.firstOrNull { it.id == x.recurringId }?.name ?: x.payee

    /** Everything to pay from today on for [days] days, the nearest first. What is late counts as today. */
    fun dueSoon(items: List<RecurringItem>, installments: List<Installment>, circles: List<SavingsCircle>, info: Map<Long, SubscriptionInfo>, today: CalendarDate, days: Int = 7, waiting: List<Transaction> = emptyList(), debts: List<Debt> = emptyList(), debtAccount: Long? = null, fromBase: (Long, Long) -> Long = { _, v -> v }): List<DueBill> {
        val until = today.plusDays(days - 1)
        fun day(d: CalendarDate) = maxOf(d, today)
        return (unpaid(waiting, until).map { x -> DueBill(nameOf(x, items), MoneyMath.abs(x.amount), x.accountId, day(x.date), "p${x.id}", "tx/${x.id}") } +
            items.filter { it.id > 0 && Renewals.pays(it) && it.type == TxType.EXPENSE && it.nextDate <= until }.map { DueBill(it.name, it.amount, it.accountId, day(it.nextDate), "r${it.id}", if (it.subscription) "subscriptions" else "recurring", info[it.id]?.trialEnds == it.nextDate) } +
            installments.mapNotNull { x -> x.plan.nextDue?.takeIf { it <= until }?.let { DueBill(x.name, x.plan.nextAmount!!, x.accountId, day(it), "i${x.id}", "commitments") } } +
            circles.mapNotNull { x -> x.plan.nextDue?.takeIf { it <= until }?.let { DueBill(x.name, x.share, x.accountId, day(it), "c${x.id}", "commitments") } } +
            debts.filter { !it.lent && it.balance > 0 }.mapNotNull { x -> x.nextDue?.takeIf { it <= until }?.let { d -> (x.payAccountId ?: debtAccount)?.let { a -> DueBill(x.name, fromBase(a, x.installment), a, day(d), "d${x.id}", "debts") } } }).sortedBy { it.on }
    }

    /** Subscriptions whose free time ends within the next two days. */
    fun trialsEnding(items: List<RecurringItem>, info: Map<Long, SubscriptionInfo>, today: CalendarDate): List<Pair<RecurringItem, CalendarDate>> =
        items.filter { it.active }.mapNotNull { x -> info[x.id]?.trialEnds?.takeIf { it >= today && today.daysUntil(it) <= 2 }?.let { x to it } }

    /** The next payment after a pause: the first one that is not in the past any more. */
    fun resume(x: RecurringItem, today: CalendarDate): RecurringItem = x.copy(active = true, nextDate = if (x.nextDate >= today) x.nextDate else x.recurrence.nextOnOrAfter(today) ?: x.nextDate)
}

/** How fast a limit is being used up, next to how much of its time has passed. */
enum class Velocity { FAST, EVEN, CALM;
    companion object {
        /** Ten points of difference are needed before anything is said, and nothing on the first two days. */
        fun of(usedBps: Long, period: Period, today: CalendarDate): Velocity {
            if (today !in period) return EVEN
            val passed = period.start.daysUntil(today) + 1
            if (passed < 3 || usedBps <= 0 && passed < 5) return EVEN
            val time = MoneyMath.ratioBps(passed.toLong(), period.days.toLong()) ?: return EVEN
            return if (usedBps - time > 1_000) FAST else if (time - usedBps > 1_000) CALM else EVEN
        }
    }
}

object Duplicates {
    const val WINDOW = 5 * 60_000L
    /** The same amount at the same place, written down a moment ago. Most often that is a second tap and not a second purchase. */
    fun recent(l: List<Transaction>, type: TxType, amount: Long, payee: String, accountId: Long, categoryId: Long?, now: Long): Transaction? = l.firstOrNull { t ->
        t.type == type && t.accountId == accountId && MoneyMath.abs(t.amount) == abs(amount) && now - t.createdAt in 0..WINDOW &&
            (if (payee.isBlank() && t.payee.isBlank()) t.categoryId == categoryId else t.payee.trim().equals(payee.trim(), true))
    }
}

/** What a pending row does when its button is pressed. The first letter of the key says what it is. */
fun DueBill.step(): PaydayStep = PaydayStep(key, name, amount, accountId, when (key[0]) { 'p' -> PaydayStep.Kind.WAITING; 'i' -> PaydayStep.Kind.INSTALLMENT; 'c' -> PaydayStep.Kind.CIRCLE; 'd' -> PaydayStep.Kind.DEBT; else -> PaydayStep.Kind.BILL })

/** One step of payday. [on] says whether it is done when nothing is changed. */
data class PaydayStep(val key: String, val name: String, val amount: Long, val accountId: Long, val kind: Kind, val on: Boolean = true) { enum class Kind { WAITING, BILL, INSTALLMENT, CIRCLE, SAVINGS, DEBT } }
/** [amount] is what the last salary was, [limits] the budgets that are a percentage of it with what they become. */
data class PaydayPlan(val amount: Long, val accountId: Long?, val categoryId: Long?, val payee: String, val steps: List<PaydayStep>, val limits: List<Pair<String, Long>>)

/** A day that was typed as a number. */
object SalaryDates {
    /** The next day after [today] with that number. The 31st of a short month is its last day. */
    fun next(text: String, today: CalendarDate): CalendarDate? {
        val n = text.map { c -> if (c in '٠'..'٩') '0' + (c - '٠') else if (c in '۰'..'۹') '0' + (c - '۰') else c }.joinToString("").trim().toIntOrNull()?.takeIf { it in 1..31 } ?: return null
        return today.withDayClamped(n).takeIf { it > today } ?: today.withDayClamped(1).plusMonths(1).withDayClamped(n)
    }
}

object Payday {
    /** The day the last salary was written down. */
    fun lastSalary(entries: List<Transaction>, categories: List<Category>, today: CalendarDate): CalendarDate? = salaries(entries, categories).filter { it.date <= today }.maxOfOrNull { it.date }

    private fun salaries(entries: List<Transaction>, categories: List<Category>): List<Transaction> {
        val names = categories.associateBy { it.id }
        return entries.filter { it.type == TxType.INCOME && !it.excludeFromStats && names[it.categoryId]?.let { c -> c.name.equals("Salary", true) || names[c.parentId]?.name.equals("Salary", true) || c.icon == "work" } == true }
    }

    /** Everything that is due before the next payday, and the savings goal. */
    fun plan(accounts: List<Account>, categories: List<Category>, entries: List<Transaction>, recurring: List<RecurringItem>, installments: List<Installment>, circles: List<SavingsCircle>, budgets: List<Budget>, savingsCategory: Long?, period: Period, today: CalendarDate, salaryNow: Long? = null, debts: List<Debt> = emptyList(), fromBase: (Long, Long) -> Long = { _, v -> v }): PaydayPlan {
        val names = categories.associateBy { it.id }
        fun isSalary(t: Transaction): Boolean = names[t.categoryId]?.let { c -> c.name.equals("Salary", true) || names[c.parentId]?.name.equals("Salary", true) || c.icon == "work" } == true
        val income = entries.filter { it.type == TxType.INCOME && !it.excludeFromStats }
        val last = income.filter(::isSalary).maxByOrNull { it.date } ?: income.filter { it.date.daysUntil(today) < 70 }.maxByOrNull { it.amount }
        val account = accounts.firstOrNull { it.id == last?.accountId && !it.archived } ?: accounts.firstOrNull { !it.archived && it.type.liquid && !it.savings }
        val salary = salaryNow ?: last?.amount ?: 0L
        val until = period.end
        val steps = BillInsight.unpaid(entries, until).map { PaydayStep("p${it.id}", BillInsight.nameOf(it, recurring), MoneyMath.abs(it.amount), it.accountId, PaydayStep.Kind.WAITING) } +
            recurring.filter { it.id > 0 && Renewals.pays(it) && it.type == TxType.EXPENSE && it.nextDate <= until }.sortedBy { it.nextDate }.map { PaydayStep("r${it.id}", it.name, it.amount, it.accountId, PaydayStep.Kind.BILL, it.nextDate <= today.plusDays(7)) } +
            installments.mapNotNull { x -> x.plan.nextDue?.takeIf { it <= until }?.let { PaydayStep("i${x.id}", x.name, x.plan.nextAmount!!, x.accountId, PaydayStep.Kind.INSTALLMENT) } } +
            circles.mapNotNull { x -> x.plan.nextDue?.takeIf { it <= until }?.let { PaydayStep("c${x.id}", x.name, x.share, x.accountId, PaydayStep.Kind.CIRCLE) } } +
            debts.filter { !it.lent && it.balance > 0 }.mapNotNull { x -> x.nextDue?.takeIf { it <= until }?.let { (x.payAccountId ?: account?.id)?.let { a -> PaydayStep("d${x.id}", x.name, fromBase(a, x.installment), a, PaydayStep.Kind.DEBT) } } }
        val saving = budgets.firstOrNull { savingsCategory != null && it.categoryIds == listOf(savingsCategory) }?.let { b -> b.shareBps?.let { MoneyMath.percentOf(salary, it) } ?: b.limit } ?: 0L
        val aside = if (saving > 0 && account != null) listOf(PaydayStep("savings", "Savings", saving, account.id, PaydayStep.Kind.SAVINGS)) else emptyList()
        return PaydayPlan(salary, account?.id, last?.categoryId ?: categories.firstOrNull { it.kind == CategoryKind.INCOME && it.name.equals("Salary", true) }?.id, last?.payee.orEmpty(), steps + aside, budgets.filter { it.shareBps != null && it.categoryIds != listOfNotNull(savingsCategory) }.map { it.name to MoneyMath.percentOf(salary, it.shareBps!!) })
    }
}
