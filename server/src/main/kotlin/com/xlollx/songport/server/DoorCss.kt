package com.xlollx.songport.server

/**
 * The pages of a server of several people before anyone is signed in (sign-in, invitation): one card in the middle,
 * the mark above it, the button as wide as the fields, at any width. Shorthands as in [LookCss]; it comes after the
 * phone's look, whose "bare" pages these are.
 */
internal object DoorCss {
    /** The paths of these pages, as [Html.page] gets them. */
    val PATHS = setOf("login", "invite")

    val CSS: String by lazy {
        LookCss.names("""
/* before the sign-in */
§§ body.door>.top{position:static;justify-content:center;padding:calc(28px + env(safe-area-inset-top)) 16px 0;background:none;box-shadow:none;border:0;color:var(--ink);--top-ink:var(--ink)}
§§ body.door>.top>.support{display:none}
§§ body.door>main{max-width:440px;margin:0 auto;padding:0 16px}
§§ body.door .head{display:block;margin:0;padding:20px 0 16px}
§§ body.door .head h1{margin:0;text-align:center}
§§ body.door form.card>button{display:block;width:100%;min-height:48px;margin:20px 0 0}
§§ body.door form.card>.muted{margin:16px 0 0}
§§ body.door form.card input:not([type=hidden]){width:100%;min-height:48px}
§§ body.door code{overflow-wrap:normal;word-break:normal;white-space:nowrap}
§§ body.door>footer{max-width:440px;text-align:center}
@media (max-width:760px){§vinyl body.door::before{background:repeating-radial-gradient(circle,transparent 0 3px,var(--grooveLine) 3px 4px)}§vinyl[data-material=off] body.door::before{background:none}}
""").lines().filter { it.isNotBlank() }.joinToString("\n", "\n", "\n")
    }
}
