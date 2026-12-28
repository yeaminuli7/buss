package com.npreplica.manager.apktools

/**
 * Minimal, dependency-free reader/writer helpers for binary Android XML
 * (AXML) — the format of `AndroidManifest.xml` inside an APK.
 *
 * Two operations are needed by the APK editor tools:
 *  1. [toXml] — decompile a binary manifest into readable XML text
 *     (the "AXML decompile" view familiar from NP Manager / MT Manager).
 *  2. [patchManifest] — surgically patch `android:versionCode` (typed int)
 *     and `android:versionName` (string-pool entry) in-place on a copy of the
 *     manifest bytes. String-pool entries can only shrink or stay the same
 *     byte length in-place (offsets of following strings would otherwise
 *     shift); the patcher reports the maximum allowed length when rejected.
 *
 * The parser is deliberately tolerant: unknown chunks are skipped, and
 * rendering falls back to hex resource ids when names cannot be resolved.
 */

data class ManifestInfo(
    val packageName: String? = null,
    val versionCode: Int? = null,
    val versionName: String? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null
)

data class ManifestPatchResult(
    val bytes: ByteArray,
    val versionCodeApplied: Boolean,
    val versionNameApplied: Boolean,
    val message: String
)

object AxmlTool {

    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_START_NAMESPACE = 0x0100
    private const val CHUNK_END_NAMESPACE = 0x0101
    private const val CHUNK_START_ELEMENT = 0x0102
    private const val CHUNK_END_ELEMENT = 0x0103
    private const val CHUNK_TEXT = 0x0104
    private const val CHUNK_RESOURCE_MAP = 0x0180

    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_BOOLEAN = 0x12
    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_ATTRIBUTE = 0x02
    private const val TYPE_FLOAT = 0x04

    private const val ANDROID_NS_URI = "http://schemas.android.com/apk/res/android"

    /** A handful of well-known android.R.attr resource ids (public, stable). */
    private val KNOWN_ANDROID_ATTRS: Map<Int, String> = mapOf(
        0x01010001 to "label",
        0x01010002 to "icon",
        0x01010003 to "name",
        0x0101021b to "versionCode",
        0x0101021c to "versionName"
    )

    fun isBinaryXml(bytes: ByteArray): Boolean =
        bytes.size >= 8 && u16(bytes, 0) == 0x0003 && u16(bytes, 2) == 8

    // ------------------------------------------------------------------ info

    fun readManifestInfo(bytes: ByteArray): ManifestInfo {
        val (pool, events) = parse(bytes)
        var pkg: String? = null
        var versionCode: Int? = null
        var versionName: String? = null
        var minSdk: Int? = null
        var targetSdk: Int? = null
        for (event in events) {
            if (event !is Event.StartElement) continue
            val local = pool.stringAt(event.nameIndex) ?: ""
            if (local == "manifest") {
                for (attr in event.attributes) {
                    val attrName = pool.stringAt(attr.nameIndex) ?: continue
                    when (attrName) {
                        "package" -> pkg = attr.stringValue(pool) ?: pkg
                        "versionCode" -> versionCode = attr.intValue ?: versionCode
                        "versionName" -> versionName = attr.stringValue(pool) ?: versionName
                    }
                }
            }
            if (local == "uses-sdk") {
                for (attr in event.attributes) {
                    val attrName = pool.stringAt(attr.nameIndex) ?: continue
                    when (attrName) {
                        "minSdkVersion" -> minSdk = attr.intValue ?: minSdk
                        "targetSdkVersion" -> targetSdk = attr.intValue ?: targetSdk
                    }
                }
            }
        }
        return ManifestInfo(pkg, versionCode, versionName, minSdk, targetSdk)
    }

    // ------------------------------------------------------------------- xml

    fun toXml(bytes: ByteArray): String {
        require(isBinaryXml(bytes)) { "Not a binary AXML file" }
        val (pool, events) = parse(bytes)
        val roots = mutableListOf<XmlNode>()
        val stack = mutableListOf<XmlNode>()
        val prefixByUriIndex = mutableMapOf<Int, String>()
        for (event in events) {
            when (event) {
                is Event.StartNamespace -> {
                    val prefix = pool.stringAt(event.prefixIndex).orEmpty()
                    if (prefix.isNotEmpty()) prefixByUriIndex[event.uriIndex] = prefix
                }
                is Event.EndNamespace -> prefixByUriIndex.remove(event.uriIndex)
                is Event.StartElement -> {
                    val node = XmlNode(
                        name = qualified(pool, event.nsIndex, event.nameIndex, prefixByUriIndex),
                        attrs = event.attributes.map { attr ->
                            val displayName = qualified(pool, attr.nsIndex, attr.nameIndex, prefixByUriIndex, attr)
                            displayName to attr.renderValue(pool)
                        }
                    )
                    if (stack.isEmpty()) roots += node else stack.last().children += node
                    stack += node
                }
                is Event.EndElement -> {
                    if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                }
                is Event.Text -> {
                    val text = pool.stringAt(event.textIndex) ?: ""
                    if (stack.isNotEmpty() && text.isNotBlank()) stack.last().children += XmlNode(text = text)
                }
            }
        }
        val out = StringBuilder()
        out.appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        roots.forEach { renderNode(it, 0, out) }
        return out.toString()
    }

    private fun renderNode(node: XmlNode, depth: Int, out: StringBuilder) {
        val indent = "  ".repeat(depth)
        if (node.isText) {
            out.append(indent).append(escapeText(node.text)).append('\n')
            return
        }
        val attrText = node.attrs.joinToString("") { (name, value) -> " $name=\"${escapeAttr(value)}\"" }
        if (node.children.isEmpty()) {
            out.append(indent).append('<').append(node.name).append(attrText).append(" />\n")
        } else {
            out.append(indent).append('<').append(node.name).append(attrText).append(">\n")
            node.children.forEach { renderNode(it, depth + 1, out) }
            out.append(indent).append("</").append(node.name).append(">\n")
        }
    }

    private fun qualified(
        pool: StringPool,
        nsIndex: Int,
        nameIndex: Int,
        prefixByUriIndex: Map<Int, String>,
        attr: Attr? = null
    ): String {
        val local = pool.stringAt(nameIndex).orEmpty().ifEmpty {
            val resId = attr?.let { pool.resourceIdAt(it) } ?: 0
            KNOWN_ANDROID_ATTRS[resId] ?: "attr_0x%08x".format(resId)
        }
        if (nsIndex < 0) return local
        val uri = pool.stringAt(nsIndex)
        val prefix = when {
            uri == ANDROID_NS_URI -> "android"
            else -> prefixByUriIndex[nsIndex]
        }
        return if (prefix.isNullOrEmpty()) local else "$prefix:$local"
    }

    // ----------------------------------------------------------------- patch

    /**
     * Returns a patched copy of [bytes]. Only requested changes that can be
     * applied in-place are applied; the [ManifestPatchResult.message]
     * explains every applied/skipped change.
     */
    fun patchManifest(
        bytes: ByteArray,
        newVersionCode: Int? = null,
        newVersionName: String? = null
    ): ManifestPatchResult {
        require(isBinaryXml(bytes)) { "Not a binary AXML file" }
        val (pool, _) = parse(bytes)
        val patched = bytes.copyOf()
        val notes = mutableListOf<String>()
        var vcApplied = false
        var vnApplied = false

        var pos = 8
        var foundManifest = false
        while (pos + 8 <= patched.size && !foundManifest) {
            val type = u16(patched, pos)
            val size = u32(patched, pos + 4).toInt()
            if (size < 8) break
            if (type == CHUNK_START_ELEMENT) {
                val nameIndex = i32(patched, pos + 20)
                val elementName = pool.stringAt(nameIndex)
                if (elementName == "manifest") {
                    foundManifest = true
                    val attrExtStart = pos + 16
                    val attributeStart = u16(patched, attrExtStart + 8)
                    val attributeSize = u16(patched, attrExtStart + 10)
                    val attributeCount = u16(patched, attrExtStart + 12)
                    val attrsBase = attrExtStart + attributeStart
                    for (i in 0 until attributeCount) {
                        val attrOffset = attrsBase + i * attributeSize
                        if (attrOffset + 20 > patched.size) break
                        val attrName = pool.stringAt(i32(patched, attrOffset + 4)) ?: continue
                        val dataType = patched[attrOffset + 15].toInt() and 0xFF
                        val dataOffset = attrOffset + 16
                        when (attrName) {
                            "versionCode" -> {
                                if (newVersionCode != null && (dataType == TYPE_INT_DEC || dataType == TYPE_INT_HEX)) {
                                    putU32(patched, dataOffset, newVersionCode)
                                    // Keep typed value consistent: normalize to INT_DEC.
                                    patched[attrOffset + 15] = TYPE_INT_DEC.toByte()
                                    vcApplied = true
                                } else if (newVersionCode != null) {
                                    notes += "versionCode attribute is not a plain integer (type=0x${dataType.toString(16)}); skipped."
                                }
                            }
                            "versionName" -> {
                                if (newVersionName != null && dataType == TYPE_STRING) {
                                    val stringIndex = i32(patched, dataOffset)
                                    val result = patchStringPoolEntry(patched, pool, stringIndex, newVersionName)
                                    if (result) {
                                        vnApplied = true
                                    } else {
                                        notes += "versionName \"$newVersionName\" does not fit the existing string-pool entry " +
                                            "(max ${pool.maxCharsFor(stringIndex, bytes)} chars in-place); skipped."
                                    }
                                } else if (newVersionName != null) {
                                    notes += "versionName attribute is not a string-pool value (type=0x${dataType.toString(16)}); skipped."
                                }
                            }
                        }
                    }
                }
            }
            pos += size
        }
        if (!foundManifest) notes += "No <manifest> element found; nothing patched."
        val message = buildString {
            if (vcApplied) append("versionCode updated. ")
            if (vnApplied) append("versionName updated. ")
            notes.forEach { append(it).append(' ') }
        }.trim()
        return ManifestPatchResult(patched, vcApplied, vnApplied, message)
    }

    private fun patchStringPoolEntry(
        bytes: ByteArray,
        pool: StringPool,
        stringIndex: Int,
        newValue: String
    ): Boolean {
        val entryStart = pool.entryOffset(stringIndex) ?: return false
        val entrySpan = pool.entrySpan(stringIndex, bytes.size) ?: return false
        val encoded = if (pool.utf8) encodeUtf8Entry(newValue) else encodeUtf16Entry(newValue) ?: return false
        if (encoded.size > entrySpan) return false
        encoded.copyInto(bytes, entryStart)
        // Zero-fill the remainder of the old entry span so stale characters
        // beyond the new terminator can never be mis-read.
        for (i in entryStart + encoded.size until entryStart + entrySpan) {
            bytes[i] = 0
        }
        return true
    }

    private fun encodeUtf16Entry(value: String): ByteArray? {
        if (value.length > 0x7FFF) return null
        val out = ByteArray(2 + value.length * 2 + 2)
        putU16(out, 0, value.length)
        for (i in value.indices) {
            putU16(out, 2 + i * 2, value[i].code)
        }
        putU16(out, 2 + value.length * 2, 0)
        return out
    }

    private fun encodeUtf8Entry(value: String): ByteArray {
        val body = value.toByteArray(Charsets.UTF_8)
        val charLen = value.length
        val headerTarget = mutableListOf<Byte>()
        fun putVarUInt(v: Int) {
            if (v >= 0x80) {
                headerTarget += (0x80 or ((v shr 8) and 0x7F)).toByte()
                headerTarget += (v and 0xFF).toByte()
            } else {
                headerTarget += v.toByte()
            }
        }
        putVarUInt(charLen)
        putVarUInt(body.size)
        val out = ByteArray(headerTarget.size + body.size + 1)
        headerTarget.toByteArray().copyInto(out, 0)
        body.copyInto(out, headerTarget.size)
        out[out.lastIndex] = 0
        return out
    }

    // ---------------------------------------------------------------- parser

    private sealed interface Event {
        data class StartNamespace(val prefixIndex: Int, val uriIndex: Int) : Event
        data class EndNamespace(val prefixIndex: Int, val uriIndex: Int) : Event
        data class StartElement(
            val nsIndex: Int,
            val nameIndex: Int,
            val attributes: List<Attr>
        ) : Event

        data class EndElement(val nsIndex: Int, val nameIndex: Int) : Event
        data class Text(val textIndex: Int) : Event
    }

    private data class Attr(
        val nsIndex: Int,
        val nameIndex: Int,
        val rawValueIndex: Int,
        val dataType: Int,
        val data: Int
    ) {
    val intValue: Int?
        get() = if (dataType == TYPE_INT_DEC || dataType == TYPE_INT_HEX) data else null

        fun stringValue(pool: StringPool): String? = when {
            rawValueIndex >= 0 -> pool.stringAt(rawValueIndex)
            dataType == TYPE_STRING -> pool.stringAt(data)
            else -> null
        }

        fun renderValue(pool: StringPool): String {
            stringValue(pool)?.let { return it }
            return when (dataType) {
                TYPE_INT_DEC -> data.toString()
                TYPE_INT_HEX -> "0x%08x".format(data)
                TYPE_BOOLEAN -> if (data != 0) "true" else "false"
                TYPE_FLOAT -> java.lang.Float.intBitsToFloat(data).toString()
                TYPE_REFERENCE -> "@0x%08x".format(data)
                TYPE_ATTRIBUTE -> "?0x%08x".format(data)
                in 0x1c..0x1f -> "#%08x".format(data)
                else -> "0x%08x".format(data)
            }
        }
    }

    private class XmlNode(
        val name: String = "",
        val attrs: List<Pair<String, String>> = emptyList(),
        val text: String = ""
    ) {
        val children = mutableListOf<XmlNode>()
        val isText: Boolean get() = name.isEmpty()
    }

    private class StringPool(
        val strings: List<String>,
        private val entryOffsets: IntArray,
        val utf8: Boolean,
        private val chunkStart: Int,
        private val chunkSize: Int,
        private val stringsStart: Int,
        private val stylesStart: Int,
        val resourceIds: IntArray = IntArray(0),
        private val attrResourceIndex: MutableMap<Int, Int> = mutableMapOf()
    ) {
        fun stringAt(index: Int): String? = if (index in strings.indices) strings[index] else null

        fun entryOffset(index: Int): Int? =
            if (index in entryOffsets.indices) chunkStart + stringsStart + entryOffsets[index] else null

        fun resourceIdAt(attr: Attr): Int {
            val resIndex = attrResourceIndex[attr.nameIndex] ?: return 0
            return if (resIndex in resourceIds.indices) resourceIds[resIndex] else 0
        }

        fun entrySpan(index: Int, fileSize: Int): Int? {
            val start = entryOffset(index) ?: return null
            val end = when {
                index + 1 < entryOffsets.size -> chunkStart + stringsStart + entryOffsets[index + 1]
                stylesStart > 0 -> chunkStart + stylesStart
                else -> chunkStart + chunkSize
            }
            val boundedEnd = end.coerceIn(start, fileSize)
            return boundedEnd - start
        }

        fun maxCharsFor(index: Int, bytes: ByteArray): Int {
            val start = entryOffset(index) ?: return 0
            return if (utf8) {
                // Byte capacity minus the two varint header bytes and terminator
                // (approximation; enough for the UI hint).
                ((entrySpan(index, bytes.size) ?: 0) - 3).coerceAtLeast(0)
            } else {
                val first = u16(bytes, start)
                if (first and 0x8000 != 0) {
                    ((first and 0x7FFF) shl 16) or u16(bytes, start + 2)
                } else {
                    first
                }
            }
        }
    }

    private fun parse(bytes: ByteArray): Pair<StringPool, List<Event>> {
        require(isBinaryXml(bytes)) { "Not a binary AXML file" }
        var pool: StringPool? = null
        val events = mutableListOf<Event>()
        var pos = 8
        while (pos + 8 <= bytes.size) {
            val type = u16(bytes, pos)
            val size = u32(bytes, pos + 4).toInt()
            if (size < 8 || pos + size > bytes.size + 8) break
            val chunkEnd = minOf(pos + size, bytes.size)
            when (type) {
                CHUNK_STRING_POOL -> {
                    if (pool == null) pool = parseStringPool(bytes, pos, size)
                }
                CHUNK_RESOURCE_MAP -> {
                    val current = pool
                    if (current != null) {
                        val count = (size - 8) / 4
                        val ids = IntArray(count) { i32(bytes, pos + 8 + it * 4) }
                        pool = current.withResourceIds(ids)
                    }
                }
                CHUNK_START_NAMESPACE -> {
                    if (pos + 24 <= chunkEnd) {
                        events += Event.StartNamespace(i32(bytes, pos + 16), i32(bytes, pos + 20))
                    }
                }
                CHUNK_END_NAMESPACE -> {
                    if (pos + 24 <= chunkEnd) {
                        events += Event.EndNamespace(i32(bytes, pos + 16), i32(bytes, pos + 20))
                    }
                }
                CHUNK_START_ELEMENT -> {
                    val current = pool ?: break
                    val nsIndex = i32(bytes, pos + 16)
                    val nameIndex = i32(bytes, pos + 20)
                    val attrExtStart = pos + 16
                    if (attrExtStart + 20 > chunkEnd) break
                    val attributeStart = u16(bytes, attrExtStart + 8)
                    val attributeSize = u16(bytes, attrExtStart + 10)
                    val attributeCount = u16(bytes, attrExtStart + 12)
                    val base = attrExtStart + attributeStart
                    val attrs = mutableListOf<Attr>()
                    for (i in 0 until attributeCount) {
                        val off = base + i * attributeSize
                        if (off + 20 > chunkEnd) break
                        attrs += Attr(
                            nsIndex = i32(bytes, off),
                            nameIndex = i32(bytes, off + 4),
                            rawValueIndex = i32(bytes, off + 8),
                            dataType = bytes[off + 15].toInt() and 0xFF,
                            data = i32(bytes, off + 16)
                        )
                    }
                    events += Event.StartElement(nsIndex, nameIndex, attrs)
                }
                CHUNK_END_ELEMENT -> {
                    if (pos + 24 <= chunkEnd) {
                        events += Event.EndElement(i32(bytes, pos + 16), i32(bytes, pos + 20))
                    }
                }
                CHUNK_TEXT -> {
                    if (pos + 20 <= chunkEnd) {
                        events += Event.Text(i32(bytes, pos + 16))
                    }
                }
                else -> Unit
            }
            pos += size
        }
        val resolvedPool = pool ?: error("AXML has no string pool")
        return resolvedPool to events
    }

    private fun StringPool.withResourceIds(ids: IntArray): StringPool {
        val indexByString = mutableMapOf<Int, Int>()
        ids.forEachIndexed { stringIndex, _ -> indexByString[stringIndex] = stringIndex }
        return StringPool(
            strings = strings,
            entryOffsets = entryOffsets,
            utf8 = utf8,
            chunkStart = chunkStart,
            chunkSize = chunkSize,
            stringsStart = stringsStart,
            stylesStart = stylesStart,
            resourceIds = ids,
            attrResourceIndex = indexByString
        )
    }

    private fun parseStringPool(bytes: ByteArray, chunkStart: Int, chunkSize: Int): StringPool {
        require(chunkStart + 28 <= bytes.size) { "Truncated string pool chunk" }
        val stringCount = u32(bytes, chunkStart + 8).toInt()
        val styleCount = u32(bytes, chunkStart + 12).toInt()
        val flags = u32(bytes, chunkStart + 16)
        val utf8 = flags and 0x100 != 0
        val stringsStart = u32(bytes, chunkStart + 20).toInt()
        val stylesStart = u32(bytes, chunkStart + 24).toInt()
        require(stringCount in 0..200_000) { "Unreasonable string count in AXML string pool: $stringCount" }
        val offsetsBase = chunkStart + 28
        val styleOffsetsBase = offsetsBase + stringCount * 4
        val offsets = IntArray(stringCount)
        val strings = ArrayList<String>(stringCount)
        val stringsBase = chunkStart + stringsStart
        for (i in 0 until stringCount) {
            val rel = if (offsetsBase + i * 4 + 4 <= bytes.size) u32(bytes, offsetsBase + i * 4).toInt() else 0
            offsets[i] = rel
            val at = stringsBase + rel
            strings += if (at in bytes.indices) {
                if (utf8) decodeUtf8String(bytes, at) else decodeUtf16String(bytes, at)
            } else {
                ""
            }
        }
        @Suppress("UNUSED_EXPRESSION")
        styleCount
        @Suppress("UNUSED_EXPRESSION")
        styleOffsetsBase
        return StringPool(
            strings = strings,
            entryOffsets = offsets,
            utf8 = utf8,
            chunkStart = chunkStart,
            chunkSize = chunkSize,
            stringsStart = stringsStart,
            stylesStart = stylesStart
        )
    }

    private fun decodeUtf16String(bytes: ByteArray, offset: Int): String {
        var pos = offset
        if (pos + 2 > bytes.size) return ""
        var len = u16(bytes, pos); pos += 2
        if (len and 0x8000 != 0) {
            if (pos + 2 > bytes.size) return ""
            len = ((len and 0x7FFF) shl 16) or u16(bytes, pos); pos += 2
        }
        val sb = StringBuilder(len.coerceIn(0, 1_000_000))
        repeat(len) {
            if (pos + 2 <= bytes.size) {
                sb.append(u16(bytes, pos).toChar())
                pos += 2
            }
        }
        return sb.toString()
    }

    private fun decodeUtf8String(bytes: ByteArray, offset: Int): String {
        fun readVarUInt(from: Int, lengthOut: IntArray): Int {
            if (from >= bytes.size) return 0
            val first = bytes[from].toInt() and 0xFF
            return if (first and 0x80 != 0) {
                lengthOut[0] = 2
                val second = if (from + 1 < bytes.size) bytes[from + 1].toInt() and 0xFF else 0
                ((first and 0x7F) shl 8) or second
            } else {
                lengthOut[0] = 1
                first
            }
        }
        val firstLen = intArrayOf(0)
        readVarUInt(offset, firstLen) // UTF-16 code-unit count (not needed to decode)
        val secondLen = intArrayOf(0)
        val byteLen = readVarUInt(offset + firstLen[0], secondLen)
        val realStart = offset + firstLen[0] + secondLen[0]
        val end = (realStart + byteLen).coerceAtMost(bytes.size)
        if (realStart > bytes.size || end < realStart) return ""
        return String(bytes, realStart, end - realStart, Charsets.UTF_8)
    }

    // ------------------------------------------------------------ byte utils

    internal fun u16(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 2 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun u32(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 4 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun i32(bytes: ByteArray, offset: Int): Int = u32(bytes, offset)

    private fun putU16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun putU32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value shr 8) and 0xFF).toByte()
        bytes[offset + 2] = ((value shr 16) and 0xFF).toByte()
        bytes[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun escapeAttr(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun escapeText(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
