package app.mizan.core.domain

/** Something to pick instead of typing. [category] and [sub] name its place in the starter categories. */
data class QuickPreset(val name: String, val icon: String, val category: String, val sub: String = "")

object Presets {
    /** What people save for. The kind decides how the goal is treated. */
    val goals: List<Triple<String, String, GoalKind>> = listOf(
        Triple("Emergency money", "shield", GoalKind.EMERGENCY), Triple("Vacation", "flight", GoalKind.SAVINGS), Triple("Car", "car", GoalKind.SAVINGS), Triple("House or land", "house", GoalKind.SAVINGS), Triple("Wedding", "gift", GoalKind.SAVINGS), Triple("Umrah or Hajj", "flight", GoalKind.SAVINGS),
        Triple("New phone", "phone", GoalKind.SAVINGS), Triple("Laptop", "laptop", GoalKind.SAVINGS), Triple("Education", "school", GoalKind.SAVINGS), Triple("Baby", "child", GoalKind.SAVINGS), Triple("Furniture", "sofa", GoalKind.SAVINGS), Triple("Own business", "store", GoalKind.SAVINGS),
        Triple("Eid and gifts", "gift", GoalKind.SINKING_FUND), Triple("School fees", "school", GoalKind.SINKING_FUND), Triple("Car service and tires", "repair", GoalKind.SINKING_FUND), Triple("Yearly insurance", "shield", GoalKind.SINKING_FUND), Triple("Winter fuel", "flame", GoalKind.SINKING_FUND), Triple("Medical costs", "hospital", GoalKind.SINKING_FUND),
    )

    /** Small things that are bought again and again. */
    val quick: List<QuickPreset> = listOf(
        QuickPreset("Tea", "drink", "Dining", "Coffee"), QuickPreset("Coffee", "drink", "Dining", "Coffee"), QuickPreset("Breakfast", "egg", "Dining", "Restaurants"), QuickPreset("Lunch", "restaurant", "Dining", "Restaurants"), QuickPreset("Dinner", "restaurant", "Dining", "Restaurants"), QuickPreset("Sandwich", "fastfood", "Dining", "Fast food"),
        QuickPreset("Snacks", "cake", "Groceries", "Snacks and sweets"), QuickPreset("Bread", "rice", "Groceries", "Bread and bakery"), QuickPreset("Water", "water", "Groceries", "Drinks and water"), QuickPreset("Groceries", "cart", "Groceries"), QuickPreset("Vegetables", "leaf", "Groceries", "Fruit and vegetables"), QuickPreset("Taxi", "taxi", "Transport", "Taxi"),
        QuickPreset("Bus", "bus", "Transport", "Bus and minibus"), QuickPreset("Fuel", "fuel", "Vehicle", "Fuel"), QuickPreset("Parking", "parking", "Vehicle", "Parking"), QuickPreset("Car wash", "wash", "Vehicle", "Car wash"), QuickPreset("Phone credit", "phone", "Utilities", "Phone"), QuickPreset("Haircut", "cut", "Personal care", "Haircut and barber"),
        QuickPreset("Pharmacy", "hospital", "Health", "Medicine"), QuickPreset("Laundry", "laundry", "Personal care", "Laundry and ironing"), QuickPreset("Cigarettes", "smoke", "Entertainment", "Cigarettes and tobacco"), QuickPreset("Charity", "handshake", "Charity", "Donations"),
    )

    /** What is on the lists of most people, by the shelf it stands on. */
    val bazaar: List<Pair<String, List<String>>> = listOf(
        "Vegetables" to listOf("Tomatoes", "Potatoes", "Onions", "Cucumbers", "Eggplants", "Peppers", "Zucchini", "Carrots", "Garlic", "Lettuce", "Parsley", "Okra", "Spinach", "Lemons"),
        "Fruit" to listOf("Apples", "Bananas", "Oranges", "Grapes", "Watermelon", "Pomegranates", "Dates", "Strawberries"),
        "Meat and fish" to listOf("Chicken", "Lamb", "Beef", "Minced meat", "Fish", "Sausages"),
        "Dairy and eggs" to listOf("Milk", "Yogurt", "Cheese", "Eggs", "Butter", "Cream"),
        "Bakery" to listOf("Bread", "Samoon", "Toast", "Cake", "Biscuits"),
        "Pantry" to listOf("Rice", "Bulgur", "Pasta", "Lentils", "Beans", "Chickpeas", "Flour", "Sugar", "Salt", "Cooking oil", "Olive oil", "Tomato paste", "Tea", "Coffee", "Spices", "Honey"),
        "Drinks" to listOf("Water", "Juice", "Soda"),
        "Cleaning" to listOf("Dish soap", "Laundry detergent", "Bleach", "Sponges", "Garbage bags", "Tissues", "Toilet paper"),
        "Care and baby" to listOf("Shampoo", "Soap", "Toothpaste", "Razors", "Diapers", "Baby milk", "Baby wipes"),
    )

    fun categoryFor(x: QuickPreset, there: List<Category>): Long? {
        val top = there.firstOrNull { !it.archived && it.parentId == null && it.name.equals(x.category, true) } ?: return there.firstOrNull { !it.archived && it.name.equals(x.name, true) }?.id
        return (there.firstOrNull { !it.archived && it.parentId == top.id && x.sub.isNotEmpty() && it.name.equals(x.sub, true) } ?: top).id
    }
}
