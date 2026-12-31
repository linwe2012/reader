package com.linleon.reader.feature.reader.style

import com.linleon.reader.feature.reader.text.ChineseScriptConverter
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.TextReplacementEngine
import com.linleon.reader.model.TextReplacementRule
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Pure Kotlin + JavaScript bridge for non-destructive Simplified/Traditional Chinese script
 * conversion inside reflowable EPUB WebViews. Original text nodes are cached in a WeakMap
 * (`window.__readerOrigTextNodes`) so switching modes or restoring [ChineseScriptMode.ORIGINAL]
 * never double-converts or mutates the underlying publication.
 */
object EpubChineseScriptBridge {
    private const val WEAK_MAP_KEY = "__readerOrigTextNodes"
    private const val DEFAULT_MAX_BATCH_SIZE = 2000
    private const val SKIP_TAGS_JS =
        "{ SCRIPT: 1, STYLE: 1, SVG: 1, NOSCRIPT: 1, TEXTAREA: 1, CODE: 1, PRE: 1 }"
    private const val CJK_REGEX_JS = """/[\u3400-\u4DBF\u4E00-\u9FFF\uF900-\uFAFF]/"""

    /**
     * Builds a JS snippet that scans visible text nodes inside `document.body`, skips non-prose
     * elements, records each node's original value in `window.__readerOrigTextNodes`, and returns
     * a deduplicated JSON array of CJK-containing strings (capped at [maxBatchSize]).
     */
    fun buildExtractTextsScript(
        maxBatchSize: Int = DEFAULT_MAX_BATCH_SIZE,
        includeNonCjk: Boolean = false,
    ): String {
        val limit = maxBatchSize.coerceAtLeast(1)
        val filterCheck =
            if (includeNonCjk) {
                "if (!orig.trim()) continue;"
            } else {
                "if (!cjk.test(orig)) continue;"
            }
        return """
            (function() {
              try {
                if (!document.body) return '[]';
                var origMap = window.$WEAK_MAP_KEY;
                if (!origMap) {
                  origMap = new WeakMap();
                  window.$WEAK_MAP_KEY = origMap;
                }
                var skip = $SKIP_TAGS_JS;
                var cjk = $CJK_REGEX_JS;
                var seen = Object.create(null);
                var out = [];
                var limit = $limit;
                var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null);
                var node;
                while ((node = walker.nextNode())) {
                  var el = node.parentNode;
                  var skipped = false;
                  while (el && el !== document.body) {
                    if (el.nodeType === 1 && el.tagName && skip[el.tagName.toUpperCase()]) {
                      skipped = true;
                      break;
                    }
                    el = el.parentNode;
                  }
                  if (skipped) continue;
                  var hasOrig = origMap.has(node);
                  var orig = hasOrig ? origMap.get(node) : (node.nodeValue || '');
                  $filterCheck
                  if (!hasOrig) origMap.set(node, orig);
                  if (!seen[orig]) {
                    seen[orig] = true;
                    out.push(orig);
                    if (out.length >= limit) break;
                  }
                }
                return JSON.stringify(out);
              } catch (e) {
                return '[]';
              }
            })();
            """.trimIndent()
    }

    /**
     * Converts unique strings in [texts] according to [mode] via [ChineseScriptConverter],
     * returning only entries whose converted value differs from the original.
     */
    fun convertBatch(
        texts: List<String>,
        mode: ChineseScriptMode,
        replacementRules: List<TextReplacementRule> = emptyList(),
    ): Map<String, String> {
        if ((mode == ChineseScriptMode.ORIGINAL && replacementRules.isEmpty()) || texts.isEmpty()) return emptyMap()
        val replacements = LinkedHashMap<String, String>()
        for (text in texts) {
            if (text.isEmpty() || replacements.containsKey(text)) continue
            val purified = TextReplacementEngine.apply(text, replacementRules)
            val converted = ChineseScriptConverter.convert(purified, mode)
            if (converted != text) {
                replacements[text] = converted
            }
        }
        return replacements
    }

    /**
     * Builds a JS snippet that applies [replacements] (`{original: converted}`) against each
     * node's cached original text in `window.__readerOrigTextNodes`.
     */
    fun buildApplyScript(replacements: Map<String, String>): String {
        val json = JSONObject()
        for ((original, converted) in replacements) {
            json.put(original, converted)
        }
        val payload =
            json
                .toString()
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029")
        return """
            (function() {
              try {
                if (!document.body) return;
                var origMap = window.$WEAK_MAP_KEY;
                if (!origMap) {
                  origMap = new WeakMap();
                  window.$WEAK_MAP_KEY = origMap;
                }
                var map = $payload;
                var hasOwn = Object.prototype.hasOwnProperty;
                var skip = $SKIP_TAGS_JS;
                var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null);
                var node;
                while ((node = walker.nextNode())) {
                  var el = node.parentNode;
                  var skipped = false;
                  while (el && el !== document.body) {
                    if (el.nodeType === 1 && el.tagName && skip[el.tagName.toUpperCase()]) {
                      skipped = true;
                      break;
                    }
                    el = el.parentNode;
                  }
                  if (skipped) continue;
                  var hasOrig = origMap.has(node);
                  var orig = hasOrig ? origMap.get(node) : (node.nodeValue || '');
                  if (!hasOrig && !hasOwn.call(map, orig)) continue;
                  if (!hasOrig) origMap.set(node, orig);
                  var next = hasOwn.call(map, orig) ? map[orig] : orig;
                  if (node.nodeValue !== next) node.nodeValue = next;
                }
              } catch (e) {}
            })();
            """.trimIndent()
    }

    /** Builds a JS snippet that restores original text values from `window.__readerOrigTextNodes`. */
    fun buildRestoreScript(): String =
        """
        (function() {
          try {
            if (!document.body) return;
            var origMap = window.$WEAK_MAP_KEY;
            if (!origMap) return;
            var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null);
            var node;
            while ((node = walker.nextNode())) {
              if (!origMap.has(node)) continue;
              var orig = origMap.get(node);
              if (node.nodeValue !== orig) node.nodeValue = orig;
              origMap.delete(node);
            }
          } catch (e) {}
        })();
        """.trimIndent()

    /** Unquotes a raw JSON-encoded string returned by `WebView.evaluateJavascript`. */
    fun unquoteJsResult(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") {
            return null
        }
        return if (trimmed.startsWith('"')) {
            try {
                JSONObject("{\"v\":$trimmed}").getString("v")
            } catch (_: JSONException) {
                null
            }
        } else {
            trimmed
        }
    }

    /** Parses the deduplicated JSON array returned by [buildExtractTextsScript]. */
    fun parseExtractedTexts(rawJsResult: String?): List<String> {
        val unquoted = unquoteJsResult(rawJsResult) ?: return emptyList()
        return try {
            val array = JSONArray(unquoted)
            val unique = LinkedHashSet<String>(array.length())
            for (i in 0 until array.length()) {
                val item = array.opt(i)
                if (item is String && item.isNotEmpty()) {
                    unique.add(item)
                }
            }
            unique.toList()
        } catch (_: JSONException) {
            emptyList()
        }
    }
}
