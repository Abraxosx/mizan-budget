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
        DebtEntity::class, RecurringEntity::class, TemplateEntity::class, IouEntity::class, RuleEntity::class, TripEntity::class, InvoiceEntity::class,
        PlannedPurchaseEntity::class, FxRateEntity::class, ImportMappingEntity::class, SuggestionEntity::class,
    ],
)
@TypeConverters(Converters::class)
abstract class MizanDatabase : RoomDatabase() {
    abstract fun ledger(): LedgerDao
    abstract fun planning(): PlanningDao
    abstract fun fx(): FxDao

    companion object {
        const val VERSION = 1
        const val FILE = "mizan.db"

        /**
         * One entry per schema step. MigrationTest fails the build when [VERSION] goes up without a
         * matching migration, and there is deliberately no destructive fallback.
         */
        val MIGRATIONS: Array<Migration> = arrayOf()

        /** Parents first, so a restore never trips a foreign key. */
        val TABLES = listOf(
            "accounts", "categories", "tags", "transactions", "splits", "transaction_tags", "audit_log", "receipts",
            "budgets", "budget_adjustments", "goals", "goal_contributions", "debts", "recurring", "templates", "ious",
            "rules", "trips", "invoices", "planned_purchases", "fx_rates", "import_mappings", "suggestions",
        )

        fun open(context: Context, key: DatabaseKey): MizanDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, MizanDatabase::class.java, FILE)
                .openHelperFactory(SupportOpenHelperFactory(key.passphrase()))
                .addMigrations(*MIGRATIONS)
                .build()
        }
    }
}
