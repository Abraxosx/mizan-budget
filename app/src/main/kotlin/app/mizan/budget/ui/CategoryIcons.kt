package app.mizan.budget.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CurrencyBitcoin
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalMall
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RealEstateAgent
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Work
import androidx.compose.ui.graphics.vector.ImageVector
import app.mizan.core.domain.AccountType

object CategoryIcons {
    val all: Map<String, ImageVector> = linkedMapOf(
        "category" to Icons.Rounded.Category, "cart" to Icons.Rounded.ShoppingCart, "restaurant" to Icons.Rounded.Restaurant, "coffee" to Icons.Rounded.Coffee,
        "home" to Icons.Rounded.Home, "bolt" to Icons.Rounded.Bolt, "phone" to Icons.Rounded.PhoneAndroid, "fuel" to Icons.Rounded.LocalGasStation,
        "car" to Icons.Rounded.DirectionsCar, "bus" to Icons.Rounded.DirectionsBus, "flight" to Icons.Rounded.Flight, "health" to Icons.Rounded.MedicalServices,
        "fitness" to Icons.Rounded.FitnessCenter, "bag" to Icons.Rounded.LocalMall, "movie" to Icons.Rounded.Movie, "gift" to Icons.Rounded.CardGiftcard,
        "school" to Icons.Rounded.School, "child" to Icons.Rounded.ChildCare, "pets" to Icons.Rounded.Pets, "cleaning" to Icons.Rounded.CleaningServices,
        "savings" to Icons.Rounded.Savings, "bank" to Icons.Rounded.AccountBalance, "work" to Icons.Rounded.Work, "add_card" to Icons.Rounded.AddCard,
        "store" to Icons.Rounded.Storefront, "receipt" to Icons.Rounded.ReceiptLong, "handshake" to Icons.Rounded.Handshake, "trend" to Icons.Rounded.TrendingUp,
    )

    fun of(name: String?): ImageVector = all[name] ?: Icons.Rounded.Category

    fun account(type: AccountType): ImageVector = when (type) {
        AccountType.CASH -> Icons.Rounded.Payments
        AccountType.BANK -> Icons.Rounded.AccountBalance
        AccountType.CARD -> Icons.Rounded.CreditCard
        AccountType.EWALLET -> Icons.Rounded.AccountBalanceWallet
        AccountType.SAVINGS -> Icons.Rounded.Savings
        AccountType.LOAN -> Icons.Rounded.Handshake
        AccountType.INVESTMENT, AccountType.RETIREMENT -> Icons.Rounded.TrendingUp
        AccountType.CRYPTO -> Icons.Rounded.CurrencyBitcoin
        AccountType.PROPERTY -> Icons.Rounded.RealEstateAgent
    }
}
