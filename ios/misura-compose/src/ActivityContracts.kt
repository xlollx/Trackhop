@file:Suppress("unused", "UNUSED_PARAMETER")
package androidx.activity.result.contract
open class ActivityResultContract<I, O>
class ActivityResult { val resultCode = 0; val data: android.content.Intent? = null }
object ActivityResultContracts { class OpenDocument : ActivityResultContract<Array<String>, android.net.Uri?>(); class OpenMultipleDocuments : ActivityResultContract<Array<String>, List<android.net.Uri>>(); class OpenDocumentTree : ActivityResultContract<android.net.Uri?, android.net.Uri?>(); class CreateDocument(m: String) : ActivityResultContract<String, android.net.Uri?>(); class GetContent : ActivityResultContract<String, android.net.Uri?>(); class RequestPermission : ActivityResultContract<String, Boolean>(); class StartActivityForResult : ActivityResultContract<android.content.Intent, ActivityResult>() }
