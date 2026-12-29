package app.mizan.budget.platform

import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.LoyaltyCardEntity
import app.mizan.budget.data.ReceiptTextEntity
import app.mizan.budget.ui.Formatter
import app.mizan.budget.vault.IdKind
import app.mizan.budget.vault.IdVault
import app.mizan.core.domain.Payday
import app.mizan.core.domain.SplitCost
import app.mizan.core.domain.SplitGroup
import app.mizan.core.domain.SplitMath
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath

/** Something to be told once. [key] names the occasion, so the next run knows that it was said. */
data class Occasion(val key: String, val title: String, val body: String, val route: String)

/** What runs out, renews or fills up. Worked out from what is on this phone; no figure of a document is ever part of it. */
object Reminders {
    fun find(s: FinanceState, cards: List<LoyaltyCardEntity>, receipts: List<ReceiptTextEntity>, documents: List<Triple<Long, IdKind, CalendarDate>>, groups: List<SplitGroup>, costs: List<SplitCost>, today: CalendarDate, f: Formatter): List<Occasion> = buildList {
        for (r in s.context.recurring) {
            if (!r.active || !r.subscription || r.type != TxType.EXPENSE) continue
            val info = s.subscriptions[r.id]
            val left = today.daysUntil(r.nextDate)
            val price = f.money(r.amount, s.account(r.accountId)?.currency ?: s.settings.baseCurrency)
            val trial = info?.trialEnds
            if (trial != null && trial >= today) { if (today.daysUntil(trial) <= 2) add(Occasion("t${r.id}-$trial-${today.daysUntil(trial).coerceAtLeast(1)}", r.name, f.t("The free time ends on %1. After that it costs %2.", f.date(trial), price), "subscriptions")) }
            else if ((info?.remindDays ?: 2) > 0 && left in 0..(info?.remindDays ?: 2)) add(Occasion("s${r.id}-${r.nextDate}", r.name, f.t("Renews on %1 for %2.", f.date(r.nextDate), price), "subscriptions"))
        }
        for ((id, h) in s.hikes) s.context.recurring.firstOrNull { it.id == id }?.let { r -> val c = s.account(r.accountId)?.currency ?: s.settings.baseCurrency; add(Occasion("h$id-${h.since}", r.name, f.t("Dearer by %1: %2 before, %3 now", f.percent(h.bps), f.money(h.before, c), f.money(h.now, c)), if (r.subscription) "subscriptions" else "recurring")) }
        for (x in receipts) x.warrantyUntil?.let { d -> if (today.daysUntil(d) in 0..30) add(Occasion("w${x.id}", x.merchant.ifBlank { f.t("Receipt") }, f.t("The warranty ends on %1.", f.date(d)), "receipts")) }
        for ((id, kind, d) in documents) IdVault.reminder(d, today)?.let { step -> add(Occasion("d$id-$d-$step", f.t(kind.title), f.t("Runs out on %1.", f.date(d)), "vault")) }
        for (c in cards) if (!c.archived) c.expires?.let { d -> if (today.daysUntil(d) in 0..14) add(Occasion("c${c.id}-$d", c.name, if (c.gift) f.t("%1 on this gift card run out on %2.", f.money(c.balance ?: 0, c.currency.ifEmpty { f.baseCurrency }), f.date(d)) else f.t("Runs out on %1.", f.date(d)), "cards")) }
        fun cap(key: String, name: String, spent: Long, cap: Long, currency: String, route: String) {
            val used = if (cap > 0) MoneyMath.ratioBps(spent, cap) ?: 0 else 0
            if (used >= 10_000) add(Occasion("$key-full", name, f.t("Over the limit of %1", f.money(cap, currency)), route)) else if (used >= 8_000) add(Occasion("$key-80", name, f.t("%1 of the limit of %2", f.percent(used), f.money(cap, currency)), route))
        }
        for (g in groups) if (!g.archived) cap("g${g.id}", g.name, SplitMath.spent(costs.filter { it.groupId == g.id }), g.cap, g.currency, "group/${g.id}")
        for (o in s.outings) cap("o${o.id}", o.name, o.bill.total, o.cap, o.currency, "outing/${o.id}")
        if (Payday.due(s.transactions, s.categories, s.settings.lastPayday, s.context.period, today)) add(Occasion("p${s.context.period.start}", f.t("Payday"), f.t("Is your salary there? One tap pays what is due and puts savings aside."), "payday"))
    }
}
