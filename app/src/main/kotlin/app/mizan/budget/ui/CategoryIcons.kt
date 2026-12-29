package app.mizan.budget.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CarRepair
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Chair
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CurrencyBitcoin
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeliveryDining
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Egg
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.Fastfood
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.House
import androidx.compose.material.icons.rounded.Icecream
import androidx.compose.material.icons.rounded.KebabDining
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalCarWash
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.LocalMall
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Microwave
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.OilBarrel
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PedalBike
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Pool
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.RealEstateAgent
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.RiceBowl
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SetMeal
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SmokingRooms
import androidx.compose.material.icons.rounded.Soap
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.TireRepair
import androidx.compose.material.icons.rounded.Toll
import androidx.compose.material.icons.rounded.Toys
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Wifi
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
        "house" to Icons.Rounded.House, "leaf" to Icons.Rounded.Eco, "meat" to Icons.Rounded.KebabDining, "fish" to Icons.Rounded.SetMeal, "bakery" to Icons.Rounded.BakeryDining,
        "egg" to Icons.Rounded.Egg, "rice" to Icons.Rounded.RiceBowl, "drink" to Icons.Rounded.LocalDrink, "cake" to Icons.Rounded.Cake, "kitchen" to Icons.Rounded.Kitchen,
        "frozen" to Icons.Rounded.AcUnit, "fastfood" to Icons.Rounded.Fastfood, "delivery" to Icons.Rounded.DeliveryDining, "lunch" to Icons.Rounded.LunchDining, "icecream" to Icons.Rounded.Icecream,
        "smoke" to Icons.Rounded.SmokingRooms, "contract" to Icons.Rounded.RequestQuote, "parking" to Icons.Rounded.LocalParking, "key" to Icons.Rounded.Key, "shield" to Icons.Rounded.Shield,
        "build" to Icons.Rounded.Build, "repair" to Icons.Rounded.CarRepair, "handyman" to Icons.Rounded.Handyman, "oil" to Icons.Rounded.OilBarrel, "tire" to Icons.Rounded.TireRepair,
        "wash" to Icons.Rounded.LocalCarWash, "laundry" to Icons.Rounded.LocalLaundryService, "soap" to Icons.Rounded.Soap, "document" to Icons.Rounded.Description, "gavel" to Icons.Rounded.Gavel,
        "toll" to Icons.Rounded.Toll, "ev" to Icons.Rounded.EvStation, "taxi" to Icons.Rounded.LocalTaxi, "train" to Icons.Rounded.Train, "bike" to Icons.Rounded.PedalBike,
        "sofa" to Icons.Rounded.Chair, "appliance" to Icons.Rounded.Microwave, "building" to Icons.Rounded.Apartment, "security" to Icons.Rounded.Security, "truck" to Icons.Rounded.LocalShipping,
        "power" to Icons.Rounded.Power, "water" to Icons.Rounded.WaterDrop, "flame" to Icons.Rounded.LocalFireDepartment, "heat" to Icons.Rounded.Thermostat, "wifi" to Icons.Rounded.Wifi,
        "tv" to Icons.Rounded.Tv, "delete" to Icons.Rounded.Delete, "bed" to Icons.Rounded.Bed, "bulb" to Icons.Rounded.Lightbulb, "pill" to Icons.Rounded.Medication,
        "tooth" to Icons.Rounded.Healing, "hospital" to Icons.Rounded.LocalHospital, "science" to Icons.Rounded.Science, "eye" to Icons.Rounded.Visibility, "toy" to Icons.Rounded.Toys,
        "clothes" to Icons.Rounded.Checkroom, "payments" to Icons.Rounded.Payments, "sport" to Icons.Rounded.SportsSoccer, "book" to Icons.Rounded.AutoStories, "edit" to Icons.Rounded.Edit,
        "laptop" to Icons.Rounded.Laptop, "person" to Icons.Rounded.Person, "shoe" to Icons.Rounded.Hiking, "diamond" to Icons.Rounded.Diamond, "watch" to Icons.Rounded.Watch,
        "care" to Icons.Rounded.Spa, "cut" to Icons.Rounded.ContentCut, "game" to Icons.Rounded.SportsEsports, "ticket" to Icons.Rounded.ConfirmationNumber, "celebration" to Icons.Rounded.Celebration,
        "palette" to Icons.Rounded.Palette, "park" to Icons.Rounded.Park, "subscription" to Icons.Rounded.Subscriptions, "music" to Icons.Rounded.MusicNote, "apps" to Icons.Rounded.Apps,
        "cloud" to Icons.Rounded.Cloud, "news" to Icons.Rounded.Newspaper, "pool" to Icons.Rounded.Pool, "flower" to Icons.Rounded.LocalFlorist, "heart" to Icons.Rounded.Favorite,
        "group" to Icons.Rounded.Group, "star" to Icons.Rounded.Star, "clock" to Icons.Rounded.Schedule, "percent" to Icons.Rounded.Percent, "exchange" to Icons.Rounded.CurrencyExchange,
        "campaign" to Icons.Rounded.Campaign, "card" to Icons.Rounded.CreditCard,
        "send" to Icons.AutoMirrored.Rounded.Send, "undo" to Icons.AutoMirrored.Rounded.Undo,
    )

    fun has(name: String): Boolean = name in all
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
