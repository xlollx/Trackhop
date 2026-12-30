package com.xlollx.songport.server

/**
 * The CSS of the five styles (Look), added after the base stylesheet. Light and dark per style, as the base
 * does it (data-theme, or the system's preference): every token is "light|dark". No images, no fonts: the
 * textures are gradients, Walnut's titles a system serif stack. Written with two shorthands: "§§" is the
 * <html> of any non-default style, "§name" that of one style.
 */
internal object LookCss {
    private fun root(style: String?) = if (style == null) "html[data-style][data-style]" else "html[data-style=$style][data-style]"

    /** [selector] (after the <html> part, may be "") with the light tokens, then the dark ones in both of the base's ways. */
    internal fun themed(style: String?, rest: String, tokens: Map<String, String>): String {
        fun decl(i: Int) = tokens.filterValues { i == 0 || '|' in it }.entries.joinToString(";") { (k, v) ->
            val parts = v.split('|'); "--$k:${if (i < parts.size) parts[i] else parts[0]}"
        }
        val r = root(style); val sp = if (rest.isEmpty()) "" else " $rest"
        return "$r$sp{${decl(0)}}@media (prefers-color-scheme:dark){$r:not([data-theme=light])$sp{${decl(1)}}}$r[data-theme=dark]$sp{${decl(1)}}"
    }

    private fun style(name: String, vararg t: Pair<String, String>) = themed(name, "", linkedMapOf(*t))

    private val CLASSIC = style("classic",
        "bg" to "#F2F2F7|#000000", "surface" to "#FFFFFF|#1C1C1E", "surface-2" to "#E5E5EA|#2C2C2E", "line" to "#C6C6C8|#38383A",
        "ink" to "#000000|#FFFFFF", "ink-2" to "#48484A|#D1D1D6", "ink-3" to "#636366|#AEAEB2",
        "accent" to "#0062CC|#0A84FF", "accent-ink" to "#FFFFFF|#00142E", "accent-2" to "rgba(118,118,128,.12)|rgba(118,118,128,.24)", "accent-2-ink" to "#0062CC|#409CFF",
        "link" to "#0062CC|#409CFF", "ok" to "#1B7F4B|#7DD8A3", "err" to "#D70015|#FF6961",
        "page-tex" to "var(--bg)", "card-tex" to "var(--surface)", "card-sh" to "0 0 0 0 transparent", "card-r" to "12px",
        "top-tex" to "rgba(249,249,249,.94)|rgba(29,29,31,.94)", "bar" to "#F8F8F9|#1B1B1D", "top-ink" to "var(--ink)", "top-sh" to "0 .5px 0 var(--line)", "top-r" to "0",
        "nav-hover" to "rgba(118,118,128,.12)|rgba(118,118,128,.24)", "nav-on" to "var(--accent-2)", "nav-on-ink" to "var(--accent)", "nav-on-sh" to "0 0 0 0 transparent",
        "tile-bg" to "var(--accent)", "btn-tex" to "var(--accent)", "btn-sh" to "0 0 0 0 transparent", "btn-r" to "12px", "btn2-tex" to "var(--accent-2)", "btn2-sh" to "0 0 0 0 transparent",
        "chip-tex" to "var(--accent-2)", "chip-sh" to "0 0 0 0 transparent", "chip-r" to "16px", "chip-bd" to "transparent",
        "sel-tex" to "var(--accent)", "sel-ink" to "var(--accent-ink)", "sel-sh" to "0 0 0 0 transparent", "sel-flat" to "var(--accent)",
        "field-r" to "10px", "field-sh" to "0 0 0 0 transparent", "bar-h" to "3px", "track" to "var(--surface-2)", "fp" to "10%|16%",
        "ttl-font" to "inherit", "ttl-size" to "34px", "ttl-w" to "700", "ttl-ls" to ".3px", "pop-sh" to "0 8px 28px rgba(0,0,0,.2)")

    private val SATIN = style("satin",
        "bg" to "#DFE2E6|#17191C", "surface" to "#EEF0F3|#26292D", "surface-2" to "#D3D7DD|#3A3E45", "line" to "#B4BAC2|#41454C",
        "ink" to "#15171B|#E5E7EA", "ink-2" to "#2F3338|#C9CDD3", "ink-3" to "#454A52|#AEB3BA",
        "accent" to "#2A5BA8|#A9C5F5", "accent-ink" to "#FFFFFF", "accent-2" to "#C9CED6|#3A3E45", "accent-2-ink" to "#15171B|#E5E7EA",
        "link" to "#2A5BA8|#A9C5F5", "ok" to "#1B7F4B|#7DD8A3", "err" to "#B3261E|#F2B8B5",
        "alu1" to "#E6E8EB|#222529", "alu2" to "#D3D7DC|#181A1D", "card1" to "#F4F5F7|#2E3136", "card2" to "#E6E9EC|#26292D",
        "lineHi" to "rgba(255,255,255,.42)|rgba(255,255,255,.045)", "lineLo" to "rgba(60,66,76,.055)|rgba(0,0,0,.22)", "lineLo2" to "rgba(60,66,76,.035)|rgba(0,0,0,.14)",
        "sheen" to "rgba(255,255,255,.30)|rgba(255,255,255,.04)", "sheen2" to "rgba(255,255,255,.24)|rgba(255,255,255,.045)",
        "edge" to "rgba(60,66,76,.20)|rgba(255,255,255,.08)", "rim" to "rgba(255,255,255,.92)|rgba(255,255,255,.09)", "groove" to "#C9CED5|#141619",
        "knob1" to "#4A4E56|#F4F5F7", "knob2" to "#1F2125|#BCC1C8", "labelTop" to "#2F63B3|#3466B5", "labelMid" to "#1D2240|#202542", "labelBottom" to "#A82C46",
        "lines" to "repeating-linear-gradient(180deg,var(--lineHi) 0 1px,transparent 1px 2px,var(--lineLo) 2px 3px),repeating-linear-gradient(180deg,transparent 0 5px,var(--lineLo2) 5px 6px,transparent 6px 11px)",
        "page-tex" to "linear-gradient(102deg,transparent 12%,var(--sheen) 30%,transparent 44%,transparent 62%,var(--sheen2) 70%,transparent 78%),var(--lines),linear-gradient(180deg,var(--alu1),var(--alu2))",
        "card-tex" to "linear-gradient(102deg,transparent 18%,var(--sheen2) 38%,transparent 58%),var(--lines),linear-gradient(180deg,var(--card1),var(--card2))",
        "edge-sh" to "inset 0 1px 0 var(--rim),inset 0 -1px 0 var(--edge),0 0 0 1px var(--edge)",
        "card-sh" to "var(--edge-sh),0 1px 2px rgba(10,12,16,.08),0 8px 20px rgba(10,12,16,.07)|var(--edge-sh),0 1px 2px rgba(0,0,0,.3),0 8px 20px rgba(0,0,0,.25)", "card-r" to "24px",
        "knob" to "radial-gradient(130% 160% at 50% 0%,var(--knob1),var(--knob2) 70%)",
        "top-tex" to "var(--card-tex)", "bar" to "var(--card1)", "top-ink" to "var(--ink)", "top-sh" to "var(--card-sh)", "top-r" to "0 0 24px 24px",
        "nav-hover" to "rgba(60,66,76,.10)|rgba(255,255,255,.08)", "nav-on" to "var(--knob)", "nav-on-ink" to "#EEF0F3|#1A1C20", "nav-on-sh" to "inset 0 1px 0 rgba(255,255,255,.16),0 1px 2px rgba(0,0,0,.3)",
        "tile-bg" to "#2A2C31|#3A3E45",
        "btn-tex" to "linear-gradient(160deg,var(--labelTop),var(--labelMid) 58%,var(--labelBottom))", "btn-sh" to "inset 0 1px 0 rgba(255,255,255,.18),0 2px 6px rgba(10,12,16,.22)", "btn-r" to "22px",
        "btn2-tex" to "var(--card-tex)", "btn2-sh" to "var(--edge-sh),0 1px 2px rgba(10,12,16,.1)",
        "chip-tex" to "var(--card-tex)", "chip-sh" to "var(--edge-sh)", "chip-r" to "18px", "chip-bd" to "transparent",
        "sel-tex" to "var(--knob)", "sel-ink" to "#EEF0F3|#1A1C20", "sel-sh" to "inset 0 1px 0 rgba(255,255,255,.16),0 1px 2px rgba(0,0,0,.3)", "sel-flat" to "#2A2C31|#BCC1C8",
        "field-r" to "14px", "field-sh" to "inset 0 1px 2px rgba(0,0,0,.14)", "bar-h" to "6px", "track" to "var(--groove)", "track-sh" to "inset 0 1px 1.5px rgba(0,0,0,.32)", "fp" to "10%|16%",
        "ttl-font" to "inherit", "ttl-size" to "34px", "ttl-w" to "700", "ttl-ls" to "-.6px", "pop-sh" to "var(--edge-sh),0 16px 40px rgba(0,0,0,.28)")

    private val VINYL = style("vinyl",
        "bg" to "#F1EFEA|#09090A", "surface" to "#FCFBF8|#151517", "surface-2" to "#E9E6DF|#1D1D20", "line" to "#D9D5CD|#2A2A2E",
        "ink" to "#141416|#EEEBE5", "ink-2" to "#3A3833|#C9C6C0", "ink-3" to "#55524C|#A6A39D",
        "accent" to "#141416|#E9C27A", "accent-ink" to "#E9C27A|#241904", "accent-2" to "#E8E4DC|#26262A", "accent-2-ink" to "#141416|#EEEBE5",
        "link" to "#7A4E00|#E9C27A", "ok" to "#1B7F4B|#7DD8A3", "err" to "#B3261E|#FFB4AB",
        "discCol" to "#F3F3F1|#0A0A0B", "grooveCol" to "#DCDCD7|#1C1C20", "discSheen" to "rgba(255,255,255,.95)|rgba(255,255,255,.14)", "labelRing" to "rgba(255,255,255,.6)|rgba(255,255,255,.5)",
        "paper" to "#FFFFFF|#EEEBE5", "vinylLabel" to "url(data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyMDAgMjAwIiB3aWR0aD0iMjAwIiBoZWlnaHQ9IjIwMCI+CjxkZWZzPjxwYXRoIGlkPSJ0b3AiIGQ9Ik0gMTAwIDEwMCBtIC03NiAwIGEgNzYgNzYgMCAxIDEgMTUyIDAiLz48cGF0aCBpZD0iYm90IiBkPSJNIDEwMCAxMDAgbSAtODQgMCBhIDg0IDg0IDAgMCAwIDE2OCAwIi8+PC9kZWZzPgo8cGF0aCBmaWxsPSIjOWFhMGE5IiBmaWxsLW9wYWNpdHk9Ii4zOCIgZmlsbC1ydWxlPSJldmVub2RkIiBkPSJNMTAwIDBhMTAwIDEwMCAwIDEgMSAwIDIwMGExMDAgMTAwIDAgMSAxIDAtMjAwek0xMDAgOTUuNWE0LjUgNC41IDAgMSAwIDAgOWE0LjUgNC41IDAgMSAwIDAtOXoiLz4KPGcgZmlsbD0ibm9uZSIgc3Ryb2tlPSIjNmI3MTdiIiBzdHJva2Utb3BhY2l0eT0iLjYyIj48Y2lyY2xlIGN4PSIxMDAiIGN5PSIxMDAiIHI9Ijk3IiBzdHJva2Utd2lkdGg9IjEuMiIvPjxjaXJjbGUgY3g9IjEwMCIgY3k9IjEwMCIgcj0iMjgiIHN0cm9rZS13aWR0aD0iLjgiLz48L2c+CjxnIGZpbGw9IiM0NTRiNTQiIGZpbGwtb3BhY2l0eT0iLjYyIiBmb250LWZhbWlseT0iSGVsdmV0aWNhLCBBcmlhbCwgc2Fucy1zZXJpZiIgdGV4dC1hbmNob3I9Im1pZGRsZSI+Cjx0ZXh0IGZvbnQtc2l6ZT0iMTIuNSIgZm9udC13ZWlnaHQ9IjcwMCIgbGV0dGVyLXNwYWNpbmc9IjMuMiI+PHRleHRQYXRoIGhyZWY9IiN0b3AiIHN0YXJ0T2Zmc2V0PSI1MCUiPlRSQUNLSE9QIFJFQ09SRFM8L3RleHRQYXRoPjwvdGV4dD4KPHRleHQgZm9udC1zaXplPSI2LjQiIGxldHRlci1zcGFjaW5nPSIxLjQiPjx0ZXh0UGF0aCBocmVmPSIjYm90IiBzdGFydE9mZnNldD0iNTAlIj7ihJcgMjAyNiBUUkFDS0hPUCDCtyBGUkVFIEFORCBPUEVOIFNPVVJDRSDCtyBBR1BMLTMuMDwvdGV4dFBhdGg+PC90ZXh0Pgo8dGV4dCB4PSI0OCIgeT0iOTYiIGZvbnQtc2l6ZT0iNyIgZm9udC13ZWlnaHQ9IjcwMCIgbGV0dGVyLXNwYWNpbmc9IjEiPlNJREU8L3RleHQ+PHRleHQgeD0iNDgiIHk9IjExMiIgZm9udC1zaXplPSIxNSIgZm9udC13ZWlnaHQ9IjcwMCI+QTwvdGV4dD4KPHRleHQgeD0iMTUyIiB5PSI5NiIgZm9udC1zaXplPSI3IiBmb250LXdlaWdodD0iNzAwIiBsZXR0ZXItc3BhY2luZz0iMSI+MzPihZM8L3RleHQ+PHRleHQgeD0iMTUyIiB5PSIxMDgiIGZvbnQtc2l6ZT0iNyIgbGV0dGVyLXNwYWNpbmc9IjEiPlJQTTwvdGV4dD4KPHRleHQgeD0iMTAwIiB5PSI2MiIgZm9udC1zaXplPSI2LjUiIGxldHRlci1zcGFjaW5nPSIyIj5TVEVSRU88L3RleHQ+Cjx0ZXh0IHg9IjEwMCIgeT0iMTQ0IiBmb250LXNpemU9IjEwIiBmb250LXN0eWxlPSJpdGFsaWMiPlBsYXlsaXN0IHN5bmMsIGZyZWU8L3RleHQ+Cjx0ZXh0IHg9IjEwMCIgeT0iMTU4IiBmb250LXNpemU9IjYiIGxldHRlci1zcGFjaW5nPSIxLjYiPlRILTIzMCDCtyBMUDwvdGV4dD4KPC9nPjwvc3ZnPgo=)|url(data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyMDAgMjAwIiB3aWR0aD0iMjAwIiBoZWlnaHQ9IjIwMCI+CjxkZWZzPjxwYXRoIGlkPSJ0b3AiIGQ9Ik0gMTAwIDEwMCBtIC03NiAwIGEgNzYgNzYgMCAxIDEgMTUyIDAiLz48cGF0aCBpZD0iYm90IiBkPSJNIDEwMCAxMDAgbSAtODQgMCBhIDg0IDg0IDAgMCAwIDE2OCAwIi8+PC9kZWZzPgo8cGF0aCBmaWxsPSIjYTMyNjNmIiBmaWxsLW9wYWNpdHk9Ii4zNCIgZmlsbC1ydWxlPSJldmVub2RkIiBkPSJNMTAwIDBhMTAwIDEwMCAwIDEgMSAwIDIwMGExMDAgMTAwIDAgMSAxIDAtMjAwek0xMDAgOTUuNWE0LjUgNC41IDAgMSAwIDAgOWE0LjUgNC41IDAgMSAwIDAtOXoiLz4KPGcgZmlsbD0ibm9uZSIgc3Ryb2tlPSIjZjNkZGUxIiBzdHJva2Utb3BhY2l0eT0iLjQyIj48Y2lyY2xlIGN4PSIxMDAiIGN5PSIxMDAiIHI9Ijk3IiBzdHJva2Utd2lkdGg9IjEuMiIvPjxjaXJjbGUgY3g9IjEwMCIgY3k9IjEwMCIgcj0iMjgiIHN0cm9rZS13aWR0aD0iLjgiLz48L2c+CjxnIGZpbGw9IiNmM2RkZTEiIGZpbGwtb3BhY2l0eT0iLjQyIiBmb250LWZhbWlseT0iSGVsdmV0aWNhLCBBcmlhbCwgc2Fucy1zZXJpZiIgdGV4dC1hbmNob3I9Im1pZGRsZSI+Cjx0ZXh0IGZvbnQtc2l6ZT0iMTIuNSIgZm9udC13ZWlnaHQ9IjcwMCIgbGV0dGVyLXNwYWNpbmc9IjMuMiI+PHRleHRQYXRoIGhyZWY9IiN0b3AiIHN0YXJ0T2Zmc2V0PSI1MCUiPlRSQUNLSE9QIFJFQ09SRFM8L3RleHRQYXRoPjwvdGV4dD4KPHRleHQgZm9udC1zaXplPSI2LjQiIGxldHRlci1zcGFjaW5nPSIxLjQiPjx0ZXh0UGF0aCBocmVmPSIjYm90IiBzdGFydE9mZnNldD0iNTAlIj7ihJcgMjAyNiBUUkFDS0hPUCDCtyBGUkVFIEFORCBPUEVOIFNPVVJDRSDCtyBBR1BMLTMuMDwvdGV4dFBhdGg+PC90ZXh0Pgo8dGV4dCB4PSI0OCIgeT0iOTYiIGZvbnQtc2l6ZT0iNyIgZm9udC13ZWlnaHQ9IjcwMCIgbGV0dGVyLXNwYWNpbmc9IjEiPlNJREU8L3RleHQ+PHRleHQgeD0iNDgiIHk9IjExMiIgZm9udC1zaXplPSIxNSIgZm9udC13ZWlnaHQ9IjcwMCI+QTwvdGV4dD4KPHRleHQgeD0iMTUyIiB5PSI5NiIgZm9udC1zaXplPSI3IiBmb250LXdlaWdodD0iNzAwIiBsZXR0ZXItc3BhY2luZz0iMSI+MzPihZM8L3RleHQ+PHRleHQgeD0iMTUyIiB5PSIxMDgiIGZvbnQtc2l6ZT0iNyIgbGV0dGVyLXNwYWNpbmc9IjEiPlJQTTwvdGV4dD4KPHRleHQgeD0iMTAwIiB5PSI2MiIgZm9udC1zaXplPSI2LjUiIGxldHRlci1zcGFjaW5nPSIyIj5TVEVSRU88L3RleHQ+Cjx0ZXh0IHg9IjEwMCIgeT0iMTQ0IiBmb250LXNpemU9IjEwIiBmb250LXN0eWxlPSJpdGFsaWMiPlBsYXlsaXN0IHN5bmMsIGZyZWU8L3RleHQ+Cjx0ZXh0IHg9IjEwMCIgeT0iMTU4IiBmb250LXNpemU9IjYiIGxldHRlci1zcGFjaW5nPSIxLjYiPlRILTIzMCDCtyBMUDwvdGV4dD4KPC9nPjwvc3ZnPgo=)", "discEdge" to "inset 0 0 0 1px rgba(0,0,0,.10),0 1px 3px rgba(0,0,0,.12)|inset 0 0 0 1px rgba(255,255,255,.06)",
        "grooveLine" to "rgba(0,0,0,.022)|rgba(255,255,255,.022)", "bgSheen" to "rgba(255,255,255,.6)|rgba(255,255,255,.035)", "sheenTop" to "rgba(255,255,255,.85)|rgba(255,255,255,.05)",
        "sleeve" to "inset 0 1px 0 #FFFFFF,0 0 0 1px rgba(20,20,22,.07),0 6px 18px rgba(20,20,22,.05)|0 0 0 1px rgba(255,255,255,.06)",
        "page-tex" to "conic-gradient(from -32deg at 50% -8%,transparent 0deg,var(--bgSheen) 10deg,transparent 22deg,transparent 44deg,var(--bgSheen) 52deg,transparent 62deg),repeating-radial-gradient(circle at 50% -8%,transparent 0 2px,var(--grooveLine) 2px 3px),linear-gradient(var(--bg),var(--bg))",
        "card-tex" to "linear-gradient(180deg,var(--sheenTop),transparent 42%),linear-gradient(var(--surface),var(--surface))", "card-sh" to "var(--sleeve)", "card-r" to "26px",
        "top-tex" to "var(--surface)", "bar" to "var(--surface)", "top-ink" to "var(--ink)", "top-sh" to "var(--sleeve)", "top-r" to "0 0 26px 26px",
        "nav-hover" to "rgba(20,20,22,.07)|rgba(255,255,255,.08)", "nav-on" to "#141416|#EEEBE5", "nav-on-ink" to "#F2EFEA|#0A0A0B", "nav-on-sh" to "0 0 0 0 transparent",
        "tile-bg" to "#141416|#2A2A2E",
        "btn-tex" to "var(--accent)", "btn-sh" to "0 0 0 0 transparent", "btn-r" to "22px", "btn2-tex" to "var(--accent-2)", "btn2-sh" to "0 0 0 0 transparent",
        "chip-tex" to "var(--surface-2)", "chip-sh" to "0 0 0 0 transparent", "chip-r" to "18px", "chip-bd" to "transparent",
        "sel-tex" to "#141416|#EEEBE5", "sel-ink" to "#F2EFEA|#0A0A0B", "sel-sh" to "0 0 0 0 transparent", "sel-flat" to "#141416|#EEEBE5", "seg" to "#141416|#E9C27A", "seg-ink" to "#F2EFEA|#241904",
        "field-r" to "14px", "field-sh" to "0 0 0 0 transparent", "bar-h" to "4px", "track" to "var(--surface-2)", "fp" to "10%|16%",
        "ttl-font" to "inherit", "ttl-size" to "34px", "ttl-w" to "700", "ttl-ls" to "-.6px", "pop-sh" to "var(--sleeve),0 16px 40px rgba(0,0,0,.3)")

    private val WALNUT = style("walnut",
        "bg" to "#EAE3D6|#14100C", "surface" to "#F5EFE3|#241E18", "surface-2" to "#DED4C5|#3A3028", "line" to "#CFC3B2|#40362D",
        "ink" to "#231A12|#EEE4D6", "ink-2" to "#3F3328|#D3C7B8", "ink-3" to "#574A3D|#BBAE9E",
        "accent" to "#A4461A|#F2A866", "accent-ink" to "#FFFFFF|#3D1B02", "accent-2" to "#E6DACA|#3E2F22", "accent-2-ink" to "#3A2A1B|#EEE4D6",
        "link" to "#A4461A|#F2A866", "ok" to "#1B7F4B|#7DD8A3", "err" to "#B3261E|#FFB4AB",
        "woodA" to "#5E3B21|#3E2615", "woodB" to "#704729|#4C2F1A", "woodC" to "#6A4226|#462B18", "onWood" to "#F6EBDC|#EFE2CF", "onWood2" to "#E0CDB6|#CDB9A2",
        "grainD" to "rgba(30,14,4,.16)|rgba(0,0,0,.2)", "grainD2" to "rgba(30,14,4,.10)|rgba(0,0,0,.14)", "grainL" to "rgba(255,200,150,.07)|rgba(255,200,150,.04)",
        "knob1" to "#F3ECE0|#E6DBC9", "knob2" to "#CBBDA6|#B9AA92", "face1" to "#EEE8DC|#1A1511", "face2" to "#E3DBCC|#120F0C", "card1" to "#F9F4EA|#2B241E", "card2" to "#EEE6D7|#221C17",
        "faceLine" to "rgba(120,96,70,.045)|rgba(255,230,200,.022)", "edge" to "rgba(90,60,30,.16)|rgba(255,220,180,.08)", "edge2" to "rgba(90,60,30,.22)|rgba(255,220,180,.14)", "rim" to "rgba(255,255,255,.75)|rgba(255,230,200,.06)",
        "disp1" to "#241C16|#120E0B", "disp2" to "#16110D|#0B0907", "dispFg" to "#F2E4CF", "dispFg2" to "#C2B19B|#B7A690",
        "wood-flat" to "linear-gradient(90deg,var(--woodA),var(--woodB) 22%,var(--woodA) 47%,var(--woodC) 71%,var(--woodA))",
        "wood" to "repeating-radial-gradient(ellipse 260% 90% at 32% 175%,transparent 0 5px,var(--grainD) 5px 6px,transparent 6px 11px,var(--grainL) 11px 13px,transparent 13px 18px),repeating-linear-gradient(179deg,var(--grainD2) 0 1px,transparent 1px 4px,var(--grainL) 4px 5px,transparent 5px 9px),var(--wood-flat)",
        "face" to "repeating-linear-gradient(180deg,var(--faceLine) 0 1px,transparent 1px 3px)",
        "page-tex" to "var(--face),linear-gradient(180deg,var(--face1),var(--face2))", "card-tex" to "var(--face),linear-gradient(180deg,var(--card1),var(--card2))",
        "card-sh" to "inset 0 1px 0 var(--rim),0 0 0 1px var(--edge),0 1px 2px rgba(40,24,10,.10),0 6px 16px rgba(40,24,10,.08)|inset 0 1px 0 var(--rim),0 0 0 1px var(--edge),0 6px 16px rgba(0,0,0,.35)", "card-r" to "18px",
        "flank-l" to "var(--wood-flat) left/10px 100% no-repeat", "flank-r" to "var(--wood-flat) right/10px 100% no-repeat",
        "top-tex" to "var(--wood)", "bar" to "var(--woodA)", "top-ink" to "var(--onWood)", "top-sh" to "0 1px 0 rgba(0,0,0,.28),0 8px 18px rgba(40,24,10,.18)", "top-r" to "0 0 28px 28px",
        "nav-hover" to "rgba(255,230,200,.14)", "nav-on" to "linear-gradient(180deg,var(--knob1),var(--knob2))", "nav-on-ink" to "#2A1B0E", "nav-on-sh" to "inset 0 1px 0 rgba(255,255,255,.6),0 1px 2px rgba(0,0,0,.3)",
        "tile-bg" to "#5C3A22|#3E2F22",
        "btn-tex" to "var(--accent)", "btn-sh" to "inset 0 1px 0 rgba(255,255,255,.16),0 1px 3px rgba(40,24,10,.3)", "btn-r" to "14px",
        "btn2-tex" to "var(--card-tex)", "btn2-sh" to "inset 0 1px 0 var(--rim),0 0 0 1px var(--edge2)",
        "chip-tex" to "var(--card-tex)", "chip-sh" to "0 0 0 1px var(--edge2)", "chip-r" to "10px", "chip-bd" to "transparent",
        "sel-tex" to "var(--wood)", "sel-ink" to "var(--onWood)", "sel-sh" to "inset 0 1px 0 rgba(255,220,180,.16),0 1px 2px rgba(0,0,0,.3)", "sel-flat" to "#5C3A22|#4C2F1A",
        "field-r" to "10px", "field-sh" to "inset 0 1px 2px rgba(40,24,10,.16)", "bar-h" to "14px",
        "track" to "repeating-linear-gradient(90deg,var(--ink-3) 0 1px,transparent 1px 8px) left bottom/100% 5px no-repeat,var(--disp1)", "track-flat" to "var(--surface-2)", "fp" to "10%|16%",
        "ttl-font" to "Georgia,\"Noto Serif\",\"Liberation Serif\",\"Times New Roman\",serif", "ttl-size" to "32px", "ttl-w" to "600", "ttl-ls" to "-.3px", "pop-sh" to "0 0 0 1px var(--edge),0 16px 40px rgba(40,24,10,.3)")

    /** The structure every style shares: surfaces, header, buttons, chips, fields, bars, the user's colour. */
    private const val SHARED = """
§§ body{background:var(--page-tex);background-attachment:fixed;color:var(--ink)}
§§ h1{font-family:var(--ttl-font);font-size:var(--ttl-size);font-weight:var(--ttl-w);letter-spacing:var(--ttl-ls)}
§§ h2,§§ h3{font-family:var(--ttl-font)}
§§ .top{background:var(--top-tex);color:var(--top-ink);box-shadow:var(--top-sh);border-radius:var(--top-r)}
§§ .top::after{display:none}
§§ .brand,§§ .top nav a{color:var(--top-ink)}
§§ .top nav a:hover{background:var(--nav-hover)}
§§ .top nav a.on{background:var(--nav-on);color:var(--nav-on-ink);box-shadow:var(--nav-on-sh)}
§§ .tile{background:none;box-shadow:0 0 0 1px rgba(128,128,128,.35)}
§§ .card,§§ .card[style*="--job"]{background:var(--flank-l,none),var(--flank-r,none),var(--fillc,linear-gradient(transparent,transparent)),var(--card-tex);border-radius:var(--card-r);box-shadow:var(--card-sh);position:relative}
§§ .card.ok{box-shadow:inset 4px 0 0 var(--ok),var(--card-sh)}
§§ .card.err{box-shadow:inset 4px 0 0 var(--err),var(--card-sh)}
§§ pre{background:var(--card-tex);border-radius:var(--card-r)}
§§ .hero{background:var(--card-tex);color:var(--ink);box-shadow:var(--card-sh);border-radius:var(--card-r)}
§§ .hero::after{display:none}
§§ .hero .muted{color:var(--ink-3)}
§§ .hero-link{color:var(--link)}
§§ .hero button{background:var(--btn-tex);color:var(--accent-ink)}
§§ button,§§ .button{background:var(--btn-tex);color:var(--accent-ink);border-radius:var(--btn-r);box-shadow:var(--btn-sh)}
§§ button.secondary,§§ .button.secondary{background:var(--btn2-tex);color:var(--accent-2-ink);box-shadow:var(--btn2-sh)}
§§ button.danger{background:transparent;color:var(--err);box-shadow:inset 0 0 0 1px var(--line)}
§§ button.link{background:none;box-shadow:none;color:var(--link);border-radius:0}
§§ .nway-choice button{background:none;box-shadow:none;color:var(--ink);border-radius:0}§§ .nway-choice button:hover{background:var(--surface-2)}
§§ .back{background:var(--btn2-tex);color:var(--accent-2-ink);box-shadow:var(--btn2-sh);border-radius:var(--chip-r)}
§§ .chip{background:var(--chip-tex);border:1px solid var(--chip-bd);box-shadow:var(--chip-sh);border-radius:var(--chip-r);color:var(--ink)}
§§ .chip.on{background:var(--sel-tex);color:var(--sel-ink);box-shadow:var(--sel-sh);border-color:transparent}
§§ .badge{background:var(--surface-2);color:var(--ink-2)}
§§ input[type=text],§§ input[type=password],§§ input[type=url],§§ input[type=file],§§ input[type=search],§§ select,§§ textarea{background:var(--surface);border-radius:var(--field-r);box-shadow:var(--field-sh);color:var(--ink)}
§§ .support .pop{box-shadow:var(--pop-sh);border-radius:var(--card-r);background:var(--surface)}
§§ .support .pop a{background:var(--surface-2)}
§§ .link-note{box-shadow:var(--pop-sh)}
§§ .net-note,§§ .alpha-note{background:var(--surface-2);color:var(--ink)}
§§ .update-note{background:var(--accent-2);color:var(--accent-2-ink)}§§ .update-note button{background:none;color:inherit;box-shadow:none}
§§ .muted{color:var(--ink-3)}
§§ progress{appearance:none;-webkit-appearance:none;border:0;height:var(--bar-h);border-radius:calc(var(--bar-h)/2 + 1px);background:var(--track);box-shadow:var(--track-sh,none);overflow:hidden;accent-color:var(--a,var(--accent))}
§§ progress::-webkit-progress-bar{background:transparent}
§§ progress::-webkit-progress-value{background:var(--a,var(--accent));border-radius:calc(var(--bar-h)/2 + 1px)}
§§ progress::-moz-progress-bar{background:var(--a,var(--accent));border-radius:calc(var(--bar-h)/2 + 1px)}
§§ svg.activity .bar{fill:var(--accent)}
§§ .swatches input:checked+.dot,§§ .swatches input:checked+input[type=color]{outline-color:var(--ink)}
§§ .card[style*="--ja"]{--a:var(--ja);--i:var(--ji)}
§§ .card[style*="--ja"] .who a{color:var(--i)}
@supports (background:color-mix(in srgb,red 50%,blue)){§§[data-fill=on] .card[style*="--ja"]{--fillc:linear-gradient(color-mix(in srgb,var(--a) var(--fp),transparent),color-mix(in srgb,var(--a) var(--fp),transparent))}}
§§[data-material=off]{--page-tex:var(--bg);--card-tex:var(--surface);--btn-tex:var(--accent);--btn2-tex:var(--accent-2);--chip-tex:var(--surface-2);--sel-tex:var(--sel-flat);--nav-on:var(--sel-flat);--nav-on-ink:var(--sel-ink);--top-tex:var(--surface);--bar:var(--surface);--flank-l:none;--flank-r:none;--track:var(--track-flat,var(--surface-2));--track-sh:0 0 0 0 transparent}
@media (max-width:560px){§§ h1{font-size:calc(var(--ttl-size) - 6px)}§§ .top{border-radius:var(--top-r)}}
"""

    /** What is particular to each style: the sync colour's accent and the cards' details. */
    private const val EACH = """
§classic .card[style*="--ja"]{box-shadow:inset 3px 0 0 var(--a)}
§satin .card[style*="--ja"]{padding-left:32px}
§satin .card[style*="--ja"]::before{content:"";position:absolute;left:11px;top:14px;bottom:14px;width:5px;border-radius:3px;background:var(--a);box-shadow:inset -1px 0 0 rgba(0,0,0,.15)}
@supports (background:color-mix(in srgb,red 50%,blue)){§satin .card[style*="--ja"]::before{background:linear-gradient(180deg,color-mix(in srgb,var(--a) 70%,white),var(--a) 45%,color-mix(in srgb,var(--a) 82%,black))}}
§vinyl .card[id^="sync-"],§vinyl .card[id^="multi-"]{padding-right:76px}
§vinyl .card[id^="sync-"]::after,§vinyl .card[id^="multi-"]::after{content:"";position:absolute;right:16px;top:16px;width:46px;height:46px;border-radius:50%;box-shadow:var(--discEdge);
 background:conic-gradient(from 28deg,transparent 0deg,var(--discSheen) 16deg,transparent 40deg,transparent 180deg,var(--discSheen) 196deg,transparent 220deg),radial-gradient(circle,var(--paper) 0 2px,var(--a,var(--ink-3)) 2.5px 12px,var(--labelRing) 12.5px 13.5px,var(--discCol) 14px 15px,transparent 15.5px),repeating-radial-gradient(circle,var(--discCol) 0 1px,var(--grooveCol) 1px 1.6px)}
§vinyl body{isolation:isolate}
§vinyl body::before{content:"";position:fixed;z-index:-1;pointer-events:none;width:min(150vmin,1500px);height:min(150vmin,1500px);border-radius:50%;left:calc(100vw - min(75vmin,750px));top:calc(max(480px,60vh) - min(75vmin,750px));background:var(--vinylLabel) center/200px 200px no-repeat,repeating-radial-gradient(circle,transparent 0 3px,var(--grooveLine) 3px 4px);-webkit-mask:radial-gradient(circle,#000 0 40%,transparent 70%);mask:radial-gradient(circle,#000 0 40%,transparent 70%)}
§vinyl[data-material=off] body::before{background:var(--vinylLabel) center/200px 200px no-repeat}
§walnut .card{padding-left:28px;padding-right:28px}
§walnut .card.tool{padding-left:20px;padding-right:16px}
§walnut:not([data-material=off]) .card.tool{--flank-l:var(--wood-flat) left/6px 100% no-repeat;--flank-r:var(--wood-flat) right/6px 100% no-repeat}
§§ .tools-find input[type=search]{border-radius:var(--field-r)}
§§ .card.tool .ti{border-radius:calc(var(--chip-r) * .6)}
§walnut .card[id^="sync-"],§walnut .card[id^="multi-"]{padding-right:44px}
§walnut .card[id^="sync-"]::after,§walnut .card[id^="multi-"]::after{content:"";position:absolute;right:26px;top:18px;width:10px;height:10px;border-radius:50%;background:var(--a,var(--line))}
@supports (background:color-mix(in srgb,red 50%,blue)){§walnut .card[id^="sync-"]::after,§walnut .card[id^="multi-"]::after{background:radial-gradient(circle at 35% 35%,color-mix(in srgb,var(--a,var(--line)) 55%,white),var(--a,var(--line)) 60%);box-shadow:0 0 0 3px color-mix(in srgb,var(--a,var(--line)) 20%,transparent),0 0 6px color-mix(in srgb,var(--a,var(--line)) 40%,transparent)}}
§walnut .stat{background:linear-gradient(180deg,var(--disp1),var(--disp2));box-shadow:inset 0 1px 3px rgba(0,0,0,.6),0 0 0 1px var(--edge2);color:var(--dispFg)}
§walnut .stat .muted{color:var(--dispFg2)}
§walnut .stat b{font-family:ui-monospace,Menlo,Consolas,monospace;font-variant-numeric:tabular-nums}
§walnut .support>summary,§walnut .top .support>summary{box-shadow:var(--nav-on-sh)}
"""

    /** The user's colour as the style wears it, per mode: "--ja"/"--ji" light, "--jad"/"--jid" dark (Html.jobStyle). */
    private const val DARK_JOB = """[style*="--ja"]{--a:var(--jad);--i:var(--jid)}"""

    /** [css] with its shorthands ("§§", "§vinyl") written out. */
    internal fun names(css: String): String = css.replace(Regex("§§|§(\\w+)")) { m -> if (m.groupValues[1].isEmpty()) root(null) else root(m.groupValues[1]) }

    val CSS: String by lazy {
        val dark = "@media (prefers-color-scheme:dark){html[data-style][data-style]:not([data-theme=light]) .card$DARK_JOB}" +
            "html[data-style][data-style][data-theme=dark] .card$DARK_JOB"
        val body = names(SHARED + EACH)
        "\n/* styles */\n" + listOf(CLASSIC, SATIN, VINYL, WALNUT).joinToString("\n") + "\n" + body.lines().filter { it.isNotBlank() }.joinToString("\n") + "\n" + dark + "\n"
    }
}
