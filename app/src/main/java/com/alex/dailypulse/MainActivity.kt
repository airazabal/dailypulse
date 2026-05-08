package com.alex.dailypulse

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.permission.HealthPermission
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

data class ChatMessage(val text: String, val isUser: Boolean)

class MainActivity : ComponentActivity() {

    private var aiAdvice by mutableStateOf("")
    private var isLoadingAdvice by mutableStateOf(false)
    private var mobilityProfile by mutableStateOf("")
    private var isLoadingProfile by mutableStateOf(false)
    
    private val chatMessages = mutableStateListOf<ChatMessage>()
    private var isSendingMessage by mutableStateOf(false)

    // Note: The API Key is now securely loaded from local.properties via BuildConfig
    private val geminiManager = GeminiManager(apiKey = BuildConfig.GEMINI_API_KEY)
    private val healthConnectManager by lazy { HealthConnectManager(this) }
    private val usageManager by lazy { UsageManager(this) }

    private val permissionLauncher = registerForActivityResult(
        healthConnectManager.requestPermissionsActivityContract()
    ) { granted ->
        if (granted.containsAll(healthConnectManager.permissions)) {
            Log.d("DailyPulse", "All Health Connect permissions granted")
        } else {
            Log.w("DailyPulse", "Not all Health Connect permissions granted")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleHabitTracking()
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(
                        onCheckUsage = { checkUsageStats() },
                        onGetAdvice = { generateHealthAdvice() },
                        onGenerateProfile = { generateMobilityProfile() },
                        onSendMessage = { sendMessage(it) },
                        aiAdvice = aiAdvice,
                        isLoadingAdvice = isLoadingAdvice,
                        mobilityProfile = mobilityProfile,
                        isLoadingProfile = isLoadingProfile,
                        chatMessages = chatMessages,
                        isSendingMessage = isSendingMessage
                    )
                }
            }
        }
    }

    private fun sendMessage(text: String) {
        if (text.isBlank()) return
        chatMessages.add(ChatMessage(text, isUser = true))
        isSendingMessage = true
        lifecycleScope.launch {
            val response = geminiManager.sendMessage(text)
            chatMessages.add(ChatMessage(response, isUser = false))
            isSendingMessage = false
        }
    }

    private fun scheduleHabitTracking() {
        val workRequest = PeriodicWorkRequestBuilder<HabitTrackerWorker>(
            Duration.ofHours(4)
        ).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "HabitTracker",
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )
    }

    private fun generateMobilityProfile() {
        lifecycleScope.launch {
            if (!healthConnectManager.hasAllPermissions()) {
                permissionLauncher.launch(healthConnectManager.permissions)
                return@launch
            }
            isLoadingProfile = true
            try {
                val stepsTrend = healthConnectManager.readWeeklyStepsTrend()
                val sleepTrend = healthConnectManager.readWeeklySleepTrend()
                val phoneUsageMinutes = usageManager.getScreenTimeToday() / 1000 / 60
                
                mobilityProfile = geminiManager.generateMobilityProfile(
                    stepsTrend = stepsTrend,
                    sleepTrend = sleepTrend,
                    phoneUsageMinutes = phoneUsageMinutes
                )
            } catch (e: Exception) {
                mobilityProfile = "Error: ${e.message}"
            } finally {
                isLoadingProfile = false
            }
        }
    }

    private fun generateHealthAdvice() {
        lifecycleScope.launch {
            if (!healthConnectManager.hasAllPermissions()) {
                permissionLauncher.launch(healthConnectManager.permissions)
                return@launch
            }
            isLoadingAdvice = true
            try {
                val now = Instant.now()
                val startOfDay = now.truncatedTo(ChronoUnit.DAYS)
                
                val steps = healthConnectManager.readSteps(startOfDay, now)
                val sleepRecords = healthConnectManager.readSleep(startOfDay.minus(1, ChronoUnit.DAYS), now)
                val totalSleepMinutes = sleepRecords.sumOf { 
                    ChronoUnit.MINUTES.between(it.startTime, it.endTime)
                }
                
                val phoneUsageMinutes = usageManager.getScreenTimeToday() / 1000 / 60
                
                aiAdvice = geminiManager.getHealthGuidance(
                    steps = steps,
                    sleepMinutes = totalSleepMinutes,
                    phoneUsageMinutes = phoneUsageMinutes
                )
            } catch (e: Exception) {
                aiAdvice = "Error fetching data: ${e.message}"
            } finally {
                isLoadingAdvice = false
            }
        }
    }

    private fun checkUsageStats() {
        if (!hasUsageStatsPermission()) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        } else {
            val totalTime = usageManager.getScreenTimeToday()
            Log.d("DailyPulse", "Total phone usage today: ${totalTime / 1000 / 60} minutes")
        }
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }
}

@Composable
fun MainScreen(
    onCheckUsage: () -> Unit,
    onGetAdvice: () -> Unit,
    onGenerateProfile: () -> Unit,
    onSendMessage: (String) -> Unit,
    aiAdvice: String,
    isLoadingAdvice: Boolean,
    mobilityProfile: String,
    isLoadingProfile: Boolean,
    chatMessages: List<ChatMessage>,
    isSendingMessage: Boolean
) {
    var chatInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(text = "DailyPulse Health Tracker", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(16.dp))
        
        Button(onClick = onCheckUsage, modifier = Modifier.fillMaxWidth()) {
            Text("Check Phone Usage")
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        Button(onClick = onGetAdvice, enabled = !isLoadingAdvice, modifier = Modifier.fillMaxWidth()) {
            Text("Get AI Health Advice")
        }
        
        Spacer(modifier = Modifier.height(8.dp))

        Button(onClick = onGenerateProfile, enabled = !isLoadingProfile, modifier = Modifier.fillMaxWidth()) {
            Text("Create Mobility Profile")
        }

        if (isLoadingAdvice || isLoadingProfile) {
            CircularProgressIndicator(modifier = Modifier.padding(top = 8.dp))
        }
        
        if (mobilityProfile.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(text = "Your Mobility Profile:", style = MaterialTheme.typography.titleMedium)
                    Text(text = mobilityProfile, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        
        if (aiAdvice.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(text = "AI Health Guidance:", style = MaterialTheme.typography.titleMedium)
                    Text(text = aiAdvice, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        
        Spacer(modifier = Modifier.height(24.dp))
        Text(text = "Chat with Health Coach", style = MaterialTheme.typography.titleLarge)
        
        Column(
            modifier = Modifier
                .height(300.dp)
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            chatMessages.forEach { message ->
                val alignment = if (message.isUser) Modifier.padding(start = 40.dp) else Modifier.padding(end = 40.dp)
                val color = if (message.isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                
                Surface(
                    color = color,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .then(alignment)
                ) {
                    Text(
                        text = message.text,
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            if (isSendingMessage) {
                CircularProgressIndicator(modifier = Modifier.padding(8.dp))
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = chatInput,
                onValueChange = { chatInput = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask your coach...") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send)
            )
            Button(
                onClick = {
                    onSendMessage(chatInput)
                    chatInput = ""
                },
                modifier = Modifier.padding(start = 8.dp),
                enabled = !isSendingMessage && chatInput.isNotBlank()
            ) {
                Text("Send")
            }
        }
    }
}
