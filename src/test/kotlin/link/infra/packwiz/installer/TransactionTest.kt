package link.infra.packwiz.installer

import link.infra.packwiz.installer.target.Side
import link.infra.packwiz.installer.target.path.PackwizFilePath
import link.infra.packwiz.installer.ui.IUserInterface
import link.infra.packwiz.installer.ui.cli.CLIHandler
import link.infra.packwiz.installer.ui.data.ExceptionDetails
import link.infra.packwiz.installer.ui.data.IOptionDetails
import link.infra.packwiz.installer.ui.data.OptionGroup
import okio.Path.Companion.toPath
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class TransactionTest {
	@get:Rule val temp = TemporaryFolder()
	private val source by lazy { temp.newFolder("pack") }
	private val game by lazy { temp.newFolder("game") }
	private val options by lazy {
		val folder = PackwizFilePath(game.absolutePath.toPath())
		UpdateManager.Options(PackwizFilePath(source.absolutePath.toPath(), "pack.toml"),
			folder / "packwiz.json", folder, folder, Side.CLIENT, 0)
	}
	private var choices = 0
	private var onRetry: (() -> Unit)? = null
	private fun runInstaller() {
		UpdateManager(options, object : IUserInterface by CLIHandler() {
			override fun showErrorAndExit(message: String, e: Exception?): Nothing = throw AssertionError(message, e)
			override fun showExceptions(exceptions: List<ExceptionDetails>, numTotal: Int, allowsIgnore: Boolean): IUserInterface.ExceptionListResult {
				onRetry?.let {
					onRetry = null
					it()
					return IUserInterface.ExceptionListResult.CONTINUE
				}
				throw IllegalStateException("Download failed", exceptions.first().exception)
			}
			override fun showOptions(options: List<IOptionDetails>, groups: List<OptionGroup>): Boolean {
				choices++
				options.forEach { it.optionValue = false }
				return false
			}
		})
	}

	private fun sha(data: String) = MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
		.joinToString("") { "%02x".format(it.toInt() and 255) }

	private fun publish(version: String, second: String) {
		val files = mapOf("config/a.txt" to version, second to version, "optional.pw.toml" to """
			name = "Optional"
			filename = "optional.txt"
			[download]
			url = "https://example.invalid/optional.txt"
			hash-format = "sha256"
			hash = "${sha("optional")}"
			[option]
			optional = true
			default = true
		""".trimIndent())
		val index = buildString {
			append("hash-format = \"sha256\"\n")
			for ((name, content) in files) {
				File(source, name).apply { parentFile.mkdirs(); writeText(content) }
				append("[[files]]\nfile = \"$name\"\nhash = \"${sha(content)}\"\n")
				if (name.endsWith(".toml")) append("metafile = true\n")
			}
		}
		File(source, "index.toml").writeText(index)
		File(source, "pack.toml").writeText("""
			name = "Transaction test"
			pack-format = "packwiz:1.1.0"
			[versions]
			minecraft = "$version"
			[index]
			file = "index.toml"
			hash-format = "sha256"
			hash = "${sha(index)}"
		""".trimIndent())
	}

	@Test fun retryRechecksAndCommitsOnlyTheRepairedPack() {
		publish("v1", "old.txt")
		runInstaller()
		publish("v2", "new.txt")
		File(source, "new.txt").writeText("broken")
		onRetry = {
			assertEquals("v1", File(game, "config/a.txt").readText())
			assertTrue(File(game, "old.txt").exists())
			publish("v2", "new.txt")
		}
		runInstaller()
		assertNull(onRetry)
		assertEquals("v2", File(game, "new.txt").readText())
		assertFalse(File(game, "old.txt").exists())
	}

	@Test fun rejectedDownloadDoesNotCommitAnyFiles() {
		publish("v1", "old.txt")
		runInstaller()
		val manifest = File(game, "packwiz.json").readText()
		val launcher = File(game, "mmc-pack.json")
		val original = """{"formatVersion":1,"components":[{"uid":"net.minecraft","version":"v1"}]}"""
		launcher.writeText(original)
		publish("v2", "new.txt")
		File(source, "new.txt").writeText("incorrect")
		val failure = assertThrows(AssertionError::class.java) { runInstaller() }
		assertTrue(generateSequence<Throwable>(failure) { it.cause }.last().message!!.contains("Hash mismatch"))
		assertEquals(manifest, File(game, "packwiz.json").readText())
		assertEquals(original, launcher.readText())
		assertEquals("v1", File(game, "config/a.txt").readText())
		assertTrue(File(game, "old.txt").exists())
		assertFalse(File(game, "new.txt").exists())
		publish("v2", "new.txt")
		runInstaller()
		assertEquals("v2", File(game, "config/a.txt").readText())
		assertTrue(launcher.readText().contains("v2"))
		assertFalse(File(game, "old.txt").exists())
		assertEquals(1, choices)
	}

	@Test fun verifyIsReadOnlyAndRepairPreservesEditsAndChoices() {
		publish("v1", "other.txt")
		runInstaller()
		val config = File(game, "config/a.txt")
		val request = File(game, ".packupdater/request")
		val manifest = File(game, "packwiz.json").readText()
		config.writeText("local")
		request.writeText("verify")
		runInstaller()
		assertEquals("local", config.readText())
		assertEquals(manifest, File(game, "packwiz.json").readText())
		assertFalse(request.exists())
		assertTrue(File(game, ".packupdater/last-update.properties").readText().contains("replace.count=1"))
		request.writeText("repair")
		runInstaller()
		assertEquals("v1", config.readText())
		val backup = request.parentFile.listFiles()!!.single { it.name.startsWith("local-") }
		assertEquals("local", File(backup, "config/a.txt").readText())
		assertEquals(1, choices)
		assertFalse(File(game, "optional.txt").exists())
	}
}
