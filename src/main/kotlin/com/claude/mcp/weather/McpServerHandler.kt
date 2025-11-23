package com.claude.mcp.weather

import com.claude.mcp.weather.protocol.*
import com.claude.mcp.weather.services.WeatherService
import com.claude.mcp.weather.services.ReminderService
import com.claude.mcp.weather.services.DocumentSearchService
import com.claude.mcp.weather.services.DocumentSummarizationService
import com.claude.mcp.weather.services.DocumentStorageService
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

private val logger = KotlinLogging.logger {}

/**
 * MCP Server Handler
 * Handles all MCP protocol messages and routes them to appropriate services
 */
class McpServerHandler(
    weatherService: WeatherService,
    reminderService: ReminderService,
    documentSearchService: DocumentSearchService,
    documentSummarizationService: DocumentSummarizationService,
    documentStorageService: DocumentStorageService
) {
    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val toolExecutor = ToolExecutor(
        weatherService,
        reminderService,
        documentSearchService,
        documentSummarizationService,
        documentStorageService
    )

    private var initialized = false

    suspend fun handleRequest(requestText: String): String {
        logger.debug { "Received request: $requestText" }

        return try {
            val request = json.decodeFromString<JsonRpcRequest>(requestText)
            val response = processRequest(request)
            json.encodeToString(response)
        } catch (e: Exception) {
            logger.error(e) { "Error processing request" }
            json.encodeToString(createParseErrorResponse(e.message))
        }
    }

    private suspend fun processRequest(request: JsonRpcRequest): JsonRpcResponse {
        logger.info { "Processing method: ${request.method}" }

        return when (request.method) {
            McpMethods.INITIALIZE -> handleInitialize(request)
            McpMethods.TOOLS_LIST -> handleToolsList(request)
            McpMethods.TOOLS_CALL -> handleToolsCall(request)
            McpMethods.RESOURCES_LIST -> handleResourcesList(request)
            McpMethods.PROMPTS_LIST -> handlePromptsList(request)
            McpMethods.PING -> handlePing(request)
            else -> createMethodNotFoundResponse(request.id, request.method)
        }
    }

    private fun handleInitialize(request: JsonRpcRequest): JsonRpcResponse {
        logger.info { "======== INITIALIZE called ========" }
        logger.info { "Before: initialized = $initialized" }
        initialized = true
        logger.info { "After: initialized = $initialized" }
        logger.info { "Handler instance: ${System.identityHashCode(this)}" }

        val result = InitializeResult(
            protocolVersion = "2024-11-05",
            capabilities = ServerCapabilities(
                tools = ToolsCapability(listChanged = false),
                resources = ResourcesCapability(subscribe = false, listChanged = false),
                prompts = PromptsCapability(listChanged = false)
            ),
            serverInfo = Implementation(
                name = "weather-mcp-server",
                version = "1.0.0"
            ),
            instructions = SERVER_INSTRUCTIONS
        )

        return JsonRpcResponse(
            id = request.id,
            result = json.encodeToJsonElement(result)
        )
    }

    private fun handleToolsList(request: JsonRpcRequest): JsonRpcResponse {
        logger.info { "======== TOOLS/LIST called ========" }
        logger.info { "initialized = $initialized" }
        logger.info { "Handler instance: ${System.identityHashCode(this)}" }
        // Skip initialization check for HTTP/SSE transport - each request is independent
        // if (!initialized) {
        //     logger.warn { "Server not initialized! Returning error." }
        //     return createNotInitializedError(request.id)
        // }

        val result = ToolsListResult(ToolDefinitions.allTools)
        return JsonRpcResponse(
            id = request.id,
            result = json.encodeToJsonElement(result)
        )
    }

    private suspend fun handleToolsCall(request: JsonRpcRequest): JsonRpcResponse {
        logger.info { "======== TOOLS/CALL called ========" }
        logger.info { "initialized = $initialized" }
        logger.info { "Handler instance: ${System.identityHashCode(this)}" }
        // Skip initialization check for HTTP/SSE transport - each request is independent
        // if (!initialized) {
        //     logger.warn { "Server not initialized! Returning error." }
        //     return createNotInitializedError(request.id)
        // }

        val params = request.params ?: return createInvalidParamsResponse(request.id, "Missing params")

        val callRequest = try {
            json.decodeFromJsonElement<CallToolRequest>(params)
        } catch (e: Exception) {
            return createInvalidParamsResponse(request.id, "Invalid params: ${e.message}")
        }

        val result = toolExecutor.execute(callRequest.name, callRequest.arguments)

        return JsonRpcResponse(
            id = request.id,
            result = json.encodeToJsonElement(result)
        )
    }

    private fun handleResourcesList(request: JsonRpcRequest): JsonRpcResponse {
        // Skip initialization check for HTTP/SSE transport
        // if (!initialized) return createNotInitializedError(request.id)

        return JsonRpcResponse(
            id = request.id,
            result = json.encodeToJsonElement(ResourcesListResult(resources = emptyList()))
        )
    }

    private fun handlePromptsList(request: JsonRpcRequest): JsonRpcResponse {
        // Skip initialization check for HTTP/SSE transport
        // if (!initialized) return createNotInitializedError(request.id)

        return JsonRpcResponse(
            id = request.id,
            result = json.encodeToJsonElement(PromptsListResult(prompts = emptyList()))
        )
    }

    private fun handlePing(request: JsonRpcRequest): JsonRpcResponse {
        return JsonRpcResponse(
            id = request.id,
            result = JsonObject(emptyMap())
        )
    }

    // Error response helpers

    private fun createNotInitializedError(id: JsonElement?): JsonRpcResponse {
        return JsonRpcResponse(
            id = id,
            error = JsonRpcError(
                code = ErrorCodes.INTERNAL_ERROR,
                message = "Server not initialized. Call initialize first."
            )
        )
    }

    private fun createParseErrorResponse(message: String?): JsonRpcResponse {
        return JsonRpcResponse(
            error = JsonRpcError(
                code = ErrorCodes.PARSE_ERROR,
                message = "Parse error: $message"
            )
        )
    }

    private fun createMethodNotFoundResponse(id: JsonElement?, method: String): JsonRpcResponse {
        return JsonRpcResponse(
            id = id,
            error = JsonRpcError(
                code = ErrorCodes.METHOD_NOT_FOUND,
                message = "Method not found: $method"
            )
        )
    }

    private fun createInvalidParamsResponse(id: JsonElement?, message: String): JsonRpcResponse {
        return JsonRpcResponse(
            id = id,
            error = JsonRpcError(
                code = ErrorCodes.INVALID_PARAMS,
                message = message
            )
        )
    }

    companion object {
        private const val SERVER_INSTRUCTIONS = """MCP Server with Weather, Task Reminder, and Document Processing features:
- Weather: Get current weather and forecasts for cities worldwide using OpenWeather API
- Reminders: Manage tasks with automatic periodic summaries every 60 seconds showing active tasks and completed tasks from today
- Documents: Search for documents in project folders, generate summaries with key information and statistics, and save summaries to files"""
    }
}
