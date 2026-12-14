package sonora.multiroom.mobile

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

@OptIn(ExperimentalForeignApi::class)
private fun documentsPath(): String {
    val directory = NSFileManager.defaultManager.URLForDirectory(
        directory = NSDocumentDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = false,
        error = null,
    )
    return requireNotNull(directory?.path)
}

// When iOS is enabled, client.preferences_pb must be excluded from backup
// (NSURLIsExcludedFromBackupKey): two phones with one client id would take each other's stream.
fun MainViewController() = ComposeUIViewController {
    val directory = documentsPath()
    App(AppGraph("$directory/sonora.preferences_pb", "$directory/client.preferences_pb"))
}
