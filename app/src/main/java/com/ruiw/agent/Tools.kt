package com.ruiw.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

const val MAX_FILE_SIZE = 2L * 1024 * 1024
const val MAX_WEB_SIZE = 2L * 1024 * 1024
const val MAX_OUTPUT = 12000

fun truncate(text: String, limit: Int = MAX_OUTPUT): String =
    if (text.length > limit) text.substring(0, limit) + "\n\n[内容过长，已截断]" else text

/**
 * Agent 可调用的全部工具。
 * 文件操作限制在 workDir（手机共享存储根目录）内；
 * 覆盖、移动、删除、Shell 都通过 confirm 弹窗让用户确认。
 */
class Tools(
    workDir: File,
    private val confirm: suspend (String) -> Boolean
) {
    private val root: File = workDir.canonicalFile

    suspend fun execute(name: String, args: JSONObject): String = withContext(Dispatchers.IO) {
        try {
            when (name) {
                "list_dir" -> listDir(args)
                "read_file" -> readFile(args)
                "write_file" -> writeFile(args)
                "search_files" -> searchFiles(args)
                "make_dir" -> makeDir(args)
                "copy_file" -> copyFile(args)
                "move_file" -> moveFile(args)
                "delete_file" -> deleteFile(args)
                "run_shell" -> runShell(args)
                "web_search" -> webSearch(args)
                "web_read" -> webRead(args)
                else -> "未知工具：$name"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "工具执行失败：${e.javaClass.simpleName}: ${e.message}"
        }
    }

    // =========================
    // 路径安全
    // =========================

    private fun safePath(path: String): File {
        val clean = path.trim()
        val raw = File(clean)
        val target = (if (raw.isAbsolute) raw else File(root, clean)).canonicalFile

        val inside = target.path == root.path ||
            target.path.startsWith(root.path + File.separator)
        if (!inside) throw IllegalArgumentException("禁止访问共享存储目录以外的位置")

        return target
    }

    // =========================
    // 文件管理工具
    // =========================

    private fun listDir(args: JSONObject): String {
        val dir = safePath(args.optString("path", "."))

        if (!dir.exists()) return "目录不存在"
        if (!dir.isDirectory) return "目标不是目录"

        val items = dir.listFiles() ?: return "无法读取该目录（可能没有权限）"

        val lines = items
            .sortedBy { it.name.lowercase() }
            .map { "[${if (it.isDirectory) "目录" else "文件"}] ${it.name}" }

        return truncate(lines.joinToString("\n").ifEmpty { "目录为空" })
    }

    private fun readFile(args: JSONObject): String {
        val file = safePath(args.optString("path", ""))

        if (!file.exists()) return "文件不存在"
        if (!file.isFile) return "目标不是文件"
        if (file.length() > MAX_FILE_SIZE) return "文件太大，暂不读取（最大 2MB）"

        return try {
            truncate(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            "读取失败：${e.message}"
        }
    }

    private suspend fun writeFile(args: JSONObject): String {
        val rawPath = args.optString("path", "")
        if (rawPath.isBlank()) return "文件路径不能为空"

        val file = safePath(rawPath)
        val content = args.optString("content", "")

        if (content.toByteArray(Charsets.UTF_8).size > MAX_FILE_SIZE) return "写入内容超过 2MB 限制"
        if (file.isDirectory) return "目标是目录，无法写入"

        val preview = content.take(300) + if (content.length > 300) "…" else ""
        val message = if (file.exists()) {
            "文件已存在，是否覆盖：\n${file.path}\n\n新内容预览：\n$preview"
        } else {
            "确认写入文件：\n${file.path}\n\n内容预览：\n$preview"
        }

        if (!confirm(message)) return "用户取消了写入操作"

        return try {
            file.parentFile?.mkdirs()
            file.writeText(content, Charsets.UTF_8)
            "写入成功：${file.path}"
        } catch (e: Exception) {
            "写入失败：${e.message}"
        }
    }

    private fun searchFiles(args: JSONObject): String {
        val keyword = args.optString("keyword", "").trim()
        val base = safePath(args.optString("path", "."))

        if (keyword.isEmpty()) return "搜索关键词不能为空"
        if (!base.exists() || !base.isDirectory) return "搜索目录不存在"

        val results = mutableListOf<String>()

        for (f in base.walkTopDown().onEnter { it == base || !it.name.startsWith(".") }) {
            if (f.isFile && f.name.contains(keyword, ignoreCase = true)) {
                results.add(f.path)
                if (results.size >= 100) break
            }
        }

        return truncate(results.joinToString("\n").ifEmpty { "没有找到匹配文件" })
    }

    private fun makeDir(args: JSONObject): String {
        val dir = safePath(args.optString("path", ""))

        if (dir.exists()) return "目录或文件已经存在"

        return try {
            if (dir.mkdirs()) "创建目录成功：${dir.path}" else "创建目录失败"
        } catch (e: Exception) {
            "创建目录失败：${e.message}"
        }
    }

    private suspend fun copyFile(args: JSONObject): String {
        val src = safePath(args.optString("source", ""))
        val dst = safePath(args.optString("destination", ""))

        if (!src.exists()) return "源文件不存在"
        if (src.isDirectory) return "暂不支持复制整个目录"
        if (dst.isDirectory) return "目标是目录，请提供完整的目标文件路径"

        val message = if (dst.exists()) {
            "目标已存在，是否覆盖：\n${dst.path}"
        } else {
            "确认复制 ${src.name} 到：\n${dst.path}"
        }

        if (!confirm(message)) return "用户取消了复制"

        return try {
            dst.parentFile?.mkdirs()
            src.copyTo(dst, overwrite = true)
            "复制成功：${dst.path}"
        } catch (e: Exception) {
            "复制失败：${e.message}"
        }
    }

    private suspend fun moveFile(args: JSONObject): String {
        val src = safePath(args.optString("source", ""))
        val dst = safePath(args.optString("destination", ""))

        if (!src.exists()) return "源文件不存在"
        if (src.path == root.path) return "不能移动根目录"
        if (src.isDirectory && dst.path.startsWith(src.path + File.separator)) {
            return "不能把目录移动到它自己的子目录中"
        }

        val message = if (dst.exists()) {
            "目标已存在，是否覆盖：\n${dst.path}"
        } else {
            "确认移动 ${src.name} 到：\n${dst.path}"
        }

        if (!confirm(message)) return "用户取消了移动"

        return try {
            dst.parentFile?.mkdirs()
            if (!src.renameTo(dst)) {
                src.copyRecursively(dst, overwrite = true)
                src.deleteRecursively()
            }
            "移动成功：${dst.path}"
        } catch (e: Exception) {
            "移动失败：${e.message}"
        }
    }

    private suspend fun deleteFile(args: JSONObject): String {
        val file = safePath(args.optString("path", ""))

        if (!file.exists()) return "目标不存在"
        if (file.isDirectory) return "暂不支持删除整个目录"

        if (!confirm("确认删除文件：\n${file.path}")) return "用户取消了删除"

        return try {
            if (file.delete()) "删除成功：${file.path}" else "删除失败"
        } catch (e: Exception) {
            "删除失败：${e.message}"
        }
    }

    // =========================
    // Shell 工具
    // =========================

    private val blockedPatterns = listOf(
        """\brm\s+-rf\b""",
        """\bmkfs\b""",
        """\bdd\s+""",
        """\bshutdown\b""",
        """\breboot\b""",
        """\bsu\b""",
        """\bsudo\b""",
        """\bformat\b""",
        """\bchmod\s+777\b""",
        """\bchown\b""",
        """\bkillall\b""",
        """\bpkill\b""",
        """>\s*/dev/""",
        """\|\s*(sh|bash)\b"""
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    private suspend fun runShell(args: JSONObject): String {
        val command = args.optString("command", "").trim()

        if (command.isEmpty()) return "命令不能为空"
        if (command.length > 500) return "命令太长"
        if (blockedPatterns.any { it.containsMatchIn(command) }) return "命令被安全规则拦截"

        if (!confirm("是否允许执行这条命令：\n\n$command")) return "用户取消了命令执行"

        return try {
            val proc = ProcessBuilder("/system/bin/sh", "-c", command)
                .directory(root)
                .start()
            proc.outputStream.close()

            val stdout = StringBuilder()
            val stderr = StringBuilder()
            val t1 = thread { drain(proc.inputStream, stdout) }
            val t2 = thread { drain(proc.errorStream, stderr) }

            val finished = proc.waitFor(30, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return "命令执行超时（30 秒）"
            }

            t1.join(2000)
            t2.join(2000)

            truncate(
                "退出代码：${proc.exitValue()}\n标准输出：\n$stdout\n错误输出：\n$stderr"
            )
        } catch (e: Exception) {
            "执行失败：${e.message}"
        }
    }

    private fun drain(stream: InputStream, sb: StringBuilder) {
        try {
            val reader = stream.bufferedReader()
            val buf = CharArray(4096)
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                if (sb.length < MAX_OUTPUT) sb.append(buf, 0, n)
            }
        } catch (ignored: Exception) {
        }
    }

    // =========================
    // DuckDuckGo 搜索
    // =========================

    private fun cleanDdgUrl(href: String): String {
        val full = if (href.startsWith("//")) "https:$href" else href
        return full.toHttpUrlOrNull()?.queryParameter("uddg") ?: full
    }

    private fun webSearch(args: JSONObject): String {
        val query = args.optString("query", "").trim()

        if (query.isEmpty()) return "搜索关键词不能为空"
        if (query.length > 300) return "搜索关键词过长"

        return try {
            val maxResults = args.optInt("max_results", 5).coerceIn(1, 8)

            val url = "https://html.duckduckgo.com/html/".toHttpUrl()
                .newBuilder()
                .addQueryParameter("q", query)
                .build()

            val html = Http.search.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }

            val doc = Jsoup.parse(html)
            val results = mutableListOf<Triple<String, String, String>>()

            for (item in doc.select(".result")) {
                val link = item.selectFirst(".result__a") ?: continue
                val href = link.attr("href").trim()
                if (href.isEmpty()) continue

                val snippet = item.selectFirst(".result__snippet")?.text() ?: ""
                results.add(Triple(link.text(), cleanDdgUrl(href), snippet))

                if (results.size >= maxResults) break
            }

            if (results.isEmpty()) {
                return "没有解析到搜索结果。DuckDuckGo 可能返回了验证页面或限制了请求。"
            }

            truncate(
                results.mapIndexed { i, (title, link, snippet) ->
                    "${i + 1}. $title\n链接：$link\n摘要：$snippet"
                }.joinToString("\n\n")
            )
        } catch (e: Exception) {
            "DuckDuckGo 搜索失败：${e.javaClass.simpleName}: ${e.message}"
        }
    }

    // =========================
    // 网页读取工具
    // =========================

    private val ipv4Literal = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    private fun extractText(root: Element): String {
        val sb = StringBuilder()
        NodeTraversor.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                if (node is TextNode) {
                    val t = node.text().trim()
                    if (t.isNotEmpty()) sb.append(t).append('\n')
                }
            }

            override fun tail(node: Node, depth: Int) {}
        }, root)
        return sb.toString().trim()
    }

    private fun webRead(args: JSONObject): String {
        val url = args.optString("url", "").trim()

        if (url.isEmpty()) return "网址不能为空"

        return try {
            val http = url.toHttpUrlOrNull() ?: return "网址无效，只允许 HTTP 或 HTTPS 网页"

            if (http.username.isNotEmpty() || http.password.isNotEmpty()) {
                return "不允许包含登录凭据的网址"
            }
            if (http.port != 80 && http.port != 443) return "不允许访问非标准端口"

            val host = http.host.lowercase()
            if (host == "localhost") return "不允许访问本机地址"

            // IP 直连不会经过 DNS 检查，这里单独校验
            if (host.contains(':') || ipv4Literal.matches(host)) {
                if (!isPublicAddress(InetAddress.getByName(host))) {
                    return "不允许访问内网或特殊 IP 地址"
                }
            }

            Http.web.newCall(Request.Builder().url(http).build()).execute().use { resp ->
                if (resp.isRedirect) return "网页发生跳转，请重新提供跳转后的网址"
                if (!resp.isSuccessful) return "网页读取失败：HTTP ${resp.code}"

                val type = resp.header("Content-Type").orEmpty().lowercase()
                if (!type.contains("text/html")) return "该地址不是 HTML 网页"

                val body = resp.body ?: return "网页内容为空"
                val source = body.source()
                val buffer = Buffer()
                var total = 0L

                while (true) {
                    val n = source.read(buffer, 8192)
                    if (n == -1L) break
                    total += n
                    if (total > MAX_WEB_SIZE) return "网页内容超过 2MB，停止读取"
                }

                val doc = Jsoup.parse(buffer.inputStream(), null, http.toString())
                doc.select("script, style, noscript, header, footer, nav").remove()

                val title = doc.title().ifBlank { "无标题" }
                val text = extractText(doc.body())

                truncate("网页标题：$title\n\n网页正文：\n$text", 10000)
            }
        } catch (e: Exception) {
            "网页读取失败：${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
