package app.mizan.core.domain

import app.mizan.core.math.Bucket

enum class StarterTemplate(val title: String, val summary: String) {
    MINIMAL("Minimal", "A few categories and one cash account."),
    FIFTY_THIRTY_TWENTY("50/30/20", "Needs, wants and savings already sorted."),
    ZERO_BASED("Zero-based", "Plan where all of your income goes."),
    FREELANCER("Freelancer or multi-currency", "Extra categories for business and taxes, and a dollar account."),
    BLANK("Start blank", "Nothing set up. Add your own."),
}

/** Names are English keys; the app translates them once, when the template is applied. */
data class StarterCategory(val name: String, val kind: CategoryKind, val bucket: Bucket, val icon: String, val color: Int, val children: List<String> = emptyList())

data class StarterSetup(val categories: List<StarterCategory>, val extraUsdAccount: Boolean = false, val savingsGoalBps: Long = 0)

object Starter {
    private fun need(n: String, icon: String, color: Long, vararg sub: String) = StarterCategory(n, CategoryKind.EXPENSE, Bucket.NEEDS, icon, color.toInt(), sub.toList())
    private fun want(n: String, icon: String, color: Long, vararg sub: String) = StarterCategory(n, CategoryKind.EXPENSE, Bucket.WANTS, icon, color.toInt(), sub.toList())
    private fun income(n: String, icon: String, color: Long) = StarterCategory(n, CategoryKind.INCOME, Bucket.SAVINGS, icon, color.toInt())

    private val groceries = need("Groceries", "cart", 0xFF2E7D6B)
    private val transport = need("Transport", "bus", 0xFF3F7CAC)
    private val fuel = need("Fuel", "fuel", 0xFF8C6A3F)
    private val rent = need("Rent", "home", 0xFF6C5B9E)
    private val utilities = need("Utilities", "bolt", 0xFFB0892F, "Electricity", "Internet", "Water", "Phone")
    private val health = need("Health", "health", 0xFFB5545C)
    private val household = need("Household", "cleaning", 0xFF5B8A72)
    private val education = need("Education", "school", 0xFF4B6FA5)
    private val dining = want("Dining", "restaurant", 0xFFC4683C)
    private val coffee = want("Coffee", "coffee", 0xFF8A5A44)
    private val shopping = want("Shopping", "bag", 0xFFAD5389)
    private val entertainment = want("Entertainment", "movie", 0xFF7A6BC4)
    private val fitness = want("Fitness", "fitness", 0xFF4F9D69)
    private val gifts = want("Gifts", "gift", 0xFFC0587E)
    private val travel = want("Travel", "flight", 0xFF3B8EA5)
    private val savings = StarterCategory("Savings", CategoryKind.EXPENSE, Bucket.SAVINGS, "savings", 0xFF2A9D8F.toInt())
    private val debt = need("Debt payments", "bank", 0xFF577590)
    private val extraDebt = StarterCategory("Extra debt payments", CategoryKind.EXPENSE, Bucket.SAVINGS, "bank", 0xFF43708A.toInt())
    private val salary = income("Salary", "work", 0xFF2A9D6F)
    private val otherIncome = income("Other income", "add_card", 0xFF5DA271)

    private val full = listOf(groceries, rent, utilities, transport, fuel, health, household, education, dining, coffee, shopping, entertainment, fitness, gifts, travel, savings, debt, extraDebt, salary, otherIncome)

    fun setup(t: StarterTemplate): StarterSetup = when (t) {
        StarterTemplate.BLANK -> StarterSetup(emptyList())
        StarterTemplate.MINIMAL -> StarterSetup(listOf(groceries, transport, utilities.copy(children = emptyList()), dining, shopping, health, salary, otherIncome))
        StarterTemplate.FIFTY_THIRTY_TWENTY -> StarterSetup(full, savingsGoalBps = 2_000)
        StarterTemplate.ZERO_BASED -> StarterSetup(full)
        StarterTemplate.FREELANCER -> StarterSetup(
            full + listOf(
                need("Business", "store", 0xFF546E7A, "Software", "Equipment", "Office", "Advertising"),
                need("Taxes", "receipt", 0xFF7B5E57),
                income("Client payments", "handshake", 0xFF3A8F6B),
            ),
            extraUsdAccount = true,
        )
    }
}
