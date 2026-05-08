package com.alex.dailypulse

import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import com.google.ai.client.generativeai.type.generationConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GeminiManager(apiKey: String) {
    private val generativeModel = GenerativeModel(
        modelName = "gemini-2.5-flash",
        apiKey = apiKey,
        generationConfig = generationConfig {
            temperature = 0.7f
        },
        systemInstruction = content {
            text("You are a supportive and knowledgeable health coach for the DailyPulse app. " +
                 "Your goal is to provide actionable advice on steps, sleep, and digital wellbeing. " +
                 "Keep your tone encouraging and professional.")
        }
    )

    private var chatSession = generativeModel.startChat()

    suspend fun getHealthGuidance(
        steps: Long,
        sleepMinutes: Long,
        phoneUsageMinutes: Long
    ): String = withContext(Dispatchers.IO) {
        val prompt = """
            Provide a daily health summary based on:
            - Steps: $steps
            - Sleep: ${sleepMinutes / 60}h ${sleepMinutes % 60}m
            - Phone usage: $phoneUsageMinutes min
        """.trimIndent()

        try {
            val response = generativeModel.generateContent(prompt)
            response.text ?: "Could not generate advice at this time."
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    suspend fun generateMobilityProfile(
        stepsTrend: Map<String, Long>,
        sleepTrend: Map<String, Long>,
        phoneUsageMinutes: Long
    ): String = withContext(Dispatchers.IO) {
        val stepsStr = stepsTrend.entries.joinToString { "${it.key}: ${it.value}" }
        val sleepStr = sleepTrend.entries.joinToString { "${it.key}: ${it.value}m" }
        
        val prompt = """
            Create a "Mobility & Activity Profile" based on these habits over the last week:
            - Steps Trend: $stepsStr
            - Sleep Trend: $sleepStr
            - Today's Phone Usage: $phoneUsageMinutes min
            
            Identify habits like "Late Night Scroller", "Weekend Warrior", or "Consistent Walker".
            Provide a 1-sentence summary and 3 actionable habits to improve their profile.
        """.trimIndent()

        try {
            val response = generativeModel.generateContent(prompt)
            response.text ?: "Could not generate profile."
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    suspend fun sendMessage(message: String): String = withContext(Dispatchers.IO) {
        try {
            val response = chatSession.sendMessage(message)
            response.text ?: "I'm sorry, I couldn't process that message."
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }
}
