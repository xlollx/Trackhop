package com.xlollx.songport.server

/**
 * Trackhop Desktop on Windows: the window's title bar in the colour of the page's own bar. The page
 * says it in `--bar` (each style, light and dark: Html, LookCss); [SCRIPT] reads it and hands it to the
 * window as "r,g,b". Windows 11 takes the colour itself (DWMWA_CAPTION_COLOR) and the title's
 * (DWMWA_TEXT_COLOR); Windows 10 only light or dark (DWMWA_USE_IMMERSIVE_DARK_MODE), its buttons with it.
 * No SWT here: DesktopWindow does the calls.
 */
internal object TitleBar {
    /** DWM's window attributes: dark mode (19 before Windows 10 2004, 20 since), caption and title colours (Windows 11). */
    const val DARK_MODE_OLD = 19
    const val DARK_MODE = 20
    const val CAPTION_COLOR = 35
    const val TEXT_COLOR = 36

    /** What the window is told for a bar of [rgb] ("r,g,b", 0-255 each). Null for anything else. */
    class Colors(val caption: Int, val text: Int, val dark: Boolean)

    fun colors(rgb: String): Colors? {
        val p = rgb.split(',').map { it.trim().toIntOrNull() ?: return null }
        if (p.size != 3 || p.any { it !in 0..255 }) return null
        val (r, g, b) = p
        // Light text and buttons on a dark bar, dark ones on a light bar.
        val dark = 0.2126 * r + 0.7152 * g + 0.0722 * b < 140
        return Colors(caption = colorRef(r, g, b), text = if (dark) colorRef(255, 255, 255) else colorRef(0, 0, 0), dark = dark)
    }

    /** Windows' COLORREF: 0x00BBGGRR. */
    fun colorRef(r: Int, g: Int, b: Int) = r or (g shl 8) or (b shl 16)

    /**
     * Run by the window on every page it loads: sends the page's `--bar` as "r,g,b" to
     * `trackhopTitleBar`, again when the theme or style changes without a new page (the system's light
     * or dark, the page's own attributes). A page without `--bar` (a service's sign-in) sends nothing:
     * the bar keeps its colour.
     */
    const val SCRIPT = """(function(){
function send(){
 var v=getComputedStyle(document.documentElement).getPropertyValue('--bar').trim();
 if(!v||!document.body||typeof window.trackhopTitleBar!=='function')return;
 var e=document.createElement('i');e.style.display='none';e.style.color=v;document.body.appendChild(e);
 var m=(getComputedStyle(e).color.match(/\d+(\.\d+)?/g)||[]);e.remove();
 if(m.length>=3)window.trackhopTitleBar(Math.round(m[0])+','+Math.round(m[1])+','+Math.round(m[2]));
}
send();
var r=document.documentElement;if(!r.__trackhopBar){r.__trackhopBar=1;
 matchMedia('(prefers-color-scheme: dark)').addEventListener('change',send);
 new MutationObserver(send).observe(r,{attributes:true,attributeFilter:['data-theme','data-style','data-material']});}
})();"""
}
