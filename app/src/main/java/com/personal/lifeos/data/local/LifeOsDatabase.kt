package com.personal.lifeos.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WalletEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        TodoEntity::class,
        ReminderEntity::class,
        SkippedNotificationEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class LifeOsDatabase : RoomDatabase() {
    abstract fun financeDao(): FinanceDao
    abstract fun productivityDao(): ProductivityDao

    companion object {
        @Volatile
        private var INSTANCE: LifeOsDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `todos` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `project` TEXT NOT NULL,
                        `priority` INTEGER NOT NULL,
                        `dueDateEpochMs` INTEGER,
                        `timeBlockStartEpochMs` INTEGER,
                        `timeBlockDurationMinutes` INTEGER NOT NULL,
                        `subtasksJson` TEXT NOT NULL,
                        `recurrence` TEXT NOT NULL,
                        `isCompleted` INTEGER NOT NULL,
                        `completedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_dueDateEpochMs` ON `todos` (`dueDateEpochMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_isCompleted` ON `todos` (`isCompleted`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_project` ON `todos` (`project`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reminders` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `triggerAtEpochMs` INTEGER NOT NULL,
                        `recurrence` TEXT NOT NULL,
                        `isHighPriorityAlarm` INTEGER NOT NULL,
                        `isBill` INTEGER NOT NULL,
                        `billAmount` INTEGER,
                        `billWalletId` TEXT,
                        `isCompleted` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_triggerAtEpochMs` ON `reminders` (`triggerAtEpochMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_isCompleted` ON `reminders` (`isCompleted`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_isBill` ON `reminders` (`isBill`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `skipped_notifications` (
                        `id` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `walletId` TEXT NOT NULL,
                        `walletName` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `detectedAmount` INTEGER,
                        `reason` TEXT NOT NULL,
                        `receivedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_skipped_notifications_receivedAtMs` ON `skipped_notifications` (`receivedAtMs`)")
            }
        }

        fun getInstance(context: Context): LifeOsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LifeOsDatabase::class.java,
                    "life_os_offline.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        val DEFAULT_WALLETS = listOf(
            WalletEntity("brimo", "BRImo", "BANK", 14_985_425L, "id.co.bri.brimo", 1),
            WalletEntity("mybca", "myBCA", "BANK", 717_078L, "com.bca.mybca.omni.android", 2),
            WalletEntity("jago", "Bank Jago", "BANK", 50_000L, "com.jago.digitalBanking", 3),
            WalletEntity("seabank", "SeaBank", "BANK", 5L, "id.co.bankbkemobile.digitalbank", 4),
            WalletEntity("wondr", "wondr", "BANK", 0L, "id.bni.wondr", 5),
            WalletEntity("gopay", "GoPay", "EWALLET", 8_160L, "com.gojek.gopay,com.gojek.app", 6),
            WalletEntity("ovo", "OVO", "EWALLET", 3_976L, "ovo.id", 7),
            WalletEntity("dana", "DANA", "EWALLET", 22_306L, "id.dana", 8),
            WalletEntity("cash", "Cash", "CASH", 0L, "", 9)
        )

        val DEFAULT_CATEGORIES = listOf(
            CategoryEntity("cat_food", "Makan & Minum", TxType.EXPENSE, 1_500_000L, 1),
            CategoryEntity("cat_transport", "Transportasi", TxType.EXPENSE, 500_000L, 2),
            CategoryEntity("cat_bills", "Tagihan & Utilitas", TxType.EXPENSE, 1_000_000L, 3),
            CategoryEntity("cat_shopping", "Belanja", TxType.EXPENSE, 750_000L, 4),
            CategoryEntity("cat_laundry", "Laundry & Kebersihan", TxType.EXPENSE, 300_000L, 5),
            CategoryEntity("cat_personal_care", "Perawatan Diri", TxType.EXPENSE, 250_000L, 6),
            CategoryEntity("cat_health", "Kesehatan & Gym", TxType.EXPENSE, 400_000L, 7),
            CategoryEntity("cat_entertainment", "Hiburan", TxType.EXPENSE, 400_000L, 8),
            CategoryEntity("cat_other", "Lainnya", TxType.EXPENSE, 300_000L, 9),
            CategoryEntity("cat_income", "Gaji & Pemasukan", TxType.INCOME, 0L, 10),
            CategoryEntity("cat_transfer", "Transfer Internal", TxType.TRANSFER, 0L, 11)
        )
    }
}
