package com.ghenta.miniproxy.browser

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.time.ZoneId

/**
 * Injects document-start JavaScript via WebViewCompat to spoof Intl.DateTimeFormat
 * and Date.prototype.getTimezoneOffset (plus Date string/locale methods) before any page script runs.
 */
class TimezoneSpoofer {

    private var scriptHandler: ScriptHandler? = null

    var activeTimezoneId: String? = null
        private set

    fun isValidTimezone(tzId: String): Boolean {
        if (tzId.isBlank()) return false
        return try {
            ZoneId.of(tzId.trim())
            true
        } catch (_: Exception) {
            false
        }
    }

    fun applyTimezone(webView: WebView, timezoneId: String?) {
        scriptHandler?.remove()
        scriptHandler = null

        val cleanTz = timezoneId?.trim()?.takeIf { it.isNotEmpty() && !it.equals("SYSTEM", ignoreCase = true) }
        if (cleanTz == null || !isValidTimezone(cleanTz)) {
            activeTimezoneId = null
            return
        }

        activeTimezoneId = cleanTz
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            return
        }

        val js = buildSpoofScript(cleanTz)
        scriptHandler = WebViewCompat.addDocumentStartJavaScript(
            webView,
            js,
            setOf("*")
        )
    }

    fun shortBadgeText(): String {
        val tz = activeTimezoneId ?: return "SYS"
        return when (tz) {
            "America/New_York" -> "NYC"
            "America/Los_Angeles" -> "LAX"
            "Europe/London" -> "LON"
            "Asia/Tokyo" -> "TYO"
            "Asia/Singapore" -> "SGP"
            "Asia/Shanghai" -> "SHA"
            "UTC" -> "UTC"
            else -> tz.substringAfterLast('/').take(6)
        }
    }

    private fun buildSpoofScript(targetTz: String): String {
        val escapedTz = targetTz.replace("\\", "\\\\").replace("'", "\\'")
        return """
            (function() {
                'use strict';
                const TARGET_TZ = '$escapedTz';
                const OrigDateTimeFormat = Intl.DateTimeFormat;
                const origResolvedOptions = OrigDateTimeFormat.prototype.resolvedOptions;
                const origGetTimezoneOffset = Date.prototype.getTimezoneOffset;
                const origToLocaleString = Date.prototype.toLocaleString;
                const origToLocaleDateString = Date.prototype.toLocaleDateString;
                const origToLocaleTimeString = Date.prototype.toLocaleTimeString;
                const origToString = Date.prototype.toString;
                const origToTimeString = Date.prototype.toTimeString;
                const origToDateString = Date.prototype.toDateString;

                function computeOffsetMinutes(date) {
                    try {
                        const d = (date instanceof Date) ? date : new Date(date);
                        if (isNaN(d.getTime())) return 0;
                        const fmt = new OrigDateTimeFormat('en-US', {
                            timeZone: TARGET_TZ,
                            timeZoneName: 'longOffset'
                        });
                        const parts = fmt.formatToParts(d);
                        const tzPart = parts.find(p => p.type === 'timeZoneName');
                        if (tzPart && tzPart.value) {
                            if (tzPart.value === 'GMT' || tzPart.value === 'UTC') return 0;
                            const m = tzPart.value.match(/GMT([+-])(\d{1,2}):?(\d{2})?/);
                            if (m) {
                                const sign = m[1] === '+' ? 1 : -1;
                                const hrs = parseInt(m[2], 10);
                                const mins = m[3] ? parseInt(m[3], 10) : 0;
                                return -(sign * (hrs * 60 + mins));
                            }
                        }
                    } catch (e) {}
                    return origGetTimezoneOffset.call(date);
                }

                function SpoofedDateTimeFormat(locales, options) {
                    const opts = options ? Object.assign({}, options) : {};
                    if (!opts.timeZone) {
                        opts.timeZone = TARGET_TZ;
                    }
                    if (!(this instanceof SpoofedDateTimeFormat)) {
                        return new OrigDateTimeFormat(locales, opts);
                    }
                    return new OrigDateTimeFormat(locales, opts);
                }
                SpoofedDateTimeFormat.prototype = OrigDateTimeFormat.prototype;
                SpoofedDateTimeFormat.supportedLocalesOf = OrigDateTimeFormat.supportedLocalesOf;

                OrigDateTimeFormat.prototype.resolvedOptions = function() {
                    const res = origResolvedOptions.call(this);
                    if (res && !res.timeZone) {
                        res.timeZone = TARGET_TZ;
                    }
                    return res;
                };

                try {
                    Object.defineProperty(Intl, 'DateTimeFormat', {
                        configurable: true,
                        writable: true,
                        value: SpoofedDateTimeFormat
                    });
                } catch (e) {
                    Intl.DateTimeFormat = SpoofedDateTimeFormat;
                }

                Date.prototype.getTimezoneOffset = function() {
                    if (isNaN(this.getTime())) return NaN;
                    return computeOffsetMinutes(this);
                };

                function withTargetTz(options) {
                    const opts = options ? Object.assign({}, options) : {};
                    if (!opts.timeZone) opts.timeZone = TARGET_TZ;
                    return opts;
                }

                Date.prototype.toLocaleString = function(locales, options) {
                    return origToLocaleString.call(this, locales, withTargetTz(options));
                };
                Date.prototype.toLocaleDateString = function(locales, options) {
                    return origToLocaleDateString.call(this, locales, withTargetTz(options));
                };
                Date.prototype.toLocaleTimeString = function(locales, options) {
                    return origToLocaleTimeString.call(this, locales, withTargetTz(options));
                };

                function formatGmtOffset(offsetMins) {
                    const totalEast = -offsetMins;
                    const sign = totalEast >= 0 ? '+' : '-';
                    const abs = Math.abs(totalEast);
                    const hh = String(Math.floor(abs / 60)).padStart(2, '0');
                    const mm = String(abs % 60).padStart(2, '0');
                    return 'GMT' + sign + hh + mm;
                }

                Date.prototype.toTimeString = function() {
                    if (isNaN(this.getTime())) return origToTimeString.call(this);
                    try {
                        const fmt = new OrigDateTimeFormat('en-GB', {
                            timeZone: TARGET_TZ,
                            hour: '2-digit',
                            minute: '2-digit',
                            second: '2-digit',
                            hour12: false,
                            timeZoneName: 'long'
                        });
                        const parts = fmt.formatToParts(this);
                        const get = t => (parts.find(p => p.type === t) || {}).value || '';
                        const time = get('hour') + ':' + get('minute') + ':' + get('second');
                        const gmt = formatGmtOffset(computeOffsetMinutes(this));
                        const tzLong = get('timeZoneName');
                        return time + ' ' + gmt + (tzLong ? ' (' + tzLong + ')' : '');
                    } catch (e) {
                        return origToTimeString.call(this);
                    }
                };

                Date.prototype.toDateString = function() {
                    if (isNaN(this.getTime())) return origToDateString.call(this);
                    try {
                        const fmt = new OrigDateTimeFormat('en-US', {
                            timeZone: TARGET_TZ,
                            weekday: 'short',
                            month: 'short',
                            day: '2-digit',
                            year: 'numeric'
                        });
                        const parts = fmt.formatToParts(this);
                        const get = t => (parts.find(p => p.type === t) || {}).value || '';
                        return get('weekday') + ' ' + get('month') + ' ' + get('day') + ' ' + get('year');
                    } catch (e) {
                        return origToDateString.call(this);
                    }
                };

                Date.prototype.toString = function() {
                    if (isNaN(this.getTime())) return origToString.call(this);
                    return this.toDateString() + ' ' + this.toTimeString();
                };
            })();
        """.trimIndent()
    }
}
