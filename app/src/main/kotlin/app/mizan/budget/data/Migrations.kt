package app.mizan.budget.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Version 2 adds shopping lists, category buckets, savings marks and the family space. Nothing existing is rewritten. */
object ModulesMigration : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) = STATEMENTS.forEach(db::execSQL)

    private val STATEMENTS = listOf(
        "ALTER TABLE `accounts` ADD COLUMN `savings` INTEGER NOT NULL DEFAULT 0",
        "UPDATE `accounts` SET `savings` = 1 WHERE `type` = 'SAVINGS'",
        "ALTER TABLE `goals` ADD COLUMN `accountId` INTEGER",
        "CREATE TABLE IF NOT EXISTS `shopping_lists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `categoryId` INTEGER, `sort` TEXT NOT NULL, `familyId` TEXT, `sharedId` TEXT, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)",
        "CREATE INDEX IF NOT EXISTS `index_shopping_lists_categoryId` ON `shopping_lists` (`categoryId`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_shopping_lists_sharedId` ON `shopping_lists` (`sharedId`)",
        "CREATE TABLE IF NOT EXISTS `shopping_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `listId` INTEGER, `name` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `unit` TEXT NOT NULL, `price` INTEGER, `categoryId` INTEGER, `urgent` INTEGER NOT NULL, `note` TEXT NOT NULL, `checked` INTEGER NOT NULL, `favorite` INTEGER NOT NULL, `boughtOn` TEXT, `sharedId` TEXT, FOREIGN KEY(`listId`) REFERENCES `shopping_lists`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)",
        "CREATE INDEX IF NOT EXISTS `index_shopping_items_listId_boughtOn` ON `shopping_items` (`listId`, `boughtOn`)",
        "CREATE INDEX IF NOT EXISTS `index_shopping_items_categoryId` ON `shopping_items` (`categoryId`)",
        "CREATE INDEX IF NOT EXISTS `index_shopping_items_name` ON `shopping_items` (`name`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_shopping_items_sharedId` ON `shopping_items` (`sharedId`)",
        "CREATE TABLE IF NOT EXISTS `category_allocations` (`categoryId` INTEGER NOT NULL, `periodStart` TEXT NOT NULL, `amount` INTEGER NOT NULL, `moved` INTEGER NOT NULL, `rollover` INTEGER NOT NULL, PRIMARY KEY(`categoryId`, `periodStart`), FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS `family_groups` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `currency` TEXT NOT NULL, `founder` TEXT NOT NULL, `myId` TEXT NOT NULL, `secrets` TEXT NOT NULL, `service` TEXT NOT NULL, `cursor` INTEGER NOT NULL, `lastSync` INTEGER NOT NULL, `demo` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `family_events` (`id` TEXT NOT NULL, `familyId` TEXT NOT NULL, `author` TEXT NOT NULL, `seq` INTEGER NOT NULL, `clock` INTEGER NOT NULL, `body` TEXT NOT NULL, `packet` TEXT NOT NULL, `sent` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`familyId`) REFERENCES `family_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_family_events_familyId_author_seq` ON `family_events` (`familyId`, `author`, `seq`)",
        "CREATE TABLE IF NOT EXISTS `family_members` (`familyId` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `role` TEXT NOT NULL, `signKey` TEXT NOT NULL, `boxKey` TEXT NOT NULL, `allowance` INTEGER, `agreedBps` INTEGER, `active` INTEGER NOT NULL, PRIMARY KEY(`familyId`, `id`), FOREIGN KEY(`familyId`) REFERENCES `family_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS `family_transactions` (`familyId` TEXT NOT NULL, `id` TEXT NOT NULL, `author` TEXT NOT NULL, `kind` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL, `category` TEXT NOT NULL, `subcategory` TEXT NOT NULL, `title` TEXT NOT NULL, `paidBy` TEXT NOT NULL, `ownMoney` INTEGER NOT NULL, `childId` TEXT, `at` INTEGER NOT NULL, PRIMARY KEY(`familyId`, `id`), FOREIGN KEY(`familyId`) REFERENCES `family_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE INDEX IF NOT EXISTS `index_family_transactions_familyId_date` ON `family_transactions` (`familyId`, `date`)",
        "CREATE TABLE IF NOT EXISTS `family_contributions` (`familyId` TEXT NOT NULL, `id` TEXT NOT NULL, `author` TEXT NOT NULL, `memberId` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL, `goalId` TEXT, `note` TEXT NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`familyId`, `id`), FOREIGN KEY(`familyId`) REFERENCES `family_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE INDEX IF NOT EXISTS `index_family_contributions_familyId_date` ON `family_contributions` (`familyId`, `date`)",
        "CREATE TABLE IF NOT EXISTS `family_goals` (`familyId` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `target` INTEGER NOT NULL, `due` TEXT, `childVisible` INTEGER NOT NULL, PRIMARY KEY(`familyId`, `id`), FOREIGN KEY(`familyId`) REFERENCES `family_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS `family_budgets` (`familyId` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `limitAmount` INTEGER NOT NULL, `warnBps` INTEGER NOT NULL, `childVisible` INTEGER NOT NULL, PRIMARY KEY(`familyId`, `id`), FOREIGN KEY(`familyId`) REFERENCES `family_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS `family_budget_alerts` (`familyId` TEXT NOT NULL, `budgetId` TEXT NOT NULL, `month` TEXT NOT NULL, `level` TEXT NOT NULL, `at` INTEGER NOT NULL, `shown` INTEGER NOT NULL, PRIMARY KEY(`familyId`, `budgetId`, `month`, `level`), FOREIGN KEY(`familyId`) REFERENCES `family_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
    )
}

/** Version 3 adds holdings with their daily value, shared costs and shop cards. Nothing existing is touched. */
object WealthMigration : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) = STATEMENTS.forEach(db::execSQL)

    private val STATEMENTS = listOf(
        "CREATE TABLE IF NOT EXISTS `holdings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `accountId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `symbol` TEXT NOT NULL, `name` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `cost` INTEGER, `booked` INTEGER NOT NULL, `price` INTEGER NOT NULL, `priceCurrency` TEXT NOT NULL, `priceAt` INTEGER NOT NULL, `priceBefore` INTEGER NOT NULL, `karat` INTEGER NOT NULL, `source` TEXT NOT NULL, `checkedAt` INTEGER NOT NULL, FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE INDEX IF NOT EXISTS `index_holdings_accountId` ON `holdings` (`accountId`)",
        "CREATE TABLE IF NOT EXISTS `asset_days` (`accountId` INTEGER NOT NULL, `day` TEXT NOT NULL, `value` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `day`), FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS `split_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `currency` TEXT NOT NULL, `members` TEXT NOT NULL, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `split_costs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `groupId` INTEGER NOT NULL, `title` TEXT NOT NULL, `amount` INTEGER NOT NULL, `paidBy` INTEGER NOT NULL, `shares` TEXT NOT NULL, `exact` INTEGER NOT NULL, `date` TEXT NOT NULL, `settlement` INTEGER NOT NULL, `transactionId` INTEGER, FOREIGN KEY(`groupId`) REFERENCES `split_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        "CREATE INDEX IF NOT EXISTS `index_split_costs_groupId` ON `split_costs` (`groupId`)",
        "CREATE TABLE IF NOT EXISTS `loyalty_cards` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `code` TEXT NOT NULL, `format` TEXT NOT NULL, `color` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
    )
}

/** Version 4 ties what went into a goal to the transfer that brought it. Nothing existing is touched. */
object SavingsMigration : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE `goal_contributions` ADD COLUMN `transferGroup` TEXT")
}

/** Version 5 remembers how large a debt once was, so that its way down can be shown. What is owed today is where that begins. */
object DebtMigration : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `debts` ADD COLUMN `original` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE `debts` SET `original` = `balance`")
    }
}

/**
 * Version 6 turns templates into shortcuts that carry their currency and a note and remember how often they were used,
 * gives goals and bills a note, and keeps a log of what the assistant changed. Every template is taken over.
 */
object ShortcutsMigration : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) = STATEMENTS.forEach(db::execSQL)

    private val STATEMENTS = listOf(
        "CREATE TABLE IF NOT EXISTS `quick_shortcuts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER, `currency` TEXT NOT NULL DEFAULT '', `accountId` INTEGER, `toAccountId` INTEGER, `goalId` INTEGER, " +
            "`categoryId` INTEGER, `payee` TEXT NOT NULL DEFAULT '', `note` TEXT NOT NULL DEFAULT '', `pinned` INTEGER NOT NULL DEFAULT 1, `suggested` INTEGER NOT NULL DEFAULT 0, `dismissed` INTEGER NOT NULL DEFAULT 0, `uses` INTEGER NOT NULL DEFAULT 0, " +
            "`lastUsedAt` INTEGER NOT NULL DEFAULT 0, `sortOrder` INTEGER NOT NULL DEFAULT 0)",
        "INSERT INTO `quick_shortcuts` (`id`, `name`, `type`, `amount`, `currency`, `accountId`, `categoryId`, `payee`, `pinned`, `sortOrder`) " +
            "SELECT t.`id`, t.`name`, t.`type`, t.`amount`, COALESCE((SELECT a.`currency` FROM `accounts` a WHERE a.`id` = t.`accountId`), ''), t.`accountId`, t.`categoryId`, t.`payee`, t.`pinned`, t.`id` FROM `templates` t",
        "DROP TABLE `templates`",
        "ALTER TABLE `goal_contributions` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `recurring` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''",
        "CREATE TABLE IF NOT EXISTS `change_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `batch` TEXT NOT NULL, `atUtcMillis` INTEGER NOT NULL, `title` TEXT NOT NULL, `field` TEXT NOT NULL, `oldValue` TEXT NOT NULL, `newValue` TEXT NOT NULL, `undone` INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX IF NOT EXISTS `index_change_log_atUtcMillis` ON `change_log` (`atUtcMillis`)",
    )
}

/** Version 7 adds installments, savings circles and shared bills. Nothing existing is touched. */
object TogetherMigration : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) = STATEMENTS.forEach(db::execSQL)

    private val STATEMENTS = listOf(
        "CREATE TABLE IF NOT EXISTS `installments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `total` INTEGER NOT NULL, `count` INTEGER NOT NULL, `paid` INTEGER NOT NULL, `frequency` TEXT NOT NULL, `every` INTEGER NOT NULL, " +
            "`firstDue` TEXT NOT NULL, `accountId` INTEGER NOT NULL, `categoryId` INTEGER, `note` TEXT NOT NULL, `remind` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `savings_circles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `share` INTEGER NOT NULL, `members` INTEGER NOT NULL, `turn` INTEGER NOT NULL, `paid` INTEGER NOT NULL, `received` INTEGER NOT NULL, " +
            "`frequency` TEXT NOT NULL, `every` INTEGER NOT NULL, `firstDue` TEXT NOT NULL, `accountId` INTEGER NOT NULL, `note` TEXT NOT NULL, `remind` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `outings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `date` TEXT NOT NULL, `currency` TEXT NOT NULL, `tax` INTEGER NOT NULL, `service` INTEGER NOT NULL, `payer` INTEGER NOT NULL, `note` TEXT NOT NULL, " +
            "`transactionId` INTEGER, `createdAt` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_outings_date` ON `outings` (`date`)",
        "CREATE TABLE IF NOT EXISTS `outing_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `outingId` INTEGER NOT NULL, `place` INTEGER NOT NULL, `name` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `price` INTEGER NOT NULL, `eaters` TEXT NOT NULL, " +
            "FOREIGN KEY(`outingId`) REFERENCES `outings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_outing_items_outingId` ON `outing_items` (`outingId`)",
        "CREATE TABLE IF NOT EXISTS `outing_participants` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `outingId` INTEGER NOT NULL, `place` INTEGER NOT NULL, `name` TEXT NOT NULL, `paid` INTEGER NOT NULL, `paidEntry` INTEGER, " +
            "FOREIGN KEY(`outingId`) REFERENCES `outings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_outing_participants_outingId` ON `outing_participants` (`outingId`)",
    )
}

/** Version 8 lets a limit be a percentage of the income. Every limit there is stays a fixed amount. */
object ShareMigration : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE `budgets` ADD COLUMN `shareBps` INTEGER")
}

/** Version 9 gives receipts several pages and lets a shared bill keep its photo. */
object PagesMigration : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `receipts` ADD COLUMN `page` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `receipts` ADD COLUMN `outingId` INTEGER")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receipts_outingId` ON `receipts` (`outingId`)")
    }
}

/**
 * Version 10: subscriptions with their prices, the text of receipts, gift cards, the IDs vault, bills with tips and discounts that any
 * number of people paid, and what is shared over the internet. Nothing that exists is lost; the shop cards move into a new table.
 */
/** Themes of one's own, and colours for single things. */
object LooksMigration : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `custom_themes` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `code` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `changedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `item_styles` (`kind` TEXT NOT NULL, `refId` INTEGER NOT NULL, `style` TEXT NOT NULL, PRIMARY KEY(`kind`, `refId`))")
    }
}

object LinksMigration : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) = listOf(
        "CREATE TABLE IF NOT EXISTS `entry_links` (`transactionId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `refId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, PRIMARY KEY(`transactionId`), FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_entry_links_kind_refId` ON `entry_links` (`kind`, `refId`)",
        "CREATE TABLE IF NOT EXISTS `attachments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, `refId` INTEGER NOT NULL, `name` TEXT NOT NULL, `mime` TEXT NOT NULL, `file` TEXT NOT NULL, `bytes` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_attachments_kind_refId` ON `attachments` (`kind`, `refId`)",
        "CREATE TABLE IF NOT EXISTS `ocr_words` (`wrong` TEXT NOT NULL, `right` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`wrong`))",
        "CREATE TABLE IF NOT EXISTS `undo_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `atUtcMillis` INTEGER NOT NULL, `title` TEXT NOT NULL, `detail` TEXT NOT NULL, `payload` TEXT NOT NULL, `undone` INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX IF NOT EXISTS `index_undo_log_atUtcMillis` ON `undo_log` (`atUtcMillis`)",
        "ALTER TABLE `subscriptions` ADD COLUMN `lastUsed` TEXT",
        "ALTER TABLE `recurring` ADD COLUMN `averaging` INTEGER NOT NULL DEFAULT 0",
    ).forEach(db::execSQL)
}

object VaultMigration : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) = STATEMENTS.forEach(db::execSQL)

    private val STATEMENTS = listOf(
        "ALTER TABLE `receipts` ADD COLUMN `textId` INTEGER",
        "ALTER TABLE `split_groups` ADD COLUMN `ratios` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `split_groups` ADD COLUMN `cap` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `split_groups` ADD COLUMN `uids` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `split_groups` ADD COLUMN `spaceId` TEXT",
        "ALTER TABLE `split_costs` ADD COLUMN `foreignAmount` INTEGER",
        "ALTER TABLE `split_costs` ADD COLUMN `foreignCurrency` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `split_costs` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''",
        "CREATE TABLE IF NOT EXISTS `loyalty_gift_cards` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `code` TEXT NOT NULL, `format` TEXT NOT NULL, `color` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `gift` INTEGER NOT NULL DEFAULT 0, `balance` INTEGER, `currency` TEXT NOT NULL DEFAULT '', `points` INTEGER, `expires` TEXT, `front` TEXT, `back` TEXT, `archived` INTEGER NOT NULL DEFAULT 0)",
        "INSERT INTO `loyalty_gift_cards` (`id`, `name`, `code`, `format`, `color`, `note`, `createdAt`) SELECT `id`, `name`, `code`, `format`, `color`, `note`, `createdAt` FROM `loyalty_cards`",
        "ALTER TABLE `outings` ADD COLUMN `tip` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `outings` ADD COLUMN `fees` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `outings` ADD COLUMN `discount` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `outings` ADD COLUMN `roundTo` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `outings` ADD COLUMN `cap` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `outings` ADD COLUMN `printed` INTEGER",
        "ALTER TABLE `outings` ADD COLUMN `spaceId` TEXT",
        "ALTER TABLE `outing_items` ADD COLUMN `mode` TEXT NOT NULL DEFAULT 'EQUAL'",
        "ALTER TABLE `outing_items` ADD COLUMN `parts` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `outing_items` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `outing_participants` ADD COLUMN `tags` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `outing_participants` ADD COLUMN `fixed` INTEGER",
        "ALTER TABLE `outing_participants` ADD COLUMN `put` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `outing_participants` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''",
        "CREATE TABLE IF NOT EXISTS `outing_payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `outingId` INTEGER NOT NULL, `fromPlace` INTEGER NOT NULL, `toPlace` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL, `entry` INTEGER, `uid` TEXT NOT NULL, FOREIGN KEY(`outingId`) REFERENCES `outings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_outing_payments_outingId` ON `outing_payments` (`outingId`)",
        "CREATE TABLE IF NOT EXISTS `subscriptions` (`recurringId` INTEGER NOT NULL, `preset` TEXT NOT NULL, `trialEnds` TEXT, `pausedOn` TEXT, `remindDays` INTEGER NOT NULL, PRIMARY KEY(`recurringId`), FOREIGN KEY(`recurringId`) REFERENCES `recurring`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS `recurring_prices` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `recurringId` INTEGER NOT NULL, `date` TEXT NOT NULL, `amount` INTEGER NOT NULL, FOREIGN KEY(`recurringId`) REFERENCES `recurring`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_recurring_prices_recurringId_date` ON `recurring_prices` (`recurringId`, `date`)",
        "CREATE TABLE IF NOT EXISTS `receipt_ocr_index` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `transactionId` INTEGER, `merchant` TEXT NOT NULL, `date` TEXT NOT NULL, `amount` INTEGER, `currency` TEXT NOT NULL, `note` TEXT NOT NULL, `text` TEXT NOT NULL, `warrantyUntil` TEXT, `createdAt` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_receipt_ocr_index_transactionId` ON `receipt_ocr_index` (`transactionId`)",
        "CREATE INDEX IF NOT EXISTS `index_receipt_ocr_index_date` ON `receipt_ocr_index` (`date`)",
        "CREATE TABLE IF NOT EXISTS `gift_card_uses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cardId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL, `note` TEXT NOT NULL, FOREIGN KEY(`cardId`) REFERENCES `loyalty_gift_cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_gift_card_uses_cardId` ON `gift_card_uses` (`cardId`)",
        "CREATE TABLE IF NOT EXISTS `id_vault_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, `expires` TEXT, `sealed` TEXT NOT NULL, `front` TEXT, `back` TEXT, `remind` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `shared_spaces` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `localId` INTEGER NOT NULL, `myPerson` TEXT NOT NULL, `owner` INTEGER NOT NULL, `secrets` TEXT NOT NULL, `cursor` INTEGER NOT NULL, `lastSync` INTEGER NOT NULL, `state` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_shared_spaces_kind_localId` ON `shared_spaces` (`kind`, `localId`)",
        "CREATE TABLE IF NOT EXISTS `shared_values` (`spaceId` TEXT NOT NULL, `key` TEXT NOT NULL, `value` TEXT, `clock` INTEGER NOT NULL, `author` TEXT NOT NULL, `sent` INTEGER NOT NULL, PRIMARY KEY(`spaceId`, `key`), FOREIGN KEY(`spaceId`) REFERENCES `shared_spaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "DROP TABLE `loyalty_cards`",
        "INSERT INTO `subscriptions` (`recurringId`, `preset`, `trialEnds`, `pausedOn`, `remindDays`) SELECT `id`, '', NULL, NULL, 2 FROM `recurring` WHERE `subscription` = 1",
        "INSERT INTO `recurring_prices` (`recurringId`, `date`, `amount`) SELECT `id`, `anchor`, `amount` FROM `recurring` WHERE `type` = 'EXPENSE'",
    )
}

/**
 * Version 13: every account knows since when its starting balance counts, subscriptions have an end and several reminders,
 * and "Snacks and sweets" moves from Groceries to Food. Only the parent of that one category changes, so every entry, limit and
 * shortcut that uses it stays as it is.
 */
object AccountsAndFood : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `openedOn` TEXT")
        db.execSQL("ALTER TABLE `subscriptions` ADD COLUMN `endsOn` TEXT")
        db.execSQL("ALTER TABLE `subscriptions` ADD COLUMN `reminders` TEXT NOT NULL DEFAULT ''")
        tidy(db)
    }

    /** Also needed for a copy that was made by an older version: its accounts arrive without the day. */
    fun tidy(db: SupportSQLiteDatabase) {
        if (db.query("SELECT 1 FROM accounts WHERE openedOn IS NULL LIMIT 1").use { !it.moveToFirst() }) return
        STATEMENTS.forEach(db::execSQL)
    }

    private const val TOP = "parentId IS NULL AND kind = 'EXPENSE' AND deletedAt IS NULL"
    private const val FOOD = "SELECT id FROM categories WHERE name = 'Food' AND $TOP"
    private const val SNACKS = "SELECT id FROM categories WHERE name = 'Snacks and sweets' AND deletedAt IS NULL AND parentId IN (SELECT id FROM categories WHERE name = 'Groceries' AND $TOP)"
    private val STATEMENTS = listOf(
        "UPDATE accounts SET openedOn = MIN(date('now', 'localtime'), IFNULL((SELECT MIN(t.date) FROM transactions t WHERE t.accountId = accounts.id AND t.deletedAt IS NULL), '9999-12-31')) WHERE openedOn IS NULL",
        // The group for eating out becomes Food, unless somebody has a Food of their own.
        "UPDATE budgets SET name = 'Food' WHERE name = 'Dining' AND NOT EXISTS ($FOOD)",
        "UPDATE categories SET name = 'Food' WHERE name = 'Dining' AND $TOP AND NOT EXISTS ($FOOD)",
        "INSERT INTO categories (parentId, name, kind, bucket, icon, color, includeInStats, includeInSafeToSpend, archived, sortOrder, pinned) SELECT NULL, 'Food', 'EXPENSE', 'WANTS', 'restaurant', -3905476, 1, 1, 0, IFNULL((SELECT MAX(sortOrder) + 1 FROM categories WHERE parentId IS NULL), 0), 0 WHERE EXISTS ($SNACKS) AND NOT EXISTS ($FOOD)",
        "UPDATE categories SET color = (SELECT color FROM categories WHERE id = ($FOOD LIMIT 1)), sortOrder = 90, parentId = ($FOOD LIMIT 1) WHERE id IN ($SNACKS)",
    )
}

/**
 * Version 14: prices in any currency, debts in both directions with their payments, and everything the page of investments keeps.
 * Subscriptions that were switched off only because their end stood before the next payment run again until that end.
 */
object LoansAndCoins : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) = STATEMENTS.forEach(db::execSQL)

    private val STATEMENTS = listOf(
        "ALTER TABLE `recurring` ADD COLUMN `foreignAmount` INTEGER",
        "ALTER TABLE `recurring` ADD COLUMN `foreignCurrency` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `installments` ADD COLUMN `foreignAmount` INTEGER",
        "ALTER TABLE `installments` ADD COLUMN `foreignCurrency` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `savings_circles` ADD COLUMN `foreignAmount` INTEGER",
        "ALTER TABLE `savings_circles` ADD COLUMN `foreignCurrency` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `goals` ADD COLUMN `foreignAmount` INTEGER",
        "ALTER TABLE `goals` ADD COLUMN `foreignCurrency` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `debts` ADD COLUMN `lent` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `debts` ADD COLUMN `currency` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `debts` ADD COLUMN `openedOn` TEXT",
        "ALTER TABLE `debts` ADD COLUMN `nextDue` TEXT",
        "ALTER TABLE `debts` ADD COLUMN `dueDay` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `debts` ADD COLUMN `payAccountId` INTEGER",
        "ALTER TABLE `debts` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''",
        "CREATE TABLE IF NOT EXISTS `debt_payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `debtId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL, `due` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`debtId`) REFERENCES `debts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_debt_payments_debtId` ON `debt_payments` (`debtId`)",
        "CREATE TABLE IF NOT EXISTS `asset_trades` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `accountId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `symbol` TEXT NOT NULL, `name` TEXT NOT NULL, `side` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `currency` TEXT NOT NULL, `realized` INTEGER, `date` TEXT NOT NULL, `note` TEXT NOT NULL, `transactionId` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_asset_trades_accountId` ON `asset_trades` (`accountId`)",
        "CREATE TABLE IF NOT EXISTS `asset_market` (`kind` TEXT NOT NULL, `symbol` TEXT NOT NULL, `price` INTEGER NOT NULL, `currency` TEXT NOT NULL, `day` INTEGER NOT NULL, `week` INTEGER NOT NULL, `month` INTEGER NOT NULL, `year` INTEGER NOT NULL, `high` INTEGER NOT NULL, `cap` INTEGER NOT NULL, `rank` INTEGER NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`kind`, `symbol`))",
        "CREATE TABLE IF NOT EXISTS `asset_prices` (`kind` TEXT NOT NULL, `symbol` TEXT NOT NULL, `day` TEXT NOT NULL, `price` INTEGER NOT NULL, `currency` TEXT NOT NULL, PRIMARY KEY(`kind`, `symbol`, `day`))",
        "CREATE TABLE IF NOT EXISTS `asset_watch` (`kind` TEXT NOT NULL, `symbol` TEXT NOT NULL, `name` TEXT NOT NULL, `above` INTEGER, `below` INTEGER, `told` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`kind`, `symbol`))",
        "UPDATE recurring SET active = 1 WHERE active = 0 AND subscription = 1 AND id IN (SELECT recurringId FROM subscriptions WHERE pausedOn IS NULL AND endsOn > date('now', 'localtime'))",
    )
}

/** Version 15: several families side by side, each with a look of its own, and the reports that wait for a connection. */
object FamiliesAndReports : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) = STATEMENTS.forEach(db::execSQL)

    private val STATEMENTS = listOf(
        "ALTER TABLE `family_groups` ADD COLUMN `opened` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `family_groups` ADD COLUMN `color` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `family_groups` ADD COLUMN `icon` TEXT NOT NULL DEFAULT ''",
        "UPDATE shopping_lists SET sharedId = 'mizan-kids:' || familyId WHERE sharedId = 'mizan-kids' AND familyId IS NOT NULL",
        // Subcategories that were brought back while their category stayed hidden, so nobody could see them.
        "UPDATE categories SET archived = 0 WHERE archived = 1 AND parentId IS NULL AND deletedAt IS NULL AND id IN (SELECT parentId FROM categories WHERE archived = 0 AND deletedAt IS NULL AND parentId IS NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `outbox` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `body` TEXT NOT NULL, `at` INTEGER NOT NULL, `tries` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))",
    )
}

/** Version 16: a payment remembers what it was worth in the currency of its plan, and at which rate. */
object OtherCurrencies : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `entry_links` ADD COLUMN `currency` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `entry_links` ADD COLUMN `rateNanos` INTEGER")
        db.execSQL("ALTER TABLE `entry_links` ADD COLUMN `rateUnit` TEXT NOT NULL DEFAULT ''")
    }
}
