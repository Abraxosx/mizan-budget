package app.mizan.budget.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import app.mizan.budget.security.DatabaseKey
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    version = MizanDatabase.VERSION,
    exportSchema = true,
    entities = [
        AccountEntity::class, CategoryEntity::class, TagEntity::class, TransactionEntity::class, SplitEntity::class, TransactionTagEntity::class,
        AuditEntity::class, ReceiptEntity::class, BudgetEntity::class, BudgetAdjustmentEntity::class, GoalEntity::class, GoalContributionEntity::class,
        DebtEntity::class, RecurringEntity::class, QuickShortcutEntity::class, IouEntity::class, RuleEntity::class, TripEntity::class, InvoiceEntity::class,
        PlannedPurchaseEntity::class, FxRateEntity::class, ImportMappingEntity::class, SuggestionEntity::class,
        ShoppingListEntity::class, ShoppingItemEntity::class, AllocationEntity::class, FamilyGroupEntity::class, FamilyEventEntity::class, FamilyMemberEntity::class,
        FamilyTransactionEntity::class, FamilyContributionEntity::class, FamilyGoalEntity::class, FamilyBudgetEntity::class, FamilyBudgetAlertEntity::class, OutboxEntity::class,
        HoldingEntity::class, AssetDayEntity::class, SplitGroupEntity::class, SplitCostEntity::class, LoyaltyCardEntity::class, ChangeLogEntity::class,
        InstallmentEntity::class, SavingsCircleEntity::class, OutingEntity::class, OutingItemEntity::class, OutingParticipantEntity::class, OutingPaymentEntity::class,
        SubscriptionEntity::class, RecurringPriceEntity::class, ReceiptTextEntity::class, GiftUseEntity::class, IdItemEntity::class, SharedSpaceEntity::class, SharedValueEntity::class,
        CustomThemeEntity::class, ItemStyleEntity::class, EntryLinkEntity::class, AttachmentEntity::class, OcrWordEntity::class, UndoStepEntity::class,
        DebtPaymentEntity::class, AssetTradeEntity::class, AssetMarketEntity::class, AssetPriceEntity::class, AssetWatchEntity::class,
    ],
)
@TypeConverters(Converters::class)
abstract class MizanDatabase : RoomDatabase() {
    abstract fun ledger(): LedgerDao
    abstract fun planning(): PlanningDao
    abstract fun fx(): FxDao
    abstract fun modules(): ModulesDao
    abstract fun wealth(): WealthDao
    abstract fun together(): TogetherDao
    abstract fun sharing(): ShareDao
    abstract fun looks(): LooksDao
    abstract fun links(): LinksDao
    abstract fun outbox(): OutboxDao
    abstract fun documents(): app.mizan.budget.vault.IdDao

    companion object {
        const val VERSION = 16
        const val FILE = "mizan.db"

        /**
         * One entry per schema step. MigrationTest fails the build when [VERSION] goes up without a
         * matching migration, and there is deliberately no destructive fallback.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(ModulesMigration, WealthMigration, SavingsMigration, DebtMigration, ShortcutsMigration, TogetherMigration, ShareMigration, PagesMigration, VaultMigration, LooksMigration, LinksMigration, AccountsAndFood, LoansAndCoins, FamiliesAndReports, OtherCurrencies)

        /** Parents first, so a restore never trips a foreign key. */
        val TABLES = listOf(
            "accounts", "categories", "tags", "transactions", "splits", "transaction_tags", "audit_log", "receipts",
            "budgets", "budget_adjustments", "goals", "goal_contributions", "debts", "recurring", "quick_shortcuts", "ious",
            "rules", "trips", "invoices", "planned_purchases", "fx_rates", "import_mappings", "suggestions",
            "shopping_lists", "shopping_items", "category_allocations", "family_groups", "family_events", "family_members", "family_transactions", "family_contributions",
            "family_goals", "family_budgets", "family_budget_alerts",
            "holdings", "asset_days", "split_groups", "split_costs", "loyalty_gift_cards", "gift_card_uses", "change_log",
            "installments", "savings_circles", "outings", "outing_items", "outing_participants", "outing_payments",
            "subscriptions", "recurring_prices", "receipt_ocr_index", "id_vault_items", "shared_spaces", "shared_values",
            "custom_themes", "item_styles", "entry_links", "attachments", "ocr_words", "undo_log",
            "debt_payments", "asset_trades", "asset_market", "asset_prices", "asset_watch", "outbox",
        )

        /** Names that tables had in older backups. */
        val RENAMED = mapOf("templates" to "quick_shortcuts", "loyalty_cards" to "loyalty_gift_cards")

        fun open(context: Context, key: DatabaseKey): MizanDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, MizanDatabase::class.java, FILE)
                .openHelperFactory(SupportOpenHelperFactory(key.passphrase()))
                .addMigrations(*MIGRATIONS)
                .build()
        }
    }
}
