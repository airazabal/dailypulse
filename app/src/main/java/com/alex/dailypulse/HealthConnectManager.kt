package com.alex.dailypulse

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.temporal.ChronoUnit

class HealthConnectManager(private val context: Context) {
    private val healthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    val permissions = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class)
    )

    fun requestPermissionsActivityContract() =
        PermissionController.createRequestPermissionResultContract()

    suspend fun hasAllPermissions(): Boolean {
        val granted = healthConnectClient.permissionController.getGrantedPermissions()
        return granted.containsAll(permissions)
    }

    suspend fun readSteps(start: Instant, end: Instant): Long {
        val request = ReadRecordsRequest(
            recordType = StepsRecord::class,
            timeRangeFilter = TimeRangeFilter.between(start, end)
        )
        val response = healthConnectClient.readRecords(request)
        return response.records.sumOf { it.count }
    }

    suspend fun readSleep(start: Instant, end: Instant): List<SleepSessionRecord> {
        val request = ReadRecordsRequest(
            recordType = SleepSessionRecord::class,
            timeRangeFilter = TimeRangeFilter.between(start, end)
        )
        val response = healthConnectClient.readRecords(request)
        return response.records
    }

    suspend fun readWeeklyStepsTrend(): Map<String, Long> {
        val trend = mutableMapOf<String, Long>()
        val now = Instant.now()
        for (i in 0 until 7) {
            val date = now.minus(i.toLong(), ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS)
            val end = date.plus(1, ChronoUnit.DAYS)
            val steps = readSteps(date, end)
            trend[date.toString().substring(0, 10)] = steps
        }
        return trend
    }

    suspend fun readWeeklySleepTrend(): Map<String, Long> {
        val trend = mutableMapOf<String, Long>()
        val now = Instant.now()
        for (i in 0 until 7) {
            val date = now.minus(i.toLong(), ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS)
            val end = date.plus(1, ChronoUnit.DAYS)
            val sleep = readSleep(date, end)
            val totalMinutes = sleep.sumOf { ChronoUnit.MINUTES.between(it.startTime, it.endTime) }
            trend[date.toString().substring(0, 10)] = totalMinutes
        }
        return trend
    }
}
