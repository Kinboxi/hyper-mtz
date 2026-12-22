package com.resh.hypermtz

import com.resh.hypermtz.data.root.BackupManager
import com.resh.hypermtz.data.root.BackupSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRotationTest {

    @Test
    fun `never prunes baseline or manual backups`() {
        val snapshots = listOf(
            BackupSnapshot("initial_baseline", "Baseline", 1L, 100, isAuto = false, isBaseline = true),
            BackupSnapshot("manual_1", "Manual 1", 2L, 100, isAuto = false, isBaseline = false),
            BackupSnapshot("manual_2", "Manual 2", 3L, 100, isAuto = false, isBaseline = false),
            BackupSnapshot("auto_1", "Auto 1", 10L, 100, isAuto = true, isBaseline = false),
            BackupSnapshot("auto_2", "Auto 2", 20L, 100, isAuto = true, isBaseline = false),
            BackupSnapshot("auto_3", "Auto 3", 30L, 100, isAuto = true, isBaseline = false),
            BackupSnapshot("auto_4", "Auto 4", 40L, 100, isAuto = true, isBaseline = false),
            BackupSnapshot("auto_5", "Auto 5", 50L, 100, isAuto = true, isBaseline = false),
            BackupSnapshot("auto_6", "Auto 6", 60L, 100, isAuto = true, isBaseline = false),
            BackupSnapshot("auto_7", "Auto 7", 70L, 100, isAuto = true, isBaseline = false),
        )

        val pruned = BackupManager.selectBackupsToPrune(snapshots, maxAutoBackups = 5)
        assertEquals(listOf("auto_2", "auto_1"), pruned.map { it.id })
    }

    @Test
    fun `returns empty when auto backups within limit`() {
        val snapshots = (1..4).map {
            BackupSnapshot("auto_$it", "Auto $it", it * 10L, 100, isAuto = true, isBaseline = false)
        }
        assertTrue(BackupManager.selectBackupsToPrune(snapshots, maxAutoBackups = 5).isEmpty())
    }
}
