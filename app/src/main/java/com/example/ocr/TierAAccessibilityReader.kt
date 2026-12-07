package com.example.ocr

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.island.OcrSelectionState
import com.example.island.OcrTextToken
import kotlin.math.hypot

sealed interface TierAResult {
    data class DelegatedToHost(
        val bounds: Rect,
        val copiedText: String
    ) : TierAResult

    data class TextFound(
        val text: String,
        val bounds: Rect,
        val selectionState: OcrSelectionState
    ) : TierAResult

    data class NoText(val bounds: Rect?, val blockBounds: Rect? = null) : TierAResult
    data class Refused(val reason: String) : TierAResult
}

/**
 * Tier A Text Selection (§5):
 * - Re-reads fresh windows / rootInActiveWindow and skips huge containers (>= 75% screen area).
 * - Picks the smallest leaf element containing the pressed point (x, y).
 * - Path A (native selectable/editable text): delegates selection via ACTION_SET_SELECTION /
 *   ACTION_LONG_CLICK using EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, strictly checks the
 *   performAction() boolean, refreshes, copies ONLY text[start, end), and draws NOTHING on top.
 * - Non-selectable leaf nodes return TextFound (word-token overlay) or NoText -> Path B (frozen ML Kit).
 */
object TierAAccessibilityReader {

    private data class CandidateNode(
        val node: AccessibilityNodeInfo,
        val text: String?,
        val contentDesc: String?,
        val bounds: Rect,
        val area: Long,
        val depth: Int
    )

    fun readNodeAtPoint(
        service: AccessibilityService?,
        screenReadingAllowed: Boolean,
        x: Int,
        y: Int,
        ownPackageName: String,
        context: Context? = service
    ): TierAResult {
        if (!screenReadingAllowed) {
            return TierAResult.Refused("Screen reading is OFF in Privacy Settings")
        }
        if (service == null) {
            return TierAResult.NoText(null)
        }

        val dm = (context ?: service).resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(360)
        val screenH = dm.heightPixels.coerceAtLeast(640)

        val orderedWindows = runCatching { service.windows }
            .getOrNull()
            .orEmpty()
            .filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
            .sortedByDescending { it.layer }

        val targetRoots = mutableListOf<AccessibilityNodeInfo>()
        for (win in orderedWindows) {
            val winBounds = Rect()
            win.getBoundsInScreen(winBounds)
            if (!winBounds.contains(x, y)) continue
            val root = runCatching { win.root }.getOrNull() ?: continue
            targetRoots.add(root)
        }

        if (targetRoots.isEmpty()) {
            val activeRoot = runCatching { service.rootInActiveWindow }.getOrNull()
                ?: return TierAResult.NoText(null)
            targetRoots.add(activeRoot)
        }

        val candidates = mutableListOf<CandidateNode>()
        var hitSensitive = false
        var smallestBounds: Rect? = null
        var smallestArea = Long.MAX_VALUE
        var blockLevelBounds: Rect? = null
        var blockLevelArea = 0L

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (!rect.contains(x, y)) return

            if (isSensitiveOrPassword(node)) {
                hitSensitive = true
                return
            }

            val area = rect.width().toLong().coerceAtLeast(1L) * rect.height().toLong().coerceAtLeast(1L)
            if (area < smallestArea) {
                smallestArea = area
                smallestBounds = Rect(rect)
            }
            // Track largest non-oversize block container containing the tap for Tier B (§10-4)
            if (!SelectionCoordinateMapper.isOversizeSelection(rect, screenW, screenH, 0.80f) &&
                area > blockLevelArea
            ) {
                blockLevelArea = area
                blockLevelBounds = Rect(rect)
            }

            val text = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val className = node.className?.toString().orEmpty()
            val isTextWidget = className.endsWith("TextView") ||
                className.endsWith("EditText") ||
                className.endsWith("Button")
            val isImageOrVideoWidget = className.endsWith("ImageView") ||
                className.endsWith("ImageButton") ||
                className == "android.widget.Image" ||
                className.contains("PhotoView", ignoreCase = true) ||
                className.contains("SurfaceView", ignoreCase = true) ||
                className.contains("TextureView", ignoreCase = true) ||
                className.contains("PlayerView", ignoreCase = true) ||
                className.contains("Video", ignoreCase = true)

            // §10-3: Raised thresholds so normal slightly-bigger paragraph nodes remain candidates
            val isHugeContainer = SelectionCoordinateMapper.isOversizeSelection(rect, screenW, screenH, 0.82f) ||
                (!isTextWidget && (rect.width() > (screenW * 0.92f) && rect.height() > (screenH * 0.78f)))
            val isLargeNonTextDesc = text == null && !isTextWidget && (rect.height() > 280 || rect.width() > 700)

            val desc = if ((isImageOrVideoWidget && text == null) || isHugeContainer || isLargeNonTextDesc) {
                null
            } else {
                node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            }

            if (!isHugeContainer && (text != null || desc != null)) {
                candidates.add(CandidateNode(node, text, desc, Rect(rect), area, depth))
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                visit(child, depth + 1)
                if (hitSensitive) return
            }
        }

        for (root in targetRoots) {
            if (root.packageName?.toString() == ownPackageName && targetRoots.size > 1) continue
            visit(root, 0)
            if (hitSensitive) {
                return TierAResult.Refused("Refused: protected password or sensitive screen")
            }
            if (candidates.isNotEmpty()) break
        }

        if (candidates.isEmpty()) {
            return TierAResult.NoText(smallestBounds, blockBounds = blockLevelBounds ?: smallestBounds)
        }

        val withText = candidates.filter { it.text != null }
        val chosen = (if (withText.isNotEmpty()) withText else candidates)
            .minWithOrNull(compareBy<CandidateNode> { it.area }.thenByDescending { it.depth })!!

        val extracted = chosen.text ?: chosen.contentDesc ?: return TierAResult.NoText(chosen.bounds)
        val charRects = if (chosen.text != null) {
            queryCharacterLocations(chosen.node, extracted)
        } else null

        // Path A: Try native host selection delegation when the leaf node supports text selection
        if (chosen.text != null && (chosen.node.isTextSelectable || chosen.node.isEditable)) {
            val delegated = tryNativeDelegateSelection(
                node = chosen.node,
                text = extracted,
                bounds = chosen.bounds,
                charLocations = charRects,
                tapX = x,
                tapY = y,
                context = context
            )
            if (delegated != null) {
                return delegated
            }
        }

        val selectionState = buildSelectionState(
            text = extracted,
            bounds = chosen.bounds,
            tapX = x,
            tapY = y,
            charLocations = charRects,
            isFromTierB = false
        )
        return TierAResult.TextFound(extracted, chosen.bounds, selectionState)
    }

    /**
     * Attempts native host text selection delegation.
     * Returns DelegatedToHost ONLY if performAction() returned true and a valid non-empty
     * substring slice was obtained; otherwise returns null so caller falls back cleanly.
     */
    fun tryNativeDelegateSelection(
        node: AccessibilityNodeInfo,
        text: String,
        bounds: Rect,
        charLocations: Array<RectF>?,
        tapX: Int,
        tapY: Int,
        context: Context?
    ): TierAResult.DelegatedToHost? {
        if (text.isEmpty()) return null
        val (wordStart, wordEnd) = SelectionCoordinateMapper.computeCharIndexAtPoint(
            text = text,
            nodeBounds = bounds,
            charLocations = charLocations,
            tapX = tapX,
            tapY = tapY
        )
        val (blockStart, blockEnd) = findParagraphCharRange(text, wordStart, wordEnd)

        val setSelectionArgs = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, blockStart)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, blockEnd)
        }

        val actionAccepted = runCatching {
            val setOk = node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, setSelectionArgs)
            if (setOk) {
                true
            } else {
                node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
            }
        }.getOrDefault(false)

        if (!actionAccepted) return null

        runCatching { node.refresh() }
        val selStart = node.textSelectionStart
        val selEnd = node.textSelectionEnd
        val (copyStart, copyEnd) = if (selStart >= 0 && selEnd > selStart && selEnd <= text.length) {
            selStart to selEnd
        } else {
            blockStart to blockEnd
        }

        val slice = text.substring(copyStart.coerceIn(0, text.length), copyEnd.coerceIn(0, text.length)).trim()
        if (slice.isEmpty()) return null

        if (context != null) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Selected text", slice))
            }
        }
        return TierAResult.DelegatedToHost(bounds = bounds, copiedText = slice)
    }

    private fun queryCharacterLocations(node: AccessibilityNodeInfo, text: String): Array<RectF>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || text.isEmpty()) return null
        return runCatching {
            val args = Bundle().apply {
                putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, 0)
                putInt(
                    AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH,
                    text.length.coerceAtMost(2048)
                )
            }
            val ok = node.refreshWithExtraData(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, args)
            if (!ok) return null
            val raw = node.extras?.getParcelableArray(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY)
                ?: return null
            raw.mapNotNull { it as? RectF }.takeIf { it.isNotEmpty() }?.toTypedArray()
        }.getOrNull()
    }

    fun buildSelectionState(
        text: String,
        bounds: Rect,
        tapX: Int,
        tapY: Int,
        charLocations: Array<RectF>? = null,
        isFromTierB: Boolean = false
    ): OcrSelectionState {
        val safeBounds = if (bounds.isEmpty) Rect(tapX - 120, tapY - 30, tapX + 120, tapY + 30) else bounds
        val tokenRegex = Regex("""\S+""")
        val matches = tokenRegex.findAll(text).toList()

        val tokens = if (matches.isEmpty()) {
            listOf(
                OcrTextToken(
                    text = text,
                    startChar = 0,
                    endChar = text.length,
                    leftPx = safeBounds.left,
                    topPx = safeBounds.top,
                    rightPx = safeBounds.right,
                    bottomPx = safeBounds.bottom
                )
            )
        } else {
            val rawLines = text.split('\n')
            val lineCount = rawLines.size.coerceAtLeast(1)
            val lineHeight = (safeBounds.height().toFloat() / lineCount).coerceIn(24f, 84f)
            val width = safeBounds.width().coerceAtLeast(40)

            val lineStarts = IntArray(lineCount)
            val lineBlockIds = IntArray(lineCount)
            var running = 0
            var currentBlockId = 0
            for (li in 0 until lineCount) {
                lineStarts[li] = running
                if (li > 0 && rawLines[li - 1].isBlank() && rawLines[li].isNotBlank()) {
                    currentBlockId++
                }
                lineBlockIds[li] = currentBlockId
                running += rawLines[li].length + 1
            }

            matches.map { match ->
                val sIdx = match.range.first
                val eIdx = match.range.last + 1

                var li = 0
                while (li + 1 < lineCount && lineStarts[li + 1] <= sIdx) {
                    li++
                }
                val tokenBlockId = lineBlockIds[li]

                val exactRect: Rect? = if (charLocations != null && sIdx < charLocations.size) {
                    val lastLocIdx = (eIdx - 1).coerceAtMost(charLocations.lastIndex)
                    var l = Float.MAX_VALUE
                    var t = Float.MAX_VALUE
                    var r = -Float.MAX_VALUE
                    var b = -Float.MAX_VALUE
                    for (ci in sIdx..lastLocIdx) {
                        val cr = charLocations[ci]
                        if (!cr.isEmpty) {
                            l = minOf(l, cr.left)
                            t = minOf(t, cr.top)
                            r = maxOf(r, cr.right)
                            b = maxOf(b, cr.bottom)
                        }
                    }
                    if (l < r && t < b) Rect(l.toInt(), t.toInt(), r.toInt(), b.toInt()) else null
                } else null

                if (exactRect != null) {
                    OcrTextToken(
                        text = match.value,
                        startChar = sIdx,
                        endChar = eIdx,
                        leftPx = exactRect.left,
                        topPx = exactRect.top,
                        rightPx = exactRect.right,
                        bottomPx = exactRect.bottom,
                        blockId = tokenBlockId
                    )
                } else {
                    val lineStrLen = rawLines[li].length.coerceAtLeast(1)
                    val relStart = (sIdx - lineStarts[li]).coerceIn(0, lineStrLen)
                    val relEnd = (eIdx - lineStarts[li]).coerceIn(relStart + 1, lineStrLen)
                    val lFrac = relStart.toFloat() / lineStrLen.toFloat()
                    val rFrac = relEnd.toFloat() / lineStrLen.toFloat()
                    val tokTop = (safeBounds.top + (li * lineHeight)).toInt()
                    val tokBot = (tokTop + lineHeight).toInt().coerceAtMost(safeBounds.bottom.coerceAtLeast(tokTop + 24))
                    val tokLeft = safeBounds.left + (width * lFrac).toInt()
                    val tokRight = (safeBounds.left + (width * rFrac).toInt()).coerceAtLeast(tokLeft + 18)
                    OcrTextToken(
                        text = match.value,
                        startChar = sIdx,
                        endChar = eIdx,
                        leftPx = tokLeft,
                        topPx = tokTop,
                        rightPx = tokRight,
                        bottomPx = tokBot,
                        blockId = tokenBlockId
                    )
                }
            }
        }

        val hitIdx = tokens.indexOfFirst { tok ->
            tapX in (tok.leftPx - 12)..(tok.rightPx + 12) && tapY in (tok.topPx - 18)..(tok.bottomPx + 18)
        }.takeIf { it >= 0 } ?: tokens.indices.minByOrNull { idx ->
            val tok = tokens[idx]
            val cx = (tok.leftPx + tok.rightPx) / 2.0
            val cy = (tok.topPx + tok.bottomPx) / 2.0
            hypot(cx - tapX, cy - tapY)
        } ?: 0

        // §10-1: First long-press selects the WHOLE hit paragraph/block, never bleeding into the next block
        val (blockStart, blockEnd) = findBlockRange(tokens, hitIdx)

        return OcrSelectionState(
            fullText = text,
            elementBounds = safeBounds,
            tokens = tokens,
            startTokenIndex = blockStart,
            endTokenIndex = blockEnd,
            anchorX = tapX.toFloat(),
            anchorY = tapY.toFloat(),
            isFromTierB = isFromTierB
        )
    }

    /**
     * Returns inclusive (startIdx, endIdx) for the contiguous block containing [idx].
     * Stops strictly at [OcrTextToken.blockId] changes or large vertical paragraph gaps.
     */
    fun findBlockRange(tokens: List<OcrTextToken>, idx: Int): Pair<Int, Int> {
        if (tokens.isEmpty()) return 0 to 0
        val safeIdx = idx.coerceIn(0, tokens.lastIndex)
        val targetBlockId = tokens[safeIdx].blockId
        var s = safeIdx
        while (s > 0) {
            val prev = tokens[s - 1]
            val cur = tokens[s]
            if (prev.blockId != targetBlockId) break
            val avgH = ((prev.bottomPx - prev.topPx) + (cur.bottomPx - cur.topPx)).coerceAtLeast(20) / 2f
            if (cur.topPx - prev.bottomPx > avgH * 1.15f) break
            s--
        }
        var e = safeIdx
        while (e < tokens.lastIndex) {
            val cur = tokens[e]
            val next = tokens[e + 1]
            if (next.blockId != targetBlockId) break
            val avgH = ((cur.bottomPx - cur.topPx) + (next.bottomPx - next.topPx)).coerceAtLeast(20) / 2f
            if (next.topPx - cur.bottomPx > avgH * 1.15f) break
            e++
        }
        return s to e
    }

    /**
     * Expands a tapped character range [anchorStart, anchorEnd) to the full
     * containing paragraph/block bounded by blank lines (\n\n) or text edges,
     * keeping single-line wrapped sentences together while respecting paragraph breaks.
     */
    internal fun findParagraphCharRange(
        text: String,
        anchorStart: Int,
        anchorEnd: Int
    ): Pair<Int, Int> {
        if (text.isEmpty()) return 0 to 0
        val safeStart = anchorStart.coerceIn(0, text.length)
        val safeEnd = anchorEnd.coerceIn(safeStart, text.length)

        var s = safeStart
        while (s > 0) {
            if (text[s - 1] == '\n') {
                // Stop at paragraph break (blank line or double newline) or single newline separating blocks
                var prev = s - 2
                while (prev >= 0 && (text[prev] == ' ' || text[prev] == '\t' || text[prev] == '\r')) prev--
                if (prev < 0 || text[prev] == '\n') break
                // Also stop on explicit newline boundary between distinct lines if separated by \r\n\r\n
                break
            }
            s--
        }
        var e = safeEnd
        while (e < text.length) {
            if (text[e] == '\n') break
            e++
        }
        while (s < e && text[s].isWhitespace()) s++
        while (e > s && text[e - 1].isWhitespace()) e--
        return if (e > s) s to e else safeStart to safeEnd
    }

    private fun isSensitiveOrPassword(node: AccessibilityNodeInfo): Boolean {
        if (node.isPassword) return true
        val inputVariation = node.inputType and InputType.TYPE_MASK_VARIATION
        if (inputVariation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            inputVariation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        ) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (node.isAccessibilityDataSensitive) return true
        }
        return false
    }
}
