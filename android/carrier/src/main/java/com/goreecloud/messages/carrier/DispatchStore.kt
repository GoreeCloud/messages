package com.goreecloud.messages.carrier

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.provider.Settings
import java.util.UUID

/** What is known about one message. It holds no text and no number, only a fingerprint of both. */
internal data class DispatchRecord(
    val id: UUID,
    val thread: Long,
    val subscription: Int,
    val transport: Transport,
    val previous: Transport?,
    val requireEncryption: Boolean,
    val payload: String,
    val state: DispatchState,
    val attempt: Int,
    /** Row in Android's message store, or 0 before the first attempt. */
    val providerRow: Long,
)

/**
 * Remembers every message before it is handed to Android, so that a crash, a restart or a double tap never sends it
 * twice. All changes are compare-and-set inside one write transaction.
 */
internal class DispatchStore(
    context: Context,
    name: String? = "carrier-dispatch.db",
    /** One value for each run of the app. */
    private val run: String = THIS_RUN,
    private val boot: Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1),
) : SQLiteOpenHelper(context, name, null, 1) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        // A claim must be on disk before the message leaves, even if the battery dies in that moment.
        db.execSQL("PRAGMA synchronous=FULL")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE dispatch(
                id TEXT PRIMARY KEY NOT NULL,
                thread INTEGER NOT NULL,
                subscription INTEGER NOT NULL,
                transport INTEGER NOT NULL,
                previous INTEGER NOT NULL,
                require_encryption INTEGER NOT NULL,
                payload TEXT NOT NULL,
                state INTEGER NOT NULL,
                attempt INTEGER NOT NULL DEFAULT 0,
                run TEXT NOT NULL DEFAULT '',
                boot INTEGER NOT NULL DEFAULT -1,
                provider_row INTEGER NOT NULL DEFAULT 0,
                updated_ms INTEGER NOT NULL
            ) WITHOUT ROWID""",
        )
        db.execSQL("CREATE INDEX dispatch_state ON dispatch(state)")
        db.execSQL(
            """CREATE TABLE part(
                dispatch TEXT NOT NULL REFERENCES dispatch(id) ON DELETE CASCADE,
                attempt INTEGER NOT NULL,
                number INTEGER NOT NULL,
                sent INTEGER NOT NULL DEFAULT 0,
                arrival INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(dispatch, attempt, number)
            ) WITHOUT ROWID""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = error("No earlier version exists")

    fun create(record: DispatchRecord) {
        writableDatabase.insertOrThrow(
            "dispatch", null,
            ContentValues().apply {
                put("id", record.id.toString())
                put("thread", record.thread)
                put("subscription", record.subscription)
                put("transport", record.transport.code)
                put("previous", record.previous?.code ?: -1)
                put("require_encryption", record.requireEncryption)
                put("payload", record.payload)
                put("state", DispatchState.Ready.code)
                put("updated_ms", System.currentTimeMillis())
            },
        )
    }

    fun find(id: UUID): DispatchRecord? = writableDatabase.find(id)

    private fun SQLiteDatabase.find(id: UUID): DispatchRecord? = rawQuery(
        """SELECT thread, subscription, transport, previous, require_encryption, payload, state, attempt, provider_row
            FROM dispatch WHERE id=?""",
        arrayOf(id.toString()),
    ).use { row ->
        if (!row.moveToFirst()) return null
        fun transport(column: Int) = Transport.entries.firstOrNull { it.code == row.getInt(column) }
        DispatchRecord(
            id, row.getLong(0), row.getInt(1), transport(2) ?: return null, transport(3), row.getInt(4) != 0,
            row.getString(5), DispatchState.fromCode(row.getInt(6)), row.getInt(7), row.getLong(8),
        )
    }

    /** Claims the message for one new attempt. False when anything changed since [seen] was read. */
    fun reserve(seen: DispatchRecord, parts: Int): Boolean = change {
        if (seen.state != DispatchState.Ready && seen.state != DispatchState.Failed) return@change false
        val attempt = seen.attempt + 1
        val claimed = update(
            "dispatch",
            ContentValues().apply {
                put("state", DispatchState.Reserved.code)
                put("attempt", attempt)
                put("run", run)
                put("boot", boot)
                put("updated_ms", System.currentTimeMillis())
            },
            "id=? AND state=? AND attempt=?",
            arrayOf(seen.id.toString(), seen.state.code.toString(), seen.attempt.toString()),
        ) == 1
        if (claimed) {
            for (number in 0 until parts) {
                insertOrThrow(
                    "part", null,
                    ContentValues().apply {
                        put("dispatch", seen.id.toString())
                        put("attempt", attempt)
                        put("number", number)
                    },
                )
            }
        }
        claimed
    }

    /** Moves a claimed attempt on. False when a result of Android was faster, which then stands. */
    fun settle(id: UUID, attempt: Int, state: DispatchState): Boolean = change {
        setState(id, attempt, state, DispatchState.Reserved)
    }

    fun keepProviderRow(id: UUID, row: Long) = change {
        update("dispatch", ContentValues().apply { put("provider_row", row) }, "id=?", arrayOf(id.toString()))
    }

    /** Notes Android's answer for one part. Returns the message when its state changed. */
    fun recordSent(id: UUID, attempt: Int, number: Int, outcome: PartOutcome): DispatchRecord? = change {
        val noted = update(
            "part", ContentValues().apply { put("sent", outcome.code) },
            "dispatch=? AND attempt=? AND number=? AND sent=0",
            arrayOf(id.toString(), attempt.toString(), number.toString()),
        ) == 1
        val state = if (noted) PartOutcome.combine(parts(id, attempt, "sent").map(PartOutcome::fromCode)) else null
        // An answer that comes after "unknown" is better knowledge, and nothing was sent in between.
        val changed = state != null &&
            setState(id, attempt, state, DispatchState.Reserved, DispatchState.Submitted, DispatchState.Unknown)
        if (changed) find(id) else null
    }

    /** Notes the network's report for one part. Returns the message when all parts arrived or one is lost. */
    fun recordArrival(id: UUID, attempt: Int, number: Int, arrival: Arrival): Pair<DispatchRecord, Arrival>? = change {
        if (arrival == Arrival.Waiting) return@change null
        val noted = update(
            "part", ContentValues().apply { put("arrival", arrival.code) },
            "dispatch=? AND attempt=? AND number=? AND arrival<>?",
            arrayOf(id.toString(), attempt.toString(), number.toString(), Arrival.Arrived.code.toString()),
        ) == 1
        if (!noted) return@change null
        val all = parts(id, attempt, "arrival").map(Arrival::fromCode)
        val result = when {
            all.all { it == Arrival.Arrived } -> Arrival.Arrived
            Arrival.Lost in all -> Arrival.Lost
            else -> return@change null
        }
        if (result == Arrival.Arrived) {
            setState(
                id, attempt, DispatchState.Delivered,
                DispatchState.Reserved, DispatchState.Submitted, DispatchState.Sent, DispatchState.Unknown,
            )
        }
        find(id)?.takeIf { it.attempt == attempt }?.let { it to result }
    }

    /**
     * For the start of the app. A claim left by an earlier run, and a handed-over message whose answer was lost in a
     * restart of the phone, can no longer be resolved here. Both become uncertain instead of being sent again.
     */
    fun settleLeftovers(): Int = change {
        val uncertain = ContentValues().apply {
            put("state", DispatchState.Unknown.code)
            put("updated_ms", System.currentTimeMillis())
        }
        update("dispatch", uncertain, "state=? AND run<>?", arrayOf(DispatchState.Reserved.code.toString(), run)) +
            update(
                "dispatch", uncertain, "state=? AND run<>? AND (boot<>? OR boot<0)",
                arrayOf(DispatchState.Submitted.code.toString(), run, boot.toString()),
            )
    }

    private fun SQLiteDatabase.setState(
        id: UUID, attempt: Int, state: DispatchState, vararg from: DispatchState,
    ): Boolean = update(
        "dispatch",
        ContentValues().apply {
            put("state", state.code)
            put("updated_ms", System.currentTimeMillis())
        },
        "id=? AND attempt=? AND state IN (${from.joinToString { it.code.toString() }})",
        arrayOf(id.toString(), attempt.toString()),
    ) == 1

    private fun SQLiteDatabase.parts(id: UUID, attempt: Int, column: String): List<Int> = rawQuery(
        "SELECT $column FROM part WHERE dispatch=? AND attempt=? ORDER BY number",
        arrayOf(id.toString(), attempt.toString()),
    ).use { rows -> List(rows.count) { rows.moveToPosition(it); rows.getInt(0) } }

    private fun <T> change(block: SQLiteDatabase.() -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val result = db.block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    private companion object {
        val THIS_RUN: String = UUID.randomUUID().toString()
    }
}
