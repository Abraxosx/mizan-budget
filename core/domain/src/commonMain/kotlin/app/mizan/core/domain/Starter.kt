package app.mizan.core.domain

import app.mizan.core.math.Bucket

enum class StarterTemplate(val title: String, val summary: String) {
    MINIMAL("Minimal", "A few categories and one cash account."),
    FIFTY_THIRTY_TWENTY("50/30/20", "Needs, wants and savings already sorted."),
    ZERO_BASED("Divide everything", "Plan where all of your income goes."),
    FREELANCER("Freelancer or multi-currency", "Extra categories for business and taxes, and a dollar account."),
    BLANK("Start blank", "Nothing set up. Add your own."),
}

data class StarterChild(val name: String, val icon: String)

/** Names are English keys. They are stored as they are and translated when shown, so changing the language changes them too. */
data class StarterCategory(val name: String, val kind: CategoryKind, val bucket: Bucket, val icon: String, val color: Int, val children: List<StarterChild> = emptyList())

data class StarterSetup(val categories: List<StarterCategory>, val extraUsdAccount: Boolean = false, val savingsGoalBps: Long = 0, /** Offered, but not chosen until the person taps it. */ val optional: Set<String> = emptySet())

object Starter {
    /** "Fuel:fuel, Parking:parking" is a list of subcategories with their icons. */
    private fun sub(list: String, icon: String): List<StarterChild> = list.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { StarterChild(it.substringBefore(':'), it.substringAfter(':', icon)) }
    private fun need(n: String, icon: String, color: Long, sub: String = "") = StarterCategory(n, CategoryKind.EXPENSE, Bucket.NEEDS, icon, color.toInt(), sub(sub, icon))
    private fun want(n: String, icon: String, color: Long, sub: String = "") = StarterCategory(n, CategoryKind.EXPENSE, Bucket.WANTS, icon, color.toInt(), sub(sub, icon))
    private fun later(n: String, icon: String, color: Long, sub: String = "") = StarterCategory(n, CategoryKind.EXPENSE, Bucket.SAVINGS, icon, color.toInt(), sub(sub, icon))
    private fun income(n: String, icon: String, color: Long, sub: String = "") = StarterCategory(n, CategoryKind.INCOME, Bucket.SAVINGS, icon, color.toInt(), sub(sub, icon))

    private val groceries = need("Groceries", "cart", 0xFF2E7D6B, "Fruit and vegetables:leaf, Meat and chicken:meat, Fish:fish, Bread and bakery:bakery, Dairy and eggs:egg, Rice and dry goods:rice, Drinks and water:drink, Snacks and sweets:cake, Spices and oil:kitchen, Frozen food:frozen, Baby food:child")
    private val dining = want("Dining", "restaurant", 0xFFC4683C, "Restaurants:restaurant, Fast food:fastfood, Coffee:coffee, Food delivery:delivery, Work lunch:lunch, Ice cream and desserts:icecream, Shisha cafe:smoke")
    private val vehicle = need("Vehicle", "car", 0xFF8C6A3F, "Fuel:fuel, Leasing:contract, Car installments:bank, Parking:parking, Car rental:key, Car insurance:shield, Maintenance:build, Repairs:repair, Oil change:oil, Tires:tire, Car wash:wash, Registration:document, Traffic fines:gavel, Tolls:toll, EV charging:ev, Car accessories:car")
    private val transport = need("Transport", "bus", 0xFF3F7CAC, "Taxi:taxi, Ride apps:phone, Bus and minibus:bus, Train:train, Bicycle and scooter:bike, Delivery fees:delivery")
    private val housing = need("Housing", "house", 0xFF6C5B9E, "Rent:key, Mortgage:bank, Home repairs:handyman, Furniture:sofa, Home appliances:appliance, Building fees:building, Home insurance:shield, Guard and security:security, Garden:leaf, Moving house:truck")
    private val utilities = need("Utilities", "bolt", 0xFFB0892F, "Electricity:bolt, Generator:power, Water:water, Cooking gas:flame, Heating fuel:heat, Internet:wifi, Phone:phone, TV and satellite:tv, Waste collection:delete")
    private val household = need("Household", "cleaning", 0xFF5B8A72, "Cleaning supplies:cleaning, Kitchen items:kitchen, Paper goods:receipt, Bedding and towels:bed, Tools and hardware:build, Lamps and batteries:bulb, Domestic help:handshake")
    private val upkeep = need("Home maintenance", "handyman", 0xFF8A7355, "Plumbing:water, Electrical work:bolt, Painting:palette, Air conditioner service:heat, Water tank and filters:drink, Carpenter:build")
    private val health = need("Health", "health", 0xFFB5545C, "Doctor:health, Medicine:pill, Dentist:tooth, Hospital:hospital, Lab tests and scans:science, Glasses and lenses:eye, Health insurance:shield, Vitamins:pill, Physiotherapy:fitness, Medical devices:health")
    private val children = need("Children", "child", 0xFF5A8FB8, "Diapers and baby care:child, Baby milk:drink, Nursery:toy, Children's clothes:clothes, Toys:toy, Pocket money:payments, Children's activities:sport, Babysitter:handshake")
    private val education = need("Education", "school", 0xFF4B6FA5, "Tuition fees:school, Books:book, Stationery:edit, Courses:laptop, Private lessons:person, Exams and certificates:document, School transport:bus")
    private val shopping = want("Shopping", "bag", 0xFFAD5389, "Clothes:clothes, Shoes:shoe, Phones and gadgets:phone, Computers:laptop, Jewelry and gold:diamond, Watches:watch, Bags and accessories:bag, Online orders:delivery")
    private val care = want("Personal care", "care", 0xFFB06A8F, "Haircut and barber:cut, Beauty salon:care, Cosmetics and skin care:care, Perfume:care, Laundry and ironing:laundry, Tailor:cut, Hygiene products:soap")
    private val entertainment = want("Entertainment", "movie", 0xFF7A6BC4, "Cinema:movie, Games:game, Concerts and events:ticket, Going out:celebration, Hobbies:palette, Books and magazines:book, Cigarettes and tobacco:smoke, Parks and trips:park")
    private val subscriptions = want("Subscriptions", "subscription", 0xFF5C7CBF, "Video streaming:tv, Music streaming:music, Apps and software:apps, Cloud storage:cloud, Games online:game, News and magazines:news, AI tools:laptop")
    private val fitness = want("Fitness", "fitness", 0xFF4F9D69, "Gym:fitness, Swimming:pool, Football pitch:sport, Sports gear:sport, Sports clothes:clothes, Supplements:pill, Trainer:person")
    private val travel = want("Travel", "flight", 0xFF3B8EA5, "Flights:flight, Hotels:bed, Visa and passport:document, Food while traveling:restaurant, Local transport:taxi, Tours and tickets:ticket, Travel insurance:shield, Souvenirs:gift, Roaming and SIM:phone")
    private val gifts = want("Gifts", "gift", 0xFFC0587E, "Birthdays:cake, Weddings:celebration, Eid gifts:gift, Flowers:flower, Condolences:flower, Visits and hospitality:coffee")
    private val giving = want("Charity", "heart", 0xFFB5657A, "Donations:heart, Zakat:heart, Mosque or church:heart, Helping someone:handshake")
    private val family = need("Family support", "group", 0xFF6E7FA8, "Parents:group, Spouse:group, Relatives:group, Money sent abroad:send")
    private val fees = need("Fees and documents", "document", 0xFF7B5E57, "Bank fees:bank, Transfer fees:send, Exchange fees:exchange, Government fees:building, Taxes:receipt, IDs and passports:document, Lawyer and notary:gavel, Fines and penalties:gavel, Printing and post:receipt")
    private val pets = want("Pets", "pets", 0xFF9A7B4F, "Pet food:pets, Vet:health, Pet supplies:pets, Grooming:cut")
    private val other = want("Other expenses", "category", 0xFF7C8580, "Lost money:category, Cash not tracked:payments, One-time purchases:bag, Loans given:handshake")
    private val savings = later("Savings", "savings", 0xFF2A9D8F, "Emergency savings:shield, Saving for a house:house, Saving for a car:car, Saving for marriage:heart, Gold:diamond, Investments:trend, Retirement savings:savings, Children's savings:child")
    private val debt = need("Debt payments", "bank", 0xFF577590, "Bank loan:bank, Credit card payment:card, Installments:contract, Debt to family or friends:group, Shop debt:store")
    private val extraDebt = later("Extra debt payments", "bank", 0xFF43708A)
    private val salary = income("Salary", "work", 0xFF2A9D6F, "Base pay:work, Bonus:star, Overtime:clock, Allowances:payments, Second job:work")
    private val businessIncome = income("Business income", "store", 0xFF3A8F6B, "Client payments:handshake, Sales:store, Commission:percent, Freelance work:laptop")
    private val otherIncome = income("Other income", "add_card", 0xFF5DA271, "Money received as a gift:gift, Refunds:undo, Rental income:key, Selling things:bag, Interest and dividends:trend, Government support:building, Family help:group, Prizes:star")
    private val business = need("Business", "store", 0xFF546E7A, "Software:apps, Equipment:laptop, Office:building, Advertising:campaign, Staff:group, Goods for sale:bag, Shipping:truck, Business travel:flight, Accountant:percent, Licenses:document, Business meals:restaurant")

    private val full = listOf(
        groceries, dining, vehicle, transport, housing, utilities, household, upkeep, health, children, education, shopping, care, entertainment, subscriptions, fitness, travel, gifts, giving, family, fees, pets, other,
        savings, debt, extraDebt, salary, businessIncome, otherIncome,
    )
    /** What not everybody has. It is one tap away at the start and later on the Categories page. */
    private val rare = setOf("Pets", "Fitness", "Family support", "Business income")

    /** Everything that can be added on the Categories page. */
    val library: List<StarterCategory> = full.dropLast(3) + business + full.takeLast(3)

    fun setup(t: StarterTemplate): StarterSetup = when (t) {
        StarterTemplate.BLANK -> StarterSetup(emptyList())
        StarterTemplate.MINIMAL -> StarterSetup(listOf(groceries, transport, utilities, dining, shopping, health, salary, otherIncome).map { it.copy(children = emptyList()) })
        StarterTemplate.FIFTY_THIRTY_TWENTY -> StarterSetup(full, savingsGoalBps = 2_000, optional = rare)
        StarterTemplate.ZERO_BASED -> StarterSetup(full, optional = rare)
        StarterTemplate.FREELANCER -> StarterSetup(library, extraUsdAccount = true, optional = rare - "Business income")
    }

    private val parentOf: Map<String, String> = library.flatMap { p -> p.children.map { it.name to p.name } }.toMap()
    /** Categories from before the library, or from the minimal template, that take in what has no place of its own. */
    private val stand: Map<String, List<String>> = mapOf("Vehicle" to listOf("Transport"), "Housing" to listOf("Rent", "Household"), "Subscriptions" to listOf("Entertainment"), "Personal care" to listOf("Shopping"), "Charity" to listOf("Gifts"), "Home maintenance" to listOf("Housing", "Household"), "Children" to listOf("Shopping"))

    /** Where a guess such as "Parking" may go, best first: the subcategory, its category, then the nearest relative. */
    fun path(name: String): List<String> = listOf(name).plus(listOfNotNull(parentOf[name])).let { l -> l + l.flatMap { stand[it].orEmpty() } }.distinct()
}
