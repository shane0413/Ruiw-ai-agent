package com.ruiw.agent

import org.json.JSONArray
import org.json.JSONObject

/** 发送给 DeepSeek 的工具定义（Function Calling）。 */
object ToolSchemas {
    private const val S = "string"
    private const val I = "integer"

    private fun tool(
        name: String,
        description: String,
        props: List<Pair<String, String>>,
        required: List<String>
    ): JSONObject {
        val properties = JSONObject()
        props.forEach { (n, t) -> properties.put(n, JSONObject().put("type", t)) }

        return JSONObject()
            .put("type", "function")
            .put(
                "function", JSONObject()
                    .put("name", name)
                    .put("description", description)
                    .put(
                        "parameters", JSONObject()
                            .put("type", "object")
                            .put("properties", properties)
                            .put("required", JSONArray(required))
                    )
            )
    }

    val all: JSONArray = JSONArray().apply {
        put(tool("list_dir", "列出手机共享存储目录中的文件和文件夹", listOf("path" to S), listOf("path")))
        put(tool("read_file", "读取文本文件", listOf("path" to S), listOf("path")))
        put(
            tool(
                "write_file", "创建或写入文本文件",
                listOf("path" to S, "content" to S), listOf("path", "content")
            )
        )
        put(
            tool(
                "search_files", "按文件名搜索文件",
                listOf("keyword" to S, "path" to S), listOf("keyword")
            )
        )
        put(tool("make_dir", "创建文件夹", listOf("path" to S), listOf("path")))
        put(
            tool(
                "copy_file", "复制文件",
                listOf("source" to S, "destination" to S), listOf("source", "destination")
            )
        )
        put(
            tool(
                "move_file", "移动文件",
                listOf("source" to S, "destination" to S), listOf("source", "destination")
            )
        )
        put(tool("delete_file", "删除单个文件，需要用户确认", listOf("path" to S), listOf("path")))
        put(
            tool(
                "run_shell", "执行经过安全检查并由用户确认的 Android Shell 命令",
                listOf("command" to S), listOf("command")
            )
        )
        put(
            tool(
                "web_search", "使用 DuckDuckGo 搜索互联网网页",
                listOf("query" to S, "max_results" to I), listOf("query")
            )
        )
        put(tool("web_read", "读取公开网页的标题和正文", listOf("url" to S), listOf("url")))
    }
}
