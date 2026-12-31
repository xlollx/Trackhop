@file:Suppress("unused", "UNUSED_PARAMETER")
package androidx.compose.ui.res
import androidx.compose.runtime.Composable
@Composable fun stringResource(id: Int): String = ""
@Composable fun stringResource(id: Int, vararg args: Any): String = ""
@Composable fun pluralStringResource(id: Int, n: Int): String = ""
@Composable fun pluralStringResource(id: Int, n: Int, vararg args: Any): String = ""
@Composable fun stringArrayResource(id: Int): Array<String> = emptyArray()
@Composable fun painterResource(id: Int): androidx.compose.ui.graphics.painter.Painter = TODO()
@Composable fun colorResource(id: Int): androidx.compose.ui.graphics.Color = TODO()
