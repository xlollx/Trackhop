package com.xlollx.songport.community

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * The real database's stand-in: community/schema.sql, whole, on a local PostgreSQL, behind the few lines of
 * Supabase's REST layer the app uses (POST /rest/v1/rpc/<function>, run as the role `anon`, arguments by name).
 * Needs a server on PGHOST:PGPORT (127.0.0.1:54329) as in community/attack_test.py; without one the tests that
 * use it are skipped, and fail where TRACKHOP_NEED_PG says there must be one (.github/workflows/build.yml).
 */
class CommunityDatabase : AutoCloseable {
    val calls = CopyOnWriteArrayList<Pair<String, JsonObject>>()
    private val server: HttpServer
    val target: CommunityServer.Target

    init {
        val there = runCatching { psql("select 1;", "postgres", "postgres") == "1" }.getOrDefault(false)
        if (System.getenv("TRACKHOP_NEED_PG") != null) check(there) { "no PostgreSQL on $HOST:$PORT" }
        assumeTrue("no PostgreSQL on $HOST:$PORT", there)
        psql("drop database if exists $DB;", "postgres", "postgres")
        psql("create database $DB;", "postgres", "postgres")
        psql(ROLES)
        psql(File(root(), "community/schema.sql").readText())
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            val fn = x.requestURI.path.removePrefix("/rest/v1/rpc/")
            val body = Json.parseToJsonElement(x.requestBody.readBytes().toString(Charsets.UTF_8)) as JsonObject
            calls += fn to body
            val ok = x.requestMethod == "POST" && x.requestHeaders.getFirst("apikey") == KEY && x.requestHeaders.getFirst("Content-Type") == "application/json" && Regex("[a-z_]+").matches(fn)
            val out = if (!ok) null else runCatching {
                psql("select public.$fn(${body.entries.joinToString { (k, v) -> require(Regex("[a-z_]+").matches(k)); "$k => ${quote(v.jsonPrimitive.content)}" }});", user = "authenticator", role = "anon")
            }.getOrNull()
            val bytes = (out ?: """{"message":"no"}""").toByteArray()
            x.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            x.sendResponseHeaders(if (out == null) 400 else 200, bytes.size.toLong())
            x.responseBody.use { it.write(bytes) }
        }
        server.start()
        target = CommunityServer.Target("http://127.0.0.1:${server.address.port}", KEY, "http://127.0.0.1:${server.address.port}/status.json", testing = true)
    }

    /** As the maintainer in the SQL editor. */
    fun owner(sql: String): String = psql(sql)

    override fun close() = server.stop(0)

    companion object {
        const val KEY = "sb_publishable_for_the_tests_only"
        private const val DB = "th_community_core_test"
        private val HOST = System.getenv("PGHOST") ?: "127.0.0.1"
        private val PORT = System.getenv("PGPORT") ?: "54329"

        fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "community/schema.sql").isFile }
        fun quote(s: String) = "'" + s.replace("'", "''") + "'"

        private fun psql(sql: String, db: String = DB, user: String = "postgres", role: String? = null): String {
            val p = ProcessBuilder("psql", "-X", "-q", "-At", "-h", HOST, "-p", PORT, "-U", user, "-d", db, "-v", "ON_ERROR_STOP=1")
                .apply { environment()["PGCLIENTENCODING"] = "UTF8"; role?.let { environment()["PGOPTIONS"] = "-c role=$it" } }.start()
            val err = StringBuilder()
            val reader = Thread { err.append(p.errorStream.bufferedReader().readText()) }.apply { start() }
            p.outputStream.use { it.write(sql.toByteArray()) }
            val out = p.inputStream.readBytes().toString(Charsets.UTF_8).trim()
            check(p.waitFor(30, TimeUnit.SECONDS)) { "psql hangs" }
            reader.join()
            check(p.exitValue() == 0) { err.toString() }
            return out
        }

        /** Supabase's roles and default privileges, as attack_test.py makes them. */
        private const val ROLES = """
          do ${'$'}${'$'} begin
            if not exists (select 1 from pg_roles where rolname = 'anon') then create role anon nologin; end if;
            if not exists (select 1 from pg_roles where rolname = 'authenticated') then create role authenticated nologin; end if;
            if not exists (select 1 from pg_roles where rolname = 'service_role') then create role service_role nologin bypassrls; end if;
            if not exists (select 1 from pg_roles where rolname = 'authenticator') then create role authenticator login noinherit; end if;
          end ${'$'}${'$'};
          grant anon, authenticated, service_role to authenticator;
          grant usage on schema public to anon, authenticated, service_role;
          alter default privileges grant execute on functions to public;
          alter default privileges in schema public grant all on functions to anon, authenticated, service_role;
        """
    }
}
