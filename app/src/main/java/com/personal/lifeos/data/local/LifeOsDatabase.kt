package com.personal.lifeos.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.personal.lifeos.work.JdihChunkEntity
import com.personal.lifeos.work.JdihDocumentEntity
import com.personal.lifeos.work.NotionSyncLinkEntity
import com.personal.lifeos.work.WorkAiMessageEntity
import com.personal.lifeos.work.WorkDao
import com.personal.lifeos.work.WorkEmployeeEntity

@Database(
    entities = [
        WalletEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        TodoEntity::class,
        ReminderEntity::class,
        SkippedNotificationEntity::class,
        WorkoutTemplateEntity::class,
        WorkoutSessionEntity::class,
        WorkoutSetEntity::class,
        BodyMetricEntity::class,
        GymGoalEntity::class,
        DailyHealthSummaryEntity::class,
        WearableActivityEntity::class,
        ReceiptLineItemEntity::class,
        AiMessageEntity::class,
        ReceivableEntity::class,
        NoteEntity::class,
        MerchantRuleEntity::class,
        SavingGoalEntity::class,
        HabitEntity::class,
        HabitCompletionEntity::class,
        NutritionLogEntity::class,
        AiMemoryEntity::class,
        WorkEmployeeEntity::class,
        JdihDocumentEntity::class,
        JdihChunkEntity::class,
        NotionSyncLinkEntity::class,
        WorkAiMessageEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class LifeOsDatabase : RoomDatabase() {
    abstract fun financeDao(): FinanceDao
    abstract fun productivityDao(): ProductivityDao
    abstract fun gymDao(): GymDao
    abstract fun aiAndReceiptDao(): AiAndReceiptDao
    abstract fun workDao(): WorkDao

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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workout_templates` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `scheduledDaysCsv` TEXT NOT NULL,
                        `exercisesEncoded` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workout_sessions` (
                        `id` TEXT NOT NULL,
                        `templateId` TEXT,
                        `routineName` TEXT NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        `totalVolumeKg` REAL NOT NULL,
                        `totalSets` INTEGER NOT NULL,
                        `prCount` INTEGER NOT NULL,
                        `notes` TEXT NOT NULL,
                        `performedAtEpochMs` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sessions_performedAtEpochMs` ON `workout_sessions` (`performedAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workout_sets` (
                        `id` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `exerciseName` TEXT NOT NULL,
                        `setNumber` INTEGER NOT NULL,
                        `weightKg` REAL NOT NULL,
                        `reps` INTEGER NOT NULL,
                        `estimatedOneRmKg` REAL NOT NULL,
                        `isPersonalRecord` INTEGER NOT NULL,
                        `performedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`sessionId`) REFERENCES `workout_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sets_sessionId` ON `workout_sets` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sets_exerciseName` ON `workout_sets` (`exerciseName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sets_performedAtEpochMs` ON `workout_sets` (`performedAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `body_metrics` (
                        `id` TEXT NOT NULL,
                        `weightKg` REAL NOT NULL,
                        `bodyFatPercent` REAL,
                        `notes` TEXT NOT NULL,
                        `recordedAtEpochMs` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_body_metrics_recordedAtEpochMs` ON `body_metrics` (`recordedAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gym_goals` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `exerciseKey` TEXT NOT NULL,
                        `startValue` REAL NOT NULL,
                        `targetValue` REAL NOT NULL,
                        `currentValue` REAL NOT NULL,
                        `unit` TEXT NOT NULL,
                        `isAchieved` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_health_summaries` (
                        `dateIso` TEXT NOT NULL,
                        `steps` INTEGER NOT NULL,
                        `caloriesKcal` INTEGER NOT NULL,
                        `goalPercent` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`dateIso`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wearable_activities` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `sportType` TEXT NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `distanceMeters` REAL NOT NULL,
                        `caloriesKcal` INTEGER NOT NULL,
                        `avgHeartRateBpm` INTEGER,
                        `maxHeartRateBpm` INTEGER,
                        `startedAtEpochMs` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_wearable_activities_startedAtEpochMs` ON `wearable_activities` (`startedAtEpochMs`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `receipt_line_items` (
                        `id` TEXT NOT NULL,
                        `transactionId` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `unitPrice` INTEGER NOT NULL,
                        `subtotal` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_receipt_line_items_transactionId` ON `receipt_line_items` (`transactionId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_messages` (
                        `id` TEXT NOT NULL,
                        `isUser` INTEGER NOT NULL,
                        `content` TEXT NOT NULL,
                        `actionSummary` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_messages_createdAtEpochMs` ON `ai_messages` (`createdAtEpochMs`)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `daily_health_summaries` ADD COLUMN `distanceKm` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `daily_health_summaries` ADD COLUMN `sleepMinutes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `daily_health_summaries` ADD COLUMN `sleepScore` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `daily_health_summaries` ADD COLUMN `restingHrBpm` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `daily_health_summaries` ADD COLUMN `avgHrBpm` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `daily_health_summaries` ADD COLUMN `spo2Percent` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `daily_health_summaries` ADD COLUMN `stressScore` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `receivables` (
                        `id` TEXT NOT NULL,
                        `personName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `amount` INTEGER NOT NULL,
                        `sourceWalletId` TEXT NOT NULL,
                        `linkedTransactionId` TEXT,
                        `isSettled` INTEGER NOT NULL,
                        `settledWalletId` TEXT,
                        `settledAtEpochMs` INTEGER,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_isSettled` ON `receivables` (`isSettled`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_createdAtEpochMs` ON `receivables` (`createdAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notes` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `folder` TEXT NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_isPinned` ON `notes` (`isPinned`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_folder` ON `notes` (`folder`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_updatedAtEpochMs` ON `notes` (`updatedAtEpochMs`)")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `merchant_rules` (
                        `merchantPattern` TEXT NOT NULL,
                        `preferredCategoryId` TEXT NOT NULL,
                        `preferredType` TEXT NOT NULL,
                        `preferredTargetWalletId` TEXT,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`merchantPattern`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saving_goals` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `targetAmount` INTEGER NOT NULL,
                        `allocatedAmount` INTEGER NOT NULL,
                        `linkedWalletId` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `isDirtyForSync` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `habits` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `habit_completions` (
                        `id` TEXT NOT NULL,
                        `habitId` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `completedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_completions_habitId` ON `habit_completions` (`habitId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_completions_dateIso` ON `habit_completions` (`dateIso`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `nutrition_logs` (
                        `id` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `foodName` TEXT NOT NULL,
                        `caloriesKcal` INTEGER NOT NULL,
                        `proteinGrams` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_nutrition_logs_dateIso` ON `nutrition_logs` (`dateIso`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_nutrition_logs_createdAtEpochMs` ON `nutrition_logs` (`createdAtEpochMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_memories` (
                        `id` TEXT NOT NULL,
                        `fact` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_memories_createdAtEpochMs` ON `ai_memories` (`createdAtEpochMs`)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `work_employees` (
                        `id` TEXT NOT NULL,
                        `orderNo` INTEGER NOT NULL,
                        `nama` TEXT NOT NULL,
                        `kedudukan` TEXT NOT NULL,
                        `kategori` TEXT NOT NULL,
                        `rumpun` TEXT NOT NULL,
                        `tingkat` TEXT NOT NULL,
                        `kelUker` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `extraInfo` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_work_employees_nama` ON `work_employees` (`nama`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `jdih_documents` (
                        `id` TEXT NOT NULL,
                        `docType` TEXT NOT NULL,
                        `docNumber` TEXT NOT NULL,
                        `docYear` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `tags` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `fullText` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_jdih_documents_createdAtMs` ON `jdih_documents` (`createdAtMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `jdih_chunks` (
                        `id` TEXT NOT NULL,
                        `documentId` TEXT NOT NULL,
                        `chunkIndex` INTEGER NOT NULL,
                        `heading` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_jdih_chunks_documentId` ON `jdih_chunks` (`documentId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notion_sync_links` (
                        `id` TEXT NOT NULL,
                        `localTable` TEXT NOT NULL,
                        `localId` TEXT NOT NULL,
                        `notionPageId` TEXT NOT NULL,
                        `lastSyncedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notion_sync_links_notionPageId` ON `notion_sync_links` (`notionPageId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `work_ai_messages` (
                        `id` TEXT NOT NULL,
                        `isUser` INTEGER NOT NULL,
                        `content` TEXT NOT NULL,
                        `citationsSummary` TEXT NOT NULL,
                        `actionSummary` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_work_ai_messages_createdAtMs` ON `work_ai_messages` (`createdAtMs`)")
            }
        }

        fun getInstance(context: Context): LifeOsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LifeOsDatabase::class.java,
                    "life_os_offline.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }

        val DEFAULT_WORKOUT_TEMPLATES = listOf(
            WorkoutTemplateEntity(
                id = "tpl_push",
                name = "Push Day (Dada, Bahu, Tricep)",
                scheduledDaysCsv = "1,4",
                exercisesEncoded = TemplateExerciseCodec.encode(
                    listOf(
                        TemplateExerciseItem("Bench Press", 3, "8-10"),
                        TemplateExerciseItem("Incline Dumbbell Press", 3, "10-12"),
                        TemplateExerciseItem("Overhead Shoulder Press", 3, "8-10"),
                        TemplateExerciseItem("Lateral Raise", 3, "12-15"),
                        TemplateExerciseItem("Tricep Rope Pushdown", 3, "12-15")
                    )
                ),
                sortOrder = 1
            ),
            WorkoutTemplateEntity(
                id = "tpl_pull",
                name = "Pull Day (Punggung, Bicep)",
                scheduledDaysCsv = "2,5",
                exercisesEncoded = TemplateExerciseCodec.encode(
                    listOf(
                        TemplateExerciseItem("Lat Pulldown", 3, "8-12"),
                        TemplateExerciseItem("Seated Cable Row", 3, "10-12"),
                        TemplateExerciseItem("Face Pull", 3, "12-15"),
                        TemplateExerciseItem("Dumbbell Bicep Curl", 3, "10-12")
                    )
                ),
                sortOrder = 2
            ),
            WorkoutTemplateEntity(
                id = "tpl_legs",
                name = "Leg Day (Kaki, Core)",
                scheduledDaysCsv = "3,6",
                exercisesEncoded = TemplateExerciseCodec.encode(
                    listOf(
                        TemplateExerciseItem("Barbell Squat", 3, "6-10"),
                        TemplateExerciseItem("Romanian Deadlift", 3, "8-10"),
                        TemplateExerciseItem("Leg Press", 3, "10-12"),
                        TemplateExerciseItem("Standing Calf Raise", 3, "15")
                    )
                ),
                sortOrder = 3
            )
        )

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
            CategoryEntity("cat_subscription", "Langganan", TxType.EXPENSE, 800_000L, 3),
            CategoryEntity("cat_housing", "Kos & Tempat Tinggal", TxType.EXPENSE, 1_500_000L, 4),
            CategoryEntity("cat_laundry", "Laundry & Kebersihan", TxType.EXPENSE, 300_000L, 5),
            CategoryEntity("cat_personal_care", "Perawatan Diri", TxType.EXPENSE, 250_000L, 6),
            CategoryEntity("cat_health", "Kesehatan & Gym", TxType.EXPENSE, 400_000L, 7),
            CategoryEntity("cat_education", "Pendidikan & Kerja", TxType.EXPENSE, 400_000L, 8),
            CategoryEntity("cat_social", "Sosial & Hadiah", TxType.EXPENSE, 300_000L, 9),
            CategoryEntity("cat_investment", "Investasi & Tabungan", TxType.EXPENSE, 500_000L, 10),
            CategoryEntity("cat_income", "Gaji & Pemasukan", TxType.INCOME, 0L, 11),
            CategoryEntity("cat_transfer", "Transfer Internal", TxType.TRANSFER, 0L, 12)
        )
    }
}
