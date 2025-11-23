package com.claude.mcp.weather

import com.claude.mcp.weather.protocol.Tool
import kotlinx.serialization.json.*

/**
 * Centralized tool definitions for the MCP server
 */
object ToolDefinitions {

    val allTools: List<Tool> by lazy {
        listOf(
            weatherTools,
            taskTools,
            documentTools
        ).flatten()
    }

    private val weatherTools = listOf(
        Tool(
            name = "get_current_weather",
            description = "Get current weather for a specific city. Returns temperature, humidity, pressure, and weather conditions.",
            inputSchema = buildSchema {
                property("city", "string", "City name (e.g., 'London', 'New York', 'Moscow')", required = true)
                property("units", "string", "Temperature units: 'metric' (Celsius), 'imperial' (Fahrenheit), or 'standard' (Kelvin)") {
                    put("enum", buildJsonArray { add("metric"); add("imperial"); add("standard") })
                    put("default", "metric")
                }
            }
        ),
        Tool(
            name = "get_weather_forecast",
            description = "Get 5-day weather forecast for a specific city. Returns forecast data in 3-hour intervals.",
            inputSchema = buildSchema {
                property("city", "string", "City name (e.g., 'London', 'New York', 'Moscow')", required = true)
                property("units", "string", "Temperature units: 'metric' (Celsius), 'imperial' (Fahrenheit), or 'standard' (Kelvin)") {
                    put("enum", buildJsonArray { add("metric"); add("imperial"); add("standard") })
                    put("default", "metric")
                }
                property("days", "number", "Number of days to forecast (1-5)") {
                    put("minimum", 1)
                    put("maximum", 5)
                    put("default", 3)
                }
            }
        )
    )

    private val taskTools = listOf(
        Tool(
            name = "add_task",
            description = "Add a new task to the reminder system. Tasks will appear in periodic summary notifications.",
            inputSchema = buildSchema {
                property("title", "string", "Task title (required)", required = true)
                property("description", "string", "Optional task description with additional details")
            }
        ),
        Tool(
            name = "complete_task",
            description = "Mark a task as completed. Completed tasks will appear in the 'Completed Today' section of summaries.",
            inputSchema = buildSchema {
                property("id", "number", "Task ID to mark as complete", required = true)
            }
        ),
        Tool(
            name = "list_tasks",
            description = "Get a list of all tasks. You can optionally filter to show only active (incomplete) tasks.",
            inputSchema = buildSchema {
                property("include_completed", "boolean", "Include completed tasks in the list (default: true)") {
                    put("default", true)
                }
            }
        ),
        Tool(
            name = "get_task_summary",
            description = "Get the current task summary report showing active tasks and tasks completed today.",
            inputSchema = buildSchema { }
        ),
        Tool(
            name = "delete_task",
            description = "Permanently delete a task from the system.",
            inputSchema = buildSchema {
                property("id", "number", "Task ID to delete", required = true)
            }
        )
    )

    private val documentTools = listOf(
        Tool(
            name = "search_documents",
            description = "Search for documents in the project folder. Supports file pattern matching and recursive search.",
            inputSchema = buildSchema {
                property("folder_path", "string", "Relative or absolute path to search in (default: project root '.')") {
                    put("default", ".")
                }
                property("pattern", "string", "File name pattern to match (supports wildcards like *.txt, *.md)") {
                    put("default", "*")
                }
                property("recursive", "boolean", "Whether to search recursively in subdirectories") {
                    put("default", true)
                }
                property("max_depth", "number", "Maximum depth for recursive search") {
                    put("default", 5)
                }
            }
        ),
        Tool(
            name = "summarize_document",
            description = "Summarize a document. Extracts key information, statistics, and main points from the document.",
            inputSchema = buildSchema {
                property("document_path", "string", "Path to the document to summarize", required = true)
                property("max_preview_length", "number", "Maximum length of preview text in characters") {
                    put("default", 500)
                }
            }
        ),
        Tool(
            name = "save_summary",
            description = "Save a document summary to a file. Creates a markdown file with the summary in the specified folder.",
            inputSchema = buildSchema {
                property("summary_content", "string", "Summary content to save", required = true)
                property("original_document_path", "string", "Path to the original document that was summarized", required = true)
                property("output_folder", "string", "Folder where to save the summary") {
                    put("default", "summaries")
                }
                property("filename", "string", "Custom filename for the summary (optional)")
            }
        )
    )

    // Schema builder DSL
    private class SchemaBuilder {
        private val properties = mutableMapOf<String, JsonObject>()
        private val required = mutableListOf<String>()

        fun property(
            name: String,
            type: String,
            description: String,
            required: Boolean = false,
            extras: JsonObjectBuilder.() -> Unit = {}
        ) {
            properties[name] = buildJsonObject {
                put("type", type)
                put("description", description)
                extras()
            }
            if (required) {
                this.required.add(name)
            }
        }

        fun build(): JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", JsonObject(properties))
            if (required.isNotEmpty()) {
                put("required", buildJsonArray { required.forEach { add(it) } })
            }
        }
    }

    private fun buildSchema(block: SchemaBuilder.() -> Unit): JsonObject {
        return SchemaBuilder().apply(block).build()
    }
}
