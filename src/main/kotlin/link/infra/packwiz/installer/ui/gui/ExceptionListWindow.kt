package link.infra.packwiz.installer.ui.gui

import dev.packupdater.sync.InstallTransaction.RecoveryException
import link.infra.packwiz.installer.request.RequestException
import link.infra.packwiz.installer.ui.IUserInterface.ExceptionListResult
import link.infra.packwiz.installer.ui.data.ExceptionDetails
import java.awt.*
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.net.*
import java.nio.file.AccessDeniedException
import java.util.concurrent.CompletableFuture
import javax.swing.*

internal data class Guidance(val heading: String, val advice: String)

internal fun guidance(error: Throwable, context: String = ""): Guidance {
	val causes = generateSequence(error) { it.cause }.take(12).toList()
	val text = (context + " " + causes.joinToString(" ") { it.message.orEmpty() }).lowercase()
	val status = causes.filterIsInstance<RequestException.Response.HTTP>().firstOrNull()?.res?.code
	val recovery = causes.filterIsInstance<RecoveryException>().firstOrNull()
	val denied = causes.any { it is AccessDeniedException } || "permission denied" in text || "used by another process" in text
	return when {
		recovery != null && denied ->
			Guidance("Recovery is paused", "The installer couldn’t replace “${recovery.relativePath.fileName}”. Close Minecraft and your launcher, then reopen the launcher and try again. Keep the .packupdater folder so recovery can finish.")
		recovery != null ->
			Guidance("Recovery is paused", "The installer couldn’t restore “${recovery.relativePath.fileName}”. Keep the .packupdater folder and ask the pack author for help. Show details lists the affected path.")
		context == "Launch options" ->
			Guidance("The installer couldn’t start", "Check the installer options in your launcher. If you didn’t set them up, ask the pack author for help.")
		"hash mismatch" in text || "invalid mod file hash" in text || "hash is invalid" in text ->
			Guidance("A file didn’t match the pack", "The update stopped before installing the file. Try again. If this keeps happening, ask the pack author to check the download.")
		"another pack update" in text ->
			Guidance("Another update is running", "Wait for the other installer to finish, then launch the pack again.")
		"no space left" in text || "not enough space" in text ->
			Guidance("There’s not enough disk space", "Free up space on the drive where Minecraft is installed, then try again.")
		denied ->
			Guidance("A file couldn’t be changed", "Close other copies of Minecraft and check that you can write to the pack folder. Then try again.")
		status == 404 || causes.any { it is RequestException.Response.File.FileNotFound } ->
			Guidance("A pack file is missing", "Ask the pack author to check the file or download link. Try again after it’s been restored.")
		status == 403 || status == 401 ->
			Guidance("The download needs permission", "Check that you have access to this pack. If you’re unsure, ask the pack author for help.")
		status == 429 || (status != null && status >= 500) ->
			Guidance("The download server is busy", "Wait a few minutes, then try again.")
		causes.any { it is UnknownHostException || it is SocketException || it is SocketTimeoutException } ||
			"timed out" in text || "connection timeout" in text ->
			Guidance("The download was interrupted", "Check your internet connection, then try again. If you’re online, the server may be temporarily unavailable.")
		"manifest" in text || "parse" in text ->
			Guidance("The installer couldn’t read the pack", "Try launching again. If the problem continues, share the details with the pack author before changing any files.")
		else -> Guidance("The update couldn’t finish", "Try again. If the problem continues, open the details and share them with the pack author.")
	}
}

class ExceptionListWindow(
	errors: List<ExceptionDetails>,
	future: CompletableFuture<ExceptionListResult>,
	numTotal: Int,
	allowsIgnore: Boolean,
	parentWindow: JFrame?,
	private val fatal: Boolean = false
) : JDialog(parentWindow, "PackUpdater", true) {
	init {
		defaultCloseOperation = DISPOSE_ON_CLOSE
		val first = errors.first()
		val links = errors.mapNotNull { it.modUrl }.distinct()
		val advice = if (links.isNotEmpty()) Guidance("Some mods need a manual download",
			"Open the mod pages, download the missing files into the pack’s mods folder, then try again.")
		else guidance(first.exception, if (fatal) first.name else "")
		val panel = JPanel(BorderLayout(0, 16)).apply { border = InstallerTheme.padding(22) }
		contentPane = panel
		val summary = JPanel(BorderLayout(0, 10))
		summary.add(InstallerTheme.heading(advice.heading, 21f), BorderLayout.NORTH)
		summary.add(JTextArea(advice.advice, 0, 36).apply {
			font = UIManager.getFont("Label.font")
			lineWrap = true
			wrapStyleWord = true
			isEditable = false
			isOpaque = false
			isFocusable = false
			setSize(preferredSize.width, Short.MAX_VALUE.toInt())
		}, BorderLayout.CENTER)
		if (!fatal) {
			val label = if (errors.size == 1) "File: ${first.name.take(55)}" else "${errors.size} of $numTotal files need attention"
			summary.add(InstallerTheme.caption(label), BorderLayout.SOUTH)
		}
		panel.add(summary, BorderLayout.NORTH)
		val trace = JTextArea(11, 40).apply {
			isEditable = false
			font = Font(Font.MONOSPACED, Font.PLAIN, 12)
			border = InstallerTheme.padding(10)
			accessibleContext.accessibleName = "Technical details"
		}
		val details = JScrollPane(trace).apply { isVisible = false }
		panel.add(details, BorderLayout.CENTER)
		val actions = JPanel(BorderLayout(12, 0))
		actions.add(JButton("Show details").apply {
			addActionListener {
				if (trace.text.isEmpty()) {
					trace.text = errors.joinToString("\n\n") { "${it.name}\n${it.modUrl.orEmpty()}\n${it.exception.stackTraceToString()}" }
					trace.caretPosition = 0
				}
				details.isVisible = !details.isVisible
				text = if (details.isVisible) "Hide details" else "Show details"
				pack()
				setLocationRelativeTo(parentWindow)
			}
		}, BorderLayout.WEST)
		fun finish(result: ExceptionListResult) {
			future.complete(result)
			dispose()
		}
		val buttons = JPanel(FlowLayout(FlowLayout.RIGHT, 6, 0))
		if (links.isNotEmpty()) buttons.add(JButton("Open mod pages").apply {
			addActionListener {
				CompletableFuture.runAsync {
					try {
						links.map(::URI).filter { it.scheme in listOf("https", "http") }.forEach { Desktop.getDesktop().browse(it) }
					} catch (_: Exception) {
						EventQueue.invokeLater { text = "See links in details" }
					}
				}
			}
		})
		if (allowsIgnore && first.exception !is RecoveryException) buttons.add(JButton("Skip update").apply {
			addActionListener { finish(ExceptionListResult.IGNORE) }
		})
		val close = JButton("Close").apply { addActionListener { finish(ExceptionListResult.CANCEL) } }
		buttons.add(close)
		val primary = if (fatal) close else JButton("Try again").apply {
			addActionListener { finish(ExceptionListResult.CONTINUE) }
			buttons.add(this)
		}
		rootPane.defaultButton = InstallerTheme.primary(primary)
		actions.add(buttons, BorderLayout.EAST)
		panel.add(actions, BorderLayout.SOUTH)
		rootPane.registerKeyboardAction({ finish(ExceptionListResult.CANCEL) },
			KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW)
		addWindowListener(object : WindowAdapter() {
			override fun windowClosed(e: WindowEvent) { future.complete(ExceptionListResult.CANCEL) }
		})
		pack()
		setLocationRelativeTo(parentWindow)
	}
}
