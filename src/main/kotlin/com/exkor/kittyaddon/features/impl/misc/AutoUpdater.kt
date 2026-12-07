package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.KittyClient
import com.exkor.kittyaddon.config.types.ButtonSetting
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.features.KittyMsg
import com.exkor.kittyaddon.features.Misc
import com.exkor.kittyaddon.utils.ThreadUtils
import com.google.gson.JsonParser
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.zip.ZipFile

/**
 * Checks the KittyAddon relay for a newer version when you join a world, and offers it in chat. Clicking Update (or
 * /ka update) downloads it and checks it; it's put in place when the game closes, so it's in from your next launch.
 */
object AutoUpdater: Feature("Tells you when a new KittyAddon is out and installs it for you when you click Update.", name = "Auto Updater") {
    /** Where releases live: <this>/<minecraft version>/latest.json and the jar it names. */
    private const val UPDATE_BASE = "https://kittyaddon-cosmetics.exkorrrrr.workers.dev/updates"

    private val checkNow by ButtonSetting("Check Now") { checkForUpdate(true) }

    private class Release(val version: String, val file: String, val sha256: String)

    private val http by lazy { HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build() }
    private var checked = false
    @Volatile private var latest: Release? = null
    @Volatile private var busy = false
    // The update downloaded this session, waiting for the game to close
    @Volatile private var staged: Path? = null

    private val container get() = FabricLoader.getInstance().getModContainer("kittyaddon").orElseThrow()
    /** Like "2.3.0+26.2": the mod's version, then the Minecraft version it's built for. */
    private val fullVersion get() = container.metadata.version.friendlyString
    private val modVersion get() = fullVersion.substringBefore('+')
    private val mcVersion get() = fullVersion.substringAfter('+', "")

    private const val PENDING = ".kittyaddon-update.pending"

    override fun init() {
        // Left behind by the last update once it's in
        container.origin.paths.firstOrNull()?.parent?.let { runCatching { Files.deleteIfExists(it.resolve(PENDING)) } }
        ClientPlayConnectionEvents.JOIN.register { _, _, _ ->
            if (enabled && !checked) { checked = true; checkForUpdate(false) }
        }
    }

    /** Looks for a newer version; [loud] also says when you're already up to date. */
    fun checkForUpdate(loud: Boolean) {
        if (mcVersion.isEmpty()) return
        ThreadUtils.async {
            val r = runCatching { fetchLatest() }.onFailure { KittyClient.logger.warn("Update check failed: ${it.message}") }.getOrNull()
            Minecraft.getInstance().execute {
                when {
                    r == null -> if (loud) KittyMsg.send("§cCouldn't check for updates.")
                    !newer(r.version, modVersion) -> if (loud) KittyMsg.send("You're on the latest KittyAddon ($modVersion).")
                    staged != null -> if (loud) KittyMsg.send("KittyAddon ${r.version} installs when you close the game.")
                    else -> { latest = r; announce(r) }
                }
            }
        }
    }

    private fun fetchLatest(): Release {
        val res = http.send(HttpRequest.newBuilder(URI("$UPDATE_BASE/$mcVersion/latest.json")).timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofString())
        check(res.statusCode() == 200) { "HTTP ${res.statusCode()}" }
        val o = JsonParser.parseString(res.body()).asJsonObject
        val file = o["file"].asString
        // Only ever a plain jar name next to latest.json
        require(Regex("""[A-Za-z0-9._+-]+\.jar""").matches(file)) { "bad file name" }
        return Release(o["version"].asString, file, o["sha256"].asString.lowercase())
    }

    private fun announce(r: Release) {
        val button = Component.literal("§a§l[Update]").withStyle(Style.EMPTY
            .withClickEvent(ClickEvent.RunCommand("/ka update"))
            .withHoverEvent(HoverEvent.ShowText(Component.literal("Download KittyAddon ${r.version}; it's put in when you close the game"))))
        KittyMsg.send("§eKittyAddon ${r.version} is out (you have $modVersion). ")
        Misc.addChatMessage(Component.literal("  ").append(button))
    }

    /** Numeric compare of dotted versions: is [a] newer than [b]? */
    private fun newer(a: String, b: String): Boolean {
        val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** /ka update: downloads the newest version, checks it, and puts it in when the game closes. */
    fun update() {
        val r = latest
        when {
            FabricLoader.getInstance().isDevelopmentEnvironment -> { KittyMsg.send("§cNot updating a development build."); return }
            staged != null -> { KittyMsg.send("The update is ready; it goes in when you close the game."); return }
            busy -> { KittyMsg.send("Already downloading."); return }
            r == null -> { KittyMsg.send("Checking for updates..."); checkForUpdate(true); return }
        }
        val jar = container.origin.paths.firstOrNull()?.takeIf { it.toString().endsWith(".jar") }
        if (jar == null) { KittyMsg.send("§cCouldn't find KittyAddon's jar to replace."); return }
        busy = true
        KittyMsg.send("Downloading KittyAddon ${r!!.version}...")
        ThreadUtils.async {
            val result = runCatching { download(r, jar) }
            busy = false
            Minecraft.getInstance().execute {
                result.onSuccess { KittyMsg.send("§aKittyAddon ${r.version} is ready. It goes in when you close the game.") }
                    .onFailure { KittyClient.logger.warn("Update failed", it); KittyMsg.send("§cUpdate failed: ${it.message}") }
            }
        }
    }

    private fun download(r: Release, oldJar: Path) {
        val dir = oldJar.parent
        val tmp = dir.resolve("$PENDING.part")
        val res = http.send(HttpRequest.newBuilder(URI("$UPDATE_BASE/$mcVersion/${r.file.replace("+", "%2B")}")).timeout(Duration.ofMinutes(5)).build(), HttpResponse.BodyHandlers.ofFile(tmp))
        check(res.statusCode() == 200) { "HTTP ${res.statusCode()}" }
        val sha = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(tmp)).joinToString("") { "%02x".format(it) }
        if (sha != r.sha256) { Files.deleteIfExists(tmp); error("the download was damaged, try again") }
        // Make sure it really is KittyAddon before it replaces anything
        ZipFile(tmp.toFile()).use { zip ->
            val meta = zip.getEntry("fabric.mod.json")?.let { e -> zip.getInputStream(e).reader().readText() } ?: error("not a mod")
            require(JsonParser.parseString(meta).asJsonObject["id"]?.asString == "kittyaddon") { "not KittyAddon" }
            requireNotNull(zip.getEntry("com/exkor/kittyaddon/updater/Swap.class")) { "the update can't install itself" }
        }
        // Not named .jar until it's swapped in, so the game never loads two copies
        val staged = dir.resolve(PENDING)
        Files.move(tmp, staged, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        this.staged = staged
        val target = dir.resolve(r.file)
        val java = ProcessHandle.current().info().command().orElse("java")
        val pid = ProcessHandle.current().pid().toString()
        // A JVM hook, so it also runs when the game is closed from outside (a launcher's kill button)
        Runtime.getRuntime().addShutdownHook(Thread {
            runCatching {
                ProcessBuilder(java, "-cp", staged.toString(), "com.exkor.kittyaddon.updater.Swap", pid, oldJar.toString(), staged.toString(), target.toString())
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            }
        })
    }
}
