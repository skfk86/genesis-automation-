package com.genesis.app.ext

import android.content.Context
import android.net.Uri
import com.genesis.app.security.SecretStore
import com.genesis.extensions.AuthKind
import com.genesis.extensions.BoundTool
import com.genesis.extensions.Catalog
import com.genesis.extensions.LoopbackReceiver
import com.genesis.extensions.McpOAuth
import com.genesis.extensions.OAuthTokens
import com.genesis.extensions.TokenSource
import com.genesis.extensions.ConnectorConfig
import com.genesis.extensions.Connectors
import com.genesis.extensions.McpClient
import com.genesis.extensions.McpException
import com.genesis.extensions.McpTool
import com.genesis.extensions.Skill
import com.genesis.extensions.SkillException
import com.genesis.extensions.Skills
import com.genesis.extensions.UrlConnectionTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The person's connectors (remote MCP servers) and skills, kept on the phone. Keys go to the
 * encrypted [SecretStore]; the list itself holds no secret. Skills are SKILL.md files in the app's
 * private folder.
 */
object ExtensionStore {
    private val LIST = ListSerializer(ConnectorConfig.serializer())
    private val json = Json { ignoreUnknownKeys = true }
    private fun p(c: Context) = c.getSharedPreferences("genesis_ext", Context.MODE_PRIVATE)
    private fun keyName(id: String) = "mcp_key_$id"

    fun connectors(c: Context): List<ConnectorConfig> =
        runCatching { json.decodeFromString(LIST, p(c).getString("connectors", null) ?: "[]") }.getOrDefault(emptyList())

    private fun save(c: Context, list: List<ConnectorConfig>) =
        p(c).edit().putString("connectors", json.encodeToString(LIST, list)).apply()

    fun put(c: Context, config: ConnectorConfig, key: String?) {
        save(c, connectors(c).filter { it.id != config.id } + config)
        if (key != null) SecretStore(c).put(keyName(config.id), SecretStore.cleanKey(key))
        ConnectorHub.forget(config.id)
    }

    fun update(c: Context, config: ConnectorConfig) {
        save(c, connectors(c).map { if (it.id == config.id) config else it })
        ConnectorHub.forget(config.id)
    }

    fun remove(c: Context, id: String) {
        save(c, connectors(c).filter { it.id != id })
        SecretStore(c).put(keyName(id), null)
        SecretStore(c).put(oauthName(id), null)
        ConnectorHub.forget(id)
    }

    fun key(c: Context, id: String): String? = SecretStore(c).apiKey(keyName(id))

    private fun oauthName(id: String) = "mcp_oauth_$id"
    fun tokens(c: Context, id: String): OAuthTokens? =
        SecretStore(c).get(oauthName(id))?.let { runCatching { json.decodeFromString(OAuthTokens.serializer(), it) }.getOrNull() }
    fun saveTokens(c: Context, id: String, t: OAuthTokens?) =
        SecretStore(c).put(oauthName(id), t?.let { json.encodeToString(OAuthTokens.serializer(), it) })

    /** The token for a signed-in connector, renewed with its refresh token when it runs out. */
    fun tokenSource(c: Context, id: String): TokenSource = object : TokenSource {
        override fun authorization(): String? = tokens(c, id)?.let { "Bearer ${it.accessToken}" }
        override suspend fun refresh(): Boolean {
            val t = tokens(c, id) ?: return false
            val n = runCatching { McpOAuth().refresh(t) }.getOrNull() ?: return false
            saveTokens(c, id, n)
            return true
        }
    }

    /**
     * One-tap sign-in: finds the service's sign-in page, opens it in the browser, and waits for
     * the browser to come back to a one-time address on this phone. [openBrowser] shows the page.
     */
    suspend fun signIn(c: Context, config: ConnectorConfig, openBrowser: (String) -> Unit) {
        val oauth = McpOAuth()
        val server = oauth.discover(config.url) ?: throw McpException("هذه الخدمة لا تدعم تسجيل الدخول بضغطة.")
        LoopbackReceiver().use { rx ->
            val pending = oauth.start(config.url, server, rx.redirectUri)
            openBrowser(pending.url)
            val answer = rx.await()
            answer["error"]?.let { throw McpException(if (it == "access_denied") "ألغيتَ تسجيل الدخول." else "رفضت الخدمة تسجيل الدخول ($it).") }
            if (answer["state"] != pending.state) throw McpException("رد تسجيل الدخول غير مطابق، فلم أقبله. حاول مرة أخرى.")
            val tokens = oauth.finish(pending, answer["code"].orEmpty())
            put(c, config.copy(auth = AuthKind.OAUTH), key = null)
            saveTokens(c, config.id, tokens)
        }
    }

    /**
     * One-tap GitHub: GitHub has no self-registration for apps, so it uses the device flow.
     * [showCode] gets the short code to paste on github.com/login/device (the page opens next).
     */
    suspend fun signInGitHub(c: Context, config: ConnectorConfig, showCode: (code: String, url: String) -> Unit) {
        val flow = com.genesis.extensions.GitHubDeviceFlow(com.genesis.extensions.Catalog.GITHUB_CLIENT_ID)
        val code = flow.start()
        showCode(code.userCode, code.verificationUri)
        val tokens = flow.await(code, config.url)
        put(c, config.copy(auth = AuthKind.OAUTH), key = null)
        saveTokens(c, config.id, tokens)
    }

    // ---- Library ----

    /** Library skills already added (their ids). */
    fun hasSkill(c: Context, name: String) = File(skillDir(c), fileName(name)).exists()

    fun installLibrarySkill(c: Context, id: String): Skill? = Catalog.skill(id)?.let { addSkill(c, it.markdown) }

    /** Turns a skill off without deleting it. */
    fun skillEnabled(c: Context, name: String) = name !in p(c).getStringSet("skills_off", emptySet()).orEmpty()
    fun setSkillEnabled(c: Context, name: String, on: Boolean) {
        val off = p(c).getStringSet("skills_off", emptySet()).orEmpty().toMutableSet()
        if (on) off -= name else off += name
        p(c).edit().putStringSet("skills_off", off).apply()
    }

    // ---- Skills ----

    private fun skillDir(c: Context) = File(c.filesDir, "skills").apply { mkdirs() }

    fun skills(c: Context): List<Skill> = skillDir(c).listFiles { f -> f.extension == "md" }.orEmpty()
        .sortedBy { it.name }
        .mapNotNull { f -> runCatching { Skills.parse(f.readText(), f.nameWithoutExtension) }.getOrNull() }

    /** Checks and saves a SKILL.md; a skill with the same name is replaced. */
    fun addSkill(c: Context, text: String, fallbackName: String? = null): Skill {
        val skill = Skills.parse(text, fallbackName)
        File(skillDir(c), fileName(skill.name)).writeText(text)
        return skill
    }

    fun removeSkill(c: Context, name: String) {
        File(skillDir(c), fileName(name)).delete()
        setSkillEnabled(c, name, true)
    }

    /** The skills the agent may use now (added and switched on). */
    fun activeSkills(c: Context) = skills(c).filter { skillEnabled(c, it.name) }

    private fun fileName(name: String) = name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(60) + ".md"

    /** A skill read from a link or a file, checked but not saved yet: the person reads it first. */
    class SkillDraft(val skill: Skill, val text: String, val fallbackName: String?, val source: String)

    /** Downloads a SKILL.md and checks it, without saving: [addDraft] saves it once the person agrees. */
    suspend fun fetchSkill(c: Context, url: String): SkillDraft = withContext(Dispatchers.IO) {
        val raw = Skills.rawUrl(url)
        val text = try {
            UrlConnectionTransport(20_000).send("GET", raw, emptyMap(), null).use { r ->
                if (r.code !in 200..299) throw SkillException("لم أستطع تحميل الملف (رمز ${r.code}). تأكد أن الرابط لملف SKILL.md عام.")
                val sb = StringBuilder()
                val buf = CharArray(8_192)
                while (sb.length <= Skills.MAX_SIZE) { val n = r.body.read(buf); if (n < 0) break; sb.append(buf, 0, n) }
                sb.toString()
            }
        } catch (e: SkillException) {
            throw e
        } catch (e: IllegalArgumentException) {
            throw SkillException("الرابط يجب أن يبدأ بـ https://")
        } catch (e: java.io.IOException) {
            throw SkillException("تعذّر تحميل الرابط (${e.javaClass.simpleName}). تأكد من الإنترنت.")
        }
        val fallback = raw.substringBeforeLast("/SKILL.md").substringAfterLast('/').takeIf { raw.endsWith("/SKILL.md") }
        SkillDraft(Skills.parse(text, fallback), text, fallback, raw)
    }

    fun readSkillFile(c: Context, uri: Uri): SkillDraft {
        val text = c.contentResolver.openInputStream(uri)?.use { it.readBytes().take(Skills.MAX_SIZE + 1).toByteArray().toString(Charsets.UTF_8) }
            ?: throw SkillException("تعذّر فتح الملف.")
        return SkillDraft(Skills.parse(text, null), text, null, "ملف من الهاتف")
    }

    /** Saves a skill the person read and accepted. */
    fun addDraft(c: Context, d: SkillDraft): Skill = addSkill(c, d.text, d.fallbackName)

    /** True when the agent loop has something beyond the phone's own commands. */
    fun active(c: Context) = connectors(c).any { it.enabled } || activeSkills(c).isNotEmpty()
}

/** Live connections to the connectors, with their tool lists cached for a few minutes. */
object ConnectorHub {
    private class Live(val client: McpClient, var tools: List<McpTool>?, var at: Long)
    private val live = mutableMapOf<String, Live>()
    private const val TTL = 10 * 60_000L

    @Synchronized fun forget(id: String) { live.remove(id) }

    @Synchronized private fun client(c: Context, config: ConnectorConfig): Live =
        live.getOrPut(config.id) {
            val client = when (config.auth) {
                AuthKind.OAUTH -> McpClient(config.url, auth = ExtensionStore.tokenSource(c, config.id))
                AuthKind.KEY -> McpClient(config.url, Connectors.authHeaders(ExtensionStore.key(c, config.id)))
                AuthKind.NONE -> McpClient(config.url)
            }
            Live(client, null, 0)
        }

    /** Connects and lists the tools (used by the "test" button and by the agent). */
    suspend fun tools(c: Context, config: ConnectorConfig, fresh: Boolean = false): List<McpTool> {
        val l = client(c, config)
        val cached = l.tools
        if (!fresh && cached != null && System.currentTimeMillis() - l.at < TTL) return cached
        return l.client.listTools().also { l.tools = it; l.at = System.currentTimeMillis() }
    }

    /** Every enabled connector's tools; a connector that fails is skipped and named in the errors. */
    suspend fun boundTools(c: Context): Pair<List<BoundTool>, List<String>> {
        val tools = mutableListOf<BoundTool>()
        val errors = mutableListOf<String>()
        for (config in ExtensionStore.connectors(c).filter { it.enabled }) {
            try {
                tools += Connectors.bind(config, client(c, config).client, tools(c, config))
            } catch (e: McpException) {
                errors += "${config.label}: ${e.userMessage}"
            } catch (e: Exception) {
                errors += "${config.label}: ${e.javaClass.simpleName}"
            }
        }
        return tools to errors
    }
}
