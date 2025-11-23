package com.claude.mcp.weather

import com.claude.mcp.weather.protocol.CallToolResult
import com.claude.mcp.weather.protocol.ToolContent
import com.claude.mcp.weather.services.*
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.serialization.json.*

private val logger = KotlinLogging.logger {}

/**
 * Executes MCP tools and formats results
 */
class ToolExecutor(
    private val weatherService: WeatherService,
    private val reminderService: ReminderService,
    private val documentSearchService: DocumentSearchService,
    private val documentSummarizationService: DocumentSummarizationService,
    private val documentStorageService: DocumentStorageService
) {

    suspend fun execute(toolName: String, arguments: JsonObject?): CallToolResult {
        return when (toolName) {
            "get_current_weather" -> executeGetCurrentWeather(arguments)
            "get_weather_forecast" -> executeGetWeatherForecast(arguments)
            "add_task" -> executeAddTask(arguments)
            "complete_task" -> executeCompleteTask(arguments)
            "list_tasks" -> executeListTasks(arguments)
            "get_task_summary" -> executeGetTaskSummary()
            "delete_task" -> executeDeleteTask(arguments)
            "search_documents" -> executeSearchDocuments(arguments)
            "summarize_document" -> executeSummarizeDocument(arguments)
            "save_summary" -> executeSaveSummary(arguments)
            else -> errorResult("Unknown tool: $toolName")
        }
    }

    // Weather tools

    private suspend fun executeGetCurrentWeather(arguments: JsonObject?): CallToolResult {
        val city = arguments.requireString("city") ?: return missingParam("city")
        val units = arguments.getString("units") ?: "metric"

        return weatherService.getCurrentWeather(city, units).toResult()
    }

    private suspend fun executeGetWeatherForecast(arguments: JsonObject?): CallToolResult {
        val city = arguments.requireString("city") ?: return missingParam("city")
        val units = arguments.getString("units") ?: "metric"
        val days = arguments.getInt("days") ?: 3

        return weatherService.getWeatherForecast(city, units, days).toResult()
    }

    // Task tools

    private suspend fun executeAddTask(arguments: JsonObject?): CallToolResult {
        val title = arguments.requireString("title") ?: return missingParam("title")
        val description = arguments.getString("description")

        return reminderService.addTask(title, description).fold(
            onSuccess = { task ->
                successResult(buildString {
                    appendLine("✅ Task added successfully!")
                    appendLine()
                    appendLine("📌 Task Details:")
                    appendLine("   ID: ${task.id}")
                    appendLine("   Title: ${task.title}")
                    task.description?.let { appendLine("   Description: $it") }
                    appendLine("   Created: ${task.createdAt}")
                    appendLine()
                    appendLine("The task will appear in periodic summaries every 60 seconds.")
                })
            },
            onFailure = { errorResult("Error adding task: ${it.message}") }
        )
    }

    private suspend fun executeCompleteTask(arguments: JsonObject?): CallToolResult {
        val id = arguments.requireLong("id") ?: return missingParam("id")

        return reminderService.completeTask(id).fold(
            onSuccess = { task ->
                successResult(buildString {
                    appendLine("✅ Task completed successfully!")
                    appendLine()
                    appendLine("📋 Task: ${task.title}")
                    appendLine("   Completed at: ${task.completedAt}")
                    appendLine()
                    appendLine("This task will now appear in the 'Completed Today' section of summaries.")
                })
            },
            onFailure = { errorResult("Error completing task: ${it.message}") }
        )
    }

    private suspend fun executeListTasks(arguments: JsonObject?): CallToolResult {
        val includeCompleted = arguments.getBoolean("include_completed") ?: true

        return reminderService.getTasks(includeCompleted).fold(
            onSuccess = { tasks ->
                successResult(formatTaskList(tasks, includeCompleted))
            },
            onFailure = { errorResult("Error listing tasks: ${it.message}") }
        )
    }

    private fun formatTaskList(tasks: List<com.claude.mcp.weather.services.Task>, includeCompleted: Boolean): String {
        return buildString {
            appendLine("📋 Task List")
            appendLine("━━━━━━━━━━━━━━━━━━━━")
            appendLine()

            if (tasks.isEmpty()) {
                appendLine("No tasks found.")
            } else {
                val (completedTasks, activeTasks) = tasks.partition { it.isCompleted }

                if (activeTasks.isNotEmpty()) {
                    appendLine("📌 Active Tasks (${activeTasks.size}):")
                    activeTasks.forEach { task ->
                        appendLine("   [${task.id}] ${task.title}")
                        task.description?.let { appendLine("       📝 $it") }
                        appendLine("       🕐 Created: ${task.createdAt}")
                    }
                    appendLine()
                }

                if (includeCompleted && completedTasks.isNotEmpty()) {
                    appendLine("✅ Completed Tasks (${completedTasks.size}):")
                    completedTasks.forEach { task ->
                        appendLine("   [${task.id}] ${task.title}")
                        task.completedAt?.let { appendLine("       ✓ Completed: $it") }
                    }
                }
            }

            appendLine()
            appendLine("Total tasks: ${tasks.size}")
        }
    }

    private suspend fun executeGetTaskSummary(): CallToolResult {
        val notification = reminderService.getLatestNotification()
            ?: "No summary available yet. The first summary will be generated in approximately 60 seconds."
        return successResult(notification)
    }

    private suspend fun executeDeleteTask(arguments: JsonObject?): CallToolResult {
        val id = arguments.requireLong("id") ?: return missingParam("id")

        return reminderService.deleteTask(id).fold(
            onSuccess = { successResult("✅ Task #$id deleted successfully.") },
            onFailure = { errorResult("Error deleting task: ${it.message}") }
        )
    }

    // Document tools

    private fun executeSearchDocuments(arguments: JsonObject?): CallToolResult {
        val folderPath = arguments.getString("folder_path") ?: "."
        val pattern = arguments.getString("pattern") ?: "*"
        val recursive = arguments.getBoolean("recursive") ?: true
        val maxDepth = arguments.getInt("max_depth") ?: 5

        logger.info { "Searching documents: folder=$folderPath, pattern=$pattern, recursive=$recursive" }

        return documentSearchService.searchDocuments(folderPath, pattern, recursive, maxDepth).fold(
            onSuccess = { documents ->
                successResult(documentSearchService.formatSearchResults(documents))
            },
            onFailure = { errorResult("Error searching documents: ${it.message}") }
        )
    }

    private fun executeSummarizeDocument(arguments: JsonObject?): CallToolResult {
        val documentPath = arguments.requireString("document_path") ?: return missingParam("document_path")
        val maxPreviewLength = arguments.getInt("max_preview_length") ?: 500

        logger.info { "Summarizing document: $documentPath" }

        val content = documentSearchService.getDocumentContent(documentPath).getOrElse {
            return errorResult("Error reading document: ${it.message}")
        }

        return documentSummarizationService.summarizeDocument(documentPath, content, maxPreviewLength).fold(
            onSuccess = { summary ->
                successResult(documentSummarizationService.formatSummary(summary))
            },
            onFailure = { errorResult("Error summarizing document: ${it.message}") }
        )
    }

    private fun executeSaveSummary(arguments: JsonObject?): CallToolResult {
        val summaryContent = arguments.requireString("summary_content") ?: return missingParam("summary_content")
        val originalDocumentPath = arguments.requireString("original_document_path") ?: return missingParam("original_document_path")
        val outputFolder = arguments.getString("output_folder") ?: "summaries"
        val filename = arguments.getString("filename")

        logger.info { "Saving summary for: $originalDocumentPath to folder: $outputFolder" }

        return documentStorageService.saveSummary(summaryContent, originalDocumentPath, outputFolder, filename).fold(
            onSuccess = { savedPath ->
                successResult(documentStorageService.formatSaveResult(savedPath, originalDocumentPath))
            },
            onFailure = { errorResult("Error saving summary: ${it.message}") }
        )
    }

    // Helper functions

    private fun Result<String>.toResult(): CallToolResult = fold(
        onSuccess = { successResult(it) },
        onFailure = { errorResult("Error: ${it.message}") }
    )

    companion object {
        fun successResult(text: String) = CallToolResult(
            content = listOf(ToolContent(type = "text", text = text)),
            isError = false
        )

        fun errorResult(message: String) = CallToolResult(
            content = listOf(ToolContent(type = "text", text = message)),
            isError = true
        )

        fun missingParam(name: String) = errorResult("$name parameter is required")
    }
}

// JsonObject extension functions for cleaner argument extraction
private fun JsonObject?.getString(key: String): String? =
    this?.get(key)?.jsonPrimitive?.contentOrNull

private fun JsonObject?.requireString(key: String): String? =
    getString(key)

private fun JsonObject?.getInt(key: String): Int? =
    this?.get(key)?.jsonPrimitive?.intOrNull

private fun JsonObject?.getLong(key: String): Long? =
    this?.get(key)?.jsonPrimitive?.longOrNull

private fun JsonObject?.requireLong(key: String): Long? =
    getLong(key)

private fun JsonObject?.getBoolean(key: String): Boolean? =
    this?.get(key)?.jsonPrimitive?.booleanOrNull
