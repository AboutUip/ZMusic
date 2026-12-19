package com.kite.zmusic.data.ai

private val svgScript = Regex("(?is)<script\\b[^>]*>.*?</script>|<script\\b[^>]*/>")
private val svgHandler = Regex("(?i)\\s+on[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)")
private val svgJsUrl = Regex("(?i)javascript\\s*:")
private val svgViewBox = Regex(
    """viewBox\s*=\s*['"]\s*[-\d.]+\s+[-\d.]+\s+([\d.]+)\s+([\d.]+)""",
    RegexOption.IGNORE_CASE,
)

const val AI_COMPANION_SVG_MAX = 3

/**
 * 留下可动画的 svg 本体。去掉脚本和事件，SMIL 与 CSS 动画仍在。
 * 不合规则返回 null。
 */
fun prepareCompanionSvg(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > 48_000) return null
    val start = trimmed.indexOf("<svg", ignoreCase = true)
    if (start < 0) return null
    val close = trimmed.lastIndexOf("</svg>", ignoreCase = true)
    if (close < start) return null
    var body = trimmed.substring(start, close + "</svg>".length)
    body = svgScript.replace(body, "")
    body = svgHandler.replace(body, "")
    body = svgJsUrl.replace(body, "")
    if (!body.contains("<svg", ignoreCase = true) || !body.contains("</svg>", ignoreCase = true)) {
        return null
    }
    return body
}

/** 宽除以高。没有 viewBox 时用一块横幅。 */
fun companionSvgAspect(svg: String): Float {
    val match = svgViewBox.find(svg) ?: return 1.6f
    val width = match.groupValues[1].toFloatOrNull() ?: return 1.6f
    val height = match.groupValues[2].toFloatOrNull() ?: return 1.6f
    if (width <= 0f || height <= 0f) return 1.6f
    return (width / height).coerceIn(0.35f, 3.2f)
}

fun companionSvgPage(svg: String): String = """
<!DOCTYPE html>
<html><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>html,body{margin:0;padding:0;background:transparent;overflow:hidden}svg{width:100%;height:100%;display:block}</style>
</head><body>$svg</body></html>
""".trim()
