package com.example.swi.audit

import android.content.Context
import com.example.swi.boot.BootDiagnosticRecord
import com.example.swi.boot.DeviceObservation
import com.example.swi.boot.StageTimingBudget
import com.example.swi.core.BootState
import com.example.swi.core.CheckStatus
import com.example.swi.core.DiagnosticOutcome
import com.example.swi.core.StateTransitionRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class AuditLogEntry(
    val entryId: String,
    val timestampEpochMs: Long,
    val category: String,
    val summary: String,
    val outcome: String
)

class AuditRepository(private val context: Context) {
    private val lock = Any()
    private val logFile = File(context.filesDir, "swi_audit_log.json")
    private val diagnosticsFile = File(context.filesDir, "swi_diagnostic_records.json")

    private val _entries = MutableStateFlow<List<AuditLogEntry>>(loadEntries())
    val entries: StateFlow<List<AuditLogEntry>> = _entries.asStateFlow()

    private val _diagnosticRecords = MutableStateFlow<List<BootDiagnosticRecord>>(loadDiagnostics())
    val diagnosticRecords: StateFlow<List<BootDiagnosticRecord>> = _diagnosticRecords.asStateFlow()

    fun recordEvent(
        category: String,
        summary: String,
        outcome: String,
        timestampEpochMs: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        val entry = AuditLogEntry(
            entryId = "aud-${UUID.randomUUID().toString().take(8)}",
            timestampEpochMs = timestampEpochMs,
            category = category,
            summary = summary,
            outcome = outcome
        )
        val updated = (listOf(entry) + _entries.value).take(200)
        _entries.value = updated
        persistEntries(updated)
    }

    fun recordDiagnostic(record: BootDiagnosticRecord) = synchronized(lock) {
        val updated = (listOf(record) + _diagnosticRecords.value).take(25)
        _diagnosticRecords.value = updated
        persistDiagnostics(updated)
        recordEvent(
            category = "BOOT_DIAGNOSTIC",
            summary = "Run ${record.runId} (${record.trigger}) completed in ${record.durationMs}ms -> ${record.result}",
            outcome = record.result.name
        )
    }

    fun clearLocalAuditHistory() = synchronized(lock) {
        _entries.value = emptyList()
        _diagnosticRecords.value = emptyList()
        runCatching { logFile.delete() }
        runCatching { diagnosticsFile.delete() }
    }

    private fun loadEntries(): List<AuditLogEntry> {
        return runCatching {
            if (!logFile.exists()) return emptyList()
            val array = JSONArray(logFile.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        AuditLogEntry(
                            entryId = obj.getString("entryId"),
                            timestampEpochMs = obj.getLong("timestampEpochMs"),
                            category = obj.getString("category"),
                            summary = obj.getString("summary"),
                            outcome = obj.getString("outcome")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistEntries(entries: List<AuditLogEntry>) {
        runCatching {
            val array = JSONArray()
            entries.forEach { entry ->
                array.put(
                    JSONObject().apply {
                        put("entryId", entry.entryId)
                        put("timestampEpochMs", entry.timestampEpochMs)
                        put("category", entry.category)
                        put("summary", entry.summary)
                        put("outcome", entry.outcome)
                    }
                )
            }
            logFile.writeText(array.toString())
        }
    }

    private fun loadDiagnostics(): List<BootDiagnosticRecord> {
        return runCatching {
            if (!diagnosticsFile.exists()) return emptyList()
            val array = JSONArray(diagnosticsFile.readText())
            buildList {
                for (i in 0 until array.length()) {
                    add(deserializeRecord(array.getJSONObject(i)))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistDiagnostics(records: List<BootDiagnosticRecord>) {
        runCatching {
            val array = JSONArray()
            records.forEach { array.put(serializeRecord(it)) }
            diagnosticsFile.writeText(array.toString())
        }
    }

    private fun serializeRecord(r: BootDiagnosticRecord): JSONObject {
        return JSONObject().apply {
            put("schema", r.schema)
            put("runId", r.runId)
            put("trigger", r.trigger)
            put("startMonotonicMs", r.startMonotonicMs)
            put("durationMs", r.durationMs)
            put("normalTargetMs", r.normalTargetMs)
            put("absoluteDeadlineMs", r.absoluteDeadlineMs)
            put("deviceObservationStatus", r.deviceObservationStatus.name)
            put("sentinelIntegrationStatus", r.sentinelIntegrationStatus.name)
            put("evidenceIntegrityStatus", r.evidenceIntegrityStatus.name)
            put("componentRegistryStatus", r.componentRegistryStatus.name)
            put("result", r.result.name)
            put("timedOut", r.timedOut)
            put("exceededNormalTarget", r.exceededNormalTarget)
            put("notificationPublished", r.notificationPublished)
            put("notificationStatusReason", r.notificationStatusReason)
            put("authorization", r.authorization)
            put("limitations", JSONArray(r.limitations))

            r.deviceObservation?.let { d ->
                put("deviceObservation", JSONObject().apply {
                    put("manufacturer", d.manufacturer)
                    put("model", d.model)
                    put("androidRelease", d.androidRelease)
                    put("androidApi", d.androidApi)
                    put("supportedAbis", JSONArray(d.supportedAbis))
                    put("primaryAbi", d.primaryAbi)
                    put("appVersionName", d.appVersionName)
                    put("appVersionCode", d.appVersionCode)
                    put("applicationId", d.applicationId)
                    put("apkSigningSha256", d.apkSigningSha256)
                    put("notificationPermissionGranted", d.notificationPermissionGranted)
                    put("notificationsEnabledInSystem", d.notificationsEnabledInSystem)
                    put("backgroundRestricted", d.backgroundRestricted)
                    put("ignoringBatteryOptimizations", d.ignoringBatteryOptimizations)
                    put("networkStateLabel", d.networkStateLabel)
                    put("checkStatus", d.checkStatus.name)
                    put("limitations", JSONArray(d.limitations))
                })
            }

            put("stageTimings", JSONArray().apply {
                r.stageTimings.forEach { st ->
                    put(JSONObject().apply {
                        put("stageName", st.stageName)
                        put("targetBudgetMs", st.targetBudgetMs)
                        put("actualDurationMs", st.actualDurationMs)
                    })
                }
            })

            put("stateTransitions", JSONArray().apply {
                r.stateTransitions.forEach { tr ->
                    put(JSONObject().apply {
                        put("sourceState", tr.sourceState.name)
                        put("destinationState", tr.destinationState.name)
                        put("transitionCondition", tr.transitionCondition)
                        put("monotonicTimestampMs", tr.monotonicTimestampMs)
                        put("evidenceReference", tr.evidenceReference)
                        put("outcome", tr.outcome)
                        if (tr.failureReason != null) put("failureReason", tr.failureReason)
                    })
                }
            })
        }
    }

    private fun deserializeRecord(obj: JSONObject): BootDiagnosticRecord {
        val devObj = obj.optJSONObject("deviceObservation")
        val devObs = devObj?.let { d ->
            DeviceObservation(
                manufacturer = d.optString("manufacturer", "UNKNOWN"),
                model = d.optString("model", "UNKNOWN"),
                androidRelease = d.optString("androidRelease", "UNKNOWN"),
                androidApi = d.optInt("androidApi", -1),
                supportedAbis = jsonStringList(d.optJSONArray("supportedAbis")),
                primaryAbi = d.optString("primaryAbi", "UNKNOWN"),
                appVersionName = d.optString("appVersionName", "UNKNOWN"),
                appVersionCode = d.optLong("appVersionCode", -1L),
                applicationId = d.optString("applicationId", "org.swi.universal"),
                apkSigningSha256 = d.optString("apkSigningSha256", "UNKNOWN"),
                notificationPermissionGranted = d.optBoolean("notificationPermissionGranted", false),
                notificationsEnabledInSystem = d.optBoolean("notificationsEnabledInSystem", false),
                backgroundRestricted = d.optBoolean("backgroundRestricted", false),
                ignoringBatteryOptimizations = d.optBoolean("ignoringBatteryOptimizations", false),
                networkStateLabel = d.optString("networkStateLabel", "UNKNOWN"),
                checkStatus = CheckStatus.valueOf(d.optString("checkStatus", "UNKNOWN")),
                limitations = jsonStringList(d.optJSONArray("limitations"))
            )
        }

        val stagesArr = obj.optJSONArray("stageTimings")
        val stageTimings = buildList {
            if (stagesArr != null) {
                for (i in 0 until stagesArr.length()) {
                    val st = stagesArr.getJSONObject(i)
                    add(
                        StageTimingBudget(
                            stageName = st.getString("stageName"),
                            targetBudgetMs = st.getLong("targetBudgetMs"),
                            actualDurationMs = st.getLong("actualDurationMs")
                        )
                    )
                }
            }
        }

        val transArr = obj.optJSONArray("stateTransitions")
        val transitions = buildList {
            if (transArr != null) {
                for (i in 0 until transArr.length()) {
                    val tr = transArr.getJSONObject(i)
                    add(
                        StateTransitionRecord(
                            sourceState = BootState.valueOf(tr.getString("sourceState")),
                            destinationState = BootState.valueOf(tr.getString("destinationState")),
                            transitionCondition = tr.getString("transitionCondition"),
                            monotonicTimestampMs = tr.getLong("monotonicTimestampMs"),
                            evidenceReference = tr.getString("evidenceReference"),
                            outcome = tr.getString("outcome"),
                            failureReason = if (tr.has("failureReason")) tr.optString("failureReason") else null
                        )
                    )
                }
            }
        }

        return BootDiagnosticRecord(
            schema = obj.optString("schema", "swi.boot-diagnostic.v1"),
            runId = obj.getString("runId"),
            trigger = obj.getString("trigger"),
            deviceObservation = devObs,
            startMonotonicMs = obj.getLong("startMonotonicMs"),
            durationMs = obj.getLong("durationMs"),
            normalTargetMs = obj.optLong("normalTargetMs", 4700L),
            absoluteDeadlineMs = obj.optLong("absoluteDeadlineMs", 9400L),
            deviceObservationStatus = CheckStatus.valueOf(obj.getString("deviceObservationStatus")),
            sentinelIntegrationStatus = CheckStatus.valueOf(obj.getString("sentinelIntegrationStatus")),
            evidenceIntegrityStatus = CheckStatus.valueOf(obj.getString("evidenceIntegrityStatus")),
            componentRegistryStatus = CheckStatus.valueOf(obj.getString("componentRegistryStatus")),
            result = DiagnosticOutcome.valueOf(obj.getString("result")),
            timedOut = obj.optBoolean("timedOut", false),
            exceededNormalTarget = obj.optBoolean("exceededNormalTarget", false),
            notificationPublished = obj.optBoolean("notificationPublished", false),
            notificationStatusReason = obj.optString("notificationStatusReason", ""),
            limitations = jsonStringList(obj.optJSONArray("limitations")),
            stageTimings = stageTimings,
            stateTransitions = transitions,
            authorization = obj.optString("authorization", "NOT_GRANTED")
        )
    }

    private fun jsonStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                add(array.optString(i))
            }
        }
    }
}
