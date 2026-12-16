package com.example.swi.registry

import com.example.swi.core.IntegrationStatus
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class KelronmosRepoSummary(
    val name: String,
    val fullName: String,
    val isPrivate: Boolean,
    val defaultBranch: String,
    val primaryLanguage: String,
    val updatedAtIso: String,
    val htmlUrl: String,
    val stargazersCount: Int,
    val openIssuesCount: Int
)

data class KelronmosRepoCheckReport(
    val status: IntegrationStatus,
    val owner: String = "Kelronmos",
    val targetRepoName: String = "SWI-UNIVERSAL-DASHBOARD",
    val dashboardRepoStatus: String,
    val dashboardRepoHttpCode: Int?,
    val repositories: List<KelronmosRepoSummary>,
    val latencyMs: Long,
    val checkedAtEpochMs: Long,
    val usedRuntimeToken: Boolean,
    val summaryNote: String
)

/**
 * Live GitHub REST API v3 verifier for owner "Kelronmos".
 *
 * Security & Honesty Rules:
 * - Zero hardcoded tokens or secrets in source code.
 * - Optional PAT is accepted strictly in-memory at runtime from the operator to inspect private repos.
 * - Repo visibility or reachability never establishes APK signature or JOE execution authority.
 */
class KelronmosRepoVerifier {

    fun checkLiveRepositories(runtimeToken: String? = null): KelronmosRepoCheckReport {
        val started = System.currentTimeMillis()
        val tokenClean = runtimeToken?.trim()?.takeIf { it.isNotEmpty() }

        val targetUrl = "https://api.github.com/repos/Kelronmos/SWI-UNIVERSAL-DASHBOARD"
        val listUrl = if (tokenClean != null) {
            "https://api.github.com/user/repos?affiliation=owner&per_page=50&sort=updated"
        } else {
            "https://api.github.com/users/Kelronmos/repos?per_page=50&sort=updated"
        }

        var dashboardCode: Int? = null
        var dashboardStatus = "UNKNOWN"
        var parsedRepos = emptyList<KelronmosRepoSummary>()
        var listHttpCode: Int? = null
        var listError: String? = null

        runCatching {
            val (code, body) = fetchGitHubJson(targetUrl, tokenClean)
            dashboardCode = code
            dashboardStatus = when (code) {
                200 -> {
                    val obj = JSONObject(body)
                    val isPriv = obj.optBoolean("private", false)
                    val branch = obj.optString("default_branch", "main")
                    if (isPriv) "VERIFIED_PRIVATE ($branch)" else "VERIFIED_PUBLIC ($branch)"
                }
                404 -> "NOT_FOUND_OR_PRIVATE (HTTP 404)"
                401, 403 -> "AUTH_OR_RATE_LIMITED (HTTP $code)"
                else -> "HTTP_$code"
            }
        }.onFailure { err ->
            dashboardStatus = "OFFLINE_OR_UNREACHABLE (${err.javaClass.simpleName})"
        }

        runCatching {
            val (code, body) = fetchGitHubJson(listUrl, tokenClean)
            listHttpCode = code
            if (code == 200) {
                parsedRepos = parseRepoListJson(body)
            } else {
                listError = "GitHub HTTP $code"
            }
        }.onFailure { err ->
            listError = err.message ?: err.javaClass.simpleName
        }

        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        val connected = listHttpCode == 200 || dashboardCode == 200

        val note = when {
            connected -> "Verified live GitHub owner 'Kelronmos': ${parsedRepos.size} public repo(s) observed in ${elapsed}ms. Target SWI-UNIVERSAL-DASHBOARD: $dashboardStatus. (Repo reachability != APK signature)."
            listError != null -> "Live GitHub check unreachable ($listError). Device may be offline or sandboxed; canonical Kelronmos catalog remains inspectable locally."
            else -> "Kelronmos repo state unknown."
        }

        return KelronmosRepoCheckReport(
            status = if (connected) IntegrationStatus.CONNECTED else IntegrationStatus.NOT_CONNECTED,
            dashboardRepoStatus = dashboardStatus,
            dashboardRepoHttpCode = dashboardCode,
            repositories = parsedRepos,
            latencyMs = elapsed,
            checkedAtEpochMs = System.currentTimeMillis(),
            usedRuntimeToken = tokenClean != null,
            summaryNote = note
        )
    }

    private fun fetchGitHubJson(urlStr: String, token: String?): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SWI-Universal-Android/0.2.0")
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            code to body
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        val KNOWN_KELRONMOS_SWI_REPOS = listOf(
            "Kelronmos/SWI-V1-Module-1-10",
            "Kelronmos/SWI-V2-Modules-11-22",
            "Kelronmos/SWI-V3-Modules-11-22",
            "Kelronmos/SWI-V4-Beagle",
            "Kelronmos/structured-workflow-intelligence-rust",
            "Kelronmos/swi-firefly-memory",
            "Kelronmos/SWI-Node-Access-Boundary",
            "Kelronmos/SWI_V103_API_Foundation"
        )

        fun parseRepoListJson(jsonText: String): List<KelronmosRepoSummary> {
            return runCatching {
                val array = JSONArray(jsonText)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        add(
                            KelronmosRepoSummary(
                                name = obj.optString("name"),
                                fullName = obj.optString("full_name"),
                                isPrivate = obj.optBoolean("private", false),
                                defaultBranch = obj.optString("default_branch", "main"),
                                primaryLanguage = obj.optString("language", "Unknown").ifBlank { "Multi" },
                                updatedAtIso = obj.optString("updated_at", ""),
                                htmlUrl = obj.optString("html_url", ""),
                                stargazersCount = obj.optInt("stargazers_count", 0),
                                openIssuesCount = obj.optInt("open_issues_count", 0)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
