package com.ghenta.miniproxy.browser

object SpeedDialHtml {

    const val BASE_URL = "https://miniproxy.local/"

    fun build(
        proxyActive: Boolean,
        proxySummary: String,
        timezoneLabel: String
    ): String {
        val statusColor = if (proxyActive) "#22C55E" else "#EF4444"
        val statusText = if (proxyActive) "PROXY ACTIVE" else "DIRECT (NO PROXY)"
        val escapedSummary = escapeHtml(proxySummary)
        val escapedTz = escapeHtml(timezoneLabel)

        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8" />
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0" />
                <title>MiniProxy Speed Dial</title>
                <style>
                    :root {
                        --bg: #0F1117;
                        --card: #181B24;
                        --card-hover: #222634;
                        --border: #2A2F3D;
                        --text: #F3F4F6;
                        --muted: #9CA3AF;
                        --accent: #FF2E4D;
                    }
                    * { box-sizing: border-box; margin: 0; padding: 0; }
                    body {
                        background: var(--bg);
                        color: var(--text);
                        font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                        padding: 20px 16px 32px;
                    }
                    .header {
                        display: flex;
                        align-items: center;
                        justify-content: space-between;
                        margin-bottom: 16px;
                    }
                    .brand {
                        font-size: 20px;
                        font-weight: 700;
                        letter-spacing: -0.3px;
                    }
                    .brand span { color: var(--accent); }
                    .status-card {
                        background: var(--card);
                        border: 1px solid var(--border);
                        border-radius: 14px;
                        padding: 14px;
                        margin-bottom: 20px;
                    }
                    .status-row {
                        display: flex;
                        align-items: center;
                        justify-content: space-between;
                        gap: 8px;
                    }
                    .pill {
                        display: inline-flex;
                        align-items: center;
                        gap: 6px;
                        font-size: 11px;
                        font-weight: 700;
                        padding: 4px 10px;
                        border-radius: 999px;
                        background: rgba(255,255,255,0.05);
                    }
                    .dot {
                        width: 8px;
                        height: 8px;
                        border-radius: 50%;
                        background: $statusColor;
                    }
                    .tz-tag {
                        font-size: 11px;
                        color: var(--muted);
                        background: #222634;
                        padding: 4px 8px;
                        border-radius: 8px;
                    }
                    .sub {
                        margin-top: 8px;
                        font-size: 12px;
                        color: var(--muted);
                        word-break: break-all;
                    }
                    .section-title {
                        font-size: 12px;
                        font-weight: 600;
                        text-transform: uppercase;
                        letter-spacing: 0.8px;
                        color: var(--muted);
                        margin: 16px 0 10px;
                    }
                    .grid {
                        display: grid;
                        grid-template-columns: repeat(2, 1fr);
                        gap: 10px;
                    }
                    .dial {
                        display: flex;
                        flex-direction: column;
                        justify-content: center;
                        background: var(--card);
                        border: 1px solid var(--border);
                        border-radius: 12px;
                        padding: 14px 12px;
                        text-decoration: none;
                        color: var(--text);
                        transition: background 0.15s ease;
                    }
                    .dial:active { background: var(--card-hover); }
                    .dial-title {
                        font-size: 14px;
                        font-weight: 600;
                        margin-bottom: 3px;
                    }
                    .dial-url {
                        font-size: 11px;
                        color: var(--muted);
                    }
                    .badge-check {
                        display: inline-block;
                        font-size: 10px;
                        color: #4F8BFF;
                        margin-bottom: 4px;
                        font-weight: 600;
                    }
                </style>
            </head>
            <body>
                <div class="header">
                    <div class="brand">Mini<span>Proxy</span></div>
                    <div class="tz-tag">TZ: $escapedTz</div>
                </div>

                <div class="status-card">
                    <div class="status-row">
                        <div class="pill">
                            <span class="dot"></span>
                            <span>$statusText</span>
                        </div>
                    </div>
                    <div class="sub">$escapedSummary</div>
                </div>

                <div class="section-title">IP &amp; Leak Checks</div>
                <div class="grid">
                    <a class="dial" href="https://whoer.net/">
                        <span class="badge-check">ANONYMITY CHECK</span>
                        <span class="dial-title">Whoer.net</span>
                        <span class="dial-url">whoer.net</span>
                    </a>
                    <a class="dial" href="https://whatismyipaddress.com/">
                        <span class="badge-check">IP CHECK</span>
                        <span class="dial-title">WhatIsMyIP</span>
                        <span class="dial-url">whatismyipaddress.com</span>
                    </a>
                    <a class="dial" href="https://ipwho.is/">
                        <span class="badge-check">JSON GEOIP</span>
                        <span class="dial-title">IPWho.is</span>
                        <span class="dial-url">ipwho.is</span>
                    </a>
                    <a class="dial" href="https://browserleaks.com/javascript">
                        <span class="badge-check">TIMEZONE &amp; JS</span>
                        <span class="dial-title">BrowserLeaks</span>
                        <span class="dial-url">browserleaks.com</span>
                    </a>
                </div>

                <div class="section-title">Quick Bookmarks</div>
                <div class="grid">
                    <a class="dial" href="https://www.google.com/">
                        <span class="dial-title">Google</span>
                        <span class="dial-url">google.com</span>
                    </a>
                    <a class="dial" href="https://duckduckgo.com/">
                        <span class="dial-title">DuckDuckGo</span>
                        <span class="dial-url">duckduckgo.com</span>
                    </a>
                    <a class="dial" href="https://en.wikipedia.org/">
                        <span class="dial-title">Wikipedia</span>
                        <span class="dial-url">wikipedia.org</span>
                    </a>
                    <a class="dial" href="https://github.com/">
                        <span class="dial-title">GitHub</span>
                        <span class="dial-url">github.com</span>
                    </a>
                </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }
}
