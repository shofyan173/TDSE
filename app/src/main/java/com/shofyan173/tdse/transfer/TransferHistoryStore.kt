package com.shofyan173.tdse.transfer

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

enum class TransferDirection { UPLOAD, DOWNLOAD }
enum class TransferState { QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED }

data class TransferRecord(
    val id: Long,
    val fileName: String,
    val direction: TransferDirection,
    val state: TransferState,
    val transferredBytes: Long,
    val totalBytes: Long,
    val updatedAt: Long,
    val error: String?,
    val remoteFileId: Int? = null,
    val sourcePath: String? = null,
    val mimeType: String? = null
)

/**
 * App-private persistent transfer ledger. It stores metadata only, never file
 * contents, Telegram credentials, OTPs, or session material.
 */
class TransferHistoryStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "tdse_transfer_history.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE transfers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                file_name TEXT NOT NULL,
                direction TEXT NOT NULL,
                state TEXT NOT NULL,
                transferred_bytes INTEGER NOT NULL DEFAULT 0,
                total_bytes INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                error TEXT,
                remote_file_id INTEGER,
                source_path TEXT,
                mime_type TEXT
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX transfers_updated_idx ON transfers(updated_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE transfers ADD COLUMN remote_file_id INTEGER")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE transfers ADD COLUMN source_path TEXT")
            db.execSQL("ALTER TABLE transfers ADD COLUMN mime_type TEXT")
        }
    }

    @Synchronized
    fun add(fileName: String, direction: TransferDirection, totalBytes: Long = 0L, remoteFileId: Int? = null): Long {
        val values = ContentValues().apply {
            put("file_name", fileName.take(255))
            put("direction", direction.name)
            put("state", TransferState.QUEUED.name)
            put("transferred_bytes", 0L)
            put("total_bytes", totalBytes.coerceAtLeast(0L))
            put("updated_at", System.currentTimeMillis())
            if (remoteFileId != null && remoteFileId > 0) put("remote_file_id", remoteFileId)
        }
        return writableDatabase.insertOrThrow("transfers", null, values)
    }

    @Synchronized
    fun updateRemoteFileId(id: Long, remoteFileId: Int?) {
        val values = ContentValues().apply {
            if (remoteFileId == null || remoteFileId <= 0) putNull("remote_file_id")
            else put("remote_file_id", remoteFileId)
        }
        writableDatabase.update("transfers", values, "id = ?", arrayOf(id.toString()))
    }


    @Synchronized
    fun updateUploadSource(id: Long, sourcePath: String?, mimeType: String?) {
        val values = ContentValues().apply {
            if (sourcePath.isNullOrBlank()) putNull("source_path") else put("source_path", sourcePath)
            if (mimeType.isNullOrBlank()) putNull("mime_type") else put("mime_type", mimeType)
        }
        writableDatabase.update("transfers", values, "id = ? AND direction = ?",
            arrayOf(id.toString(), TransferDirection.UPLOAD.name))
    }

    @Synchronized
    fun update(id: Long, state: TransferState, transferred: Long = 0L,
               total: Long = 0L, error: String? = null) {
        val values = ContentValues().apply {
            put("state", state.name)
            put("transferred_bytes", transferred.coerceAtLeast(0L))
            put("total_bytes", total.coerceAtLeast(0L))
            put("updated_at", System.currentTimeMillis())
            if (error == null) putNull("error") else put("error", error.take(500))
        }
        writableDatabase.update("transfers", values, "id = ?", arrayOf(id.toString()))
    }

    @Synchronized
    fun recent(limit: Int = 100): List<TransferRecord> {
        val records = mutableListOf<TransferRecord>()
        readableDatabase.query(
            "transfers", null, null, null, null, null, "updated_at DESC",
            limit.coerceIn(1, 500).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                records += TransferRecord(
                    id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                    fileName = cursor.getString(cursor.getColumnIndexOrThrow("file_name")),
                    direction = TransferDirection.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("direction"))),
                    state = TransferState.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("state"))),
                    transferredBytes = cursor.getLong(cursor.getColumnIndexOrThrow("transferred_bytes")),
                    totalBytes = cursor.getLong(cursor.getColumnIndexOrThrow("total_bytes")),
                    updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                    error = cursor.getString(cursor.getColumnIndexOrThrow("error")),
                    remoteFileId = cursor.getColumnIndex("remote_file_id").takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getInt(it) },
                    sourcePath = cursor.getColumnIndex("source_path").takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getString(it) },
                    mimeType = cursor.getColumnIndex("mime_type").takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getString(it) }
                )
            }
        }
        return records
    }

    @Synchronized
    fun clearCompleted() {
        writableDatabase.delete(
            "transfers", "state IN (?, ?)",
            arrayOf(TransferState.COMPLETED.name, TransferState.CANCELLED.name)
        )
    }
}
