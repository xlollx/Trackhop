@file:Suppress("unused", "UNUSED_PARAMETER")
package androidx.activity.compose
import androidx.compose.runtime.Composable
@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {}
class ManagedActivityResultLauncher<I, O> { fun launch(i: I) {} }
@Composable fun <I, O> rememberLauncherForActivityResult(c: androidx.activity.result.contract.ActivityResultContract<I, O>, done: (O) -> Unit): ManagedActivityResultLauncher<I, O> = TODO()
