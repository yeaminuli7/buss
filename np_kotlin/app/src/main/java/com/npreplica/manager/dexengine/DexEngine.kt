package com.npreplica.manager.dexengine

import org.jf.baksmali.Baksmali
import org.jf.baksmali.BaksmaliOptions
import org.jf.dexlib2.DexFileFactory
import org.jf.dexlib2.Opcodes
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.immutable.ImmutableDexFile
import org.jf.dexlib2.writer.pool.DexPool
import org.jf.smali.Smali
import org.jf.smali.SmaliOptions
import java.io.File

data class MethodDetail(
    val name: String,
    val returnType: String,
    val parameterTypes: List<String>,
    val accessFlags: Int
) {
    override fun toString(): String = "$returnType $name(${parameterTypes.joinToString(", ")})"
}

data class ClassDetail(
    val type: String,
    val superclass: String?,
    val sourceFile: String?,
    val accessFlags: Int,
    val methods: List<MethodDetail>,
    val fieldNames: List<String>
)

data class DexSummary(val classes: Int, val classTypes: List<String>)

/**
 * Real DEX engine built on dexlib2 + baksmali + smali (org.smali 2.5.2 — the
 * last line published to Maven Central; APIs verified against the jars).
 * All functions are blocking and must be called from Dispatchers.IO.
 */
object DexEngine {

    private fun opcodesFor(apiLevel: Int): Opcodes = Opcodes.forApi(apiLevel)

    fun inspect(dexFile: File, apiLevel: Int = 28): DexSummary {
        val dex = DexFileFactory.loadDexFile(dexFile, opcodesFor(apiLevel))
        return DexSummary(
            classes = dex.classes.size,
            classTypes = dex.classes.map { it.type }.sorted()
        )
    }

    fun listClasses(dexFile: File, apiLevel: Int = 28): List<ClassDetail> {
        val dex = DexFileFactory.loadDexFile(dexFile, opcodesFor(apiLevel))
        return dex.classes.map { it.toDetail() }.sortedBy { it.type }
    }

    fun searchClasses(dexFile: File, query: String, apiLevel: Int = 28): List<ClassDetail> {
        val needle = query.lowercase()
        return listClasses(dexFile, apiLevel).filter { detail ->
            detail.type.lowercase().contains(needle) ||
                detail.methods.any { it.name.lowercase().contains(needle) } ||
                detail.fieldNames.any { it.lowercase().contains(needle) }
        }
    }

    /** Decompiles [dexFile] into smali sources under [outputDir]. Returns smali file count. */
    fun disassemble(dexFile: File, outputDir: File, apiLevel: Int = 28): Int {
        outputDir.mkdirs()
        val dex = DexFileFactory.loadDexFile(dexFile, opcodesFor(apiLevel))
        val options = BaksmaliOptions().apply {
            this.apiLevel = apiLevel
            debugInfo = true
            codeOffsets = true
            localsDirective = true
        }
        val ok = Baksmali.disassembleDexFile(dex, outputDir, 1, options)
        check(ok) { "baksmali failed for ${dexFile.name}" }
        return outputDir.walkTopDown().filter { it.isFile && it.name.endsWith(".smali") }.count()
    }

    /** Assembles explicit smali files into [outputDex]. Returns success. */
    fun assemble(smaliFiles: List<File>, outputDex: File, apiLevel: Int = 28): Boolean {
        outputDex.parentFile?.mkdirs()
        val options = SmaliOptions().apply {
            this.apiLevel = apiLevel
            outputDexFile = outputDex.absolutePath
            jobs = 1
        }
        return Smali.assemble(options, smaliFiles.map { it.absolutePath })
    }

    /** Assembles every .smali file found recursively under [smaliDir]. */
    fun assembleDirectory(smaliDir: File, outputDex: File, apiLevel: Int = 28): Boolean {
        val files = smaliDir.walkTopDown().filter { it.isFile && it.name.endsWith(".smali") }.toList()
        require(files.isNotEmpty()) { "No .smali files under ${smaliDir.absolutePath}" }
        return assemble(files, outputDex, apiLevel)
    }

    /** Merges several DEX files into one DEX containing the union of their classes. */
    fun mergeDex(inputs: List<File>, outputDex: File, apiLevel: Int = 28): Int {
        val opcodes = opcodesFor(apiLevel)
        val merged = LinkedHashMap<String, ClassDef>()
        for (input in inputs) {
            val dex = DexFileFactory.loadDexFile(input, opcodes)
            for (klass in dex.classes) merged[klass.type] = klass
        }
        outputDex.parentFile?.mkdirs()
        val immutable = ImmutableDexFile(opcodes, merged.values)
        DexPool.writeTo(outputDex.absolutePath, immutable)
        return merged.size
    }

    /** Writes a copy of [input] keeping only classes where [keep] returns true. */
    fun filterClasses(input: File, outputDex: File, apiLevel: Int = 28, keep: (String) -> Boolean): Int {
        val opcodes = opcodesFor(apiLevel)
        val dex = DexFileFactory.loadDexFile(input, opcodes)
        val kept = dex.classes.filter { keep(it.type) }
        outputDex.parentFile?.mkdirs()
        DexPool.writeTo(outputDex.absolutePath, ImmutableDexFile(opcodes, kept))
        return kept.size
    }

    /** Splits [input] into chunked DEX files of at most [classesPerFile] classes each. */
    fun splitDex(input: File, outputDir: File, classesPerFile: Int = 2000, apiLevel: Int = 28): List<File> {
        val opcodes = opcodesFor(apiLevel)
        val dex = DexFileFactory.loadDexFile(input, opcodes)
        outputDir.mkdirs()
        val outputs = mutableListOf<File>()
        dex.classes.chunked(classesPerFile).forEachIndexed { index, chunk ->
            val out = File(outputDir, "classes${if (index == 0) "" else index + 1}.dex")
            DexPool.writeTo(out.absolutePath, ImmutableDexFile(opcodes, chunk))
            outputs += out
        }
        return outputs
    }

    fun methodOffset(classDefFile: File, methodName: String, apiLevel: Int = 28): Long {
        // Method offsets are only meaningful against a live dex; expose the
        // dex file offset of the class's type id string via string search on
        // the raw bytes for diagnostics in the DEX viewer module.
        val bytes = classDefFile.readBytes()
        val needle = methodName.toByteArray(Charsets.UTF_8)
        val index = bytes.indexOfSubArray(needle)
        return index.toLong()
    }
}

private fun ClassDef.toDetail(): ClassDetail = ClassDetail(
    type = type,
    superclass = superclass,
    sourceFile = sourceFile,
    accessFlags = accessFlags,
    methods = methods.map { method ->
        MethodDetail(
            name = method.name,
            returnType = method.returnType,
            parameterTypes = method.parameters.map { it.type },
            accessFlags = method.accessFlags
        )
    }.sortedBy { it.name },
    fieldNames = (staticFields.map { it.name } + instanceFields.map { it.name }).sorted()
)

private fun ByteArray.indexOfSubArray(needle: ByteArray): Int {
    if (needle.isEmpty() || needle.size > size) return -1
    outer@ for (i in 0..size - needle.size) {
        for (j in needle.indices) {
            if (this[i + j] != needle[j]) continue@outer
        }
        return i
    }
    return -1
}
